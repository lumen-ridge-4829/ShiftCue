package io.github.lumenridge.shiftcue

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.lumenridge.shiftcue.domain.calendar.DayException
import io.github.lumenridge.shiftcue.platform.ShiftApplication
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h850dp")
class ExceptionDialogTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun openPicker(): Unit = with(rule) {
        waitUntil(15000) { onAllNodesWithText("日程").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("日程").performClick()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText("添加例外"))
        onNodeWithText("添加例外").performClick()
    }

    @Test fun selectTodayAndSaveExtraWorkday(): Unit = with(rule) {
        openPicker()
        val today = LocalDate.now()
        onNode(isSelected() and hasAnyAncestor(isDialog())).performClick()
        onNodeWithText("下一步").assertIsEnabled().performClick()
        onNodeWithText("$today · 重选日期").assertIsDisplayed()
        onNodeWithText("临时跳过（请假）").assertIsDisplayed()
        onNodeWithText("临时补班（强制启用）").performClick()
        onNodeWithText("添加").performClick()
        onNodeWithText(today.toString()).performScrollTo().assertIsDisplayed()
        onNodeWithText("补班").assertIsDisplayed()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText("保存日程配置"))
        val config = (activity.application as ShiftApplication).port.settings.config
        onNodeWithText("保存日程配置").performClick()
        runBlocking {
            withTimeout(15000) { config.first { it.rules.calendar.exceptions[today] == DayException.ENABLE } }
        }
        activityRule.scenario.recreate()
        waitUntil(15000) { onAllNodesWithText("日程").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("日程").performClick()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText(today.toString()))
        onNodeWithText("补班").assertIsDisplayed()
    }

    @Test @Config(sdk = [34], qualifiers = "w840dp-h500dp-land")
    fun reselectDateAndAddSkipInLandscape(): Unit = with(rule) {
        openPicker()
        onNodeWithText("下一步").performClick()
        onNodeWithText("重选日期", substring = true).performClick()
        onNodeWithText("下一步").performClick()
        onNodeWithText("临时跳过（请假）").assertIsSelected()
        onNodeWithText("备注（选填）").performScrollTo().performTextInput("请假")
        onNodeWithText("添加").performClick()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText("跳过"))
        onNodeWithText("请假").assertIsDisplayed()
    }
}
