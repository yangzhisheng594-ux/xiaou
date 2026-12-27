package com.openschedule.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
        val id = System.nanoTime()
        val note = "喜欢先看结论$id"
        val edited = "喜欢简明说明$id"
        tap("小U")
        edit().performTextReplacement("记住$note")
        ui.onNodeWithContentDescription("发送").performClick()
        ui.onAllNodesWithText("记住了", substring = true).onLast().assertExists()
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
        tap("取消")
        ui.onNode(isToggleable()).performClick()
        ui.onNodeWithText(task).assertDoesNotExist()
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
