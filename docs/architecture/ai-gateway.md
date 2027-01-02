# 统一 AI Gateway 设计与安全边界（任务 F）

代码：`core/data/src/main/java/com/openschedule/core/data/AiGateway.kt`；测试：`core/data/src/test/java/com/openschedule/core/data/AiGatewayTest.kt`。

## 能力与路由

| 能力 | 枚举 | 执行方 |
|---|---|---|
| 图片 OCR | `OCR` | `AiOcrProvider`（本地引擎或后端异步任务），未配置返回 `CAPABILITY_UNSUPPORTED`，不伪造 |
| 语音转写 | `ASR` | `AiAsrProvider`，同上 |
| 摘要 / 检索关键词 / RAG 问答 / 笔记 / 作业题面解析 | `SUMMARY`/`SEARCH`/`RAG_QA`/`NOTES`/`ASSIGNMENT_PARSE` | `OpenAiCompatibleBackend`（用户自配 HTTPS `/chat/completions` 兼容服务） |

RAG 系统提示词强制要求标注 `[文档名 第N页]` 或 `[mm:ss]` 来源，资料不足直说不知道；作业解析只提取条件与要求，不直接给答案。

## 密钥与隐私

- `AiGatewayConfig`（baseUrl/apiKey/model/超时/重试/上限）仅通过 `AiCredentialStore` 存入 `securePreferences("xiaou_ai_gateway_secure")`（EncryptedSharedPreferences），明文不落盘、不入 APK、不入 Git。
- `validateAiGatewayConfig` 只接受 `https://` 且有合法主机、Key 与模型名的配置。
- 日志/错误消息经 `redactAiSecrets` 去 Key、Bearer 头、`api_key/token/password` 字段；设置页只显示 `maskAiKey` 尾 4 位。
- 临时文件（音频/图片）放私有目录由 `AiTempFileManager` 管理，默认 24h TTL 清理。

## 成本、配额、超时、重试、幂等

- 配额：`AiQuotaGuard` 按分钟滑动窗口（默认 20 次/分，来自配置），超限 `QUOTA_EXCEEDED`；单请求字符上限默认 30000（`PAYLOAD_TOO_LARGE`）。
- 超时：连接 10s，读取用配置 `timeoutMs`（5–180s 校验）；超时返回 `TIMEOUT`。
- 重试：`AiRetryPolicy` 仅对超时/网络异常/429/5xx 重试，配置 `maxRetries`（0–4）+ 指数退避 500ms 起、封顶 4s；401/400 不重试。
- 幂等：调用方传 `idempotencyKey`（建议 `任务类型:资源hash:页码`），成功结果进 `AiIdempotencyCache`（LRU 64，缓存命中 `cached=true` 不再扣费）；只缓存成功结果。
- 错误码：`NOT_CONFIGURED` / `PAYLOAD_TOO_LARGE` / `CAPABILITY_UNSUPPORTED` / `EMPTY_INPUT` / `QUOTA_EXCEEDED` / `RATE_LIMITED` / `HTTP_ERROR` / `TIMEOUT` / `NETWORK_ERROR` / `INTERNAL_ERROR`。

## 客户端 / 后端 / 模型服务职责边界

| 层 | 职责 |
|---|---|
| Android 客户端 | UI、本地加密缓存与检索（`LectureContentStore`、`SqliteNoticeDao`）、交互与任务进度展示、轻量处理（PDF 文本层、hash、2-gram 检索）、发起任务/轮询任务、错误提示 |
| 后端（模块化单体，见 `docs/deployment/backend-deploy.md`） | 公告定时采集与增量入库、AI 异步任务队列（OCR/ASR/长文）、内容索引与 RAG 检索、模型供应商适配与密钥托管（服务端环境变量）、配额与成本统计、文件生命周期（上传→TTL 清理） |
| 模型服务 | 具体推理（LLM/OCR/ASR） |

客户端不把服务端密钥打进 APK：用户自配 Key 只存本机加密偏好；平台级 Key 只在后端环境变量。后端不可用时客户端能力按错误码降级，不把 Mock 或缓存当真实结果。
