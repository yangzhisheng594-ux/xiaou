/**
 * 小U 小游戏云服务（Cloudflare Worker + D1 + R2）
 * 一个 Worker 管三件事：
 *   1) 小游戏排行榜   GET /games/board, POST /games/score
 *   2) 开放小游戏投稿 GET /minigames/catalog, POST /minigames/submit, GET /minigames/file, /minigames/admin/*
 *   3) 联机房间(通用容量，五子棋 1V1/3V3) GET /rooms/list, POST /rooms/create, /rooms/join, /rooms/move, /rooms/resign, /rooms/leave, GET /rooms/state
 *
 * 绑定见 wrangler.toml；建表见 schema.sql；部署见 README.md。
 */

export const GAMES = {
  'hecheng-huannong': { name: '合成华农', maxScore: 10_000_000 },
};

export const ROOM_TTL_MS = 30 * 60 * 1000;
export const MAX_MINIGAME_BYTES = 5 * 1024 * 1024;
export const MAX_ROOM_MOVES = 225;

export function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  });
}

/* ------------------------------ 校验与纯函数 ------------------------------ */

export function sanitizeName(raw) {
  if (typeof raw !== 'string') return '匿名玩家';
  const cleaned = raw.replace(/[\u0000-\u001f\u007f<>]/g, '').trim();
  const chars = [...cleaned].slice(0, 12).join('');
  return chars || '匿名玩家';
}

export function validUid(uid) {
  return typeof uid === 'string' && /^[A-Za-z0-9_-]{8,64}$/.test(uid);
}

export function validCode(code) {
  return typeof code === 'string' && /^\d{6}$/.test(code);
}

export function validateScore(game, score) {
  const g = GAMES[game];
  if (!g) return 'unknown_game';
  if (!Number.isInteger(score) || score < 0) return 'bad_score';
  if (score > g.maxScore) return 'score_too_large';
  return null;
}

/** 相对路径白名单：不能绝对路径、反斜杠、..、协议头、控制字符。 */
export function safeRelPath(p) {
  if (typeof p !== 'string' || p.length === 0 || p.length > 120) return false;
  if (p.startsWith('/') || p.includes('\\') || p.includes('..')) return false;
  if (/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(p)) return false;
  if (/[\u0000-\u001f]/.test(p)) return false;
  return true;
}

export function validateManifest(m) {
  if (!m || typeof m !== 'object') return 'bad_manifest';
  if (!/^[a-z0-9][a-z0-9._-]{2,40}$/.test(String(m.id || ''))) return 'bad_id';
  const name = typeof m.name === 'string' ? [...m.name.trim()].length : 0;
  if (name < 1 || name > 16) return 'bad_name';
  if (!/^\d+\.\d+\.\d+$/.test(String(m.version || ''))) return 'bad_version';
  const author = typeof m.author === 'string' ? [...m.author.trim()].length : 0;
  if (author < 1 || author > 16) return 'bad_author';
  if (!safeRelPath(m.entry || 'index.html')) return 'bad_entry';
  if (m.icon != null && !safeRelPath(m.icon)) return 'bad_icon';
  if (m.network === true) return 'network_not_allowed';
  const perms = m.permissions == null ? [] : m.permissions;
  if (!Array.isArray(perms) || perms.some((p) => !['sound', 'haptic', 'score'].includes(p))) return 'bad_permissions';
  return null;
}

export async function sha256Hex(buffer) {
  const digest = await crypto.subtle.digest('SHA-256', buffer);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** 五子棋：在已有落子 [[x,y,side],...] 里判断 (x,y,side) 是否连成 5 子。 */
export function gomokuWin(moves, x, y, side) {
  const occupied = new Set(moves.map(([mx, my, ms]) => `${mx},${my},${ms}`));
  const dirs = [[1, 0], [0, 1], [1, 1], [1, -1]];
  for (const [dx, dy] of dirs) {
    let count = 1;
    for (const sign of [1, -1]) {
      let cx = x + dx * sign;
      let cy = y + dy * sign;
      while (cx >= 0 && cx < 15 && cy >= 0 && cy < 15 && occupied.has(`${cx},${cy},${side}`)) {
        count++;
        cx += dx * sign;
        cy += dy * sign;
      }
    }
    if (count >= 5) return true;
  }
  return false;
}

function tokenEquals(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

function isAdmin(request, env) {
  const token = (request.headers.get('authorization') || '').replace(/^Bearer\s+/i, '');
  return !!env.ADMIN_TOKEN && tokenEquals(token, env.ADMIN_TOKEN);
}

const ipHits = new Map();
function ipLimited(ip, limit = 90) {
  const now = Date.now();
  const arr = (ipHits.get(ip) || []).filter((t) => now - t < 60_000);
  if (arr.length >= limit) {
    ipHits.set(ip, arr);
    return true;
  }
  arr.push(now);
  ipHits.set(ip, arr);
  if (ipHits.size > 5000) ipHits.clear();
  return false;
}

/* ------------------------------ 排行榜 ------------------------------ */

async function rankOf(env, game, score, updatedAt) {
  const better = await env.DB.prepare(
    'SELECT COUNT(*) AS c FROM scores WHERE game = ? AND (score > ? OR (score = ? AND updated_at < ?))',
  ).bind(game, score, score, updatedAt).first();
  return Number(better?.c || 0) + 1;
}

async function handleBoard(url, env) {
  const game = url.searchParams.get('game') || '';
  if (!GAMES[game]) return json({ ok: false, error: 'unknown_game' }, 400);
  const uid = url.searchParams.get('uid') || '';
  const rawLimit = parseInt(url.searchParams.get('limit') || '100', 10);
  const limit = Math.min(100, Math.max(1, Number.isFinite(rawLimit) ? rawLimit : 100));
  const res = await env.DB.prepare(
    'SELECT uid, name, score, updated_at FROM scores WHERE game = ? ORDER BY score DESC, updated_at ASC LIMIT ?',
  ).bind(game, limit).all();
  const list = (res.results || []).map((r, i) => ({
    rank: i + 1,
    name: r.name,
    score: r.score,
    updatedAt: r.updated_at,
    me: uid !== '' && r.uid === uid,
  }));
  let me = null;
  if (validUid(uid)) {
    const mine = await env.DB.prepare('SELECT name, score, updated_at FROM scores WHERE game = ? AND uid = ?').bind(game, uid).first();
    if (mine) {
      me = { rank: await rankOf(env, game, mine.score, mine.updated_at), name: mine.name, score: mine.score, updatedAt: mine.updated_at };
    }
  }
  return json({ ok: true, game, list, me });
}

async function handleScoreSubmit(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'bad_json' }, 400);
  }
  const game = body?.game;
  const uid = body?.uid;
  const score = body?.score;
  if (!GAMES[game]) return json({ ok: false, error: 'unknown_game' }, 400);
  if (!validUid(uid)) return json({ ok: false, error: 'bad_uid' }, 400);
  const scoreError = validateScore(game, score);
  if (scoreError) return json({ ok: false, error: scoreError }, 400);
  const name = sanitizeName(body?.name);
  const now = Date.now();
  const existing = await env.DB.prepare('SELECT name, score, updated_at FROM scores WHERE game = ? AND uid = ?').bind(game, uid).first();
  if (!existing) {
    const inserted = await env.DB.prepare(
      'INSERT INTO scores (game, uid, name, score, updated_at) VALUES (?, ?, ?, ?, ?) ON CONFLICT(game, uid) DO NOTHING',
    ).bind(game, uid, name, score, now).run();
    if (!inserted.meta?.changes) {
      return json({ ok: false, error: 'rate_limited' }, 429);
    }
    const row = await env.DB.prepare('SELECT name, score, updated_at FROM scores WHERE game = ? AND uid = ?').bind(game, uid).first();
    const rank = await rankOf(env, game, row.score, row.updated_at);
    return json({ ok: true, best: row.score, name: row.name, rank, top100: rank <= 100, improved: true });
  }
  // 分数没变高：允许改昵称，不占提交频率
  if (score <= existing.score) {
    let finalName = existing.name;
    if (body?.name && name !== existing.name) {
      await env.DB.prepare('UPDATE scores SET name = ? WHERE game = ? AND uid = ?').bind(name, game, uid).run();
      finalName = name;
    }
    const rank = await rankOf(env, game, existing.score, existing.updated_at);
    return json({ ok: true, best: existing.score, name: finalName, rank, top100: rank <= 100, improved: false });
  }
  if (now - existing.updated_at < 10_000) return json({ ok: false, error: 'rate_limited' }, 429);
  await env.DB.prepare(
    'UPDATE scores SET score = ?, name = ?, updated_at = ? WHERE game = ? AND uid = ?',
  ).bind(score, name, now, game, uid).run();
  const rank = await rankOf(env, game, score, now);
  return json({ ok: true, best: score, name, rank, top100: rank <= 100, improved: true });
}

/* ------------------------------ 小游戏开放投稿 ------------------------------ */

const MINIGAME_COLUMNS = 'id, name, version, author, description, entry, icon, orientation, permissions, size_bytes, sha256, status, reject_reason, updated_at';

function toCatalogItem(row) {
  let permissions = [];
  try {
    permissions = JSON.parse(row.permissions || '[]');
  } catch {
    permissions = [];
  }
  return {
    id: row.id,
    name: row.name,
    version: row.version,
    author: row.author,
    description: row.description || '',
    entry: row.entry || 'index.html',
    icon: row.icon || '',
    orientation: row.orientation || 'portrait',
    permissions,
    sizeBytes: row.size_bytes,
    sha256: row.sha256,
    download: `/minigames/file?id=${encodeURIComponent(row.id)}`,
  };
}

async function handleMinigameCatalog(env) {
  const res = await env.DB.prepare(
    `SELECT ${MINIGAME_COLUMNS} FROM minigames WHERE status = 'approved' ORDER BY updated_at DESC LIMIT 100`,
  ).all();
  return json({ ok: true, minigames: (res.results || []).map(toCatalogItem) });
}

function base64ToBytes(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

async function handleMinigameSubmit(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'bad_json' }, 400);
  }
  const m = body?.manifest;
  const manifestError = validateManifest(m);
  if (manifestError) return json({ ok: false, error: manifestError }, 400);
  const contact = typeof body?.contact === 'string' ? [...body.contact.trim()].slice(0, 40).join('') : '';
  if (!contact) return json({ ok: false, error: 'bad_contact' }, 400);
  const b64 = body?.zipBase64;
  if (typeof b64 !== 'string' || b64.length === 0) return json({ ok: false, error: 'missing_zip' }, 400);
  if (b64.length > Math.ceil((MAX_MINIGAME_BYTES * 4) / 3) + 16) return json({ ok: false, error: 'zip_too_large' }, 413);
  let bytes;
  try {
    bytes = base64ToBytes(b64);
  } catch {
    return json({ ok: false, error: 'bad_base64' }, 400);
  }
  if (bytes.length < 4 || bytes[0] !== 0x50 || bytes[1] !== 0x4b) return json({ ok: false, error: 'not_zip' }, 400);
  if (bytes.length > MAX_MINIGAME_BYTES) return json({ ok: false, error: 'zip_too_large' }, 413);
  if (!env.BUCKET) return json({ ok: false, error: 'storage_not_configured' }, 503);
  const sha256 = await sha256Hex(bytes);
  const entry = m.entry || 'index.html';
  const r2Key = `minigames/${m.id}/${m.version}.zip`;
  await env.BUCKET.put(r2Key, bytes, { httpMetadata: { contentType: 'application/zip' } });
  const now = Date.now();
  await env.DB.prepare(
    `INSERT INTO minigames (id, name, version, author, contact, description, entry, icon, orientation, permissions, network, r2_key, sha256, size_bytes, status, reject_reason, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, 'pending', NULL, ?, ?)
     ON CONFLICT(id) DO UPDATE SET
       name = excluded.name, version = excluded.version, author = excluded.author, contact = excluded.contact,
       description = excluded.description, entry = excluded.entry, icon = excluded.icon, orientation = excluded.orientation,
       permissions = excluded.permissions, r2_key = excluded.r2_key, sha256 = excluded.sha256, size_bytes = excluded.size_bytes,
       status = 'pending', reject_reason = NULL, updated_at = excluded.updated_at`,
  ).bind(
    m.id, String(m.name).trim().slice(0, 16), m.version, String(m.author).trim().slice(0, 16), contact,
    String(m.description || '').slice(0, 120), entry, String(m.icon || ''), String(m.orientation || 'portrait').slice(0, 16),
    JSON.stringify(Array.isArray(m.permissions) ? m.permissions : []), r2Key, sha256, bytes.length, now, now,
  ).run();
  return json({ ok: true, id: m.id, status: 'pending', sha256, sizeBytes: bytes.length });
}

async function handleMinigameFile(url, request, env) {
  const id = url.searchParams.get('id') || '';
  if (!/^[a-z0-9][a-z0-9._-]{2,40}$/.test(id)) return json({ ok: false, error: 'bad_id' }, 400);
  const row = await env.DB.prepare(`SELECT ${MINIGAME_COLUMNS}, r2_key FROM minigames WHERE id = ?`).bind(id).first();
  if (!row) return json({ ok: false, error: 'not_found' }, 404);
  if (row.status !== 'approved' && !isAdmin(request, env)) return json({ ok: false, error: 'not_available' }, 404);
  if (!env.BUCKET) return json({ ok: false, error: 'storage_not_configured' }, 503);
  const obj = await env.BUCKET.get(row.r2_key);
  if (!obj) return json({ ok: false, error: 'not_found' }, 404);
  return new Response(obj.body, {
    headers: {
      'content-type': 'application/zip',
      'content-disposition': `attachment; filename="${row.id}-${row.version}.zip"`,
      'x-sha256': row.sha256,
      'cache-control': 'no-store',
    },
  });
}

async function handleMinigameAdminList(url, request, env) {
  if (!isAdmin(request, env)) return json({ ok: false, error: 'forbidden' }, 403);
  const status = url.searchParams.get('status') || 'pending';
  const res = await env.DB.prepare(
    `SELECT ${MINIGAME_COLUMNS}, contact, r2_key FROM minigames WHERE status = ? ORDER BY updated_at DESC LIMIT 100`,
  ).bind(status).all();
  return json({ ok: true, list: res.results || [] });
}

async function handleMinigameAdminReview(request, env) {
  if (!isAdmin(request, env)) return json({ ok: false, error: 'forbidden' }, 403);
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'bad_json' }, 400);
  }
  const id = body?.id;
  const action = body?.action;
  const reason = typeof body?.reason === 'string' ? [...body.reason.trim()].slice(0, 80).join('') : '';
  const nextStatus = { approve: 'approved', reject: 'rejected', remove: 'removed' }[action];
  if (!nextStatus) return json({ ok: false, error: 'bad_action' }, 400);
  const res = await env.DB.prepare('UPDATE minigames SET status = ?, reject_reason = ?, updated_at = ? WHERE id = ?')
    .bind(nextStatus, action === 'reject' ? reason : null, Date.now(), id).run();
  if (!res.meta?.changes) return json({ ok: false, error: 'not_found' }, 404);
  return json({ ok: true, id, status: nextStatus });
}

/* ------------------------------ 棋类联机规则（围棋 / 象棋 / 井字棋） ------------------------------ */

const GO_SIZE = 9;
const GO_KOMI_STONES = 3.75;

function goNeighborIndexes(idx) {
  const x = idx % GO_SIZE;
  const y = Math.floor(idx / GO_SIZE);
  const out = [];
  if (x > 0) out.push(idx - 1);
  if (x < GO_SIZE - 1) out.push(idx + 1);
  if (y > 0) out.push(idx - GO_SIZE);
  if (y < GO_SIZE - 1) out.push(idx + GO_SIZE);
  return out;
}

function goGroup(cells, start) {
  const color = cells[start];
  const group = new Set([start]);
  const liberties = new Set();
  const stack = [start];
  while (stack.length) {
    const cur = stack.pop();
    for (const n of goNeighborIndexes(cur)) {
      if (cells[n] === 0) liberties.add(n);
      else if (cells[n] === color && !group.has(n)) {
        group.add(n);
        stack.push(n);
      }
    }
  }
  return { group, liberties };
}

export function goApplyMove(cells, x, y, side) {
  if (!Number.isInteger(x) || !Number.isInteger(y) || x < 0 || x >= GO_SIZE || y < 0 || y >= GO_SIZE) {
    return { error: 'bad_point' };
  }
  const idx = y * GO_SIZE + x;
  if (cells[idx] !== 0) return { error: 'cell_taken' };
  const next = cells.slice();
  next[idx] = side;
  const opp = 3 - side;
  let captured = 0;
  for (const n of goNeighborIndexes(idx)) {
    if (next[n] !== opp) continue;
    const g = goGroup(next, n);
    if (g.liberties.size === 0) {
      for (const i of g.group) {
        next[i] = 0;
        captured++;
      }
    }
  }
  if (goGroup(next, idx).liberties.size === 0) return { error: 'suicide' };
  return { cells: next, captured };
}

export function goBoardFromMoves(moves) {
  let cells = new Array(GO_SIZE * GO_SIZE).fill(0);
  const history = new Set([cells.join('')]);
  for (const m of moves) {
    if (!Array.isArray(m) || m.length < 3) return { error: 'bad_point' };
    const [x, y, side] = m;
    if (side !== 1 && side !== 2) return { error: 'bad_point' };
    if (x === -1 && y === -1) continue;
    const res = goApplyMove(cells, x, y, side);
    if (res.error) return { error: res.error };
    const key = res.cells.join('');
    if (history.has(key)) return { error: 'ko' };
    history.add(key);
    cells = res.cells;
  }
  return { cells, history };
}

export function goAreaScore(cells) {
  let blackStones = 0;
  let whiteStones = 0;
  for (const v of cells) {
    if (v === 1) blackStones++;
    else if (v === 2) whiteStones++;
  }
  const visited = new Array(GO_SIZE * GO_SIZE).fill(false);
  let blackTerritory = 0;
  let whiteTerritory = 0;
  for (let i = 0; i < cells.length; i++) {
    if (visited[i] || cells[i] !== 0) continue;
    let size = 0;
    let touchesBlack = false;
    let touchesWhite = false;
    const stack = [i];
    visited[i] = true;
    while (stack.length) {
      const cur = stack.pop();
      size++;
      for (const n of goNeighborIndexes(cur)) {
        const v = cells[n];
        if (v === 0) {
          if (!visited[n]) {
            visited[n] = true;
            stack.push(n);
          }
        } else if (v === 1) touchesBlack = true;
        else if (v === 2) touchesWhite = true;
      }
    }
    if (touchesBlack && !touchesWhite) blackTerritory += size;
    else if (touchesWhite && !touchesBlack) whiteTerritory += size;
  }
  const blackFinal = blackStones + blackTerritory - GO_KOMI_STONES;
  const whiteFinal = whiteStones + whiteTerritory;
  return {
    blackArea: blackStones + blackTerritory,
    whiteArea: whiteStones + whiteTerritory,
    blackFinal,
    whiteFinal,
    winner: blackFinal > whiteFinal ? 1 : 2,
  };
}

const XQ_W = 9;
const XQ_H = 10;
const XQ_K = 1;
const XQ_A = 2;
const XQ_B = 3;
const XQ_N = 4;
const XQ_R = 5;
const XQ_C = 6;
const XQ_P = 7;
const XQ_K_BLACK = 8;
const XQ_A_BLACK = 9;
const XQ_B_BLACK = 10;
const XQ_N_BLACK = 11;
const XQ_R_BLACK = 12;
const XQ_C_BLACK = 13;
const XQ_P_BLACK = 14;

function xqInBounds(x, y) {
  return Number.isInteger(x) && Number.isInteger(y) && x >= 0 && x < XQ_W && y >= 0 && y < XQ_H;
}

function xqIsRed(p) {
  return p >= XQ_K && p <= XQ_P;
}

function xqIsBlack(p) {
  return p >= XQ_K_BLACK && p <= XQ_P_BLACK;
}

function xqValid(p) {
  return xqIsRed(p) || xqIsBlack(p);
}

function xqOwn(p, side) {
  return side === 1 ? xqIsRed(p) : xqIsBlack(p);
}

function xqDefaultBoard() {
  return [
    [12, 11, 10, 9, 8, 9, 10, 11, 12],
    [0, 0, 0, 0, 0, 0, 0, 0, 0],
    [0, 13, 0, 0, 0, 0, 0, 13, 0],
    [14, 0, 14, 0, 14, 0, 14, 0, 14],
    [0, 0, 0, 0, 0, 0, 0, 0, 0],
    [0, 0, 0, 0, 0, 0, 0, 0, 0],
    [7, 0, 7, 0, 7, 0, 7, 0, 7],
    [0, 6, 0, 0, 0, 0, 0, 6, 0],
    [0, 0, 0, 0, 0, 0, 0, 0, 0],
    [5, 4, 3, 2, 1, 2, 3, 4, 5],
  ];
}

export function xqPseudoTargets(board, x, y) {
  if (!xqInBounds(x, y)) return [];
  const p = board[y][x];
  if (!xqValid(p)) return [];
  const red = xqIsRed(p);
  const out = [];
  const add = (tx, ty) => {
    if (!xqInBounds(tx, ty)) return;
    const target = board[ty][tx];
    if (!xqValid(target) || xqIsRed(target) !== red) out.push([tx, ty]);
  };
  const inPalace = (tx, ty) => tx >= 3 && tx <= 5 && ty >= (red ? 7 : 0) && ty <= (red ? 9 : 2);
  if (p === XQ_K || p === XQ_K_BLACK) {
    for (const [dx, dy] of [[0, 1], [0, -1], [1, 0], [-1, 0]]) {
      const tx = x + dx;
      const ty = y + dy;
      if (inPalace(tx, ty)) add(tx, ty);
    }
    // 将帅照面：同列中间无子时可以直接吃对方将帅
    const enemyKing = red ? XQ_K_BLACK : XQ_K;
    for (const dy of [1, -1]) {
      let ty = y + dy;
      while (ty >= 0 && ty < XQ_H) {
        const q = board[ty][x];
        if (q !== 0) {
          if (q === enemyKing) out.push([x, ty]);
          break;
        }
        ty += dy;
      }
    }
    return out;
  }
  if (p === XQ_A || p === XQ_A_BLACK) {
    for (const [dx, dy] of [[1, 1], [1, -1], [-1, 1], [-1, -1]]) {
      const tx = x + dx;
      const ty = y + dy;
      if (inPalace(tx, ty)) add(tx, ty);
    }
    return out;
  }
  if (p === XQ_B || p === XQ_B_BLACK) {
    for (const [dx, dy] of [[2, 2], [2, -2], [-2, 2], [-2, -2]]) {
      const tx = x + dx;
      const ty = y + dy;
      if (!xqInBounds(tx, ty)) continue;
      if (red ? ty < 5 : ty > 4) continue;
      const ex = x + dx / 2;
      const ey = y + dy / 2;
      if (board[ey][ex] !== 0) continue;
      add(tx, ty);
    }
    return out;
  }
  if (p === XQ_N || p === XQ_N_BLACK) {
    const horse = [
      [1, 2, 0, 1], [-1, 2, 0, 1], [1, -2, 0, -1], [-1, -2, 0, -1],
      [2, 1, 1, 0], [2, -1, 1, 0], [-2, 1, -1, 0], [-2, -1, -1, 0],
    ];
    for (const [dx, dy, ldx, ldy] of horse) {
      const lx = x + ldx;
      const ly = y + ldy;
      if (!xqInBounds(lx, ly) || board[ly][lx] !== 0) continue;
      add(x + dx, y + dy);
    }
    return out;
  }
  if (p === XQ_R || p === XQ_R_BLACK) {
    for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
      let tx = x + dx;
      let ty = y + dy;
      while (xqInBounds(tx, ty)) {
        const target = board[ty][tx];
        if (target === 0) out.push([tx, ty]);
        else {
          if (xqIsRed(target) !== red) out.push([tx, ty]);
          break;
        }
        tx += dx;
        ty += dy;
      }
    }
    return out;
  }
  if (p === XQ_C || p === XQ_C_BLACK) {
    for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
      let tx = x + dx;
      let ty = y + dy;
      let screen = false;
      while (xqInBounds(tx, ty)) {
        const target = board[ty][tx];
        if (!screen) {
          if (target === 0) out.push([tx, ty]);
          else screen = true;
        } else if (target !== 0) {
          if (xqIsRed(target) !== red) out.push([tx, ty]);
          break;
        }
        tx += dx;
        ty += dy;
      }
    }
    return out;
  }
  if (p === XQ_P || p === XQ_P_BLACK) {
    const fy = red ? y - 1 : y + 1;
    add(x, fy);
    const crossed = red ? y <= 4 : y >= 5;
    if (crossed) {
      add(x - 1, y);
      add(x + 1, y);
    }
    return out;
  }
  return out;
}

function xqFindKing(board, side) {
  const king = side === 1 ? XQ_K : XQ_K_BLACK;
  for (let y = 0; y < XQ_H; y++) for (let x = 0; x < XQ_W; x++) {
    if (board[y][x] === king) return [x, y];
  }
  return null;
}

export function xqInCheck(board, side) {
  const king = xqFindKing(board, side);
  if (!king) return true;
  const enemy = 3 - side;
  for (let y = 0; y < XQ_H; y++) for (let x = 0; x < XQ_W; x++) {
    const p = board[y][x];
    if (!xqOwn(p, enemy)) continue;
    for (const [tx, ty] of xqPseudoTargets(board, x, y)) {
      if (tx === king[0] && ty === king[1]) return true;
    }
  }
  return false;
}

export function xqBoardFromMoves(moves) {
  const board = xqDefaultBoard();
  for (const m of moves) {
    if (!Array.isArray(m) || m.length < 5) return null;
    const [fx, fy, tx, ty] = m;
    if (!xqInBounds(fx, fy) || !xqInBounds(tx, ty)) return null;
    const p = board[fy][fx];
    if (!xqValid(p)) return null;
    board[ty][tx] = p;
    board[fy][fx] = 0;
  }
  return board;
}

export function xqApplyMove(board, fx, fy, tx, ty, side) {
  if (!xqInBounds(fx, fy) || !xqInBounds(tx, ty)) return { error: 'bad_point' };
  const p = board[fy][fx];
  if (!xqOwn(p, side)) return { error: 'illegal_move' };
  const target = board[ty][tx];
  if (xqValid(target) && xqOwn(target, side)) return { error: 'illegal_move' };
  if (!xqPseudoTargets(board, fx, fy).some(([x, y]) => x === tx && y === ty)) return { error: 'illegal_move' };
  const next = board.map((row) => row.slice());
  next[ty][tx] = p;
  next[fy][fx] = 0;
  if (xqInCheck(next, side)) return { error: 'self_check' };
  return { board: next, captured: target };
}

export function xqHasAnyLegalMove(board, side) {
  for (let y = 0; y < XQ_H; y++) for (let x = 0; x < XQ_W; x++) {
    const p = board[y][x];
    if (!xqOwn(p, side)) continue;
    for (const [tx, ty] of xqPseudoTargets(board, x, y)) {
      const next = board.map((row) => row.slice());
      next[ty][tx] = p;
      next[y][x] = 0;
      if (!xqInCheck(next, side)) return true;
    }
  }
  return false;
}

const TIC_LINES = [
  [0, 1, 2], [3, 4, 5], [6, 7, 8],
  [0, 3, 6], [1, 4, 7], [2, 5, 8],
  [0, 4, 8], [2, 4, 6],
];

function ticWinner(cells) {
  for (const [a, b, c] of TIC_LINES) {
    if (cells[a] !== 0 && cells[a] === cells[b] && cells[a] === cells[c]) return cells[a];
  }
  return 0;
}

/* ------------------------------ 联机房间（通用容量，棋类 1V1 / 3V3） ------------------------------ */

const ROOM_GAME_RE = /^[a-z0-9][a-z0-9._-]{1,32}$/;

/**
 * 校验房间容量。四款棋类只开放 1V1(2人) / 3V3(6人)，两队按入座顺序奇偶分边；
 * 其他游戏可传任意 2~8 人容量，teamSize=0 表示混战（如以后 5 人赛车）。
 */
export function normalizeRoomConfig(game, maxPlayersRaw, teamSizeRaw) {
  if (typeof game !== 'string' || !ROOM_GAME_RE.test(game)) return { error: 'unknown_game' };
  let maxPlayers = maxPlayersRaw === undefined || maxPlayersRaw === null || maxPlayersRaw === ''
    ? 2
    : Number(maxPlayersRaw);
  if (!Number.isInteger(maxPlayers)) return { error: 'bad_room_size' };
  if (game === 'gomoku' || game === 'go' || game === 'xiangqi' || game === 'tic') {
    if (maxPlayers !== 2 && maxPlayers !== 6) return { error: 'bad_room_size' };
    return { maxPlayers, teamSize: maxPlayers / 2 };
  }
  if (maxPlayers < 2 || maxPlayers > 8) return { error: 'bad_room_size' };
  let teamSize = teamSizeRaw === undefined || teamSizeRaw === null || teamSizeRaw === ''
    ? 0
    : Number(teamSizeRaw);
  if (!Number.isInteger(teamSize) || teamSize < 0) return { error: 'bad_room_size' };
  if (teamSize > 0 && maxPlayers !== teamSize * 2) return { error: 'bad_room_size' };
  return { maxPlayers, teamSize };
}

function sanitizeTitle(raw, hostName) {
  const fallback = `${hostName}的房间`;
  if (typeof raw !== 'string') return fallback;
  const clean = raw.replace(/[<>\\\u0000-\u001f\u007f]/g, '').trim();
  return ([...clean].slice(0, 16).join('')) || fallback;
}

function parseMoves(raw) {
  try {
    const moves = JSON.parse(raw || '[]');
    return Array.isArray(moves) ? moves : [];
  } catch {
    return [];
  }
}

/** 房间成员与容量。旧版房间没有 players 字段时，用 host/guest 兜底成 1V1。 */
export function roomMembers(row) {
  const maxPlayers = Number.isInteger(Number(row.max_players)) && Number(row.max_players) >= 2
    ? Number(row.max_players)
    : 2;
  const teamSize = row.team_size === null || row.team_size === undefined
    ? Math.max(1, Math.floor(maxPlayers / 2))
    : Number(row.team_size);
  let players = [];
  if (typeof row.players === 'string' && row.players.trim()) {
    try {
      const parsed = JSON.parse(row.players);
      if (Array.isArray(parsed)) {
        players = parsed
          .filter((p) => p && typeof p.uid === 'string')
          .map((p, i) => ({
            uid: p.uid,
            name: sanitizeName(p.name),
            seat: Number.isInteger(Number(p.seat)) ? Number(p.seat) : i,
          }))
          .filter((p) => p.seat >= 0 && p.seat < maxPlayers);
      }
    } catch {
      players = [];
    }
  }
  if (!players.length) {
    players.push({ uid: row.host_uid, name: sanitizeName(row.host_name), seat: 0 });
    if (row.guest_uid) players.push({ uid: row.guest_uid, name: sanitizeName(row.guest_name), seat: 1 });
  }
  players.sort((a, b) => a.seat - b.seat);
  return { maxPlayers, teamSize, players };
}

function teamOfSeat(seat) {
  return (seat % 2) + 1;
}

function roomView(row, uid) {
  const moves = parseMoves(row.moves);
  const { maxPlayers, teamSize, players } = roomMembers(row);
  const me = players.find((p) => p.uid === uid);
  const yourSeat = me ? me.seat : -1;
  const yourTeam = me ? teamOfSeat(me.seat) : 0;
  const currentSeat = moves.length % maxPlayers;
  const current = players.find((p) => p.seat === currentSeat);
  return {
    ok: true,
    code: row.code,
    game: row.game,
    title: row.title || `${row.host_name}的房间`,
    status: row.status,
    hostName: row.host_name,
    guestName: row.guest_name || '',
    hostSide: 1,
    yourSide: yourTeam,
    yourSeat,
    yourTeam,
    turn: teamOfSeat(currentSeat),
    currentSeat,
    turnName: current ? current.name : '',
    maxPlayers,
    teamSize,
    playerCount: players.length,
    players: players.map((p) => ({
      name: p.name,
      seat: p.seat,
      team: teamOfSeat(p.seat),
      host: p.seat === 0,
      you: p.uid === uid,
    })),
    seq: row.seq,
    moves,
    winner: row.winner,
    updatedAt: row.updated_at,
  };
}

async function findRoom(env, code) {
  return env.DB.prepare('SELECT * FROM rooms WHERE code = ?').bind(code).first();
}

async function handleRoomList(url, env) {
  const game = url.searchParams.get('game') || '';
  if (game && !ROOM_GAME_RE.test(game)) return json({ ok: false, error: 'unknown_game' }, 400);
  const uid = url.searchParams.get('uid') || '';
  if (uid && !validUid(uid)) return json({ ok: false, error: 'bad_uid' }, 400);
  const freshAfter = Date.now() - ROOM_TTL_MS;
  const res = game
    ? await env.DB.prepare("SELECT * FROM rooms WHERE status = 'waiting' AND updated_at >= ? AND game = ? ORDER BY created_at DESC LIMIT 50").bind(freshAfter, game).all()
    : await env.DB.prepare("SELECT * FROM rooms WHERE status = 'waiting' AND updated_at >= ? ORDER BY created_at DESC LIMIT 50").bind(freshAfter).all();
  const rooms = (res.results || []).map((row) => {
    const { maxPlayers, teamSize, players } = roomMembers(row);
    const mySeat = players.find((p) => p.uid === uid)?.seat ?? -1;
    return {
      code: row.code,
      game: row.game,
      title: row.title || `${row.host_name}的房间`,
      hostName: row.host_name,
      maxPlayers,
      teamSize,
      playerCount: players.length,
      missing: Math.max(0, maxPlayers - players.length),
      players: players.map((p) => ({ name: p.name, seat: p.seat, team: teamOfSeat(p.seat), host: p.seat === 0 })),
      createdAt: row.created_at,
      isHost: mySeat === 0,
      joined: mySeat >= 0,
    };
  });
  return json({ ok: true, rooms });
}

async function handleRoomCreate(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'bad_json' }, 400);
  }
  const uid = body?.uid;
  if (!validUid(uid)) return json({ ok: false, error: 'bad_uid' }, 400);
  const game = typeof body?.game === 'string' && body.game ? body.game : 'gomoku';
  const cfg = normalizeRoomConfig(game, body?.maxPlayers, body?.teamSize);
  if (cfg.error) return json({ ok: false, error: cfg.error }, 400);
  const name = sanitizeName(body?.name);
  const title = sanitizeTitle(body?.title, name);
  const players = [{ uid, name, seat: 0 }];
  const now = Date.now();
  await env.DB.prepare('DELETE FROM rooms WHERE updated_at < ?').bind(now - ROOM_TTL_MS).run();
  for (let attempt = 0; attempt < 6; attempt++) {
    const code = String(Math.floor(100000 + Math.random() * 900000));
    const exists = await findRoom(env, code);
    if (exists) continue;
    const inserted = await env.DB.prepare(
      `INSERT INTO rooms (code, game, title, host_uid, host_name, host_side, max_players, team_size, players, status, moves, turn, seq, winner, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, 'waiting', '[]', 1, 0, NULL, ?, ?) ON CONFLICT(code) DO NOTHING`,
    ).bind(code, game, title, uid, name, cfg.maxPlayers, cfg.teamSize, JSON.stringify(players), now, now).run();
    if (inserted.meta?.changes) {
      const row = await findRoom(env, code);
      return json(roomView(row, uid));
    }
  }
  return json({ ok: false, error: 'code_exhausted' }, 503);
}

async function handleRoomJoin(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'bad_json' }, 400);
  }
  const uid = body?.uid;
  const code = body?.code;
  if (!validUid(uid)) return json({ ok: false, error: 'bad_uid' }, 400);
  if (!validCode(code)) return json({ ok: false, error: 'bad_code' }, 400);
  const row = await findRoom(env, code);
  if (!row) return json({ ok: false, error: 'room_not_found' }, 404);
  const now = Date.now();
  if (now - row.updated_at > ROOM_TTL_MS || row.status === 'cancelled') return json({ ok: false, error: 'room_expired' }, 410);
  const { maxPlayers, players } = roomMembers(row);
  if (players.some((p) => p.uid === uid)) return json(roomView(row, uid));
  if (row.status !== 'waiting' || players.length >= maxPlayers) return json({ ok: false, error: 'room_full' }, 409);
  const name = sanitizeName(body?.name);
  const used = new Set(players.map((p) => p.seat));
  let seat = 0;
  while (used.has(seat)) seat++;
  const nextPlayers = [...players, { uid, name, seat }].sort((a, b) => a.seat - b.seat);
  const nextStatus = nextPlayers.length >= maxPlayers ? 'playing' : 'waiting';
  const guestUid = seat === 1 ? uid : (row.guest_uid || null);
  const guestName = seat === 1 ? name : (row.guest_name || null);
  const res = await env.DB.prepare(
    "UPDATE rooms SET players = ?, guest_uid = ?, guest_name = ?, status = ?, updated_at = ? WHERE code = ? AND status = 'waiting'",
  ).bind(JSON.stringify(nextPlayers), guestUid, guestName, nextStatus, now, code).run();
  if (!res.meta?.changes) return json({ ok: false, error: 'room_full' }, 409);
  const updated = await findRoom(env, code);
  return json(roomView(updated, uid));
}

async function handleRoomState(url, env) {
  const code = url.searchParams.get('code') || '';
  const uid = url.searchParams.get('uid') || '';
  if (!validCode(code)) return json({ ok: false, error: 'bad_code' }, 400);
  if (!validUid(uid)) return json({ ok: false, error: 'bad_uid' }, 400);
  const row = await findRoom(env, code);
  if (!row) return json({ ok: false, error: 'room_not_found' }, 404);
  const { players } = roomMembers(row);
  if (!players.some((p) => p.uid === uid)) return json({ ok: false, error: 'not_in_room' }, 403);
  if (row.status !== 'finished' && row.status !== 'cancelled' && Date.now() - row.updated_at > ROOM_TTL_MS) {
    await env.DB.prepare("UPDATE rooms SET status = 'cancelled', updated_at = ? WHERE code = ?").bind(Date.now(), code).run();
    row.status = 'cancelled';
  }
  return json(roomView(row, uid));
}

async function handleRoomMove(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'bad_json' }, 400);
  }
  const uid = body?.uid;
  const code = body?.code;
  const x = body?.x;
  const y = body?.y;
  const seq = body?.seq;
  if (!validUid(uid) || !validCode(code) || !Number.isInteger(seq)) return json({ ok: false, error: 'bad_request' }, 400);
  const row = await findRoom(env, code);
  if (!row) return json({ ok: false, error: 'room_not_found' }, 404);
  const { maxPlayers, players } = roomMembers(row);
  const me = players.find((p) => p.uid === uid);
  if (!me) return json({ ok: false, error: 'not_in_room' }, 403);
  if (row.status !== 'playing') return json({ ok: false, error: 'not_playing' }, 409);
  const moves = parseMoves(row.moves);
  const currentSeat = moves.length % maxPlayers;
  if (me.seat !== currentSeat) return json({ ok: false, error: 'not_your_turn' }, 409);
  if (seq !== row.seq) return json({ ok: false, error: 'seq_conflict', seq: row.seq }, 409);
  const side = teamOfSeat(me.seat);
  const game = row.game || 'gomoku';
  const nextMoves = moves.slice();
  let status = 'playing';
  let winner = null;

  if (game === 'gomoku') {
    if (!Number.isInteger(x) || !Number.isInteger(y) || x < 0 || x >= 15 || y < 0 || y >= 15) {
      return json({ ok: false, error: 'bad_point' }, 400);
    }
    if (moves.some(([mx, my]) => mx === x && my === y)) return json({ ok: false, error: 'cell_taken' }, 409);
    nextMoves.push([x, y, side]);
    const won = gomokuWin(nextMoves, x, y, side);
    const draw = !won && nextMoves.length >= 15 * 15;
    if (won || draw) {
      status = 'finished';
      winner = won ? side : 0;
    }
  } else if (game === 'tic') {
    if (!Number.isInteger(x) || !Number.isInteger(y) || x < 0 || x >= 3 || y < 0 || y >= 3) {
      return json({ ok: false, error: 'bad_point' }, 400);
    }
    const cells = new Array(9).fill(0);
    for (const m of moves) {
      if (Array.isArray(m) && m.length >= 3 && m[0] >= 0 && m[0] < 3 && m[1] >= 0 && m[1] < 3) {
        cells[m[1] * 3 + m[0]] = m[2];
      }
    }
    if (cells[y * 3 + x] !== 0) return json({ ok: false, error: 'cell_taken' }, 409);
    cells[y * 3 + x] = side;
    nextMoves.push([x, y, side]);
    const won = ticWinner(cells);
    const draw = !won && cells.every((v) => v !== 0);
    if (won || draw) {
      status = 'finished';
      winner = won ? side : 0;
    }
  } else if (game === 'go') {
    if (!Number.isInteger(x) || !Number.isInteger(y)) return json({ ok: false, error: 'bad_point' }, 400);
    const pass = x === -1 && y === -1;
    if (!pass && (x < 0 || x >= GO_SIZE || y < 0 || y >= GO_SIZE)) {
      return json({ ok: false, error: 'bad_point' }, 400);
    }
    const state = goBoardFromMoves(moves);
    if (state.error) return json({ ok: false, error: state.error }, 409);
    if (pass) {
      nextMoves.push([-1, -1, side]);
      const lastTwo = nextMoves.slice(-2);
      if (lastTwo.length === 2 && lastTwo.every((m) => m[0] === -1 && m[1] === -1)) {
        const score = goAreaScore(state.cells);
        status = 'finished';
        winner = score.winner;
      }
    } else {
      const res = goApplyMove(state.cells, x, y, side);
      if (res.error) return json({ ok: false, error: res.error }, 409);
      if (state.history.has(res.cells.join(''))) return json({ ok: false, error: 'ko' }, 409);
      nextMoves.push([x, y, side]);
    }
  } else if (game === 'xiangqi') {
    const fx = x;
    const fy = y;
    const tx = body?.toX;
    const ty = body?.toY;
    if (!Number.isInteger(fx) || !Number.isInteger(fy) || !Number.isInteger(tx) || !Number.isInteger(ty)) {
      return json({ ok: false, error: 'bad_point' }, 400);
    }
    const board = xqBoardFromMoves(moves);
    if (!board) return json({ ok: false, error: 'bad_state' }, 409);
    const res = xqApplyMove(board, fx, fy, tx, ty, side);
    if (res.error) return json({ ok: false, error: res.error }, 409);
    nextMoves.push([fx, fy, tx, ty, side]);
    if (!xqFindKing(res.board, 3 - side) || !xqHasAnyLegalMove(res.board, 3 - side)) {
      status = 'finished';
      winner = side;
    }
  } else {
    return json({ ok: false, error: 'unknown_game' }, 400);
  }

  const nextTurn = teamOfSeat(nextMoves.length % maxPlayers);
  const now = Date.now();
  const res = await env.DB.prepare(
    'UPDATE rooms SET moves = ?, turn = ?, seq = seq + 1, status = ?, winner = ?, updated_at = ? WHERE code = ? AND seq = ?',
  ).bind(JSON.stringify(nextMoves), nextTurn, status, winner, now, code, seq).run();
  if (!res.meta?.changes) return json({ ok: false, error: 'seq_conflict' }, 409);
  return json({ ok: true, seq: seq + 1, status, winner });
}

async function handleRoomResign(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'bad_json' }, 400);
  }
  const uid = body?.uid;
  const code = body?.code;
  if (!validUid(uid) || !validCode(code)) return json({ ok: false, error: 'bad_request' }, 400);
  const row = await findRoom(env, code);
  if (!row) return json({ ok: false, error: 'room_not_found' }, 404);
  const { players } = roomMembers(row);
  const me = players.find((p) => p.uid === uid);
  if (!me) return json({ ok: false, error: 'not_in_room' }, 403);
  const side = teamOfSeat(me.seat);
  if (row.status === 'finished' || row.status === 'cancelled') return json({ ok: true, status: row.status, winner: row.winner });
  await env.DB.prepare("UPDATE rooms SET status = 'finished', winner = ?, updated_at = ? WHERE code = ?").bind(3 - side, Date.now(), code).run();
  return json({ ok: true, status: 'finished', winner: 3 - side });
}

async function handleRoomLeave(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'bad_json' }, 400);
  }
  const uid = body?.uid;
  const code = body?.code;
  if (!validUid(uid) || !validCode(code)) return json({ ok: false, error: 'bad_request' }, 400);
  const row = await findRoom(env, code);
  if (!row) return json({ ok: true });
  if (row.status === 'waiting') {
    const { players } = roomMembers(row);
    const me = players.find((p) => p.uid === uid);
    if (!me) return json({ ok: true });
    if (me.seat === 0) {
      await env.DB.prepare('DELETE FROM rooms WHERE code = ?').bind(code).run();
      return json({ ok: true });
    }
    const nextPlayers = players.filter((p) => p.uid !== uid);
    const guestUid = me.seat === 1 ? null : (row.guest_uid || null);
    const guestName = me.seat === 1 ? null : (row.guest_name || null);
    await env.DB.prepare('UPDATE rooms SET players = ?, guest_uid = ?, guest_name = ?, updated_at = ? WHERE code = ? AND status = ?')
      .bind(JSON.stringify(nextPlayers), guestUid, guestName, Date.now(), code, 'waiting').run();
  }
  return json({ ok: true });
}

/* ------------------------------ 路由 ------------------------------ */

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, '') || '/';
    if (request.method === 'OPTIONS') return new Response(null, { status: 204 });
    const ip = request.headers.get('cf-connecting-ip') || 'unknown';
    if (ipLimited(ip)) return json({ ok: false, error: 'too_many_requests' }, 429);
    try {
      if (request.method === 'GET' && (path === '/' || path === '/health')) {
        return json({ ok: true, service: 'xiaou-games', time: Date.now() });
      }
      // 排行榜
      if (request.method === 'GET' && (path === '/games/board' || path === '/board')) return await handleBoard(url, env);
      if (request.method === 'POST' && (path === '/games/score' || path === '/score')) return await handleScoreSubmit(request, env);
      // 小游戏开放投稿
      if (request.method === 'GET' && path === '/minigames/catalog') return await handleMinigameCatalog(env);
      if (request.method === 'POST' && path === '/minigames/submit') return await handleMinigameSubmit(request, env);
      if (request.method === 'GET' && path === '/minigames/file') return await handleMinigameFile(url, request, env);
      if (request.method === 'GET' && path === '/minigames/admin/list') return await handleMinigameAdminList(url, request, env);
      if (request.method === 'POST' && path === '/minigames/admin/review') return await handleMinigameAdminReview(request, env);
      // 联机房间
      if (request.method === 'GET' && path === '/rooms/list') return await handleRoomList(url, env);
      if (request.method === 'POST' && path === '/rooms/create') return await handleRoomCreate(request, env);
      if (request.method === 'POST' && path === '/rooms/join') return await handleRoomJoin(request, env);
      if (request.method === 'GET' && path === '/rooms/state') return await handleRoomState(url, env);
      if (request.method === 'POST' && path === '/rooms/move') return await handleRoomMove(request, env);
      if (request.method === 'POST' && path === '/rooms/resign') return await handleRoomResign(request, env);
      if (request.method === 'POST' && path === '/rooms/leave') return await handleRoomLeave(request, env);
      return json({ ok: false, error: 'not_found' }, 404);
    } catch (err) {
      return json({ ok: false, error: 'server_error', message: String(err && err.message ? err.message : err) }, 500);
    }
  },
};