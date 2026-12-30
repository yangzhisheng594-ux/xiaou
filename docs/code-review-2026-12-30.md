# 小U Code Review 与修复记录

日期：2026-12-30
范围：`D:\work\xiaou`（`app` / `core` / `feature` / `plugin` 生产代码）
基线：`c439d72`（`origin/ai/doubao-ui-phase2`）

## 验证结果

- 审计方式：`lintDebug` 在本机挂起无输出，沿用 `docs/CR-0.1.0-alpha17.md` 先例改为逐文件人工审计 + 回归测试。
- `:app:assembleDebug`：通过。
- 全模块 `testDebugUnitTest`：通过。
- `:app:testDebugUnitTest`：33 项全部通过，其中新增 `CodeReviewRegressionTest` 5 项（FEN 清旧盘、非法 FEN 不污染棋盘、多空白 FEN、非法 UCCI 不改 Move、`totalWeeks=0` 不崩）。
- 本轮未做真机安装与 UI 回归（设备主屏在用）；后续装包需按常规做一次冒烟。

## 已确认并修复的问题（111 项）

### feature/settings

1. `FeedbackScreen.kt`：提交成功状态 `submitted` 用普通 `remember`，旋转/进程恢复后回执丢失；改为 `rememberSaveable(subject)` 的 `submittedId`。
2. `FeedbackScreen.kt`：草稿自动保存 effect 依赖 `submitted`，回执状态丢失后会重新把已清空草稿写回；改为只在未提交时保存并监听 `submittedId`。
3. `FeedbackScreen.kt`：`resetForm` 未清回执状态，继续编辑旧回执残留；补清 `submittedId`。
4. `FeedbackScreen.kt`：错误提示没有 live region，读屏不会播报；加 `liveRegion = Polite`。
5. `FeedbackScreen.kt`：提交协程 exception 时 `submitting` 永远为 true，按钮卡死；`finally` 复位。
6. `FeedbackScreen.kt`：提交协程未捕获异常会崩溃；捕获 `Exception` 并提示，`CancellationException` 重抛。
7. `FeedbackScreen.kt`：系统剪贴板为 null 仍显示“已复制”；判空后再写入/提示。
8. `FeedbackScreen.kt`：分类 chip 高度不足 48dp；补 `minHeight = 48.dp`。
9. `FeedbackScreen.kt`：分类 chip 不暴露选中态；补 `selected` 语义。
10. `FeedbackScreen.kt`：联系方式复制行高度不足 48dp；补 `minHeight = 48.dp`。
11. `FeedbackScreen.kt`：`fbPressable` 缺 `Role.Button`；补齐无障碍角色。
12. `FeedbackDialog.kt`：弹窗键盘弹出遮挡输入区；外层 Column 加 `imePadding()`。
13. `ProfileHome.kt`：退出登录确认文案称保留数据，实际 `clear()` 清空学号/密码/令牌/成绩缓存，与提示不符；改准确文案。
14. `ProfileHome.kt`：发送验证码点击区域小于 48dp；改 `defaultMinSize(48.dp)`。
15. `ProfileHome.kt`：发送验证码点击区域缺 `Role.Button`；补齐。
16. `ProfileHome.kt`：发送验证码协程异常/取消后 `loading` 卡住；`try/catch/finally`，取消重抛。
17. `ProfileHome.kt`：登录协程异常未捕获且 `loading` 不复位；`try/catch/finally`，取消重抛。
18. `ProfileHome.kt`：MFA 阶段验证码为空点确认会回落到重新登录首步；改为提示“请输入短信验证码”。
19. `ProfileHome.kt`：`pressOverlay` 缺 `Role.Button`；补齐。
20. `AnnouncementUi.kt`：外链判断用 `startsWith("http")`，`httpfoo:` 等非法 scheme 也被放行；改为 `isValidHttpUrl`（http/https 且 host 非空）。
21. `AnnouncementUi.kt`：公告历史页未传 `openSource`，学校原文/详情入口永远不显示；补齐 `openSource` 与打开失败 Snackbar。

### app

22. `NoticeCenter.kt`：添加待办按钮触控区 32dp；改 48dp。
23. `NoticeCenter.kt`：添加待办按钮缺 `Role.Button`/`onClickLabel`；补齐。
24. `NoticeCenter.kt`：删除待办按钮触控区 36dp；改 48dp。
25. `NoticeCenter.kt`：删除待办按钮缺 `Role.Button`/`onClickLabel`；补齐。
26. `NoticeCenter.kt`：搜索清空按钮触控区 36dp；改 48dp。
27. `NoticeCenter.kt`：搜索清空按钮缺 `Role.Button`/`onClickLabel`；补齐。
28. `NoticeCenter.kt`：筛选 chip 不暴露选中态与 Tab 角色；补 `selected` 语义与 `Role.Tab`。
29. `NoticeCenter.kt`：通知卡片缺按钮语义与点击描述；补 `Role.Button`/`onClickLabel`。
30. `NoticeCenter.kt`：搜索框设了 `ImeAction.Search` 但没接 `KeyboardActions`，按键盘搜索键不收起键盘；补齐。
31. `NoticeCenter.kt`：待办列表用文本作 LazyColumn key，重复文本会触发 duplicate key 崩溃；改为 `itemsIndexed` 索引 key。
32. `CampusBrowser.kt`：初始 `start` URL 不校验 scheme，可加载 `javascript:`/`file:`；新增 `safeStart` 仅允许 HTTPS 且 host 非空。
33. `CampusBrowser.kt`：非法 `start` 点刷新会清掉错误并加载空白页；`reload` 对非法 `start` 直接不加载。
34. `CampusBrowser.kt`：`openInSystem` 直接 `ACTION_VIEW` 任意 scheme，网页可控跳转非网页 Intent；限制仅 http/https。
35. `CampusBrowser.kt`：下载监听只处理 HTTPS 且非网页链接无提示；仅接受 http/https，非法/失败给出提示。
36. `CampusHome.kt`：`openSchoolUrl` 未校验 scheme，公告链接可唤起任意非浏览器 Intent；限制仅 http/https。
37. `CampusHome.kt`：`ToolTiles` 可点击项缺 `Role.Button`；补齐。
38. `AppShell.kt`：`mergeCalendarIntoTimetable` 在 `semesterStart` 非空但非法时用 fallback 日期计算却保存原脏字符串，学期起点与周次不一致；先校验并写规范化日期。
39. `AppShell.kt`：`removeCalendarFromTimetable` 把非法日期当空日期，按课程名删除整门课；非法日期改为报错不改课表。
40. `AppShell.kt`：移除日期早于学期或超出总周数时算出 `targetWeek=null`，静默删除整门课；改为返回错误提示。
41. `AppShell.kt`：壁纸文件缺失/解码失败时 `frame` 保留旧值，旧壁纸不消失；失败时置 null。
42. `XiaoUScreenSession.kt`：截图先 recycle 旧 Bitmap 再 `removeAllViews`，视图仍引用已回收位图可崩溃；先移除视图再回收。
43. `XiaoUScreenSession.kt`：`cancelReview` 先 recycle 后 hide，存在同样生命周期崩溃；先移除视图并隐藏再回收。
44. `XiaoUScreenSession.kt`：`onDestroy` 未移除视图先回收 Bitmap；调整移除、置空、回收顺序。
45. `XiaoUScreenSession.kt`：操作按钮用默认 `LayoutParams` 加入 LinearLayout，带 weight 的按钮可能被量成 0 宽；补 `MATCH_PARENT/WRAP_CONTENT`。
46. `MinesweeperGame.kt`：平历史最佳纪录也显示“新纪录”；新增 `isNewBest` 仅严格超过时提示，重置时清状态。
47. `TicTacToeGame.kt`：点击回调未重查棋盘状态，快速双击同一格可覆盖对方棋子；回调内重查空格、胜负与 AI 轮次。
48. `XiangqiGameScreen.kt`：终局（将死/认输/和棋）后悔棋按钮被禁用无法悔棋；启用条件去掉 `playing &&`。
49. `XiangqiGameScreen.kt`：终局悔棋后红胜计数不回退，再胜重复累计；新增 `winRecorded`，撤销红胜时回退 wins/prefs。
50. `xiangqi/rules/Board.kt`：`restoreFromFEN` 不清空棋盘，载入残局残留旧棋子；先清盘。
51. `xiangqi/rules/Board.kt`：`restoreFromFEN` 不校验行列/字符，畸形 FEN 会越界写坏/崩溃；改为副本严格校验后才替换。
52. `xiangqi/rules/Board.kt`：`restoreFromFEN` 用固定单空格拆分，多空白 FEN 被误拒；改空白拆分。
53. `xiangqi/rules/Move.kt`：`fromUCCIString` 先改 from 再校验 to，非法输入会污染 Move；改为全解析合法后再赋值。
54. `CardSnapshot.kt`：PixelCopy 超时/协程取消后回调迟到，Bitmap 无法回收泄漏；新增 abandoned 标记，回调到达后回收。

### core/data & model

55. `SettingsStore.kt`：`update` 非同步读改写，并发更新丢失；加 `@Synchronized`。
56. `SettingsStore.kt`：`set` 非同步，与 `update` 竞争丢更新；加 `@Synchronized`。
57. `TimetableStore.kt`：`save` 非同步，与后台导入并发覆盖；加 `@Synchronized`。
58. `TimetableStore.kt`：`add` 非同步并发丢课表；加 `@Synchronized`。
59. `TimetableStore.kt`：`switchTo` 非同步与写入竞争；加 `@Synchronized`。
60. `TimetableStore.kt`：`delete` 非同步与切换竞争；加 `@Synchronized`。
61. `TimetableStore.kt`：`rename` 非同步与保存竞争；加 `@Synchronized`。
62. `TimetableStore.kt`：`replaceFromJson` 非同步并发写坏文件；加 `@Synchronized`。
63. `TimetableStore.kt`：`exportJson` 非同步读取可能读到半写状态；加 `@Synchronized`。
64. `TimetableStore.kt`：`timetables.json` 损坏时静默重建覆盖原文件，无现场保留；重建前备份 `.corrupt`。
65. `WeekMath.kt`：`totalWeeks<=0` 时 `coerceIn(1, totalWeeks)` 抛异常；改 `coerceAtLeast(1)`。
66. `AnnouncementStore.kt`：`parseFeed` 未按 id 去重，重复 id 让公告列表 key 冲突崩溃；补 `distinctBy { it.id }`。
67. `FeedbackStore.kt`：`fallbackBody` 对序列化后的 JSON 直接 `.take(1800)`，截断后 detail 不是合法 JSON；改为序列化前限制 content/logs 长度。
68. `FeedbackStore.kt`：`collectDiagnostics` 读日志异常时临时导出文件不删除；加 `try/finally`。
69. `CampusAccountStore.kt`：`save` 默认参数取 current 字段，切号时未显式传入的令牌/手机号沿用旧账号；默认改 nullable 且换号清空。
70. `CampusAccountStore.kt`：切号只清成绩缓存未清 `exams_json`，旧账号考试残留；切号同时删除考试缓存。
71. `CampusAccountStore.kt`：`sendCasSmsCode` 把非 JSON/空响应当成功返回“验证码已发送”；改为报错。
72. `CampusAccountStore.kt`：CAS 307/308 重定向被改 GET 丢掉 POST body，登录失败；保留原方法与 body。
73. `CampusAccountStore.kt`：MFA `code=22` 缺 `sessionId` 仍返回可发送验证码状态；缺 sessionId 改报错。
74. `CampusAccountStore.kt`：`loginAndVerify` 用对象身份比较期望账号，同账号状态刷新后误判已切换；改比对 `username` + `isConfigured`。
75. `CampusAccountStore.kt`：`requestScores` 密码为空但 portalToken 存在时进入重登并掩盖原错误；仅密码非空才自动重试。
76. `CampusAccountStore.kt`：`fetchExamsFromLion` 重登未传 `expected`，并发切号可错登旧账号；传入当前账号期望。
77. `CampusAccountStore.kt`：`fetchExamsFromLion` 重登成功未校验账号是否已被切换；补校验。
78. `CampusAccountStore.kt`：`fetchExamsFromLion` 写考试缓存前未加锁校验账号，可能写入新账号；同步块内校验并保存。
79. `CampusAccountStore.kt`：`fetchExamsFromLion` 更新 jwxt token 无同步/账号校验；加锁校验后更新。
80. `CampusAccountStore.kt`：`fetchTimetableFromLion` 重登未传 `expected`，并发切号风险；传入当前账号期望。
81. `CampusAccountStore.kt`：`fetchTimetableFromLion` 重登后未校验账号；补校验。
82. `CampusAccountStore.kt`：`fetchTimetableFromLion` 保存新 token 未加锁/校验账号；同步块内校验后保存。
83. `CampusAccountStore.kt`：`fetchTimetableFromLion` 解析返回前未再校验账号已切换；补最终校验。
84. `CampusAccountStore.kt`：`importCurrentTimetableInto` 异步抓取期间切号会把旧账号课表写入新账号；写入前校验当前账号未变。

### plugin

85. `YuketangApi.kt`：`YktSessionStore.clear()` 未清 `pending_token/pending_region/pending_at`，退出后可自动续登旧扫码会话；一并清空。
86. `YuketangApi.kt`：`pendingLogin` 在时钟回拨（`now < at`）或 `at<=0` 时有效期判断失效；均判过期。
87. `YuketangApi.kt`：`login` 在 `sid==null` 时提前抛错，使响应 `data.sessionid` 回退分支永远不可达；移除提前抛错。
88. `YuketangApi.kt`：登录响应强解包 `data!!`，服务端结构异常会崩溃；改为安全取值并失败提示。
89. `YuketangApi.kt`：`pollLogin` 捕获 `Exception` 吞掉 `CancellationException`，取消轮询后继续跑；立即重抛取消。
90. `YuketangScreen.kt`：`LoginPane` 在 `remember` 初始化中写 pendingRegion 状态，组合期改状态且恢复 pending 逻辑脆弱；改为初始值读取。
91. `YuketangScreen.kt`：网页登录 WebView 未实现 `onRelease` 停止加载/销毁，退出泄漏；补齐。
92. `YuketangScreen.kt`：网页登录 Cookie 从所有分区 URL 取 sessionid，会误用其他分区旧会话；仅取当前 region 两个 URL。
93. `YuketangScreen.kt`：`shouldOverrideUrlLoading` 只拦 `weixin://`，其他非 http(s) scheme 交给 WebView 报错；改走系统 Intent。
94. `YuketangScreen.kt`：`saveQrToGallery` 图片 compress 失败仍留下空 MediaStore 条目；失败删除已插入 URI。
95. `YuketangScreen.kt`：`saveQrToGallery` 在 Android 10 以下写入 `RELATIVE_PATH` 字段；按 API 级别兼容处理。
96. `YuketangScreen.kt`：课程列表请求 `runCatching` 吞取消异常，取消后旧协程可覆盖状态；改 `yktResult` 保留取消语义。
97. `YuketangScreen.kt`：活动列表请求吞取消异常；同上改 `yktResult`。
98. `YuketangScreen.kt`：作业列表请求吞取消异常；同上改 `yktResult`。
99. `YuketangScreen.kt`：讨论区请求吞取消异常；同上改 `yktResult`。
100. `YuketangScreen.kt`：成绩列表请求吞取消异常；同上改 `yktResult`。
101. `YuketangScreen.kt`：课程详情/回放请求吞取消异常（含外层）；同上改 `yktResult`。
102. `YuketangScreen.kt`：课件/幻灯片请求吞取消异常；同上改 `yktResult`。
103. `YuketangScreen.kt`：网页登录 verify 请求吞取消异常；同上改 `yktResult`。
104. `YuketangScreen.kt`：课程列表 key 用 classroomId+courseId，重复数据导致 key 冲突崩溃；移除易重复 key。
105. `YuketangScreen.kt`：活动列表 key 用可能为空/重复的 id，冲突崩溃；移除易重复 key。
106. `YuketangScreen.kt`：作业列表 key 用可重复 leafId，冲突崩溃；移除易重复 key。
107. `YuketangScreen.kt`：成绩列表 key 用可重复 leafId，冲突崩溃；移除易重复 key。
108. `YuketangScreen.kt`：课件列表 key 用可重复 id，冲突崩溃；移除易重复 key。
109. `YuketangScreen.kt`：幻灯片列表 key 用可重复 index/id，冲突崩溃；移除易重复 key。
110. `YuketangScreen.kt`：`RemoteImage` URL 切换时未清空旧图，新图加载中/失败显示上一张；produceState 开始先置 null。
111. `LibraryPlugin.kt`：`openExternalUrl` 未校验 scheme 直接打开任意 Intent；限制仅 http/https 并提示。