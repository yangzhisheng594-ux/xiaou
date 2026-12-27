package com.openschedule.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AssistantFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun tap(label: String) = ui.onNodeWithText(label).performClick()
    private fun edit() = ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))

    @Before fun dismissIntro() {
        ui.waitForIdle()
        if (ui.onAllNodesWithText("先逛学堂").fetchSemanticsNodes().isNotEmpty()) tap("先逛学堂")
    }

    @Test fun explicitMemoryIsEditableAndDeletable() {
        // Numeric timestamps can match the card-number filter.
        val id = System.nanoTime().toString().map { 'a' + (it - '0') }.joinToString("")
        val note = "喜欢先看结论$id"
        val edited = "喜欢简明说明$id"
        ui.onNode(hasText("小U") and hasClickAction()).performClick()
        edit().performTextReplacement("记住$note")
        ui.onNodeWithContentDescription("发送").performClick()
        edit().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        edit().performTextReplacement("查看记忆")
        ui.onNodeWithContentDescription("发送").performClick()
        ui.onNodeWithText(note).assertExists()
        ui.onNode(hasContentDescription("编辑偏好") and hasAnySibling(hasText(note))).performClick()
        edit().performTextReplacement(edited)
        tap("保存偏好")
        ui.onNodeWithText(edited).assertExists()
        ui.onNode(hasContentDescription("删除偏好") and hasAnySibling(hasText(edited))).performClick()
        tap("删除")
        ui.onNodeWithText(edited).assertDoesNotExist()
    }

    @Test fun systemScreenshotIsKeptLocalUntilSendAndRejectsOutsideCache() {
        val state = AssistantState(ui.activity.application)
        val directory = java.io.File(ui.activity.cacheDir, "xiaou-assist").apply { mkdirs() }
        val file = java.io.File(directory, "synthetic-review.jpg").apply { writeBytes(ByteArray(128) { 0 }) }
        try {
            state.attachScreenScreenshot(file.canonicalPath)
            check(state.photo?.path == file.canonicalPath)
            check(state.panel == "chat" && state.draft.contains("当前屏幕"))
            val outside = java.io.File(ui.activity.cacheDir, "outside-review.jpg").apply { writeBytes(ByteArray(128) { 0 }) }
            try {
                state.attachScreenScreenshot(outside.canonicalPath)
                check(state.photo == null && state.failure.contains("无效"))
            } finally { outside.delete() }
        } finally {
            file.delete()
            directory.delete()
        }
    }

    @Test fun sensitivePreferenceIsRejectedBeforeSaving() {
        val note = "测试偏好" + "0".repeat(16)
        ui.onNode(hasText("小U") and hasClickAction()).performClick()
        edit().performTextReplacement("记住$note")
        ui.onNodeWithContentDescription("发送").performClick()
        ui.onNodeWithText("检测到疑似敏感信息", substring = true).assertExists()
        edit().performTextReplacement("查看记忆")
        ui.onNodeWithContentDescription("发送").performClick()
        ui.onNodeWithText("新增偏好").assertExists()
        ui.onNodeWithText(note).assertDoesNotExist()
    }

    @Test fun styleChangesOfflineGuideAndCanBeReset() {
        tap("我的")
        fun openStyle() = ui.onNodeWithText("回复风格").performScrollTo()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        openStyle()
        tap("直白 · 直接指出风险")
        tap("关闭")
        ui.onNode(hasText("小U") and hasClickAction()).performClick()
        edit().performTextReplacement("怎么办理宿舍报修？")
        ui.onNodeWithContentDescription("发送").performClick()
        ui.onAllNodesWithText("宿舍报修，先看限制", substring = true).onLast().assertExists()
        ui.onNodeWithContentDescription("问这一屏").performClick()
        ui.onNodeWithText("选择截图").assertIsDisplayed()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        openStyle()
        ui.onNode(hasText("默认") and hasAnyAncestor(isDialog())).performClick()
        tap("关闭")
    }

    @Test fun identityProbeOnlyReturnsOwnUidInLocalProcess() {
        val binder = com.wangzan101.mika.cap.phone.shell.ShizukuIdentity(ui.activity)
        fun probe(token: String): Int {
            val data = android.os.Parcel.obtain()
            val result = android.os.Parcel.obtain()
            try {
                data.writeInterfaceToken(token)
                check(binder.transact(android.os.IBinder.FIRST_CALL_TRANSACTION, data, result, 0))
                result.readException()
                return result.readInt()
            } finally { data.recycle(); result.recycle() }
        }
        check(probe("com.youyou.xiaou.ShizukuIdentity") == android.os.Process.myUid())
        check(runCatching { probe("invalid") }.exceptionOrNull() is SecurityException)
    }

    @Test fun localScheduleCanBeReplacedAndCancelled() {
        val task = "提醒测试${System.nanoTime()}"
        val store = TaskReminders(ui.activity)
        val due = System.currentTimeMillis() + 3_600_000L
        try {
            store.set(task, due)
            check(store.time(task) == due)
            store.set(task, due + 60_000)
            check(TaskReminders(ui.activity).time(task) == due + 60_000)
        } finally { store.cancel(task) }
        check(store.time(task) == 0L)
    }

    @Test fun weeklyAlarmSurvivesRestoreThenStopsOnCancel() {
        val task = "周期验证${System.nanoTime()}"
        val prefs = ui.activity.getSharedPreferences("campus", 0)
        val previous = prefs.getString("tasks", null)
        val store = TaskReminders(ui.activity)
        val first = System.currentTimeMillis() + 3_600_000L
        val week = 7L * 24 * 3_600_000
        try {
            prefs.edit().putString("tasks", task).apply()
            store.set(task, first, Repeat.WEEKLY, java.time.ZoneOffset.UTC)
            val restored = TaskReminders(ui.activity)
            restored.receive(null, first - 1)
            check(restored.time(task) == first && restored.frequency(task) == Repeat.WEEKLY)
            val id = checkNotNull(prefs.getString("taskId:$task", null))
            restored.receive(id, first + 1000)
            check(restored.time(task) == first + week)
            restored.set(task, first + 5000, Repeat.DAILY, java.time.ZoneOffset.UTC)
            restored.receive(id, first)
            check(restored.time(task) == first + 5000)
            restored.cancel(task)
            restored.receive(id, first + week)
            check(restored.time(task) == 0L && restored.frequency(task) == Repeat.ONCE)
        } finally {
            store.cancel(task)
            prefs.edit().putString("tasks", previous).apply()
        }
    }

    @Test fun privatePresentationAcceptsTouch() {
        tap("我的")
        ui.onNodeWithText("校园小窗").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.waitForIdle()
        ui.onNodeWithTag("virtual_panel").assertExists()
        ui.waitUntil(10000) { ui.onAllNodesWithText("虚拟屏 · 今日课表").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("virtual_panel").assertIsDisplayed().performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, height * .08f)) }
        ui.waitUntil(4000) { ui.onAllNodesWithText("虚拟屏 · 办事指南").fetchSemanticsNodes().isNotEmpty() }
        tap("关闭")
        ui.waitForIdle()
        val manager = ui.activity.getSystemService(android.hardware.display.DisplayManager::class.java)
        ui.waitUntil(3000) { manager.displays.none { it.name == "小U校园小窗" } }
    }

    @Test fun reminderCanBeReviewedWithoutGrantingPermission() {
        val task = "核对评教截止日"
        ui.onNodeWithContentDescription("通知中心").performClick()
        ui.onNodeWithText("待办 · ", substring = true).performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement(task)
        ui.onNodeWithContentDescription("添加").performClick()
        ui.onNodeWithContentDescription("设置提醒").performClick()
        ui.onNodeWithText("确认提醒").assertIsDisplayed()
        tap("每周")
        ui.onAllNodesWithText("每周", substring = true).assertCountEquals(2)
        tap("取消")
        ui.onNode(isToggleable()).performClick()
        ui.onNodeWithText(task).assertDoesNotExist()
    }

    @Test fun guideSearchOpensDetailAndKeepsQueryOnBack() {
        ui.onNodeWithTag("campus_search").performClick()
        ui.onNodeWithTag("campus_search_field").performTextReplacement("在读证明")
        tap("需要证明在校身份")
        ui.onNodeWithText("准备材料").assertExists()
        ui.onNodeWithText("常见卡点").assertExists()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithTag("campus_search_field").assertTextContains("在读证明")
    }

    @Test fun guestsCanFindLoginFromGrades() {
        ui.onAllNodesWithTag("campus_scores").onFirst().performClick()
        ui.onNodeWithText("教务成绩").assertExists()
        tap("去登录华农账号")
        ui.onNodeWithText("回复风格").assertExists()
    }

    @Test fun timetableImportIsReachable() {
        tap("课表")
        tap("导入课表")
        ui.onNodeWithText("从学校官网导入", substring = true).assertExists()
    }

    @Test fun teachReviewPlayAndDelete() {
        tap("我的")
        ui.onNodeWithText("教小U").performScrollTo().performClick()
        edit().performTextReplacement("今日路线")
        tap("开始示范")
        ui.onAllNodesWithTag("campus_timetable").onFirst().performClick()
        tap("结束并检查")
        ui.onNodeWithText("1. 我的课表").assertExists()
        tap("保存")
        tap("回放")
        ui.onNodeWithText("回放 1/1").assertExists()
        ui.onNodeWithText("导入与编辑").assertExists()
        tap("停止")
        tap("我的")
        ui.onNodeWithText("教小U").performScrollTo().performClick()
        tap("删除")
        ui.onAllNodesWithText("删除").onLast().performClick()
        ui.onNodeWithText("今日路线").assertDoesNotExist()
    }
}
