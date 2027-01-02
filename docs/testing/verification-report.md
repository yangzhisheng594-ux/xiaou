# 测试与验收报告（2027-01-02，alpha111 基线，Windows 本机）

环境：`JAVA_HOME=D:\Tools\jdk\jdk-25.0.5.1+2`，`ANDROID_HOME=D:\Android\Sdk`，Gradle `--offline --no-build-cache`，worktree `D:\work\xiaou-aigw`。

## 一、已执行的命令与真实结果（alpha111）

| 任务 | 结果 |
|---|---|
| `:core:data:testDebugUnitTest` | 101 条，0 失败 |
| `:plugin:yuketang:testDebugUnitTest` | 14 条，0 失败 |
| `:app:testSheetDebugUnitTest` | 118 条，0 失败 |
| `:app:testPocketDebugUnitTest` | 118 条，0 失败 |
| `:app:assembleSheetRelease` / `:app:assemblePocketRelease` | BUILD SUCCESSFUL（4 分 38 秒） |
| Release 签名 | `zipalign -p 4` + `apksigner`（debug.keystore），`aapt2 dump badging` 核对 versionCode 148 / 0.1.0-alpha111 |

## 二、本轮新增测试（全部 JVM 单测）

- `core/data/.../AiBackendHttpTest.kt`（7 条）：用本机回环 HTTP 桩验证 `OpenAiCompatibleBackend`：chat 请求体（model / system+user messages / Bearer 头）与回复解析、vision 的 `image_url` base64 data URL、transcribe 的 multipart（model + file 文件名）、非 2xx 返回 `HTTP xxx`、坏 JSON 返回「模型返回格式无法解析」、content 数组解析、图片 MIME 识别。
- `plugin/yuketang/.../YuketangAuthTest.kt`（8 条）：RFC 6238 SHA1 官方向量 6 组（8 位码）、6 位码、30 秒步长与 stepOffset、密钥小写/空格/填充容错、空密钥报错、otpauth 二维码 secret 提取、OCR 文本按 OCR 来源合并并保留人工页、OCR 页可被全文检索命中。
- 沿用：`core/data` 的 `AiGatewayTest`、`CasTgcExpiryTest`、`NoticeSyncTest` 等；`plugin:yuketang` 的 `LecturePipelineTest`（6 条）；app 双 flavor 各 118 条。

## 三、Mock 与真实测试的区分

- 单测不访问雨课堂 / CAS / 真实 AI 服务；AI 后端只验证到本机 HTTP 桩的请求与解析，真实模型请求需要用户在「设置 → AI 模型服务」填自己的 HTTPS 服务地址与 Key。
- `scripts/collect_notices.py` 本机对真实页面 `https://bksy.hzau.edu.cn/jgsz/tzgg.htm` 跑通：解析 18 条通知（2026-09 ~ 2026-12），`--dry-run` 不改文件。
- GitHub Actions `notices.yml` 首次运行结果见该次 Actions 运行记录（提交 announcements.json 到 main）。

## 四、真机验收步骤（用户执行）

### A. 雨课堂课件「识别文字」（本轮核心）
1. 装 sheet 包 → 进雨课堂 → 任一课程 → 课件 → 打开一份有页图的课件。
2. 任意一页点「识别文字」：等 1–3 秒，页下应出现识别出的文字（按钮回到「识别文字」），提示「已识别第 N 页」。
3. 返回课件页顶部「课件搜索 · 提问」→ 搜刚才识别出的关键词：应命中该页（来源标 OCR）。
4. 断网后再点另一页「识别文字」：本机离线 OCR 仍应成功；若图片下载失败会提示「课件图片下载失败…」。
5. 配了支持图片的 AI 模型时（设置 → AI 模型服务）：故意用一张纯图/超模糊图验证会走 AI 识图；未配置或模型不支持时提示「识别失败：…」。

### B. 公告自动采集
1. 打开通知中心/公告页：本科生院来源应能看到最新通知（2026-12-29 表彰通知、12-23 计算机等级考试报名等）。
2. 订阅了分类时：新公告应发汇总系统通知（首次只建基线不打扰）。

### C. AI 模型服务（alpha108 起）
1. 设置 → AI 模型服务：填 HTTPS 地址 / Key / 模型名，保存后显示掩码；清除配置后课件问答回退摘录式回答。

### D. 回归（alpha109/110 已有）
1. 课表：空白格点一下 → 灰色「+」预载画面 → 导入教务课表。
2. 公告订阅 6 类开关；雨课堂登录（扫码 → 若 50201 输入 6 位动态码）；CAS 门户/选课/评教直达；网络诊断 8 项。

## 五、仍未覆盖的测试缺口

- 雨课堂 `pollLogin` 长轮询（依赖 OkHttp 静态 client，只能真机验）；
- WebView 导航状态机（只能仪器/真机测）；
- 真实 AI 模型（需用户自配 Key）；
- ASR 转写没有 UI 入口，只有 `GatewaySpeechRecognizer` 代码路径与单测级验证。
