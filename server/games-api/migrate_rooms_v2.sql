-- 旧版 rooms 表升级到多容量房间模型（只对已建过旧表的 D1 执行一次）
-- npx wrangler d1 execute xiaou-games --remote --file=migrate_rooms_v2.sql
ALTER TABLE rooms ADD COLUMN title TEXT NOT NULL DEFAULT '';
ALTER TABLE rooms ADD COLUMN max_players INTEGER NOT NULL DEFAULT 2;
ALTER TABLE rooms ADD COLUMN team_size INTEGER NOT NULL DEFAULT 1;
ALTER TABLE rooms ADD COLUMN players TEXT NOT NULL DEFAULT '[]';
CREATE INDEX IF NOT EXISTS idx_rooms_lobby ON rooms(game, status, updated_at DESC);
