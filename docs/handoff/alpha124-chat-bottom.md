# alpha124 · 对话列表真正贴底（键盘升起不截断最新回答）

日期：2027-01-03

## 问题定位

- 现象：输入法弹起后，最后一条长回答停在气泡开头、结尾被输入栏/键盘切掉；手动往下滑才看到最后一行（与“已经滚到底”的截图对比）。
- 根因：`Chat` / `PocketChatCard` 的自动滚动用的是 `list.scrollToItem(rowCount - 1)`。它只保证最后一项的**顶部**对齐视口顶部；当最后一条气泡比键盘上方的可视区更高时，滚动停在气泡开头，剩余可滚区间没有走完。
- 另外滚动 effect 只监听 `rowCount / liveReply.length / pendingUser`，没有监听列表自身高度；键盘升起导致可视区变矮时不会重新贴底。

## 改动

- `AssistantUi.kt` 新增 `LazyListState.scrollToBottom(itemCount)`：先按最后一项底边算溢出量，最后一项不可见时才 `scrollToItem(lastIndex)` 并等一帧量高度，再 `scrollBy` 把底边推到视口底部（`scrollBy` 会自然夹在列表最大滚动范围内，保留 contentPadding）。
- `Chat` 与 `PocketChatCard`：
  - `LazyColumn` 加 `onSizeChanged` 记录 `viewportHeight`；
  - 滚动 effect 增加 `viewportHeight` key，并用 `scrollToBottom` 替换 `scrollToItem`；
  - 键盘弹起使列表变矮时自动重新贴底，流式逐字更新时也持续跟底。

## 验证

- `:app:compileSheetReleaseKotlin`、`:app:assembleSheetRelease :app:assemblePocketRelease` 构建通过；
- 版本号 `0.1.0-alpha124`（versionCode 161）；
- 主包 `D:\work\xiaou-0.1.0-alpha124.apk` 已装一加13（`0.1.0-alpha124-sheet`），设备内 `base.apk` SHA-256 与本地一致。
