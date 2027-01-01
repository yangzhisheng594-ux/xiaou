-- 小U 小游戏云服务 D1 建表（本地与线上各执行一次）
-- npx wrangler d1 execute xiaou-games --local --file=schema.sql
-- npx wrangler d1 execute xiaou-games --remote --file=schema.sql

-- 1) 小游戏排行榜：同一 (game, uid) 只留一行，分数只增不减
CREATE TABLE IF NOT EXISTS scores (
  game TEXT NOT NULL,
  uid TEXT NOT NULL,
  name TEXT NOT NULL DEFAULT '匿名玩家',
  score INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (game, uid)
);
CREATE INDEX IF NOT EXISTS idx_scores_board ON scores(game, score DESC, updated_at ASC);

-- 2) 开放投稿的小游戏：pending 待审 / approved 已上架 / rejected 驳回 / removed 下架
CREATE TABLE IF NOT EXISTS minigames (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  version TEXT NOT NULL,
  author TEXT NOT NULL,
  contact TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  entry TEXT NOT NULL DEFAULT 'index.html',
  icon TEXT NOT NULL DEFAULT '',
  orientation TEXT NOT NULL DEFAULT 'portrait',
  permissions TEXT NOT NULL DEFAULT '[]',
  network INTEGER NOT NULL DEFAULT 0,
  r2_key TEXT NOT NULL,
  sha256 TEXT NOT NULL,
  size_bytes INTEGER NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending',
  reject_reason TEXT,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_minigames_status ON minigames(status, updated_at DESC);

-- 3) 联机房间：6 位房间号，支持多容量（五子棋 1V1=2 人 / 3V3=6 人，其他游戏 2~8 人）
--    旧库升级请额外执行 migrate_rooms_v2.sql 补齐后 4 列
CREATE TABLE IF NOT EXISTS rooms (
  code TEXT PRIMARY KEY,
  game TEXT NOT NULL DEFAULT 'gomoku',
  title TEXT NOT NULL DEFAULT '',
  host_uid TEXT NOT NULL,
  host_name TEXT NOT NULL,
  guest_uid TEXT,
  guest_name TEXT,
  host_side INTEGER NOT NULL DEFAULT 1,
  max_players INTEGER NOT NULL DEFAULT 2,
  team_size INTEGER NOT NULL DEFAULT 1,
  players TEXT NOT NULL DEFAULT '[]',
  status TEXT NOT NULL DEFAULT 'waiting',
  moves TEXT NOT NULL DEFAULT '[]',
  turn INTEGER NOT NULL DEFAULT 1,
  seq INTEGER NOT NULL DEFAULT 0,
  winner INTEGER,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_rooms_updated ON rooms(updated_at);
CREATE INDEX IF NOT EXISTS idx_rooms_lobby ON rooms(game, status, updated_at DESC);