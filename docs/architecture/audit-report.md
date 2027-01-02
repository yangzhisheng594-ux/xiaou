# 小U 架构审计与重构交付报告（alpha106 基线）

- 仓库：`D:\work\xiaou-dual`，分支 `agent/assistant-dual-forms`，HEAD `56e83410`，未提交 alpha106 改动（`app/build.gradle.kts` versionCode 141→143 / versionName alpha104→alpha106）原样保留，未 reset / checkout / clean / commit / push。
- 审计基线：先读源码与调用链再改；所有改动均在本地工作区，未触碰另一 worktree `D:\work\xiaou`。

## 一、当前架构（改前）

```
app (Compose UI)
 ├─ AppShell / CampusHome ──> CampusBrowserActivity ──> CampusBrowser(WebView)
 │        │                         │
 │        │                         └─ onNeedTgc ──> CampusAccountStore.ensureCasTgc()
 │        └─ EnrollDialog(选课指南单次弹窗)
 ├─ CampusNetDialog(仅提示网络名，不做真实探测)
 └─ Agent UI ──> AgentAssistant(core:agent) ──> XiaouAssistant(adapter:mika) ──> XiaouAgentBridge(mika-app)
                                                             └─ securePreferences("xiaou_agent_v1")
core:data ── CampusAccountStore(EncryptedSharedPreferences) / AnnouncementStore(HTML 抓取 + GitHub raw 兜底)
plugin:yuketang(动态插件) ── YuketangApi(OkHttp) / YuketangLoginPoller / YuketangQrLoginActivity / YuketangDownloader
```

## 二、根因与证据清单

| 编号 | 问题 | 根因（证据） | 处理 |
|---|---|---|---|
| A1 | 雨课堂 app-web 登录不完整 | alpha104 未处理 50201/50202，未调 `/pc/web_login`；旧代码轮询无状态区分，未知码被当等待 | `YuketangApi.pollLogin` 改为显式阶段+结果分类；新增 `tryTotpSecret`/`verifyTotp`；删除未经验证的自动绑定 `bindTotpAndLogin` |
| A2 | 微信二维码相册识别不了 | 微信 OAuth 二维码只能微信内扫；小U 无微信开放平台 SDK 资质 | 不实现同机自动微信授权（见限制），登录页保留 app-web 码+6 位动态码兜底 |
| A3 | 轮询恢复差 | `YuketangLoginPoller` 仅 token+轮询，无阶段/过期/单飞/重试策略 | 整文件重写：JWT exp 判过期、单飞、transient 5s 重试、终态不重入、TOTP 人工输入通道 |
| B1 | CAS Cookie 注入时序错误 | `CampusBrowser` 先 `loadUrl`，`onNeedTgc` 后注入 TGC，首跳必撞 CAS | `authPrepared` 门控：加载前 `withTimeoutOrNull(6s){onNeedTgc()}`→注入+flush→一次性 `loadUrl` |
| B2 | 重复加载 / 无限 reload / 闪烁 | `LaunchedEffect` 无导航 ID，`onPageFinished` 无去重 | `navCounter` 递增日志、`lastFinishedNav` 去重、每 WebView 实例只 loadUrl 一次 |
| B3 | 错误不可区分 | WebView 仅展示错误页 | `classifyWebViewError`/`classifyHttpError` → `NETWORK/AUTH/BUSINESS/SECURITY`；CAS 失效且有缓存 TGC 时明确提示“统一认证已失效” |
| B4 | 选课指南仅弹窗 | 指南硬编码在 `EnrollDialog` | 拆出 `EnrollGuide.kt`（version/updatedAt/steps），选课系统（`jyjx.hzau.edu.cn`）工具栏常驻「选课指南」入口 |
| C1 | 校园网只按网络名称提示 | `CampusNetDialog` 无连通性探测 | `CampusServiceRegistry`（8 服务）+ `CampusNetworkChecker`（DNS/HTTPS/HTTP 状态/CAS/业务页/最近成功/原因）+ `CampusDiagnosticRepository` + `CampusDiagnosticActivity` 诊断页 |
| D1 | 无课件/AI 管线 | 雨课堂只读 API 与 PDF 下载 | 新增 `LecturePipeline.kt`：统一模型、PDF 文本层、OCR/ASR 接口、hash 去重、检索、带来源问答、时间轴与人工校正；未接线 UI |
| E1 | 公告仅静态分发判断需纠正 | `AnnouncementStore.refresh` 已抓学校官网 `www.hzau.edu.cn` HTML，GitHub raw 只是兜底 | 新建 `AnnouncementSync.kt` 多源仓库；旧 `AnnouncementStore` 未改动故新旧未接线 |
| F1 | 无统一 AI 入口 | 现有 `XiaouAgentBridge` 只服务对话 Agent，无能力路由/配额/幂等/密钥边界 | 新增 `AiGateway.kt`（core:data）：能力枚举、HTTPS 配置校验、加密存储、脱敏、重试、配额、幂等、临时文件生命周期 |

## 三、新旧架构对比（改后）

```
app
 ├─ CampusBrowserActivity ──> CampusBrowser: authPrepared 门控 → loadUrl(一次) → 错误分类
 │        ├─ EnrollGuide（独立 Compose 组件，带版本/更新时间）
 │        └─ CampusDiagnosticActivity ──> CampusDiagnosticRepository ──> CampusNetworkChecker ──> CampusServiceRegistry
 ├─ CampusNetDialog（新增“网络诊断”入口）
 └─ Agent → adapter:mika（保留）
core:data
 ├─ AnnouncementSync: NoticeSourceAdapter[HzauSchoolNotice, BksyNoticeAdapter(教务处/本科生院), CloudFeed]
 │      → mergeNotices(按 id+fingerprint, 保留 read/notified) → SqliteNoticeDao(库 v2 带 category)
 │      → StateFlow → (订阅过滤) takePendingNotifications
 └─ AiGateway: AiCapability(OCR/ASR/SUMMARY/SEARCH/RAG_QA/NOTES/ASSIGNMENT_PARSE)
        ├─ AiCredentialStore(EncryptedSharedPreferences) + redactAiSecrets/maskAiKey
        ├─ OpenAiCompatibleBackend(HTTPS /chat/completions)
        ├─ AiRetryPolicy / AiQuotaGuard / AiIdempotencyCache / AiTempFileManager
plugin:yuketang
 ├─ YuketangApi: YktLoginStage + YktPollResult(Pending/Approved/TotpChallenge/TotpBindRequired)
 ├─ YuketangLoginPoller(单飞/过期/重试/人工码 submitTotp)
 └─ LecturePipeline(模型/存储/检索/问答/时间轴/PDF 文本层)
```

## 四、修改/新增文件清单

修改（已有）：
- `app/src/main/java/com/openschedule/app/CampusBrowser.kt`（认证门控、导航去重、错误分类、选课指南工具栏）
- `app/src/main/java/com/openschedule/app/CampusNetDialog.kt`（网络诊断入口）
- `app/src/main/java/com/openschedule/app/EnrollDialog.kt`（复用 EnrollGuideContent）
- `app/src/main/AndroidManifest.xml`（注册 CampusDiagnosticActivity）
- `plugin/yuketang/.../YuketangApi.kt`、`YuketangLoginPoller.kt`、`YuketangQrLoginActivity.kt`
- `app/build.gradle.kts`（alpha106 原有改动，未动）

新增：
- `app/.../EnrollGuide.kt`、`CampusDiagnostics.kt`、`CampusDiagnosticActivity.kt`
- `plugin/yuketang/.../LecturePipeline.kt`
- `core/data/.../AnnouncementSync.kt`、`AiGateway.kt`
- 测试：`app/src/test/.../CampusTaskBCTest.kt`（10 条）、`core/data/src/test/.../NoticeSyncTest.kt`（3 条）、`AiGatewayTest.kt`（9 条）
- 文档：`docs/architecture/*`、`docs/testing/*`、`docs/deployment/*`

## 五、完成功能

- 任务 A：雨课堂登录状态机、50201/50202 分支、禁止自动绑定 TOTP、6 位码人工输入、`/pc/web_login` 换 session + 双重校验（`verify`+`courses()`）、过期/未知状态不静默、Session 加密持久化、轮询可恢复。
- 任务 B：CAS 先准备再加载、TGC 注入+flush、导航 ID 日志、onPageFinished 去重、渲染进程异常重建、错误四分类、选课指南独立组件带版本。
- 任务 C：8 项校园服务分级（公网/校园网/aTrust/校园网+CAS）、DNS/HTTPS/HTTP/CAS/业务页探测、最近成功时间、耗时、错误码、脱敏报告复制。
- 任务 D：统一模型（Course/Lesson/Slide/Document/Audio/Transcript/Timeline/Assignment/Discussion/Announcement/Note）、PDF 文本层优先、OCR/ASR 可插拔接口、sha256 去重、全文检索、带来源页码/时间锚点的问答、回放时间轴及人工锚点/文本纠错。
- 任务 E：多源 Adapter（学校官网、本科生院/教务处 `https://bksy.hzau.edu.cn/jgsz/tzgg/11.htm` 网页采集、GitHub raw 兜底）、Hash 去重与更新检测、SQLite 本地缓存离线可读、30 分钟增量同步+force 强制、6 分类+订阅过滤、单源失败隔离、待通知队列幂等标记。
- 任务 F：AI Gateway 客户端边界（7 类能力路由、HTTPS 校验、密钥加密与脱敏、超时/重试/配额/幂等/临时文件生命周期、OpenAI 兼容后端）。

## 六、未完成 / 阻塞 / 已知限制（截至 alpha111 更新）

原 alpha106 遗留项的处理结果：

- 第 3 条 TGC 过期：已实现。`CampusAccountStore` 解析 Set-Cookie 的 Max-Age/Expires 记录 TGC 过期时间，过期自动用学号密码重登（`CasTgcExpiryTest` 5 条）。
- 第 4 条 单测缺口：已补 `plugin/yuketang` test（`LecturePipelineTest`、`YuketangAuthTest`：RFC 6238 TOTP 官方向量、二维码 secret 提取、OCR 页合并与检索）、`core:data` 的 `AiBackendHttpTest`（本机 HTTP 桩验证 chat / vision / transcribe 请求体与解析）、`CasTgcExpiryTest`、`NoticeSyncTest`。登录长轮询 `pollLogin` 仍依赖 OkHttp 静态 client，未做 JVM 单测。
- 第 5 条 OCR/ASR/UI 接线：课件页每页「识别文字」= 本机 ML Kit 离线 OCR（`LocalSlideOcrEngine`）→ 识别不出再走 `AiGatewayOcrProvider`（OpenAI 兼容视觉模型 image_url data URL）；ASR 走 `AiGatewayAsrProvider`（`/audio/transcriptions` multipart）+ `GatewaySpeechRecognizer`；`LecturePipeline` 已接雨课堂课件页与课件问答（alpha109）；`AiGateway` 设置页已在 alpha108 上线。
- 第 5 条 公告采集：`.github/workflows/notices.yml` 每 4 小时跑 `scripts/collect_notices.py`，抓本科生院通知公告 `https://bksy.hzau.edu.cn/jgsz/tzgg.htm` 合并写回 `announcements.json`（App 云端公告源）；`BksyNoticeAdapter` 默认列表页同步改为 tzgg.htm（原 `jgsz/tzgg/11.htm` 是 2026-09 的旧列表）。AI 异步任务服务仍未部署（无服务器环境，客户端侧 Gateway 可用）。
- 第 6 条 公告管线：保留旧 `AnnouncementStore` + alpha109 公告订阅/新公告提醒；`AnnouncementSyncRepository` 未单独接 UI（alpha107 已把多源公告接入通知中心，两套未合并，仅作数据层）。
- 第 7 条 评教域名：经查本科生院通知，原教务系统入口已并入「教育教学在线」`jyjx.hzau.edu.cn`，未查到独立评教域名，维持现有常量。
- 第 8 条 `scripts/verify_android.py`：已重写支持 `--flavor sheet|pocket`。

仍未完成 / 已知限制：

1. 微信同机自动授权：无微信开放平台 App SDK 资质，仅支持 app-web 扫码 + 6 位动态码兜底。
2. 雨课堂 `totp/bind/*`、`totp/verify`、`/pc/web_login` 字段以现有代码/文档为准，仍需真实账号真机实测；50201/50202 分支同理。
3. 学校官网首页（`www.hzau.edu.cn`）实测已无「通知公告」区，`HzauSchoolNoticeAdapter` 会按失败处理并保留旧缓存；有效公告源为本科生院 tzgg.htm + 小U云端 announcements.json。
4. 真实 AI 模型请求需用户在设置页填自己的 HTTPS 兼容服务与 Key；仓库单测只验证到本机 HTTP 桩的请求/解析。
5. ASR 引擎已接 Gateway，但还没有录音/回放音频转写的 UI 入口（回放接口未确认音频地址，不伪造）。
6. 公告云端采集是 GitHub Actions 定时（4 小时一次），不是实时推送。

## 七、维护指南

- 认证协议改动：只改 `YuketangApi`/`CampusAccountStore`，UI 不拼协议；新增阶段同步更新 `YktLoginStage` 与 `loginStatusText`。
- 新增公告源：实现 `NoticeSourceAdapter`（id 唯一、返回 `NoticeItem`，fingerprint 用 `noticeFingerprint`），在默认列表注册；解析失败返回 `Failure` 不抛异常。
- 新增 AI 能力：在 `AiCapability` 加枚举 → `aiSystemPrompt` 补提示词 → 需要独立提供方的实现 `AiOcrProvider/AiAsrProvider`。
- 密钥与凭据：只走 `securePreferences`/`AiCredentialStore`，日志出口前过 `redactAiSecrets`；禁止硬编码。
- 发布前：`gradlew :app:testSheetDebugUnitTest :app:testPocketDebugUnitTest :core:data:testDebugUnitTest` + `:app:assembleSheetDebug :app:assemblePocketDebug`。
