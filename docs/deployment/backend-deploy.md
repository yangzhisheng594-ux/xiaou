# 后端部署说明（模块化单体，设计交付；本机未实际部署）

本机无服务器/公网部署环境，以下为可落地的模块化单体设计、接口契约与密钥配置规范；客户端对接代码见 `AiGateway.kt`、`AnnouncementSync.kt`。

## 一、后端模块（单进程、单数据库，不拆微服务）

1. **notice-collector**：定时（建议 30 分钟）拉取各公告源 → 各源独立 Adapter → 解析 → 去重（url/SHA-256 fingerprint）→ 写库 `notices(id, source_id, source_name, title, url, summary, published_at, fetched_at, fingerprint, category, updated_at)` → 暴露 `GET /api/v1/notices?since=<fetchedAt>&source=&category=` 增量接口；单源异常只记源状态（`notice_sources(id, last_ok_at, last_error)`），不影响其它源。
   - 源清单：学校官网 `https://www.hzau.edu.cn/`、本科生院（教务处）`https://bksy.hzau.edu.cn/jgsz/tzgg/11.htm`（网页列表采集，仅 `/info/` 详情链接）、GitHub raw 兜底 `announcements.json`。抓取需遵守 robots/合理频率（≥30 分钟/源，正文访问并发 ≤2，2MB 上限，UA 标明小U）。
2. **ai-orchestrator**：提交异步任务 `POST /api/v1/ai/tasks`（能力：OCR/ASR/SUMMARY/SEARCH/RAG_QA/NOTES/ASSIGNMENT_PARSE；幂等键 `Idempotency-Key`）→ 入队 → worker 调模型/OCR/ASR → 结果写库 → `GET /api/v1/ai/tasks/{id}` 返回状态/结果。文件走 `POST /api/v1/files` 上传，对象存储或本地卷，TTL 到期定时删除。
3. **content-index**：课件页/转写片段全文索引（服务端可用 SQLite FTS5 或 PostgreSQL 全文），提供 RAG 检索片段（带 documentId/pageIndex/时间锚点），模型回答必须附来源。

## 二、客户端/后端接口契约（建议）

- `GET /api/v1/notices?since=0` → `{ "serverTime": 1700000000000, "items": [{"id","sourceId","sourceName","title","url","summary","publishedAt","fetchedAt","fingerprint","category"}] }`
- `POST /api/v1/ai/tasks` Header `Idempotency-Key`，Body `{ "capability":"OCR", "payload":{"fileId":"..."} 或 {"text":"..."} }` → `202 { "taskId":"...", "status":"QUEUED" }`
- `GET /api/v1/ai/tasks/{id}` → `{ "status":"QUEUED|RUNNING|SUCCEEDED|FAILED", "result":{...}, "errorCode":"...", "sources":[...] }`
- 认证：仅允许 HTTPS；App 端不带模型供应商 Key 访问自建后端（平台 Key 在后端），或用户自配 Key 直连自己的兼容服务（走客户端 `AiGateway`）。

## 三、环境变量与密钥（不进 Git / APK / 日志）

- `AI_BASE_URL`、`AI_API_KEY`、`AI_MODEL`、`OCR_ENDPOINT`、`OCR_KEY`、`ASR_ENDPOINT`、`ASR_KEY`、`DATABASE_URL`、`FILE_TTL_HOURS=24`、`NOTICE_POLL_MINUTES=30`
- 密钥只通过部署平台的 Secret/环境变量注入；日志统一脱敏（Bearer/api_key/token/password）。
- 配额：按设备/用户限每分钟请求数与每日 token 预算，超限返回 429；成本统计按任务记录 token/字符数。
- 超时与重试：OCR ≤60s、ASR ≤10min（异步）、LLM ≤60s；worker 对 429/5xx 指数退避重试 ≤3 次；任务表以 `(user_id, idempotency_key)` 唯一约束保证幂等；文件按 TTL 与任务结束状态回收。
- 部署形态：单容器（Kotlin/Ktor 或 Node/Python 均可）＋ cron/内置调度；SQLite/PostgreSQL 单库；Nginx HTTPS 反代；健康检查 `/healthz`。
- 数据保护：不采集学号密码/TGC/Session；公告只抓公开页面；课件/音频仅任务期间保存并按 TTL 清理。
