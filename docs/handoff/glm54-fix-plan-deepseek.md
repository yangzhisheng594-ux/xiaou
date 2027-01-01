# 小U PR #2 修复方案（DeepSeek 执行交接）

> **归档记录（2027-01-01）**：本方案基于基线 `a9e88c5`（alpha69）代码审读产出，只出方案、未改代码。归档时评审分支已推进到 `0305a992`（已含 `CampusBrowserActivity.kt` 与 `fix(review)` 系列提交），下文行号均为 `a9e88c5` 时的位置，仅作方案存档；现状以分支最新代码为准。

- 目标分支：`review/glm54-yuketang-campus-webview`（远端 `8c87365` = 基线 `a9e88c5` alpha69 + 交接文档 `docs/handoff/glm54-review.md`）
- 本文件只给方案，**未改任何代码、未编译、未真机**。每条根因都标了代码位置，执行前先核对。
- 顺序：§5 拉分支 → §1 P0 → §2 P1 → §3 P2 → §4 编译单测 → §6 如实填写验证状态 → 只提交到评审分支。

---

## 1. P0 网页闪屏

### 根因（代码证据）
1. **主因**：`AppShell.kt:994-998` 根 Box 挂 `.liquidBackdropSource(liquidBackdrop)`，`CampusBrowser` 覆盖层在 `AppShell.kt:1141-1160`，仍在该 Box 子树内（Scaffold → L1036 Box）。`LiquidGlassBackdrop.kt:109-156` 的 `draw()` 每帧把子树**底部 280dp** 用 `scope.drawContent()` 录进 RenderNode（L134-138），再整页 `drawContent()`（L155）。WebView 是真实 Android View，底部 280dp 每帧被画两遍（一遍进 RecordingCanvas），持续失效重绘 → 闪屏。`AppShell.kt:1164` 注释"背景采样层只包页面内容"与代码不符。
2. 次要（均在 `CampusBrowser.kt`）：
   - L73-79 `LaunchedEffect(cookieSeed)` 与 L199-203 `onPageFinished` 回写 `cookieSeed` 形成回环：每次变化都 `injectCasCookie`（先删后写 + flush，L354-362），URL 含 `/cas/login` 就 `reload()`。
   - L217-226 `onRenderProcessGone` 无上限 `generation++` 重建 WebView；渲染进程反复崩溃 = 闪屏循环。
   - L134 `padding(bottom = 84.dp)` 是旧底栏留白残留（浏览器打开时底栏已隐藏，`AppShell.kt:876-884`）。

### 方案：独立 Activity 承载（选 B，不写 Dialog 版）
理由：独立 window + ViewRootImpl，彻底脱离主窗口 RenderNode 录制与 Compose 重组；文件选择器、返回键、insets 全走标准 Activity 路径，避开 Dialog 窗口的状态栏图标色、首帧背景、ActivityResult 归属三类坑；进程重建后 Intent 自带 URL 可恢复。只有 Activity 方案编译或真机遇阻时才退回 Dialog，不要两套都写。

改动（只动点名文件）：
- **新增** `app/src/main/java/com/openschedule/app/CampusBrowserActivity.kt`（`ComponentActivity`）：
  - `enableEdgeToEdge()` 在 `super.onCreate` 前；`graph = (application as OpenScheduleApp).graph`。
  - `start` 取 `intent.getStringExtra(EXTRA_URL)`，空则 `finish()`。
  - `setContent` 前用 `graph.settingsStore.settings.value` 判断深色，`window.setBackgroundDrawable(ColorDrawable(黑或 0xFFF7F7F7))`，避免启动首帧白闪。
  - `setContent` 照 `MainActivity.kt:33-60` 的主题接线（`OpenScheduleTheme` 同参数 + `WindowCompat` 状态栏图标明暗），内层 `graph.campusAccountStore.account.collectAsStateWithLifecycle()`，渲染现有 `CampusBrowser(start = url, close = { finish() }, autofillUsername = account.username, autofillPassword = account.password, casTgc = account.casTgc, onCasTgc = { graph.campusAccountStore.putSharedKey(CampusAccountStore.KEY_CAS_TGC, it) }, onNeedTgc = { graph.campusAccountStore.ensureCasTgc() })`。不改 `MainActivity.kt`。
- **`AndroidManifest.xml`**：在 MainActivity 后加
  `<activity android:name=".app.CampusBrowserActivity" android:exported="false" android:screenOrientation="portrait" android:windowSoftInputMode="adjustResize" />`
  （主题继承 application 的 `Theme.OpenSchedule`，与 MainActivity 一致）。L43 `usesCleartextTraffic="true"` 已存在，不动。
- **`AppShell.kt`**：
  - `openExternal`（L574-587）两处 `browserUrl = url` 改为 `startActivity(Intent(activity ?: context, CampusBrowserActivity::class.java).putExtra(CampusBrowserActivity.EXTRA_URL, url))`（`activity` 已在 L875 定义；`CardZoomOrigins.discardPending()` 保留）。
  - 删除 L1139-1160 `browserUrl?.let { … }` 覆盖层块；删除 `browserUrl` 状态（L473）及 L490、L502、L880、L926 对它的引用（`&& browserUrl == null` 整段删掉）。
- **`CampusBrowser.kt`**：
  1. L134 改为 `Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding())`，去掉 84dp。
  2. TGC 注入去重：新增 `var lastInjected by remember { mutableStateOf<String?>(null) }`；factory 内注入后记 `lastInjected = cookieSeed`；`LaunchedEffect(cookieSeed)` 改为：`cookieSeed` 为空或等于 `lastInjected` 直接返回，否则注入并记录，**仅当** `web?.url` 含 `/cas/login` 时 `reload()` 一次。`onPageFinished` 回写逻辑保留。
  3. `onRenderProcessGone` 加上限：`rebuilds` 计数 ≥ 3 时不再 `generation++`，置 `loading = false`、`error = "网页渲染进程反复崩溃，请用系统浏览器打开。"`，仍返回 `true`。
  4. 保留：1280 电脑版、文件选择器、下载、SSL/HTTP 错误 Dialog、暗色底色、`onCreateWindow` 接管。

---

## 2. P1 教评 / 门户 / 校园卡打不开

### 已确认事实
- 三个入口性质不同（交接文档 §2.2 开发网探测）：评教 `jyjx.hzau.edu.cn/personal-center` 200 → 跳 CAS 登录；门户 `portal-paas.hzau.edu.cn/main.html` 200；校园卡 `ykt.hzau.edu.cn` 12 秒超时（疑校内网 / aTrust）。
- `onCreateWindow` handoff 缺陷（`CampusBrowser.kt:252-276`）：`handoff(url)` 对第一个非 http(s) 地址（如 `about:blank`）也置 `handedOff = true`，之后的真实 `target=_blank` 地址被丢弃 → 门户/教务菜单点了没反应。
- 错误 Dialog 不带错误码和最终 URL，真机无法区分"网络不可达"和"CAS/WebView 问题"。
- `ensureCasTgc` 失败静默返回空串（`CampusAccountStore.kt:385-387`）。
- `hotUpdates.link` 只用 https 配置覆盖默认 URL（`HotUpdate.kt:59-60`），风险低，但最终 URL 要进日志。

### 改动
- `CampusBrowser.kt` `onCreateWindow`：`handoff` 开头加 `if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return`。
- 同文件诊断加固：
  - 抽纯函数 `describeWebError(code: Int): String`：`ERROR_HOST_LOOKUP(-2)`、`ERROR_CONNECT(-6)`、`ERROR_TIMEOUT(-8)` → "网络不可达，校内系统需校园网或 aTrust"；`ERROR_REDIRECT_LOOP(-9)` → "登录跳转循环，统一认证异常"；其余 → 原文案。
  - `onReceivedError`（L227-229）文案改为 `"网页无法加载（${describeWebError(code)}，错误码 $code）：$host。也可点下方按钮换系统浏览器再试。"`。
  - `Log.w("CampusBrowser", …)` 记录：主框架错误码 + URL、HTTP 错误码 + URL、`onPageFinished` 最终 URL、SSL `primaryError`。不新增日志库。
- `CampusAccountStore.kt` `ensureCasTgc`：`runCatching { … }.onFailure { Log.w("CampusAccountStore", "CAS TGC 获取失败", it) }`，行为不变。
- CAS Cookie 的 `Path=/cas` 写法（L354-362）**本次不改**；只有 logcat 证实 TGC 读回为空或 CAS 循环时，再按交接文档 §2.4.2 调整。

### 真机排查矩阵（用户执行，结果回填 §6）
| 入口 | 校园网 / 开 aTrust | 校外不开 aTrust | 对照：夸克开同一 URL | 判定 |
|---|---|---|---|---|
| 评教 | 到 CAS 并自动登录 | 同左或网络错误 | 同左 | 弹"跳转循环" = CAS；"网络不可达" = 网络 |
| 门户 | 直接打开 | 直接打开 | 同左 | 菜单点了没反应 = handoff（本次已修） |
| 校园卡 | 能打开 | 预期"网络不可达" | 预期同样失败 | 夸克也失败 = 网络，非代码问题 |

每次同时抓 `adb logcat -s CampusBrowser CampusAccountStore`。

---

## 3. P2 长江雨课堂扫码登录

### 前提
alpha69 已重写协议（单条 180 秒长轮询 + `/pc/web_login` 换 sessionid + `basic-info` 校验），**没有真机扫码复测**。本次不改协议，只做不影响流程的诊断与文案加固，然后复测。

### 改动（`plugin/yuketang/src/main/java/com/openschedule/yuketang/YuketangApi.kt`）
1. L327-334 业务码：加 `50201 / 50202 → "雨课堂要求额外验证或绑定，请改用账号密码登录"`，不再落到默认"二维码已过期"。
2. L193-235 `exchangeWebLogin`：抛错前 `Log.w("YuketangApi", "web_login http=${res.code} redirected=${res.priorResponse != null} setCookie=${res.headers.values("Set-Cookie").joinToString()} body=${text.take(200)}")`；异常文案追加 `（HTTP ${res.code}）`；若 `json.optBoolean("success") == true` 仍无 sessionid，文案明确"服务端已确认但未下发会话 Cookie"。不要凭空造 sessionid。
3. L345-347 `catch (e: Exception) → null`：非超时类异常先 `Log.w` 再返回 `null`，重试语义不变。

### 复测流程
真机：保存二维码 → 微信扫码授权 → 回小U → 点"我已扫码确认，刷新登录状态"，同时抓 `adb logcat -s YuketangApi YuketangLoginPoller`。仍卡住 → 按交接文档 §1.5 五点，用新增日志对号：`app-web-login` HTTP 状态 / 业务码 / Set-Cookie 名称；`/pc/web_login` 是否 302、Cookie 在 302 还是 200；`basic-info` 字段；`pending_at` 290 秒 / JWT 是否过期；切微信期间进程是否被杀。拿到日志再决定是否改协议。

---

## 4. 编译与单测（必须全绿）

```
cd D:\work\xiaou
.\gradlew.bat :app:compileDebugKotlin :plugin:yuketang:compileDebugKotlin
.\gradlew.bat :app:testDebugUnitTest --offline
```

新增纯函数测试放 `app/src/test/java/com/openschedule/app/`，沿用现有风格（参考 `CodeReviewRegressionTest.kt`）：
- `describeWebError` 三类映射；
- handoff URL 判定（`about:blank`、`weixin://` 不接管，`https://` 接管）；
- `shouldReloadForTgc(currentUrl, newTgc, lastInjected)`：空 TGC 不注入、同值不重注入、仅 `/cas/login` 才 reload。

yuketang 模块目前无测试目录，只编译。

---

## 5. 分支操作（本机 git 缺 https 助手，走 SSH 地址，不改配置、不装软件）

```
cd D:\work\xiaou            # 当前 feat/games-platform @ a9e88c5，工作区干净
git fetch git@github.com:yangzhisheng594-ux/xiaou.git review/glm54-yuketang-campus-webview:review/glm54-yuketang-campus-webview
git checkout review/glm54-yuketang-campus-webview    # 应为 8c87365
# 修改 → §4 编译单测 → 只 add 上述文件
git commit -m "fix(review): 校园浏览器改独立 Activity 修复闪屏；网页错误诊断与 handoff 修复；雨课堂登录诊断加固"
git push git@github.com:yangzhisheng594-ux/xiaou.git review/glm54-yuketang-campus-webview
```

禁止：发 Release、改 `update.json`、改版本号、动设置页 / 助手 / 更新面板 / 小游戏 / `MainActivity.kt`、新增第三方依赖、放开 SSL 校验。

---

## 6. 验证状态（执行完如实填写，没验证就写"未验证"）

| 项 | 状态 |
|---|---|
| `:app` / `:plugin:yuketang` 编译 | 待 DeepSeek |
| `:app:testDebugUnitTest --offline` | 待 DeepSeek |
| P0：三入口不闪屏；返回键先网页后退再关闭；连续开关 5 次无残留；深浅色首帧 | 真机，待用户 |
| P1：排查矩阵三入口 × 两网络 × 夸克对照 | 真机，待用户 |
| P2：扫码全流程 | 真机，待用户 |
| 本方案 | 仅代码审读 + SSH 分支连通性验证，未编译、未真机 |
