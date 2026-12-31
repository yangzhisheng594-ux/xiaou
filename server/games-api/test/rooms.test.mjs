import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import worker from '../src/index.js';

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
