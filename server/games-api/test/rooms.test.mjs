import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import worker, { goApplyMove, xqApplyMove, xqHasAnyLegalMove } from '../src/index.js';

const schema = readFileSync(new URL('../schema.sql', import.meta.url), 'utf8');

class Statement {
  constructor(db, sql, params = []) {
    this.db = db;
    this.sql = sql;
    this.params = params;
  }
  bind(...params) {
    return new Statement(this.db, this.sql, params);
  }
  async first() {
    return this.db.prepare(this.sql).get(...this.params) ?? null;
  }
  async all() {
    return { results: this.db.prepare(this.sql).all(...this.params) };
  }
  async run() {
    const res = this.db.prepare(this.sql).run(...this.params);
    return { meta: { changes: Number(res.changes ?? 0) } };
  }
}

function makeEnv() {
  const db = new DatabaseSync(':memory:');
  db.exec(schema);
  return {
    DB: {
      prepare(sql) {
        return new Statement(db, sql);
      },
    },
  };
}

async function call(env, method, path, body) {
  const init = { method, headers: {} };
  if (body !== undefined) {
    init.headers['content-type'] = 'application/json';
    init.body = JSON.stringify(body);
  }
  const res = await worker.fetch(new Request(`https://games.test${path}`, init), env);
  return { status: res.status, json: await res.json() };
}

test('房间大厅：3V3 创建 6 人房、列表显示缺人、点击加入满员自动开局、轮流落子判胜', async () => {
  const env = makeEnv();
  const host = 'uid-00000001';
  const created = await call(env, 'POST', '/rooms/create', {
    game: 'gomoku', uid: host, name: '房主', maxPlayers: 6, teamSize: 3, title: '3V3 测试房',
  });
  assert.equal(created.status, 200);
  assert.equal(created.json.ok, true);
  assert.match(created.json.code, /^\d{6}$/);
  const code = created.json.code;
  assert.equal(created.json.maxPlayers, 6);
  assert.equal(created.json.teamSize, 3);
  assert.equal(created.json.playerCount, 1);
  assert.equal(created.json.yourSeat, 0);
  assert.equal(created.json.yourTeam, 1);
  assert.equal(created.json.status, 'waiting');

  const listed = await call(env, 'GET', `/rooms/list?game=gomoku&uid=uid-00000002`);
  assert.equal(listed.status, 200);
  assert.equal(listed.json.rooms.length, 1);
  assert.equal(listed.json.rooms[0].code, code);
  assert.equal(listed.json.rooms[0].missing, 5);
  assert.equal(listed.json.rooms[0].title, '3V3 测试房');
  assert.equal(listed.json.rooms[0].isHost, false);

  // 房主重复点击自己的房间应直接回房，不占新座位
  const hostRejoin = await call(env, 'POST', '/rooms/join', { code, uid: host, name: '房主' });
  assert.equal(hostRejoin.status, 200);
  assert.equal(hostRejoin.json.playerCount, 1);

  const uids = ['uid-00000002', 'uid-00000003', 'uid-00000004', 'uid-00000005', 'uid-00000006'];
  for (let i = 0; i < uids.length; i++) {
    const joined = await call(env, 'POST', '/rooms/join', { code, uid: uids[i], name: `玩家${i + 2}` });
    assert.equal(joined.status, 200);
    assert.equal(joined.json.playerCount, i + 2);
    assert.equal(joined.json.maxPlayers, 6);
    assert.equal(joined.json.status, i === 4 ? 'playing' : 'waiting');
    if (i < 4) {
      const lobby = await call(env, 'GET', `/rooms/list?game=gomoku&uid=${uids[i]}`);
      assert.equal(lobby.json.rooms[0].missing, 4 - i);
    }
  }
  const fullLobby = await call(env, 'GET', '/rooms/list?game=gomoku&uid=uid-00000009');
  assert.equal(fullLobby.json.rooms.length, 0);

  const allUids = [host, ...uids];
  // 座位 0/2/4 黑队，1/3/5 白队；每步必须轮到对应座位
  const wrongTurn = await call(env, 'POST', '/rooms/move', { code, uid: allUids[1], seq: 0, x: 0, y: 0 });
  assert.equal(wrongTurn.status, 409);
  assert.equal(wrongTurn.json.error, 'not_your_turn');

  const sequence = [
    [0, 7, 7], [1, 0, 0], [2, 7, 8], [3, 0, 1],
    [4, 7, 9], [5, 0, 2], [0, 7, 10], [1, 0, 3], [2, 7, 11],
  ];
  for (let i = 0; i < sequence.length; i++) {
    const [seat, x, y] = sequence[i];
    const moved = await call(env, 'POST', '/rooms/move', { code, uid: allUids[seat], seq: i, x, y });
    assert.equal(moved.status, 200, `第 ${i + 1} 手应成功`);
    assert.equal(moved.json.seq, i + 1);
    assert.equal(moved.json.status, i === sequence.length - 1 ? 'finished' : 'playing');
    assert.equal(moved.json.winner, i === sequence.length - 1 ? 1 : null);
  }
  const finalState = await call(env, 'GET', `/rooms/state?code=${code}&uid=${allUids[2]}`);
  assert.equal(finalState.status, 200);
  assert.equal(finalState.json.status, 'finished');
  assert.equal(finalState.json.winner, 1);
  assert.equal(finalState.json.yourTeam, 1);
  assert.equal(finalState.json.yourSeat, 2);
  assert.equal(finalState.json.moves.length, 9);
});

test('房间大厅：1V1 与未来 5 人混战容量都可创建，旧 1V1 协议保持兼容', async () => {
  const env = makeEnv();
  const one = await call(env, 'POST', '/rooms/create', { game: 'gomoku', uid: 'uid-00000021', name: '甲', maxPlayers: 2, teamSize: 1 });
  assert.equal(one.status, 200);
  assert.equal(one.json.maxPlayers, 2);
  assert.equal(one.json.teamSize, 1);
  const join = await call(env, 'POST', '/rooms/join', { code: one.json.code, uid: 'uid-00000022', name: '乙' });
  assert.equal(join.status, 200);
  assert.equal(join.json.status, 'playing');
  assert.equal(join.json.playerCount, 2);
  const move = await call(env, 'POST', '/rooms/move', { code: one.json.code, uid: 'uid-00000021', seq: 0, x: 7, y: 7 });
  assert.equal(move.status, 200);

  const racing = await call(env, 'POST', '/rooms/create', { game: 'racing', uid: 'uid-00000031', name: '车手', maxPlayers: 5 });
  assert.equal(racing.status, 200);
  assert.equal(racing.json.maxPlayers, 5);
  assert.equal(racing.json.teamSize, 0);
  const racingList = await call(env, 'GET', '/rooms/list?game=racing&uid=uid-00000032');
  assert.equal(racingList.json.rooms.length, 1);
  assert.equal(racingList.json.rooms[0].missing, 4);

  const bad = await call(env, 'POST', '/rooms/create', { game: 'gomoku', uid: 'uid-00000033', name: '丙', maxPlayers: 4, teamSize: 2 });
  assert.equal(bad.status, 400);
  assert.equal(bad.json.error, 'bad_room_size');
});

test('井字棋联机：1V1 落子占位校验、三连判胜', async () => {
  const env = makeEnv();
  const host = 'uid-00000101';
  const guest = 'uid-00000102';
  const created = await call(env, 'POST', '/rooms/create', { game: 'tic', uid: host, name: '先手', maxPlayers: 2 });
  assert.equal(created.status, 200);
  assert.equal(created.json.game, 'tic');
  const code = created.json.code;
  const joined = await call(env, 'POST', '/rooms/join', { code, uid: guest, name: '后手' });
  assert.equal(joined.status, 200);
  assert.equal(joined.json.status, 'playing');

  assert.equal((await call(env, 'POST', '/rooms/move', { code, uid: host, seq: 0, x: 0, y: 0 })).status, 200);
  const taken = await call(env, 'POST', '/rooms/move', { code, uid: guest, seq: 1, x: 0, y: 0 });
  assert.equal(taken.status, 409);
  assert.equal(taken.json.error, 'cell_taken');

  const seq = [
    [guest, 1, 0, 1], [host, 1, 1, 2], [guest, 2, 0, 3], [host, 2, 2, 4],
  ];
  for (let i = 0; i < seq.length; i++) {
    const [uid, x, y, expectedSeq] = seq[i];
    const moved = await call(env, 'POST', '/rooms/move', { code, uid, seq: expectedSeq, x, y });
    assert.equal(moved.status, 200);
    assert.equal(moved.json.seq, expectedSeq + 1);
    if (i === seq.length - 1) {
      assert.equal(moved.json.status, 'finished');
      assert.equal(moved.json.winner, 1);
    }
  }
  const state = await call(env, 'GET', `/rooms/state?code=${code}&uid=${guest}`);
  assert.equal(state.json.status, 'finished');
  assert.equal(state.json.moves.length, 5);
});

test('围棋联机：占位/虚手两停结束并数子判胜；提子与禁自杀纯函数', async () => {
  const env = makeEnv();
  const host = 'uid-00000201';
  const guest = 'uid-00000202';
  const created = await call(env, 'POST', '/rooms/create', { game: 'go', uid: host, name: '黑', maxPlayers: 2 });
  assert.equal(created.status, 200);
  assert.equal(created.json.game, 'go');
  const code = created.json.code;
  await call(env, 'POST', '/rooms/join', { code, uid: guest, name: '白' });
  assert.equal((await call(env, 'POST', '/rooms/move', { code, uid: host, seq: 0, x: 0, y: 0 })).status, 200);
  const taken = await call(env, 'POST', '/rooms/move', { code, uid: guest, seq: 1, x: 0, y: 0 });
  assert.equal(taken.status, 409);
  assert.equal(taken.json.error, 'cell_taken');
  assert.equal((await call(env, 'POST', '/rooms/move', { code, uid: guest, seq: 1, x: -1, y: -1 })).status, 200);
  const secondPass = await call(env, 'POST', '/rooms/move', { code, uid: host, seq: 2, x: -1, y: -1 });
  assert.equal(secondPass.status, 200);
  assert.equal(secondPass.json.status, 'finished');
  assert.equal(secondPass.json.winner, 1);

  // 白在 (1,0) 提掉 (0,0) 的黑子
  const cells = new Array(81).fill(0);
  cells[0] = 1;
  cells[9] = 2;
  const capture = goApplyMove(cells, 1, 0, 2);
  assert.equal(capture.error, undefined);
  assert.equal(capture.captured, 1);
  assert.equal(capture.cells[0], 0);
  // 白下 (0,0) 无气且不能提子 → 禁自杀
  const suicideCells = new Array(81).fill(0);
  suicideCells[9] = 1;
  suicideCells[1] = 1;
  const suicide = goApplyMove(suicideCells, 0, 0, 2);
  assert.equal(suicide.error, 'suicide');
});

test('中国象棋联机：四坐标走子写入 5 元组、非法走子拦截；飞将吃帅、送将纯函数', async () => {
  const env = makeEnv();
  const host = 'uid-00000301';
  const guest = 'uid-00000302';
  const created = await call(env, 'POST', '/rooms/create', { game: 'xiangqi', uid: host, name: '红', maxPlayers: 2 });
  assert.equal(created.status, 200);
  assert.equal(created.json.game, 'xiangqi');
  const code = created.json.code;
  await call(env, 'POST', '/rooms/join', { code, uid: guest, name: '黑' });
  const redMove = await call(env, 'POST', '/rooms/move', { code, uid: host, seq: 0, x: 0, y: 6, toX: 0, toY: 5 });
  assert.equal(redMove.status, 200);
  const wrongPiece = await call(env, 'POST', '/rooms/move', { code, uid: guest, seq: 1, x: 0, y: 6, toX: 0, toY: 5 });
  assert.equal(wrongPiece.status, 409);
  assert.equal(wrongPiece.json.error, 'illegal_move');
  const blackMove = await call(env, 'POST', '/rooms/move', { code, uid: guest, seq: 1, x: 0, y: 3, toX: 0, toY: 4 });
  assert.equal(blackMove.status, 200);
  const state = await call(env, 'GET', `/rooms/state?code=${code}&uid=${host}`);
  assert.equal(state.json.moves.length, 2);
  assert.deepEqual(state.json.moves[0], [0, 6, 0, 5, 1]);
  assert.deepEqual(state.json.moves[1], [0, 3, 0, 4, 2]);

  // 空棋盘：红帅 (4,9) 与黑将 (4,0) 同列无遮挡 → 可直接飞将吃将
  const board = Array.from({ length: 10 }, () => new Array(9).fill(0));
  board[0][4] = 8;
  board[9][4] = 1;
  const fly = xqApplyMove(board, 4, 9, 4, 0, 1);
  assert.equal(fly.error, undefined);
  assert.equal(fly.board[0][4], 1);
  assert.equal(fly.captured, 8);

  // 红车在 (4,5) 挡住黑车 (4,0) 对红帅 (4,9) 的将军线，红车横移会送将 → self_check
  const pin = Array.from({ length: 10 }, () => new Array(9).fill(0));
  pin[0][3] = 8;
  pin[9][4] = 1;
  pin[0][4] = 12;
  pin[5][4] = 5;
  const expose = xqApplyMove(pin, 4, 5, 3, 5, 1);
  assert.equal(expose.error, 'self_check');
  assert.equal(xqHasAnyLegalMove(pin, 1), true);
});
