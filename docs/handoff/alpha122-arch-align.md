# alpha122 · 按架构图补齐语音入口（Mika 口语前台）

日期：2027-01-02

## 架构核对（Transformer 式五层图）

- 用户入口：悬浮小人偶 / 全屏助手 / 语音通话 / 图片问答
- 小U App 外壳：`AssistantState` → `AssistantUi` → `AgentMessageBody` → `XiaouMarkdownText`
- 桥接层：`XiaouAssistant` → `XiaouAgentBridge`（`textDeskBrain` / `DeskTurnSink`）；`XiaouAppContext` 按问题按需注入课表/通知/资料库/课件；`XiaouAgentRules` 仅图片问答使用
- Mika 引擎：`DeskPrompt`（`front_desk.md` + `front_desk_text.md` + 人格层）、`LlmBrain`（最近 40 条历史 + 背景 note）、`TaskService`（identity + principles + capabilities + tools + feedback + roles）、`ConversationStore` / `PersonaStore` / `Memory`
- 模型：OpenAI 兼容接口（用户配置 `Qwen4-35B-A3B-Uncensored`）

结论：五层主体在 alpha121 已落地；本次核对发现语音入口仍以 `spoken = false` 走文本前台，与 Mika 语音通话不一致。

## 本次改动

- `mika-app/.../frontdesk/TextDesk.kt`：`textDeskBrain` 增加 `spoken: Boolean = false`，传给 `DeskPrompt.user(spoken = ...)`
- `mika-app/.../XiaouAgentBridge.kt`：`send(..., spoken: Boolean = false)` 透传
- `core/agent/.../AgentAssistant.kt`：接口 `send` 增加 `spoken` 默认参数
- `adapter/mika/.../XiaouAssistant.kt`：实现透传
- `app/.../AssistantState.kt`：`voiceTurn` 调 `engine.send(..., spoken = true)`；文本聊天仍 `spoken = false`；图片问答支路不变

## 验证

- `python scripts/verify_android.py`：单测 299 通过（0 失败，跳过 3），lint 0 errors
- `:app:assembleSheetRelease :app:assemblePocketRelease` 构建成功
- APK：
  - `D:\work\xiaou-0.1.0-alpha122.apk`，33585379 bytes，SHA-256 `682a5597f583b8718e30f0f9929225394b7331c503bfe99047de93639bca787c`
  - `D:\work\xiaou-0.1.0-alpha122-pocket.apk`，33593571 bytes，SHA-256 `09587cbd6fde1b33df83c2718c864c25bb480f3a651719256ffb258e38d67246`
- 构建输出放在 `E:\xiaou-build\alpha122`（D 盘空间不足，未占 C 盘）
