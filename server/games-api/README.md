# 小U 小游戏云服务（Cloudflare Worker + D1 + R2）

一个 Worker 覆盖三块能力，客户端只认一个 `Base URL`：

| 能力 | 接口 |
|---|---|
| 排行榜 | `GET /games/board?game=hecheng-huannong&uid=<匿名ID>&limit=100`、`POST /games/score` `{game, uid, name, score}` |
| 开放投稿小游戏 | `GET /minigames/catalog`、`POST /minigames/submit`、`GET /minigames/file?id=`、`GET /minigames/admin/list?status=pending`、`POST /minigames/admin/review` |
| 联机房间（大厅 + 多容量） | `GET /rooms/list?game=gomoku&uid=`、`POST /rooms/create` `{game,uid,name,maxPlayers,teamSize,title}`、`POST /rooms/join`、`GET /rooms/state?code=&uid=`、`POST /rooms/move`、`POST /rooms/resign`、`POST /rooms/leave` |

免费额度：Workers 10 万请求/天；D1 读 500 万行/天、写 10 万行/天、5GB；R2 10GB、出网免费。`*.workers.dev` 默认域名国内常被污染，**上线前绑自有域名并实测校园网/移动/联通/电信**。

## 一次性部署

在 `server/games-api/` 下（需要 Cloudflare 账号，`wrangler login` 或 `CLOUDFLARE_API_TOKEN`）：

```powershell
npx wrangler d1 create xiaou-games          # 输出 database_id 填进 wrangler.toml
npx wrangler d1 execute xiaou-games --remote --file=schema.sql
# 如果这个 D1 之前建过旧版 rooms 表（没有 title/max_players/team_size/players），再执行一次升级脚本：
# npx wrangler d1 execute xiaou-games --remote --file=migrate_rooms_v2.sql
npx wrangler r2 bucket create xiaou-minigames
npx wrangler secret put ADMIN_TOKEN         # 自己设一个强口令，审核接口用 Bearer 带它
npx wrangler deploy                         # 输出形如 https://xiaou-games.<子域>.workers.dev
```

绑自有域名（推荐）在 Cloudflare 控制台 → Workers → xiaou-games → Settings → Domains & Routes 添加自定义域名。

## 让小U连上

部署后在仓库根 `gradle.properties` 填（或在打包机上设同名环境变量）：

```properties
xiaou.gameApiBase=https://你的域名
```

不填时 App 内排行榜 / 投稿上传 / 联机入口自动隐藏，其余功能不受影响；填了后重打包即生效，无需改代码。

## 审核小游戏（管理员）

```powershell
# 看待审
curl.exe -H "Authorization: Bearer <ADMIN_TOKEN>" "https://你的域名/minigames/admin/list?status=pending"
# 通过 / 驳回 / 下架
curl.exe -X POST -H "Authorization: Bearer <ADMIN_TOKEN>" -H "content-type: application/json" `
  -d '{"id":"youyou.demo.tap","action":"approve"}' "https://你的域名/minigames/admin/review"
```

审核前先下载 zip 真机试玩：浏览器打开 `https://你的域名/minigames/file?id=<id>`（带 `Authorization` 头可下待审包），或看 `r2_key` 对应的 R2 对象。

## 防刷与边界（第一版）

- 分数范围：合成华农 0 ~ 10,000,000；同一 UID 10 秒内最多提交 1 次新纪录（更低的分数不占频率，可改昵称）。
- 昵称 ≤ 12 字、去控制字符和尖括号；uid 为设备匿名 UUID，不收学号/姓名/手机号。
- 每 IP 每分钟 90 次软限流（单 isolate 内存计数，仅兜底）。
- 投稿只收单包 ≤ 5MB 的 H5 zip、禁止 `network:true`；内容审核靠人工。
- 房间 30 分钟无活动自动作废；走子带 `seq` 乐观锁，服务端判回合与五子连珠。
- 房间容量通用化：五子棋开 2 人（1V1）和 6 人（3V3，按座位 0/2/4 与 1/3/5 分黑/白队，同队按 1→2→3 号位轮流出子）；其他游戏可传任意 `maxPlayers` 2~8 与 `teamSize`（0 为混战，如以后 5 人赛车），房间大厅/加入/缺人显示都按通用容量工作。

## 本地测试

```powershell
cd server/games-api
npm test                     # 纯函数 + 内存 SQLite 房间全流程测试（无需 wrangler）
npx wrangler dev             # 本地起 Worker（本地 D1/R2 需先执行 schema.sql）
```