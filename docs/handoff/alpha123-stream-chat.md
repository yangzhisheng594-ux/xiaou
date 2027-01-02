# alpha123 · 对话流式气泡 + 悬浮窗同步起键盘

日期：2027-01-02

## 问题定位

1. **思考时像弹出状态卡，输入法被压下去**
   - `Chat` / `PocketChatCard` 在 `s.busy` 时把独立 `AgentRunCard` 塞在输入框上方；
   - `AgentComposer` 的 `BasicTextField` 在 `s.busy` 时 `enabled = false`，输入框失焦导致 ColorOS 收起输入法；
   - `send()` 轮询 500ms，且只把 `engine.progress().text` 当成一行状态摘要，`XiaouAgentBridge` 里 `DeskTurnSink.said` 的累计原文 `live.streaming` 没有透传到 UI；用户消息要等整轮结束才写入 `lines`。
2. **点悬浮窗展开不连贯、键盘慢半拍**
   - `AssistantPanelHost` 等 `open` / `level` 两个弹簧都落地（`landed = true`）后才把 `autoFocus` 交给 `Chat`；
   - `Chat` 聚焦后 `showKeyboardReliably` 再逐次重试；小窗形态 `PocketChatCard` 还有固定 `delay(180)`，发送和停止后主动 `keyboard?.hide()`；
   - `level` 从 0 动画到 1 时 `contentHeight` 每帧变化，内容随展开逐帧重排。

## 改动

- `core/agent/AgentInteraction.kt`：`AgentProgress` 增加 `streaming`（前台累计回答原文）。
- `mika-app/.../XiaouAgentBridge.kt`：`progress()` 把 `live.streaming` 透传到 `XiaouProgress.streaming`。
- `adapter/mika/.../XiaouAssistant.kt`、`XiaouMarkdown.kt`：透传 `streaming`，Markdown 渲染支持 `streaming = true`。
- `AssistantState.kt`：新增 `pendingUser` 与 `liveReply`；发送即清空输入并把用户消息挂到对话流；80ms 轮询（空闲 150 次≈12s 判超时）更新 `liveReply`；`save()` / `finishRun()` 清掉临时状态；失败时把原文与图片放回输入框方便重试。
- `AssistantUi.kt`：
  - 新增 `AgentLiveBubble`（Mika 式对话流助手气泡）：未开口时三个起伏小点 + 「在想」；收到原文后按 Markdown 流式渲染，任务步骤只留一行轻提示，停止按钮收进标题行；
  - `Chat` / `PocketChatCard` 从消息列表移除独立 `AgentRunCard`，改为列表末尾 `pending-user` 与 `live-assistant` 两项并自动滚到底；
  - 输入框在思考期间保持 `enabled`，点输入区仍可唤起键盘；发送/停止不再主动 `keyboard?.hide()`；
  - 去掉 `PocketChatCard` 的 180ms 聚焦延迟，面板与小窗聚焦后同帧竞态再补一次 `requestFocus`。
- `AssistantPanel.kt`：
  - 打开弹层直接 `level.snapTo(1f)`，只让外框 `open` 从底栏长出来，内容不再逐帧重排；
  - `autoFocus` 不再等待 `landed`，面板一开始展开就聚焦并唤起键盘；内容透明度提前到 `open > 0.10` 可见。

## 验证

- `:app:compileSheetReleaseKotlin` 编译通过；`:app:assembleSheetRelease :app:assemblePocketRelease` 构建成功；
- 版本号 `0.1.0-alpha123`（versionCode 160）；
- 主包 `D:\work\xiaou-0.1.0-alpha123.apk` 已安装一加13（`0.1.0-alpha123-sheet`，versionCode 160，设备内 `base.apk` SHA-256 一致），冷启动停留在 `MainActivity`。
