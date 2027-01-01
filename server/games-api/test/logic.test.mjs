import test from 'node:test';
import assert from 'node:assert/strict';
import {
  sanitizeName,
  validUid,
  validCode,
  validateScore,
  safeRelPath,
  validateManifest,
  gomokuWin,
  normalizeRoomConfig,
  roomMembers,
} from '../src/index.js';

test('sanitizeName 去控制字符并截到 12 个字', () => {
  assert.equal(sanitizeName('  小U玩家  '), '小U玩家');
  assert.equal(sanitizeName(''), '匿名玩家');
  assert.equal(sanitizeName('<script>\u0000张'), 'script张');
  assert.equal([...sanitizeName('一二三四五六七八九十十一十二十三')].length, 12);
});

test('uid / 房间号校验', () => {
  assert.equal(validUid('3f2b7c1e-9a44-4c55-8b0d-1234567890ab'), true);
  assert.equal(validUid('short'), false);
  assert.equal(validUid('含中文的uid123'), false);
  assert.equal(validCode('482913'), true);
  assert.equal(validCode('12345'), false);
  assert.equal(validCode('abcdef'), false);
});

test('分数范围校验', () => {
  assert.equal(validateScore('hecheng-huannong', 20480), null);
  assert.equal(validateScore('hecheng-huannong', 10_000_001), 'score_too_large');
  assert.equal(validateScore('hecheng-huannong', -1), 'bad_score');
  assert.equal(validateScore('hecheng-huannong', 1.5), 'bad_score');
  assert.equal(validateScore('nope', 10), 'unknown_game');
});

test('manifest 校验覆盖 id/name/version/author/entry/network/permissions', () => {
  const base = { id: 'youyou.demo.tap', name: '点点挑战', version: '1.0.0', author: '小U官方', entry: 'index.html', permissions: ['sound', 'score'] };
  assert.equal(validateManifest(base), null);
  assert.equal(validateManifest({ ...base, id: 'Bad ID' }), 'bad_id');
  assert.equal(validateManifest({ ...base, name: '' }), 'bad_name');
  assert.equal(validateManifest({ ...base, version: 'v1' }), 'bad_version');
  assert.equal(validateManifest({ ...base, author: '' }), 'bad_author');
  assert.equal(validateManifest({ ...base, entry: '../secret.js' }), 'bad_entry');
  assert.equal(validateManifest({ ...base, network: true }), 'network_not_allowed');
  assert.equal(validateManifest({ ...base, permissions: ['camera'] }), 'bad_permissions');
  assert.equal(validateManifest(null), 'bad_manifest');
});

test('safeRelPath 拦路径穿越与外链', () => {
  assert.equal(safeRelPath('index.html'), true);
  assert.equal(safeRelPath('assets/main.js'), true);
  assert.equal(safeRelPath('/etc/passwd'), false);
  assert.equal(safeRelPath('a/../../b'), false);
  assert.equal(safeRelPath('a\\b'), false);
  assert.equal(safeRelPath('https://evil.com/x.js'), false);
});

test('五子棋连五判定：横/竖/斜都算，四子不算', () => {
  const moves = [
    [3, 3, 1], [4, 3, 2], [4, 4, 1], [5, 3, 2], [5, 5, 1], [6, 3, 2], [6, 6, 1], [7, 3, 2], [7, 7, 1],
  ];
  assert.equal(gomokuWin(moves, 7, 7, 1), true);
  assert.equal(gomokuWin(moves, 7, 7, 2), false);
  const four = [[0, 0, 1], [1, 0, 1], [2, 0, 1], [3, 0, 1]];
  assert.equal(gomokuWin(four, 3, 0, 1), false);
  const vertical = [[2, 2, 2], [2, 3, 2], [2, 4, 2], [2, 5, 2], [2, 6, 2]];
  assert.equal(gomokuWin(vertical, 2, 6, 2), true);
});

test('房间容量：五子棋只开 1V1 / 3V3，其他游戏支持通用 2~8 人', () => {
  assert.deepEqual(normalizeRoomConfig('gomoku', 2, 1), { maxPlayers: 2, teamSize: 1 });
  assert.deepEqual(normalizeRoomConfig('gomoku', 6, 3), { maxPlayers: 6, teamSize: 3 });
  assert.deepEqual(normalizeRoomConfig('gomoku', undefined, undefined), { maxPlayers: 2, teamSize: 1 });
  assert.equal(normalizeRoomConfig('gomoku', 4, 2).error, 'bad_room_size');
  assert.deepEqual(normalizeRoomConfig('racing', 5, 0), { maxPlayers: 5, teamSize: 0 });
  assert.deepEqual(normalizeRoomConfig('racing', 6, 3), { maxPlayers: 6, teamSize: 3 });
  assert.equal(normalizeRoomConfig('racing', 9, 0).error, 'bad_room_size');
  assert.equal(normalizeRoomConfig('racing', 5, 2).error, 'bad_room_size');
  assert.equal(normalizeRoomConfig('Bad Game', 2, 1).error, 'unknown_game');
});

test('房间成员：按座位分两队，旧房间缺 players 时兜底 1V1', () => {
  const six = {
    max_players: 6,
    team_size: 3,
    players: JSON.stringify([
      { uid: 'u00000001', name: 'A1', seat: 0 },
      { uid: 'u00000002', name: 'B1', seat: 1 },
      { uid: 'u00000003', name: 'A2', seat: 2 },
      { uid: 'u00000004', name: 'B2', seat: 3 },
      { uid: 'u00000005', name: 'A3', seat: 4 },
      { uid: 'u00000006', name: 'B3', seat: 5 },
    ]),
  };
  const parsed = roomMembers(six);
  assert.equal(parsed.maxPlayers, 6);
  assert.equal(parsed.teamSize, 3);
  assert.deepEqual(parsed.players.map((p) => [p.seat, (p.seat % 2) + 1]), [[0, 1], [1, 2], [2, 1], [3, 2], [4, 1], [5, 2]]);
  const legacy = roomMembers({ host_uid: 'u00000001', host_name: '房主', guest_uid: 'u00000002', guest_name: '客人', max_players: null, team_size: null, players: null });
  assert.equal(legacy.maxPlayers, 2);
  assert.deepEqual(legacy.players.map((p) => [p.name, p.seat]), [['房主', 0], ['客人', 1]]);
});