# alpha118 · 课表点格去灰块 + 极简全屏添课

- 任务名：`agent/alpha117-doll-fix`
- 分支 / worktree：`agent/alpha117-doll-fix` @ `D:\work\xiaou-alpha117`
- 对应版本：`0.1.0-alpha118`（versionCode `155`）
- 状态：已完成
- 日期与窗口：2027-01-02

## 1. 现象

- 课表空白格点第一下，除了左侧圆弧角灰底「+」预加载态，旁边还闪出一块矩形 Material 水波纹灰块，用户觉得像没优化好。
- 点灰格后从底部冒出原编辑弹层，信息多、学习成本高；用户要求对齐「狮山有你」的极简手动添课页，同时保留原有高级能力，并把编辑页改成从右侧快速滑入全屏。

## 2. 已确认事实

- `XiaouTimetablePage.kt` 的 `WeekCanvas` 空白格使用 `Modifier.clickable` 默认 indication，按压产生矩形水波纹；圆弧角预加载格本身是 `RoundedCornerShape(12.dp)` 的 `Color(0xFFD9DCE1)` 灰底 + `+`。
- 原 `CourseEditorSheet.kt` 为底部 `ModalBottomSheet` 式全量表单；模型与两个调用方（`XiaouTimetablePage`、`TimetableScreen`）的保存/删除契约保持兼容。
- 参考截图：「狮山有你」手动添课页为白色卡片分行：课程名 / 教室 / 教师（可不填）/ 周数 / 节数，底部双胶囊按钮。

## 3. 待验证假设

无（主要界面已在真机截图确认；内联周次、节数选择器与「更多编辑」面板未单独截图，代码路径与编译/单测均已通过）。

## 4. 验收标准

1. 点空白格不再出现矩形按压水波纹灰块，只显示圆弧角灰底「+」。— 真机 `D:\work\editor-preload.png` 通过。
2. 点灰格后不再从底部弹出，改为从右侧快速滑入（180ms）全屏添课页。— 真机 `D:\work\editor-open.png` 通过；页面为课程名 / 教室 / 教师（可不填）/ 周数 / 节数极简分行。
3. 底部左侧「更多编辑」可展开颜色、自定义色、备注、多时间段与删除课程；右侧「保存」。— 已实现并编译通过。
4. 任意填一项即可保存，新建默认两节连堂；原多时间段、周次、颜色、备注、删除能力保留。— 已实现，保存逻辑与原实现对齐。
5. 自动验证：
   - `python scripts/verify_android.py` → BUILD SUCCESSFUL；Unit tests: `{'tests': 296, 'failures': 0, 'errors': 0, 'skipped': 3}`；lint `0 errors`。
   - `:app:assembleSheetRelease :app:assemblePocketRelease` → BUILD SUCCESSFUL。
   - 真机安装 `D:\work\xiaou-0.1.0-alpha118.apk`（一加13，`adb install -r`）。

## 5. 禁止改动范围

- 不改人偶 PNG 资源、不调用任何生图工具。
- 不改课表 7 列周网格、三栏结构、空白格“先变灰 + 再点添加”两步交互与默认两节连堂。
- 不改主色、Logo、设计语言与 `feature/timetable` 原有调色盘/自定义色/步进器实现。

## 6. 变更与遗留

- 改动文件：
  - `app/src/main/java/com/openschedule/app/XiaouTimetablePage.kt`：空白格 `clickable` 传 `interactionSource` + `indication = null`，去掉矩形水波纹。
  - `feature/timetable/src/main/java/com/openschedule/feature/timetable/CourseEditorSheet.kt`：全屏 `Dialog` + `AnimatedVisibility` 右侧滑入（180ms）；极简分行 `SimpleInputRow` / `SummaryRow`；内联 `InlineWeekPicker` / `InlineSlotEditor`；底部「更多编辑 / 保存」双胶囊；原 `ColorPaletteDialog` / `CustomColorDialog` / `PeriodStepper` 保留。
  - 版本三处：`app/build.gradle.kts`（155 / 0.1.0-alpha118）、`README.md`、`update.json`（SHA-256 `33c4d0132d6677a4b638da0f7ff8a1f004a5a8d72c67b69d2e282a34ac77db2b`，size 33581283）；`CHANGELOG.md` 记一行。
- 已知未覆盖项：内联周次/节数选择器与「更多编辑」展开后的面板仅编译与逻辑核对，未做真机截图逐项验收（测试期间用户正在使用手机）。
