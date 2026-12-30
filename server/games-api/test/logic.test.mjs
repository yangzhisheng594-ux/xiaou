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