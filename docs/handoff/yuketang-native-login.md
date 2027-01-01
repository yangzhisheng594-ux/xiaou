# 长江雨课堂原生扫码登录与只读补齐（alpha102）

## 本轮落地
- 新增 `YuketangQrLoginActivity`：原生扫码页，显示二维码、等待状态、错误提示、刷新与「网页登录（备用）」。
- 登录链路改为网页版实测可用的 `/api/v3/user/login/app-web-pre-info` + `/api/v3/user/login/app-web-login` 长轮询；`requestQr` 用 zxing 渲染 `qrContent`，`pollLogin` 从响应 `Set-Cookie` 取 `sessionid` 并统一由 `verifyNewSession` 验证。
- `YktLoginPoller` 解析 app-web-login token 的 JWT `exp`；pending token/二维码跨进程恢复沿用 `savePending`。
- WebView 登录降级为备用 `YuketangWebLoginActivity`：UA 与 API 统一为桌面 UA；微信开放平台/腾讯验证码/雨课堂域名页内放行。
- `YktSessionStore`：`sessionid` 改为 Android Keystore AES/GCM 加密存储，旧明文自动迁移并删除。
- `YuketangApi`：新增 `live()`（`/api/v3/classroom/on-lesson-upcoming-exam`），课程列表顶部展示「正在上课」横幅。
- 新增 `YuketangDownloader`：课件页图片按顺序合成 PDF，保存到系统「下载/小U/雨课堂课件」；课件页右上角「下载 PDF」。
- `RemoteImage` UA 与 API 统一，避免图片接口按 UA 拒绝。
- `AppShell` 未登录点长江雨课堂直接拉起原生扫码页。

## 验证
- `:app:testSheetDebugUnitTest`、`:app:assembleSheetRelease`、`:app:assemblePocketRelease` 通过。
- 真机（一加 13 PJZ110）安装 alpha102 两版，versionCode 139。
- 真机打开扫码页：二维码正常渲染，尺寸与排版正常；`YuketangApi` 日志 `app-web 二维码已生成 tokenLen=187 bytes=73573`。扫码后微信出现「雨课堂 · 授权该账号在其他端登录」页，说明二维码内容正确。
- 未完成真机确认授权后的完整回调（需用户本人微信点授权）。

## 后续（方案中尚未实现）
- 第 2 期：课件页文本/OCR、作业题面、原件下载、下载落 CourseFiles。
- 第 3 期：课堂录音分段、转写时间戳、时间线对齐、AI 回放版。
- 第 4 期：课表 `yktClassroomId` 绑定、公告/作业待办聚合、深链跳转。
- 第 5/6 期：实时跟课高亮、图书馆到期/一卡通等评估项。
