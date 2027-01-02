# 数据安全与权限风险清单

| 项 | 现状 | 风险 | 处置 / 建议 |
|---|---|---|---|
| 雨课堂 Session | `YktSessionStore` 持加密偏好持久化 sessionid/totpSecret（旧密钥仅用于本地 `tryTotpSecret` 尝试） | 设备被 root/备份导出可读；旧 TOTP secret 长期留存 | 仅存本机加密偏好；登出/过期清 pending；建议后续把旧 totpSecret 改为仅在用户明确同意后保留 |
| TOTP 动态码 | 6 位码只在内存输入调 `totp/verify` | 无 | 不打日志；`verifyTotp` 校验 `\d{6}`；不自动绑定 `totp/bind` |
| CAS TGC | `CampusAccountStore` 用 `securePreferences` 存储学号/密码/TGC；`casSsoUrl` 用 RSA 加密密码提交 | 密码用于自动登录，属于高风险凭据；TGC 无过期时间判断 | 密码/ TGC 只存加密偏好；诊断报告输出前 `sanitizeDiagnosticUrl`+`buildDiagnosticReport` 不带 Cookie/TGC；建议后续记录 TGC 签发时间到期重登 |
| WebView 密码自动填充 | `CampusBrowser` 在 CAS 登录页用账密 autofill | JS 注入面 | 仅对 `isCasLoginUrl` 且站点匹配时注入；不开启 `addJavascriptInterface` 给不可信页面 |
| 诊断日志 | `CampusDiagnosticRepository` 每项输出 DNS/HTTPS/状态/耗时/错误码/脱敏 URL | 低 | `reportLeaksSecrets` 单测保护；禁止复制报告时带 query/fragment/userinfo |
| AI API Key | `AiCredentialStore` 存 `EncryptedSharedPreferences`；`validateAiGatewayConfig` 强制 HTTPS；`redactAiSecrets` 脱敏 | 请求发往用户自配第三方，数据出境/出校 | 设置页只显示 `maskAiKey` 尾 4 位；Key 不进 APK/Git/日志；后端平台 Key 只走环境变量 |
| AI 请求内容 | 课件/转写片段会发给用户配置的模型服务 | 隐私 | 仅用户主动触发；`AiTempFileManager` 24h 清临时文件；不上传密码/TGC/Session |
| 公告采集 | `NoticeSourceAdapter` 仅 GET 公开页面，不跟随重定向、不携带 Cookie，2MB 上限 | 低 | 仅公开官网；失败隔离返回 `Failure` |
| SQLite 公告库 | `xiaou_notices.db` 存标题/链接/摘要/分类 | 低 | 仅本地；标记已读/已通知状态不含敏感信息 |
| 权限 | 新增 `CampusDiagnosticActivity` exported=false，不申请新权限 | 低 | `allowBackup` 等既有配置未改；建议后续审查备份策略避免加密偏好随云备份 |
| 未提交改动 | alpha106 版本号改动保留未提交 | 误提交/丢失 | 未获用户确认不 commit/push；禁止 reset/clean |
