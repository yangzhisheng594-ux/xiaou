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

/* ------------------------------ 联机房间（通用容量，五子棋 1V1 / 3V3） ------------------------------ */

const ROOM_GAME_RE = /^[a-z0-9][a-z0-9._-]{1,32}$/;

/**
 * 校验房间容量。五子棋只开放 1V1(2人) / 3V3(6人)，两队按入座顺序奇偶分边；
 * 其他游戏可传任意 2~8 人容量，teamSize=0 表示混战（如以后 5 人赛车）。
 */
export function normalizeRoomConfig(game, maxPlayersRaw, teamSizeRaw) {
  if (typeof game !== 'string' || !ROOM_GAME_RE.test(game)) return { error: 'unknown_game' };
  let maxPlayers = maxPlayersRaw === undefined || maxPlayersRaw === null || maxPlayersRaw === ''
    ? 2
    : Number(maxPlayersRaw);
  if (!Number.isInteger(maxPlayers)) return { error: 'bad_room_size' };
  if (game === 'gomoku') {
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
  if (!validUid(uid) || !validCode(code)) return json({ ok: false, error: 'bad_request' }, 400);
  if (!Number.isInteger(x) || !Number.isInteger(y) || x < 0 || x >= 15 || y < 0 || y >= 15) return json({ ok: false, error: 'bad_point' }, 400);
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
  if (moves.some(([mx, my]) => mx === x && my === y)) return json({ ok: false, error: 'cell_taken' }, 409);
  moves.push([x, y, side]);
  const won = gomokuWin(moves, x, y, side);
  const draw = !won && moves.length >= 15 * 15;
  const status = won || draw ? 'finished' : 'playing';
  const winner = won ? side : draw ? 0 : null;
  const nextTurn = teamOfSeat(moves.length % maxPlayers);
  const now = Date.now();
  const res = await env.DB.prepare(
    'UPDATE rooms SET moves = ?, turn = ?, seq = seq + 1, status = ?, winner = ?, updated_at = ? WHERE code = ? AND seq = ?',
  ).bind(JSON.stringify(moves), nextTurn, status, winner, now, code, seq).run();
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