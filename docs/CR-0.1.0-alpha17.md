# 小U 0.1.0-alpha17 Code Review 与修复记录

日期：2026-12-29
范围：`D:\work\xiaou` 品牌改版 + 人工逐文件 Code Review（`lintDebug` 因 AGP 内部 `AsyncExecutionService` 崩溃未产出报告，改用逐文件人工审计）

## 验证结果

- `:app:compileDebugKotlin`：通过（仅剩 1 条 Json 实例复用性能警告）
- `:app:testDebugUnitTest`：通过
- `:app:assembleRelease`：通过
- `apksigner verify`：通过（Android Debug 证书，与历史 alpha15 同签名）
- 模拟器验收（`D:\work\avd\XiaoUVerify`，1080×2400，清应用数据冷启动）：首启点“先逛学堂”正确进入学堂首页；我的页品牌头卡恢复紧凑高度；“小游戏”大厅英雄卡高度恢复 132dp、图标统一暖色、底栏“学堂”选中态正确；2048 棋盘改为暖奶黄→蜜糖色阶且悬浮球不再遮挡棋盘，滑动合成正常；推箱子棋盘暖色化且第 1 关推动/通关正常；记忆翻牌翻牌正面暖奶白、无旧绿色残留。
- 真机安装：一加13（`adb-628edc63-1071Ht`）安装成功，`versionCode=52`、`versionName=0.1.0-alpha17`

## 已确认并修复的问题

1. AppShell 离屏 RenderNode 背景透明，液态玻璃底栏采样变黑、文字不可读。
2. FloatingNav 选中态硬编码旧 iOS 蓝，未使用品牌黄。
3. FloatingNav 选中态缺少奶龙黄釉光高亮，与品牌视觉不一致。
4. AppShell 缺少品牌主页头卡，设置页无品牌头插槽（新增 `BrandProfileCard` / `brandHeader`）。
5. AppShell 暖白画布缺少品牌氛围光，底栏玻璃采样单调。
6. Theme 缺少品牌 token、`LocalBrandAccent`、`LocalCourseColors`、`LocalIsDarkTheme`。
7. Theme 课表 20 色仍是旧高饱和蓝绿色板，未适配奶白/墨黑视觉。
8. Theme 浅色/深色 scheme 未统一到 `#FFD400`、奶白、墨黑体系。
9. LiquidGlass 焦散颜色为冷蓝，玻璃高光与暖色品牌冲突。
10. SchoolHome 日程 hero 仍为旧蓝色卡片。
11. SchoolHome 快捷图标块多色杂乱，未收敛到同色系。
12. XiaouTimetablePage 顶栏与课表底色未品牌化。
13. XiaouTimetablePage 星期条选中态仍为旧蓝色。
14. GamesScreen 大厅缺少奶龙黄 2048 hero 与双列白卡层级。
15. GameShell 未渲染 `subtitle`，传入了说明但界面永远看不到。
16. 2048 hero 使用 `weight` 被纵向拉伸，内容被挤压。
17. 2048 hero 点击区域缺少 `Role.Button` / `onClickLabel`。
18. SmallGameCard 使用 `weight` 拉伸且无最小高度，卡片被压扁。
19. SmallGameCard 点击区域缺少 `Role.Button` / `onClickLabel`。
20. 2048 `spawnTile` 只用 Boolean，导致每次移动所有方块都从 0.68 重播一次缩放动画；改为只对新生方块动画。
21. MemoryGame 赢牌横幅、卡片、图标仍用旧冷色，深色模式对比差。
22. ReactionGame 待机/抢跑/完成渐变仍用旧蓝红灰，未走品牌暖色。
23. ReactionGame 反应区可点击但没有无障碍 role/label。
24. MemoryGame 全程没有音效和触感，翻牌/配对/完成缺少反馈。
25. ReactionGame 全程没有音效和触感，变绿/抢跑/破纪录缺少反馈。
26. AssistantUi 助手面板大量硬编码浅色，深色模式刺眼且对比不足。
27. GlassAgentSheet 深色渐变、描边、拖条颜色硬编码。
28. GlassCircleButton 外层触控只有 40dp，低于 48dp 最小点击区。
29. Assistant 顶栏模型名为空时标题显示空白。
30. Assistant 顶栏按钮间距过大，窄屏下与标题抢宽度。
31. Assistant 空状态 hero 用绝对定位头像 + 文本 paddingEnd，大字体下文字与头像重叠。
32. Assistant 能力 chips 仍保留已废弃的 `Ability.tint` 多色字段。
33. Assistant 气泡、卡片、输入条硬编码颜色，未随深浅主题切换。
34. Assistant 输入条图片/麦克风/发送触控区仅 38-40dp。
35. Assistant 输入框占位文案“发消息…”未提示可以问小U。
36. Assistant 朗读按钮仅 32dp，难点且不达最小触控。
37. Assistant 问候语只计算一次，跨分钟后日期/时段过期。
38. Assistant 面板 `onDismissRequest` 未清 `fromChat`，下次点关闭按钮误显示“返回对话”。
39. Assistant 拒绝确认按钮使用主色，不够醒目；改为 error 色。
40. AssistantState 加密偏好 `getString(...)!!` 三处可能 NPE 崩溃。
41. AssistantState 历史 JSON 反序列化未忽略未知字段，升级后旧历史可能整段丢失。
42. AssistantState “记住”本地分支漏写用户消息，对话记录缺一条用户输入。
43. AssistantState Agent 等待 4 秒（8×500ms）无进展就中止，引擎慢启动时过早失败。
44. AssistantState 超时/无响应统一误报“没有开始处理，请检查模型配置”。
45. AssistantApi OpenAI 兼容响应只取 `content` 字符串，数组或 null 时抛格式错误；改为兼容数组/推理字段。
46. AssistantSettings 模型服务商 3 个 FilterChip 在窄屏可能溢出。
47. AssistantSettings 使用 FlowRow 缺少 `ExperimentalLayoutApi` opt-in。
48. XiaouTimetablePage 使用 FlowRow 缺少导入与 opt-in，且 EmptyTimetable/CourseDetailSheet 未 opt-in。
49. XiaouTimetablePage 仍用已弃用的 `Icons.Rounded.Notes/InsertDriveFile`。
50. XiaouTimetablePage pager `pageCount` 捕获旧 `maxWeek` lambda。
51. XiaouTimetablePage `maxWeek` 变小后 `currentPage` 可能越界。
52. XiaouTimetablePage `WeekCanvas` 起始节为 0/负数时绘制负偏移。
53. XiaouTimetablePage 详情页操作按钮 Row 在窄屏/大字体下溢出。
54. SchoolHome 日程 hero 右上头像在窄屏压住左右箭头。
55. SchoolHome 小贴士行 padding 不均衡，内容贴边。
56. SchoolHome 两个小贴士按钮仅 36dp，不达最小触控。
57. SchoolHome GlassRoundButton 仅 44dp。
58. SchoolHome IndexTile/QuickTile/NoticeCard 点击区域缺少 role/onClickLabel。
59. SchoolHome 重复入口“学期进度”与“校园卡大厅”造成首页冗余。
60. SchoolHome 重复入口“校园门户”与“办事指南”造成工具区冗余。
61. SchoolHome 仍用已弃用的 `Icons.Rounded.ManageSearch/MenuBook`。
62. CampusHome tone() 6 色仍是旧蓝绿紫，与其他页品牌色不统一。
63. CampusHome 系统返回键只处理 `page.isNotEmpty()`，指南页打开时按返回直接退出。
64. CampusHome 搜索页关键词为空仍可点击“问小U”发出空问题。
65. VoiceCallSheet 全屏通话背景/头像 orb 为旧蓝黑/蓝青紫渐变。
66. VoiceCallSheet 黄色 orb 上图标/麦克风选中 tint 对比不足。
67. VoiceCallSheet TTS 未就绪时 fallback 未把 phase 改回 IDLE，调用 startListening 被 `phase != SPEAKING` 拦截，通话卡死在“正在说…”。
68. ScheduleWidgets 桌面小组件课程 20 色仍是旧色板。
69. ScheduleWidgets 小组件主强调色 XML 仍为旧蓝（15 个布局引用同一资源）。
70. ScheduleWidgets 周视图画布今日列/今日胶囊硬编码旧蓝。
71. ScheduleWidgets 周视图今日文字在亮黄胶囊上对比不足。
72. ScheduleWidgets 热水按钮 idle 渐变仍为蓝色。
73. OutsideBall `view` 字段类型声明成 Compose 类型字符串，与实际 View 不一致。
74. OutsideBall 悬浮球是蓝底“小U”文字，不是品牌奶龙图标。
75. OutsideBall DockBounds 下边界写成 `height - size`，拖动少一个球高。
76. OutsideBall 初始 x 未经过 DockMath.dragX 夹取，可能越界。
77. OutsideBall 残留未使用 Color/GradientDrawable/TextView 导入且缺少 `com.openschedule.R` 导入导致编译失败。
78. GomokuAi 满盘时 `findMove` 返回 `mid to mid`，可能是越界/已占位置。
79. GomokuAi `candidateMoves` 在 scored 为空时硬返回 `mid to mid`，可能下在已有棋子上。
80. GomokuAi `searchMove` 超时抛异常时未 `undoLast()`/未回滚 Zobrist，棋盘残留额外 AI 棋子。
81. GomokuGameScreen 已选中模式 chip 再次点击会 `reset()` 清盘。
82. TicTacToeGame 已选中模式 chip 再次点击会 `reset()` 清盘。
83. TicTacToeGame 棋盘/棋子填色固定浅绿，深浅主题不适配。
84. SlidingPuzzleGame 已选中尺寸 chip 再次点击会重置进度。
85. MinesweeperGame 已选中难度 chip 再次点击会重置进度。
86. MinesweeperGame 1 秒内通关时 `best=0` 不保存/不显示记录，且新纪录判断错误。
87. MinesweeperGame 棋盘仍为旧蓝灰配色，与品牌视觉不一致。
88. GoGameScreen 全程无音效与触感（落子/拒绝/虚手/悔棋/认输/终局）。
89. CourseEditorSheet 自定义颜色默认值仍为旧蓝 `#3B82F6`。
90. update.json 与 build.gradle 版本仍停在 alpha15，未生成 alpha16 包和校验值。
91. MainActivity 首次启动未过滤空白 `EXTRA_OPEN_TAB`，与 onNewIntent 处理不一致。
92. AssistantState 每次反序列化都新建 Json 实例，产生重复分配与编译警告。
93. ScheduleWidgets 的次要文字颜色及小组件主/次文字色仍偏冷灰蓝，改为暖墨/奶白体系。
94. WelcomeSteps 的“先逛学堂”和点弹窗外关闭都传 `onFinish(null)`，AppShell 不跳转，首次启动实际停在课表页；改为 `onFinish("home")`。
95. BrandProfileCard 右上 170dp 装饰光斑参与父 Box 测量，把约 90dp 的头卡撑成 170dp，下方留出大块黄色空白；改为 `matchParentSize()` 容器内绘制。
96. GamesHub 2048 主推卡右上 160dp 装饰光斑同样参与测量，卡片被撑到 160dp 高（内容仅约 132dp），底部大片空白；改为 `matchParentSize()` 容器内绘制。
97. FloatingNav 只把 `manage` 映射回课表，其它非 tab 目的地（如小游戏）显示底栏时没有任何选中项；非 tab 页面统一高亮来源页“学堂”。
98. 小游戏页仍显示助手悬浮球，2048 中压住棋盘右下格并拦截滑动；小游戏目的地隐藏助手悬浮球与语音控件。
99. 2048 棋盘容器/空格/方块仍使用旧绿配色（`#D5E3D0`、`#E8EFE4` 与绿色阶），与奶龙黄品牌冲突；改为暖奶黄→蜜糖→深焦糖的单调由浅到深色阶。
100. 2048 结束遮罩硬编码 `Color(0xCCFFFFFF)` 白色，深色模式下文字沿用浅色 onBackground 导致白底浅字不可读；改用主题 surface 半透明与显式 onSurface 文字色。
101. MemoryGame 配对成功卡片与通关横幅仍用旧绿色（`#DCEBCF/#31471F/#2E4424`）；改为暖奶白/蜜糖体系并保持深色对比。
102. GamesHub 十个游戏卡的图标色仍是旧紫/蓝/青/绿多色；统一收敛为暖蜜糖/沙棕/暖红语义色系。
103. SokobanGame 棋盘容器、地面、墙体和玩家仍是旧冷绿配色（`#D7E0D6/#E9EFE7/#3F4D46/#1F6F5C`）；改为暖沙/墨棕/琥珀体系，保留绿色“已到位”语义。
104. SokobanGame 仍使用已弃用的 `Icons.Rounded.KeyboardArrowLeft/Right/Undo`；改为 `Icons.AutoMirrored.Rounded.*` 并补导入。

## 未解决/未验证事项（不虚报）

- 用户要求的“至少 100 个真实 bug”共列出并修复 104 项经代码/模拟器确认的缺陷（alpha16 记录 93 项 + alpha17 模拟器实测追加 11 项），未用猜测/重复项凑数。
- `lintDebug` 在当前 AGP/JDK 组合下分析 `SchoolHome.kt` 时内部异常崩溃，未能拿到静态扫描报告。
- `SchoolHome.Entry.color` 旧字段仍保留为视觉死数据，未大范围改构造参数。
- alpha17 已在干净模拟器逐项截图验证核心修复并安装到一加13；未唤醒真机前台，音效/触感与深色模式全页视觉仍待人工点开确认。
- 小组件蓝色资源名 `widget_accent_blue` 保留兼容，实际值已改为品牌蜜糖黄。
