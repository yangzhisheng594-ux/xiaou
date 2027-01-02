# alpha120 · 校园助手体检调优

- 任务名：`agent/alpha120-agent-tune`
- 分支 / worktree：`agent/alpha120-agent-tune` @ `D:\work\xiaou-agent-tune`
- 对应版本：`0.1.0-alpha120`（versionCode `157`）
- 状态：已完成
- 日期与窗口：2027-01-02

## 1. 现象

用户反馈“帮我把 Agent 给调好吧”。确认对象为小U App 校园助手（Personal Agent），范围是全面体检并调好：模型配置、Mika 链路、提示词/人设、工具调用，能修的直接修好并装到手机。

## 2. 已确认事实

- 纯文本/语音聊天走 Mika 前台 `textDeskBrain → DeskLine.reply`；带图问答走 `AssistantApi.reply`，两条链路的人设、偏好、系统规则不一致。
- `XiaouPersona` 原先自建 `files/persona/personas.json`，而 Mika 前台/任务读的是 `MikaApp.personas`（`files/settings/personas.json`）。因此用户在小U「回复风格」里选的人设在文本聊天、语音里完全不生效，只有图片问答生效；默认人设也没有被设为在用。
- 文本/语音路径没有带华农小U 的身份、日期、来源与待核实要求；「记忆管理」的偏好只在图片问答拼进 prompt，`sharePrefs` 开关对文本/语音无效。
- `XiaouAgentBridge.configureModel` 只看 baseUrl 是否含 `anthropic.com` / `generativelanguage.googleapis.com` 来选适配器；用户选 Claude/Gemini 但用自定义中转地址时会错选 OpenAI 兼容协议，文本聊天失败而图片问答正常。
- 「清空对话」和更换模型配置只清了本地历史与 `contextSince`，没有重置 Mika 的固定对话 `KEY_CONVERSATION`；旧对话仍会作为上下文带给模型。
- 自动验证：`python scripts/verify_android.py` 通过，`Unit tests: 298 tests / 0 failures / 0 errors / 3 skipped`，lint `0 errors`；新增 `:mika-app:testDebugUnitTest --tests com.wangzan101.mika.XiaouAgentBridgeTest` 通过。

## 3. 待验证假设

- 无（真机已实测）：alpha120 安装到一加13后打开悬浮助手，当前配置为 OpenAI 兼容地址 + `Qwen4-35B-A3B-Uncensored`；发送“你知道我是谁吗？”在 2:37 后成功返回，回答带小U 校园助手身份、`来源：小U App 内部信息，今天 2027-01-02 实时读取`、课表/78 条资料/雨课堂课件信息，说明文本前台的规则、上下文与模型链路均已通。
- 真机同时观察到前一轮 `你现在能回复我消息吗？` 曾报“连接模型服务失败，重试后仍然不通。请检查网络和 Base URL。”，随后同一配置成功；同时刻 PC 探测该 OpenAI 兼容地址的 `/models` 返回 401（服务可达），判断是上游模型服务/网络波动，非小U App 代码问题。

## 4. 验收标准

1. 在「回复风格」选择任一人设后，纯文本提问的模型请求带上同一份人格层；旧版 `/persona/personas.json` 首次升级自动迁移到 `/settings/personas.json`。— `XiaouPersona` 已改为直接委托 `MikaApp.personas`，`OpenScheduleApp.onCreate` 先调用 `XiaouPersona.migrateLegacy`。
2. 文本/语音前台系统提示包含“华中农业大学校园助手小U”、日期、来源与日期标注、无来源待核实、不捏造实时信息。— `XiaouAgentRules.kt` 与 `XiaouAgentBridge.installPromptRules` + `deskPersona` 拼接；`CampusAssistantTest.sharedRulesKeepCampusIdentityAndFactBoundary` 通过。
3. 打开「向当前模型发送最近 10 条偏好」后，文本与图片路径都收到最近 10 条非空偏好；关闭时不发送。— `XiaouAppContext.appendPreferences` 统一注入；`preferenceBlock` 单测通过。
4. 选 Claude/Gemini + 任意自定义 HTTPS 地址时，Mika 主模型使用对应协议。— `configureModel` 新增 `protocol` 参数；`XiaouAgentBridgeTest.explicitProtocolWinsOverCustomBaseUrl` 通过。
5. 「清空对话」与更换模型配置后，下一轮从全新 Mika 对话开始，旧记录被删除。— `resetConversation` + `AssistantState.newContext`。
6. 发版：`:app:assembleSheetRelease :app:assemblePocketRelease` 成功；签名包已安装一加13并核对 `versionCode=157` / `versionName=0.1.0-alpha120-sheet`。

## 5. 禁止改动范围

- 不调用任何生图工具；不改课表、三栏结构、主色、Logo 与设计语言。
- 不改模型设置 UI 布局、工具权限与自动化页面；不改 Mika 原有通用提示词，只在宿主侧追加规则。

## 6. 变更与遗留

- 改动文件：
  - `adapter/mika/.../XiaouPersona.kt`：委托 `MikaApp.personas`，新增旧版人设迁移。
  - `app/.../OpenScheduleApp.kt`：启动时先迁移旧人设文件。
  - `core/agent/.../AgentAssistant.kt`、`adapter/mika/.../XiaouAssistant.kt`、`mika-app/.../XiaouAgentBridge.kt`：新增 `protocol`、`resetConversation`、`installPromptRules`。
  - `mika-app/.../frontdesk/DeskPersonas.kt`：前台人格层拼入宿主规则。
  - `app/.../XiaouAgentRules.kt`（新增）、`app/.../XiaouAppContext.kt`、`app/.../AssistantState.kt`：统一系统规则、偏好注入、对话重置与协议透传。
  - 版本三处 `app/build.gradle.kts`（157 / 0.1.0-alpha120）、`README.md`、`update.json`（sha256 `972dbcd5d898e9e1b66e8aa1b38f5527014bdfaa4515cf88c9692257ad8dc846`，size 33581283）与 `CHANGELOG.md`。
  - 测试：`app/src/test/.../CampusAssistantTest.kt`、`mika-app/src/test/.../XiaouAgentBridgeTest.kt`。
- 已知未覆盖项：人设切换（学长/极简/直白）与「清空对话」的真机逐项点击未复测，已有单元测试与代码路径验证；模型服务偶发连接失败属上游 AI 网关波动；`Qwen4-35B-A3B-Uncensored` 单轮约 2 分 37 秒，速度取决于上游模型服务。
