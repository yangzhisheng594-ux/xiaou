# 测试与验收报告（2027-01-02，Windows 本机）

环境：`JAVA_HOME=D:\Tools\jdk\jdk-25.0.5.1+2`，Gradle 全部 `--offline`，仓库 `D:\work\xiaou-dual`。

## 一、已执行的命令与真实结果

| 命令 | 结果 |
|---|---|
| `:plugin:yuketang:compileDebugKotlin` | 通过（exit 0） |
| `:core:data:testDebugUnitTest` | 通过（共 87 条，0 失败） |
| `:app:compileSheetDebugKotlin` / `:app:compilePocketDebugKotlin` | 均通过（exit 0） |
| `:app:testSheetDebugUnitTest` | 通过（118 条，0 失败） |
| `:app:assembleSheetDebug` | BUILD SUCCESSFUL（约 4 分钟） |
| `:app:assemblePocketDebug` + `:app:testPocketDebugUnitTest` | BUILD SUCCESSFUL（exit 0）；pocket 单测 118 条，0 失败；产物 `app/build/outputs/apk/pocket/debug/app-pocket-debug.apk`（约 71MB） |
| `python scripts/verify_android.py` | 失败：脚本调用 `:app:assembleDebug`，双 flavor 下歧义；未修改该脚本，改用上表 Gradle 任务 |

## 二、本次新增测试（全部为 JVM 单测，不依赖真实服务）

- `app/.../CampusTaskBCTest.kt`（10 条）：`isCasLoginUrl`、`isEnrollSystemHost`、`classifyWebViewError`、`classifyHttpError`、`EnrollGuideRepository.current` 版本字段、`sanitizeDiagnosticUrl`、`buildDiagnosticReport` 完整性+脱敏、`summarizeCampusDiagnosis` 三档、`isCasRedirect`、`CampusServiceRegistry` 覆盖全部访问类别。
- `core/data/.../NoticeSyncTest.kt`（3 条）：`mergeNotices` 去重/更新/保留已读已通知、`canonicalNoticeUrl`、`noticeFingerprint`。
- `core/data/.../AiGatewayTest.kt`（9 条）：HTTPS/Key/模型校验、日志脱敏、Key 掩码、重试策略与退避、配额滑动窗口、幂等缓存 LRU、临时文件 TTL 清理、各能力系统提示词、公告分类。

## 三、Mock 与真实测试的区分

- 上述单测全部是纯函数/本地存储策略测试，**没有**访问雨课堂/CAS/AI 服务，不能证明真实协议连通。
- 公告 `BksyNoticeAdapter` 的列表 URL `https://bksy.hzau.edu.cn/jgsz/tzgg/11.htm` 来源为 2027-01-02 公开搜索结果，未在真机/本机 HTTP 实测解析出条目；首次真机同步需看 `lastSummary` 的源状态。
- `OpenAiCompatibleBackend` 未发过真实请求，仅代码路径审查。

## 四、真机验证步骤（需用户执行，提供证据后闭环）

### A. 雨课堂登录
1. 装 `sheet` 包（`com.youyou.xiaou`），断网→进雨课堂→点登录：应显示网络错误可重试，不静默卡等待。
2. 联网打开二维码，用微信扫码并在微信内确认：登录页应依次显示“等待扫码→已验证，正在换取会话→校验会话”，成功后进课程列表。
3. 若服务端要求 TOTP：页面出现 6 位动态码输入框；输入官方验证器当前码，点击“验证动态码”应进入会话校验并成功；若提示需绑定 TOTP，按官方端完成绑定后再登。
4. 二维码过期等待或刷新：应显示已过期并能重新获取，不重复扫码。
5. 杀进程/旋转屏幕/断网后再恢复：重新进入登录页不应复用失效 pending；已登录 session 在有效期内直接进课程。
6. 证据：各阶段截图 + `logcat -s Xiaou`/崩溃日志（不要发 sessionid/TOTP）。

### B. CAS 门户 / 评教 / 选课
1. 门户 `https://portal-paas.hzau.edu.cn/`：未登录状态点开，应显示“正在准备统一认证…”后直达门户业务页；不出现先跳 CAS 登录页再回跳的闪烁。
2. 选课 `https://jyjx.hzau.edu.cn/personal-center`：进入选课系统后点右上工具栏「选课指南」，应弹出带 `v2027.01 · 更新 2027-01-02` 的指南。
3. 评教：从教育教学在线进入评教入口，确认显示真实评教页面（不能只看门户成功）。
4. 退出登录后重进 CAS 页：显示“统一认证已失效，请重新登录”而非白屏。
5. 证据：3 个系统各自成功页截图（含地址栏/导航栏）+ 失败时错误分类文案。

### C. 网络诊断
1. 校园网下：打开「网络状态」→「网络诊断」→ 一键检测，8 项服务应给出 DNS/HTTPS/HTTP/CAS/业务页/耗时/错误码/最近成功时间；复制报告应不含 TGC/Cookie/学号。
2. 切 4G/校外：需 aTrust 服务应标红并说明需 aTrust，公网服务仍绿，不因一次探测把全部服务判为可用。
3. 证据：诊断页截图 + 复制的报告文本。

### D. 公告 / 课件 / AI（当前代码层，未接 UI 的项仅需验证已接部分）
- 公告：暂无 UI 接线，验证方式为后续接入后看 `AnnouncementSyncRepository.lastSummary` 三源状态；当前可单测验证。

## 五、仍未覆盖的测试缺口

- 雨课堂认证状态机/50201/50202/TOTP/Session 恢复（`pollLogin` 依赖 OkHttp 静态 client 与 Android 环境）；
- CAS Cookie 策略与 TGC 过期判断（`CampusAccountStore` 未抽纯函数）；
- WebView 导航状态机（只能仪器测试）；
- Transcript 时间轴/检索/PDF 文本层（`LecturePipeline` 在 plugin 模块，未建 test 目录）；
- 双 flavor 真机对比（仅编译与 JVM 单测）。
