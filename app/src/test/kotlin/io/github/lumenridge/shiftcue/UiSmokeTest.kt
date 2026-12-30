package io.github.lumenridge.shiftcue

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h850dp")
class UiSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun freshInstallAndNavigation(): Unit = with(rule) {
        waitUntil(15000) { onAllNodesWithText("概览").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("自动提醒总开关").performClick()
        onNodeWithText("前往配置地点").performClick()
        waitForIdle()
        for (tab in listOf("日程", "联动", "诊断", "地点", "概览")) {
            onNodeWithText(tab).performClick()
            waitForIdle()
            onNodeWithText(tab).assertIsSelected()
        }
        activityRule.scenario.recreate()
        waitUntil(15000) { onAllNodesWithText("概览").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("概览").assertIsSelected()
    }

    @Test @Config(sdk = [34], qualifiers = "w840dp-h500dp-land-night")
    fun railAndCalendar(): Unit = with(rule) {
        waitUntil(15000) { onAllNodesWithText("日程").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("日程").performClick()
        waitForIdle()
        onNodeWithText("上班监听窗口").assertIsDisplayed()
        onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        onNodeWithText("离线法定日历").performClick()
        waitForIdle()
        onNodeWithText("中国大陆法定调休离线包", substring = true).assertExists()
        onNodeWithText("联动").performClick()
        waitForIdle()
        onNodeWithText("选择已安装应用").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("仅提醒，不打开任何应用").assertIsDisplayed()
    }

    @Test @Config(sdk = [34], qualifiers = "w320dp-h720dp")
    fun largeText(): Unit = with(rule) {
        waitUntil(15000) { onAllNodesWithText("诊断").fetchSemanticsNodes().isNotEmpty() }
        runOnUiThread {
            org.robolectric.RuntimeEnvironment.setFontScale(1.5f)
        }
        activityRule.scenario.recreate()
        waitUntil(15000) { onAllNodesWithText("诊断").fetchSemanticsNodes().isNotEmpty() }
        runOnUiThread { check(activity.resources.configuration.fontScale == 1.5f) }
        for (tab in listOf("概览", "地点", "日程", "联动", "诊断")) {
            onNodeWithText(tab).assertIsDisplayed()
        }
        onNodeWithText("诊断").performClick()
        waitForIdle()
        onNodeWithText("实时定位诊断").assertIsDisplayed()
        onNodeWithText("去配置地点").performClick()
        waitForIdle()
        onNodeWithText("地点围栏").assertIsDisplayed()
    }
}
