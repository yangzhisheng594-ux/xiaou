# 交接卡：小U Personal Agent 等待态重做

- 任务名：`agent/assistant-run-card`
- 分支 / worktree：`agent/assistant-run-card` @ `D:\work\xiaou-assistant-card`
- 对应版本：`0.1.0-alpha94`（versionCode `131`）
- 状态：已完成
- 日期与窗口：`2027-01-01`

## 1. 现象

用户手机截图：小U 助手对话里只有一条 Material 进度线和灰色“正在处理…”，没有步骤、计时、停止入口，等待确认/回答/接手时也仍显示“正在处理”，不像 Personal Agent。

## 2. 已确认事实

- 旧 UI 在 `AssistantUi.kt` 只用了 `LinearProgressIndicator` + `liveText`，没有读取 Mika 的 `run.activities`，也没有调用已有的取消接口。
- 参考 MIKA 的 `DeskTaskCard` / `deskActionSteps`（状态点、步骤时间线、计时、停止、橙色等待态）与岱宗盒子 `PidaiOrb` 的旋转弧/呼吸光；小豆、小元、Muse 为 Personal Agent 交互原则参考（闭源，不抄界面）。
- 改动：
  - `core/agent/.../AgentInteraction.kt`：`AgentProgress` 增加 `steps` 字段
  - `adapter/mika/.../MikaAssistant.kt`：透传步骤
  - `mika-app/.../XiaouAgentBridge.kt`：用 `deskActionSteps(run.activities)` 生成中文步骤
  - `app/.../AssistantState.kt`：记录步骤、开始时间、可停止状态；新增 `cancel()`；取消记为“已停止。”；完成后生成“已完成 · N 步 · 用时 X 秒”
  - `app/.../AssistantUi.kt`：新增 `AgentRunCard`、`AgentStatusDot`、`AgentStepRow`、`AgentAvatarHalo`、`AgentDoneRow`，替换旧进度线
  - `app/src/test/.../AssistantRunCardTest.kt`：计时与完成摘要格式单测
- 验收输出：
  - `.\gradlew.bat :app:compileDebugKotlin` → BUILD SUCCESSFUL
  - `.\gradlew.bat :app:testDebugUnitTest` → BUILD SUCCESSFUL
  - `.\gradlew.bat :app:assembleRelease` → BUILD SUCCESSFUL
  - 签名后的 APK 已安装到一加 13（wireless adb 192.168.1.100:39229），版本显示 `0.1.0-alpha94`（versionCode 131）

## 3. 待验证假设

- 真机上完整执行一轮工具任务后，步骤是否足够细、颜色与截断是否符合预期，待用户实测反馈。

## 4. 验收标准

1. 执行中：任务卡显示状态点、当前动作、计时、“停止”按钮；有步骤时显示最近 4 步。
2. 等待确认/回答/接手：卡片切橙色，标题为对应等待文案。
3. 点“停止”：本轮取消，对话出现“已停止。”。
4. 完成后：出现“已完成 · N 步 · 用时 X 秒”。

## 5. 禁止改动范围

未动课表、学堂、我的三栏结构、设计主色与 Logo；未改 Mika 引擎、其他窗口版本与看板文件。

## 6. 变更与遗留

- 提交号 / 改动摘要：见本分支最新提交（`feat(assistant): 重做 Personal Agent 等待态为任务卡 (alpha94)`）。
- 已知未覆盖项 / 下一步：真机实测后如需微调步骤密度或等待文案，再迭代。
