# alpha117 · 人偶去灰底 + 课表小节网格

## 现象
- 微信反馈截图里，小U 课表右下角人偶周围出现一块灰灰色方形底，显得廉价。
- 反馈要求课表“两个格子一节大课”，与「狮山有你」保持一致，降低学习成本。

## 已确认事实
- 人偶 PNG 为透明底（alpha 边界即轮廓），手机上的灰方底不是底图又被换回：是 `AssistantOverlay` 对人偶容器使用 `combinedClickable` 默认 indication，点按/长按（截图里长按说话触发系统语音 Toast）时 Material 水波纹把整个 92dp 方块染成半透明灰。
- 浅色模式下 `AssistantDoll` 还画了一圈 alpha 0.12 的蓝色径向光晕，在白色课表页上也会形成淡色圆底。
- 课表模型 `Timetable.defaultPeriods()` 本来就是 12 小节；`XiaouTimetablePage.WeekCanvas` 之前把每 2 小节并成 1 行 84dp 大节，显示 6 行，所以看起来没有“两格”。
- U资料 `src/TimetablePage.tsx` / `src/Timetable.css`：12 小节课表格、每格 44px 高，课程按 `startSlot..endSlot` 跨行绝对定位；空白格默认给 2 块（两节连堂）。

## 修改
- `app/src/main/java/com/openschedule/app/AssistantUi.kt`：人偶 `combinedClickable` 传 `interactionSource = remember { MutableInteractionSource() }`、`indication = null`，去掉灰方底水波纹；保留点击/长按/拖动和 Q 弹反馈。
- `app/src/main/java/com/openschedule/app/AssistantDoll.kt`：浅色模式不画径向光晕（`glow = 0f`），深色模式保留柔光与脚底椭圆影。
- `app/src/main/java/com/openschedule/app/XiaouTimetablePage.kt`：`WeekCanvas` 改成小节网格：一行一小节 42dp（12 节总高 504dp，与原来 6 大节一致），左侧 1–12 节号与起止时间；课程按 `startPeriod..endPeriod` 跨上下两格；空白大节点击响应、灰格「+」覆盖两格，`onEmptyClick(day, fromOdd)` 与 `CourseEditorSheet` 默认两节连堂逻辑不变。

## 验收
- `:app:testSheetDebugUnitTest` BUILD SUCCESSFUL（含既有 `XiaouTimetableLayoutTest`）。
- 真机（一加13）安装 debug 覆盖包后截图：课表显示 1–12 小节、`组织胚胎学` 占第 3–4 节两格；右前人偶无灰方底/光晕；空白格仍保留先变灰「+」两步交互。
- `:app:assembleSheetRelease`、`:app:assemblePocketRelease` + debug keystore 重签，安装到手机核验。
- `python scripts/verify_android.py` 通过。

## 禁止改动范围
- 不改人偶图片资源（PNG 本身无误），不调用任何生图工具。
- 不改课表 7 列周网格、三栏结构、空白格两步添加交互和默认两节连堂。
- 不改主色、Logo、设计语言。
