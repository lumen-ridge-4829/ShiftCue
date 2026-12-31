package io.github.lumenridge.shiftcue

import androidx.annotation.StringRes
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.lumenridge.shiftcue.domain.calendar.DayException
import io.github.lumenridge.shiftcue.platform.ShiftApplication
import io.github.lumenridge.shiftcue.ui.exceptionDateFormat
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w390dp-h850dp")
class ExceptionDialogTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun text(@StringRes id: Int, vararg args: Any) = rule.activity.getString(id, *args)

    private fun dateLabel(date: LocalDate): String {
        val locale = Locale.forLanguageTag(text(R.string.language_code))
        return date.format(exceptionDateFormat(locale))
    }

    private fun openPicker(): Unit = with(rule) {
        val schedule = text(R.string.navigation_schedule)
        val add = text(R.string.schedule_exception_add_action)
        waitUntil(15000) { onAllNodesWithText(schedule).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(schedule).performClick()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText(add))
        onNodeWithText(add).performClick()
    }

    @Test fun selectTodayAndSaveExtraWorkday(): Unit = with(rule) {
        openPicker()
        val today = LocalDate.now()
        val date = dateLabel(today)
        val schedule = text(R.string.navigation_schedule)
        val enable = text(R.string.schedule_exception_enable)
        val save = text(R.string.schedule_save)
        onNode(isSelected() and hasAnyAncestor(isDialog())).performClick()
        onNodeWithText(text(R.string.schedule_dialog_next)).assertIsEnabled().performClick()
        onNodeWithText(text(R.string.schedule_dialog_reselect, date)).assertIsDisplayed()
        onNodeWithText(text(R.string.schedule_dialog_skip)).assertIsDisplayed()
        onNodeWithText(text(R.string.schedule_dialog_enable)).performClick()
        onNodeWithText(text(R.string.schedule_dialog_confirm_add)).performClick()
        onNodeWithText(date).performScrollTo().assertIsDisplayed()
        onNodeWithText(enable).assertIsDisplayed()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText(save))
        val config = (activity.application as ShiftApplication).port.settings.config
        onNodeWithText(save).performClick()
        runBlocking {
            withTimeout(15000) { config.first { it.rules.calendar.exceptions[today] == DayException.ENABLE } }
        }
        activityRule.scenario.recreate()
        waitUntil(15000) { onAllNodesWithText(schedule).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(schedule).performClick()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText(date))
        onNodeWithText(enable).assertIsDisplayed()
    }

    @Test @Config(sdk = [34], qualifiers = "zh-rCN-w840dp-h500dp-land")
    fun reselectDateAndEnforceNoteLimitInLandscape(): Unit = with(rule) {
        openPicker()
        val next = text(R.string.schedule_dialog_next)
        onNodeWithText(next).performClick()
        onNodeWithText(text(R.string.schedule_dialog_reselect, dateLabel(LocalDate.now()))).performClick()
        onNodeWithText(next).performClick()
        onNodeWithText(text(R.string.schedule_dialog_skip)).assertIsSelected()
        val field = onNodeWithText(text(R.string.schedule_note_label)).performScrollTo()
        val add = onNodeWithText(text(R.string.schedule_dialog_confirm_add))
        val note = "请假".repeat(25)
        field.performTextReplacement(note + "日")
        onNodeWithText(text(R.string.schedule_note_error, 50)).assertExists()
        add.assertIsNotEnabled()
        field.performTextReplacement(note)
        onNodeWithText(text(R.string.schedule_note_count, 50, 50)).assertExists()
        add.assertIsEnabled().performClick()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text(R.string.schedule_exception_skip)))
        onNodeWithText(note).assertIsDisplayed()
    }
}
