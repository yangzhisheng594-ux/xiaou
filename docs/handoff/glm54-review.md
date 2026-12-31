# GLM5.4 评审交接：长江雨课堂 / 校园网站打不开 / 网页闪屏

- 交接日期：2026-12-31
- 评审分支：`review/glm54-yuketang-campus-webview`（从 `feat/games-platform` 拉出，已包含 alpha69 全部代码）
- 基线版本：`0.1.0-alpha69`（versionCode 104），本地提交 `a9e88c5`
- GitHub Issues 已关闭，所以用这个专用分支 + 本文档作为唯一交接入口。
- 目标：请 GLM5.4 先评审架构，再在**本分支**直接改；只提交代码与验证记录，不要发 Release、不要改 `update.json`、不要动无关页面。

> 说明：以下“事实”均有代码或命令输出依据；“待验证/假设”请评审时先确认，不要直接当结论。

---

## 0. 三个问题的优先级建议

1. **P0 网页一直闪屏**：最可能是架构问题——WebView 仍被包在 `liquidBackdropSource` 的 RenderNode 录制子树里（详见 §3）。优先改成独立窗口/Activity 承载 WebView。
2. **P1 校园网站打不开（教评/门户/校园卡）**：先把“网络/VPN 不可达”和“WebView 内加载失败”拆开定位，再修 CAS/TGC 与 WebView 配置（详见 §2）。
3. **P2 长江雨课堂扫码登录卡住**：alpha69 已按官方网页版协议重写为单条 180 秒长轮询 + `/pc/web_login` 换 sessionid + `basic-info` 校验；需真机扫码复测，若仍失败按 §1.4 的排查点继续。

---

## 1. 长江雨课堂扫码登录一直「正在确认登录结果…」

### 1.1 用户现象
- 点「保存二维码并打开微信」→ 相册选图扫码 → 微信授权 → 返回小U → 点「我已扫码确认，刷新登录状态」。
- 旧版（alpha68 及以前）始终不跳课程页，一直显示「正在确认登录结果…」。

### 1.2 已确认的官方协议（来源：`changjiang.yuketang.cn/web` 实际加载的 `https://fe-static-yuketang.yuketang.cn/fe/static/vue/2.2.690/login.js`）
1. `GET https://changjiang.yuketang.cn/api/v3/user/login/app-web-pre-info` → `{code:0,data:{qrContent,token}}`；token 是 JWT，`exp-iat=300s`，二维码约 5 分钟有效。
2. `POST /api/v3/user/login/app-web-login`，JSON `{token}`，axios `timeout=180000`：**一条连接最长挂 180 秒**，不是 35 秒；扫码确认后返回 `{code:0,data:{UserID,Auth}}`（官方页面只读 `data.UserID/user_id` 与 `data.Auth/auth`；50201/50202 是额外验证/绑定流程，官方会进 `verify/bind` 流程）。
3. 官方拿到 `UserID/Auth` 后，用 jQuery `$.ajax` **表单 urlencoded** `POST /pc/web_login`（`data: {UserID, Auth}`，`dataType:'text'`），成功判断 `JSON.parse(response).success`；浏览器在此时拿到 `sessionid` Cookie，然后刷新页面。
4. 官方成功后不会把 `/app-web-login` 返回的 Cookie 当最终登录态（OneTHU 的测试实现则直接依赖 `/app-web-login` 的 `Set-Cookie: sessionid`，说明不同区域/版本可能两种都出现）。

### 1.3 旧版为什么卡住（alpha69 已改）
- 旧 `runLoop` 每 35 秒主动断线重连；回前台/点刷新时 `recheck` 又并发开一条 15 秒探测连接。同一 token 两条连接抢一次性确认结果；旧连接被系统掐断还会丢确认。
- `pollLogin` 把所有异常 catch 成 `null` 当“超时”重试；`/pc/web_login` 换 session 失败（如网络错误、响应解析异常）也被吞掉，页面永远停在等待。
- 取消协程时底层 OkHttp socket 不会立刻关闭，旧连接继续挂着，仍可能抢走确认结果。

### 1.4 alpha69 当前实现（请评审）
- `plugin/yuketang/src/main/java/com/openschedule/yuketang/YuketangApi.kt`
  - `requestQr` L252：`GET app-web-pre-info`，解析 `qrContent/token`。
  - `pollLogin` L277：单条 `POST app-web-login`，`waitMs=min(剩余有效期,180s)`，`readTimeout=waitMs+10s`、`callTimeout=waitMs+15s`；协程取消时 `invokeOnCompletion { call.cancel() }`（L293）立刻关 socket。
  - 成功判定：优先 `Set-Cookie sessionid`（`sessionIdFromCookies` 遍历 `priorResponse` 链）；否则取 `data.UserID/user_id/userId` + `data.Auth/auth` → `exchangeWebLogin`（L193：表单 POST `/pc/web_login`，跟随重定向，取 Set-Cookie 或 body sessionid）→ `verifyNewSession`（L238：调 `verify` L353 `/api/v3/user/basic-info`，401 判定会话无效并抛 YktException 提示用户）。
  - 业务码：50400→过期；50000/50080→额外验证，提示改用账号密码；50201/50202 尚未按官方 TOTP verify/bind 流程处理（目前会落到 `message(body)` 或默认“二维码已过期”）。
- `YuketangLoginPoller.kt`
  - `start` L56：同一 token 单飞；只保留一个 `job`。
  - `tokenExpireAt` L46：解 JWT `exp`，限制在 `now+3s..now+300s`，兜底 295s。
  - `runLoop` L73：同一 token 一条连接等满 180 秒；纯网络超时/断线返回 null 后 `delay(250)` 立刻用同 token 重连，直到 JWT 到期；拿到确认后 `completeSuccess` 保存 session（`commit`）并清 pending。
  - `recheck` L147：`force=false`（回前台）不动活着的原连接；`force=true`（用户点刷新）先 cancel 旧 job 再重建唯一连接。
- `YuketangScreen.kt`
  - `LoginPane` L130：ON_RESUME 若 store 已登录直接 `onLogged()`；否则用 `pendingLogin` 的 token `recheck(force=false)`，不再并发探测；状态文案「已回到小U，正在确认微信授权… / 正在确认登录结果…」。
  - `savePending(region, token, qrContent)` L227：同时持久化二维码原文，进程被回收回来后仍显示原二维码。
  - 点「我已扫码确认，刷新登录状态」L281：`recheck(force=true)`；8 秒后仍未成功提示「暂未确认到登录结果：请确认微信端已显示授权成功，再点一次刷新」（L286）。
- `YuketangApi.kt` `YktSessionStore`（L75-118）：`savePending` 新增 `pending_qr`，`pendingLogin` 有效期 290 秒；`clear()`/`clearPending()` 已清 `pending_qr`。

### 1.5 alpha69 验证状态与剩余排查点
- 已验证：`:app:compileDebugKotlin` 成功；`:app:testDebugUnitTest --offline` BUILD SUCCESSFUL；Release APK `0.1.0-alpha69` 已构建、签名、上传 GitHub Release，资产 SHA-256 与 `update.json` 一致（`40b681ce…`）。
- **未验证**：没有在真机上用真实微信扫码跑通全程（不能替用户扫）。请 GLM 先看用户复测结果或真机 logcat/抓包，再决定是否改协议。
- 若仍卡住，优先确认：
  1. 微信端最后是“授权成功”还是“二维码失效/需要验证”；`app-web-login` 真实 HTTP 状态、响应 JSON（是否 50201/50202 或 data 字段名不同）、`Set-Cookie` 名称/路径/值。
  2. `/pc/web_login` 真实响应：状态码、是否 302、`Set-Cookie` 在 302 还是 200、body 是否 `{success:true}`；目前 `exchangeWebLogin` 只认 `sessionid` Cookie 或 body `sessionid`，不认裸 `success:true`（官方 jQuery 只看 success，Cookie 由浏览器自动存）。
  3. `/api/v3/user/basic-info` 的字段是否与 `verify` 期望一致（目前读 `data.user_id/userId/UserID`、`data.name/nickname/user_name`）。
  4. 切微信期间进程是否被杀：`pending_at` 290s 过期、JWT exp 校验、回前台是否 recheck 了。
  5. 若服务端确认只投递一次且连接已死：是否需要改成官方同款内嵌 WebView 网页版扫码兜底（目前 `YktWebLoginPane` 是账号密码网页登录，见 `YuketangScreen.kt` L315+）。

---

## 2. 校园网站打不开（教评 / 门户 / 校园卡）

### 2.1 入口与 URL（事实）
- `CampusHome.kt` L61-63：
  - 评教/学习中心 `STUDY_URL = https://jyjx.hzau.edu.cn/personal-center`
  - 门户 `PORTAL_URL = https://portal-paas.hzau.edu.cn/main.html`
  - 校园卡 `CARD_URL = https://ykt.hzau.edu.cn/`
- `AppShell.kt` L609-612：`evaluate` → `openExternal(graph.hotUpdates.link("evaluate", STUDY_URL))`；`portal` → `PORTAL_URL`；`card` → `CARD_URL`。注意 `hotUpdates.link` 可以被热更新配置覆盖 URL，需排查实际下发的链接。
- `openExternal` L574-586：华农域名 http/https 走 `CardZoomOrigins.discardPending()` + `browserUrl = url`（应用内 `CampusBrowser` 覆盖层）；非华农域名先 `openSchoolUrl`（优先夸克），失败才走 `browserUrl`。

### 2.2 开发机联网探测（2026-12-31，仅代表当前开发网络，不是用户手机网络）
- `jyjx.hzau.edu.cn/personal-center`：200，最终落到 `https://cas-paas.hzau.edu.cn/cas/login?service=...`。
- `portal-paas.hzau.edu.cn/main.html`：200，无重定向。
- `ykt.hzau.edu.cn/`：curl 12 秒超时，无响应。
- 结论假设：**三个入口不是同一种失败**。校园卡可能是校外网络/aTrust 不可达；评教是 CAS 跳转链路；门户是直接加载。需用户真机分别复测并告知各自现象（白屏/转圈/报错文案/自动跳浏览器）。

### 2.3 当前加载链路（事实）
- `AppShell.kt` L1139-1160：`browserUrl?.let { ... CampusBrowser(start, close, autofillUsername, autofillPassword, casTgc, onCasTgc, onNeedTgc = ensureCasTgc) }`。
- `CampusBrowser.kt`：
  - 初始立即 `loadUrl(reloadUrl ?: start)`（L296），不再等 CAS；后台 `LaunchedEffect(Unit)`（L53-68）并行调 `onNeedTgc()`，拿到 TGC 后 `cookieSeed = tgc` 并 `onCasTgc` 持久化。
  - `LaunchedEffect(cookieSeed)`（L73-79）：注入 `cas-paas.hzau.edu.cn` 的 `TGC` Cookie（先清 `Path=/` 和 `/cas/` 的旧值，再写 `Path=/cas`，`flush()`）；**仅当当前 URL 含 `/cas/login` 时 `v.reload()`**。
  - `onPageFinished`（L195-216）：flush cookie、读 `CAS_COOKIE_URL` 的 TGC 回写 `cookieSeed`；desktopMode 时注入 1280 viewport；若是 `hzau.edu.cn` 且 path 含 `/cas/login`，用保存的学号密码执行 `campusAutofillScript`（原生 value setter + input/change；调用 `window._passwordLogin()` 或点击登录按钮，最多重试 40 次）。
  - 错误处理：主框架网络错误/HTTP 错误/SSL 错误都显示系统 AlertDialog（L308-335）；`onRenderProcessGone`（L217-226）会 `generation++` 新建 WebView 并恢复 URL；`onCreateWindow`（L241-276）把 target=_blank/window.open 的 URL 接回当前 WebView。
  - 浏览器页面底部固定 `.padding(bottom = 84.dp)`（L134），但 `AppShell.kt` 在 `browserUrl != null` 时 `atRootPage=false`（L876-884），底栏本应隐藏，这个 84dp 留白属于旧布局残留。
- `CampusAccountStore.kt` L380-420：`ensureCasTgc()` 有全局 `casTgcLock`，有缓存直接返回（不校验缓存是否过期）；没有 TGC 才用学号密码 `loginCasByPassword`（单次 5 秒超时，CAS GET/POST 最多 10 跳，`finalUrl` 仍含 `/cas/login` 则失败，取 `cas-paas.hzau.edu.cn` 的 `TGC`）。可能二次验证失败时返回空串，无提示。
- `CampusBrowser.kt` L338-362：CAS Cookie URL 写死 `https://cas-paas.hzau.edu.cn/cas/`，TGC 写 `Path=/cas`。不同子系统若要求 `Path=/` 或域名不同，可能反复跳登录。

### 2.4 需要 GLM 排查的方向（假设，先验证再改）
1. 真机分别打开三个入口，记录最终 URL、Dialog 文案、是否弹系统浏览器、是否 VPN/aTrust 环境；先用夸克/系统浏览器对照，区分网络不可达 vs WebView 问题。
2. 若是 CAS 登录循环：检查 `TGC` 是否被写到正确域名/路径（`CookieManager.setCookie` 对 `https://cas-paas.hzau.edu.cn/cas/` + `Path=/cas`；`getCookie` 读取是否为空）；`injectCasCookie` 先删后写且 `flush` 可能产生竞态；`onPageFinished` 回写 `cookieSeed` 是否触发重复刷新。
3. 若是 WebView 白屏/打不开：检查是否被 §3 的 RenderNode 录制影响、是否 `onReceivedSslError`、是否 mixed content、是否 `hotUpdates.link` 下发了异常 URL、是否 `ensureCasTgc` 锁住或耗尽重试。
4. 门户/教务有大量 `target=_blank`/iframe，确认 `onCreateWindow` handoff 和 `shouldOverrideUrlLoading` 没把正常的 `about:blank`/自定义 scheme 拦截坏；不要用全局放开 `http` 明文的方式偷懒（当前 Manifest 是否允许 cleartext 需核对）。

---

## 3. 进入网页后一直闪屏（架构重点）

### 3.1 关键事实（最可能根因）
- `AppShell.kt` L994-999：整个应用内容根 Box 挂了 `.liquidBackdropSource(liquidBackdrop)`，随后 L1017 建 `Scaffold`，L1036 建内容 Box，L1043 放 `CardZoomHost`，L1141 放 `browserUrl` 的 `CampusBrowser` 覆盖层。
- 也就是 alpha68 只把 `CampusBrowser` 移出了 `CardZoomHost`，**没有移出 `.liquidBackdropSource` 的子树**。L1164 注释声称“背景采样层只包页面内容”，但浏览器实际仍在里面，注释与代码不一致。
- `core/ui/src/main/java/com/openschedule/core/ui/LiquidGlassBackdrop.kt` L109-156：`LiquidBackdropSourceNode.draw()` 每次绘制都会把子树**底部 280dp 条带**通过 `Canvas(recording)` 录进系统 `RenderNode`（`scope.drawContent()`），然后再 `drawContent()` 正常画到窗口。`CampusBrowser` 的 WebView 占满页面，底部 280dp 条带必然包含真实 `AndroidView(WebView)`。
- Android `WebView` 是真实原生 View + 自己的硬件层/Surface，被 Compose `DrawModifier` 录进外部 `RenderNode` 属于高风险组合，常见现象就是整页反复闪白/黑/重绘闪烁。**这是“移出 CardZoomHost 后仍一直闪”的头号架构嫌疑**。需要在真机验证：临时让浏览器不挂 backdrop source（或移到独立 Window）后闪屏是否消失。

### 3.2 次要嫌疑（同样要查）
- `CampusBrowser.kt` L152：`key(generation) { AndroidView(...) }`，`onRenderProcessGone` L224 每次 `generation++` 重建 WebView；如果渲染进程反复崩溃会形成“重建 → 再崩 → 再重建”的闪屏循环。需要 logcat 看 `onRenderProcessGone` 是否反复触发，并给重建次数上限/错误提示。
- `cookieSeed` 与 `LaunchedEffect(cookieSeed)`（L73-79）+ `onPageFinished`（L199-203）回写 `cookieSeed`：若 `/cas/login` 页反复 onPageFinished，可能多次 `injectCasCookie`+`reload()`；且 `onNeedTgc` 后台完成后也可能 reload。应合并成一次性、带 guard 的 “TGC ready → 如仍在 CAS 登录页则注入并刷新一次”。
- 旧 `WebView` `onRelease` 销毁与 `key(generation)` 重建是否成对、`web` 引用是否及时清理；`loadUrl` 是否被重复调用。
- Compose `AndroidView` 外层 `Column`/`Box` 的重组不要影响 WebView 节点；检查是否有状态变化导致整个浏览器子树重组/重挂。

### 3.3 建议架构方案（供 GLM5.4 评审，不要在未验证前直接大改）
- **首选：把校园浏览器从主 Compose 页面树里彻底拿出去**。
  - 方案 A：`CampusBrowser` 用独立全屏 `Dialog`/`DialogWindow`（`DialogProperties(usePlatformDefaultWidth=false, decorFitsSystemWindows=false)`），或直接用 `WindowManager` 新窗口；Dialog 拥有独立 window，不受主页面 `liquidBackdropSource`/`Scaffold`/`CardZoomHost` 的 RenderNode 影响；保留 `AppShell` 的 `browserUrl` 状态即可。
  - 方案 B：新建 `CampusBrowserActivity`（独立 Activity，继承现有 App 主题，处理 edge-to-edge/返回键/FileChooser/下载），最隔离、最稳，但改动稍大。
  - 方案 C（保留 Compose 内嵌，最次）：把 `browserUrl` 的渲染节点提升到 `liquidBackdropSource` 外层（例如根 `Box` 的另一个子节点），确保 WebView 不在 RenderNode 录制子树里；若同时隐藏底栏/助手，不需要 backdrop 采样。此方案改动小，但仍在 Compose 树内，要测重组/返回/暗色。
- 如果选 A/B：`CampusBrowser` 里不要再依赖 `FloatingNav` 的 84dp 留白；自己处理状态栏/导航栏 insets；`close()` 只关浏览器窗口，不影响主页面；回退键先 `webView.canGoBack()` 再 close；暗色底用当前主题色，避免首帧白闪。
- TGC 注入状态机建议：启动时**先注入已有 TGC Cookie，再 `loadUrl`**（若当前已有缓存）；后台 `ensureCasTgc()` 拿到新 TGC 时，仅当页面仍在 `/cas/login` 且 `newTgc != lastInjectedTgc` 才注入并 reload 一次；`onPageFinished` 读取到 liveTgc 后只在变化时更新，不再反过来触发 reload 循环；对 `loadUrl/reload` 加去重 guard。`ensureCasTgc` 返回空/失败要有可诊断日志（不要把网络失败静默成空白）。
- 任何改动都必须保留：评教电脑版 1280 viewport、target=_blank handoff、文件选择器、下载、SSL/HTTP 错误 Dialog、`onRenderProcessGone` 恢复（加上限）、暗色主题。

### 3.4 验收标准（§3）
- 从常用功能/学堂入口打开 `https://jyjx.hzau.edu.cn/personal-center`、`https://portal-paas.hzau.edu.cn/main.html`、`https://ykt.hzau.edu.cn/`（在可达网络/开 aTrust 下）不再整页闪屏/白屏；能完成 CAS 登录（自动填或手动）并停在目标页。
- 返回键行为：网页可后退时先后退，不能后退再关闭浏览器；关闭后回到原页面，底栏/滚动位置正常；连续打开-关闭 5 次不残留旧 WebView/不闪。
- 暗色/浅色主题首帧背景都正确；页面在底部滚动到导航栏区域不闪。

---

## 4. 给 GLM5.4 的执行约束（只改点名范围）

- 只改与上述三项相关的文件：`AppShell.kt`、`CampusBrowser.kt`、`LiquidGlassBackdrop.kt`（如确有必要）、`CampusAccountStore.kt`、`plugin/yuketang/**`、必要的 `AndroidManifest.xml`/主题；不要动设置页、助手、更新面板、小游戏、社团等无关代码。
- 先复现/定位根因再改，不要用“加个延时/加个遮罩/把 WebView 透明度改掉”掩盖；改完给“现象 → 根因 → 改动 → 验证命令/结果”的简短记录。
- 不新增第三方依赖（已有 OkHttp/ZXing/Compose/WebView 够用）；不开全局 cleartext；不删除现有安全校验。
- 验证：`gradle :app:compileDebugKotlin`、`:app:testDebugUnitTest --offline`（如能补纯函数测试更好）；需要真机验证的项写清步骤，不要谎称已真机通过。
- 代码只提交到 `review/glm54-yuketang-campus-webview` 分支；完成后回复改了哪些文件、每项问题的验证结果、仍未验证的项。

---

## 5. 修复执行记录（2026-12-31，按 PR #2 修复方案落地）

- 改动文件：新增 `app/src/main/java/com/openschedule/app/CampusBrowserActivity.kt`；修改 `AndroidManifest.xml`、`AppShell.kt`、`CampusBrowser.kt`、`CampusAccountStore.kt`、`YuketangApi.kt`；新增 `app/src/test/java/com/openschedule/app/CampusBrowserRegressionTest.kt`（7 条纯函数测试）。
- 未改：版本号、`update.json`、`MainActivity.kt`、设置页/助手/更新面板/小游戏；未发 Release。

| 项 | 状态 |
|---|---|
| `:app:compileDebugKotlin` / `:plugin:yuketang:compileDebugKotlin` | 通过（`--offline`） |
| `:app:testDebugUnitTest --offline` | 通过（含新增 `CampusBrowserRegressionTest` 7 条） |
| P0：三入口不闪屏；返回键先网页后退再关闭；连续开关 5 次无残留；深浅色首帧 | 真机，待用户 |
| P1：排查矩阵三入口 × 两网络 × 夸克对照 | 真机，待用户 |
| P2：扫码全流程 | 真机，待用户 |
