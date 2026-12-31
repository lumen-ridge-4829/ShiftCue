package io.github.lumenridge.shiftcue

import android.content.res.Configuration
import android.icu.text.ListFormatter
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "zh-rCN-w360dp-h800dp")
class UiSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun freshInstallAndNavigation(): Unit = with(rule) {
        awaitUiText(R.string.navigation_home)
        assertViewport("zh", 360, 1f)
        assertPrivacyDialog()

        val masterSwitch = uiDescription(R.string.home_master_switch)
        masterSwitch.assertIsDisplayed().assertIsOff().performClick().assertIsOff()
        uiText(R.string.home_configure_workplace).performClick()
        waitForIdle()
        uiText(R.string.navigation_place).assertIsSelected()

        assertNavigationPages()
        selectTab(R.string.navigation_home)
        activityRule.scenario.recreate()
        awaitUiText(R.string.navigation_home)
        uiText(R.string.navigation_home).assertIsSelected()
    }

    @Test @Config(qualifiers = "ja-rJP-w840dp-h500dp-land-night")
    fun railAndCalendar(): Unit = with(rule) {
        awaitUiText(R.string.navigation_home)
        assertViewport("ja", 840, 1f)
        val configuration = activity.resources.configuration
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, configuration.orientation)
        assertEquals(Configuration.UI_MODE_NIGHT_YES, configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        assertPrivacyDialog()
        assertNavigationPages()

        selectTab(R.string.navigation_schedule)
        uiText(R.string.schedule_window_title).assertIsDisplayed()
        onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        uiText(R.string.schedule_mode_holidays).performClick()
        waitForIdle()
        uiText(R.string.schedule_pack_mainland).assertExists()

        selectTab(R.string.navigation_rules)
        uiText(R.string.place_link_choose_app).performScrollTo().performClick()
        waitForIdle()
        uiText(R.string.place_link_reminder_only_option).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h720dp")
    fun largeText(): Unit = with(rule) {
        awaitUiText(R.string.navigation_home)
        runOnUiThread { RuntimeEnvironment.setFontScale(1.5f) }
        activityRule.scenario.recreate()
        awaitUiText(R.string.navigation_home)
        assertViewport("en", 320, 1.5f)
        assertPrivacyDialog()
        assertNavigationPages()

        uiText(R.string.diagnostics_configure_place).performScrollTo().assertIsDisplayed().performClick()
        waitForIdle()
        uiText(R.string.navigation_place_title).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "en-rUS-w390dp-h850dp")
    fun diagnosticsAndRegionSwitchAreUsableOffline(): Unit = with(rule) {
        awaitUiText(R.string.navigation_home)
        selectTab(R.string.navigation_tools)
        onNode(hasScrollToIndexAction()).performScrollToNode(hasUiText(R.string.update_title))
        onNodeWithText(uiString(R.string.update_current_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
            .assertExists()
        uiText(R.string.update_check).assertIsEnabled()

        selectTab(R.string.navigation_schedule)
        onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        uiText(R.string.schedule_mode_holidays).performClick()
        uiText(R.string.schedule_region_japan).performScrollTo().performClick()
        uiText(R.string.schedule_pack_japan).assertExists()
        val years = ListFormatter.getInstance(activity.resources.configuration.locales[0]).format("2026", "2027")
        onNodeWithText(uiString(R.string.schedule_calendar_years, years)).assertExists()
        val refresh = uiText(R.string.schedule_refresh)
        refresh.assertIsEnabled()

        uiText(R.string.schedule_region_custom).performScrollTo().performClick()
        refresh.assertIsNotEnabled()
        uiText(R.string.schedule_advanced_show).performScrollTo().performClick()
        val source = uiText(R.string.schedule_source_url)
        source.performTextReplacement("http://example.org/calendar.json")
        refresh.assertIsNotEnabled()
        source.performTextReplacement("https://example.org/calendar.json")
        refresh.assertIsEnabled()
    }

    @Test fun healthExplainsReturningAfterAlarmAccessAndOptionalStartupSettings(): Unit = with(rule) {
        awaitUiText(R.string.navigation_home)
        onNode(hasScrollToIndexAction()).performScrollToNode(hasUiText(R.string.home_health))
        uiText(R.string.home_health_alarm_caption).performScrollTo().assertIsDisplayed()
        uiText(R.string.home_health_battery_caption).performScrollTo().assertIsDisplayed()

        val alarm = uiString(R.string.home_health_alarm)
        uiDescription(R.string.home_health_item_action, alarm).performScrollTo().performClick()
        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, intent.action)
        assertEquals("package:${activity.packageName}", intent.dataString)
    }

    @Test @Config(qualifiers = "en-rUS-w360dp-h800dp")
    fun standardEnglish() = checkViewport("en", 360)

    @Test @Config(qualifiers = "ja-rJP-w360dp-h800dp")
    fun standardJapanese() = checkViewport("ja", 360)

    @Test @Config(qualifiers = "ja-rJP-w320dp-h720dp")
    fun largeJapanese() = checkViewport("ja", 320, 1.5f)

    @Test @Config(qualifiers = "zh-rCN-w320dp-h720dp")
    fun largeChinese() = checkViewport("zh", 320, 1.5f)

    @Test @Config(qualifiers = "en-rUS-w840dp-h500dp-land-night")
    fun landscapeEnglish() = checkViewport("en", 840)

    @Test @Config(qualifiers = "zh-rCN-w840dp-h500dp-land-night")
    fun landscapeChinese() = checkViewport("zh", 840)

    @Test @Config(qualifiers = "en-rUS-w360dp-h800dp-night")
    fun nightEnglish() = checkViewport("en", 360)

    @Test @Config(qualifiers = "ja-rJP-w360dp-h800dp-night")
    fun nightJapanese() = checkViewport("ja", 360)

    @Test @Config(qualifiers = "zh-rCN-w360dp-h800dp-night")
    fun nightChinese() = checkViewport("zh", 360)

    private fun checkViewport(language: String, width: Int, scale: Float = 1f): Unit = with(rule) {
        awaitUiText(R.string.navigation_home)
        if (scale != 1f) {
            runOnUiThread { RuntimeEnvironment.setFontScale(scale) }
            activityRule.scenario.recreate()
            awaitUiText(R.string.navigation_home)
        }
        assertViewport(language, width, scale)
        assertNavigationPages()
    }

    private fun assertViewport(language: String, widthDp: Int, fontScale: Float) {
        val configuration = rule.activity.resources.configuration
        assertEquals(language, configuration.locales[0].language)
        assertEquals(widthDp, configuration.screenWidthDp)
        assertEquals(fontScale, configuration.fontScale, 0f)
    }

    private fun selectTab(@StringRes id: Int) = with(rule) {
        val tab = uiText(id)
        if (activity.resources.configuration.screenWidthDp < 360 && !tab.isDisplayed()) tab.performScrollTo()
        if (activity.resources.configuration.screenWidthDp == 360) {
            val scrolling = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
            tab.assert(!hasAnyAncestor(scrolling))
            uiText(R.string.navigation_privacy_label).assertIsDisplayed()
        }
        val layout = mutableListOf<TextLayoutResult>()
        onNodeWithText(uiString(id), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        val label = layout.single()
        // Compose can mark the paragraph wider than its measured node even when all
        // glyphs fit. Check the actual rendered line bounds and truncation instead.
        val clipped = (0 until label.lineCount).any { line ->
            label.isLineEllipsized(line) || label.getLineLeft(line) < -0.5f ||
                label.getLineRight(line) > label.multiParagraph.width + 0.5f ||
                label.getLineRight(line) - label.getLineLeft(line) > label.size.width + 0.5f ||
                label.getLineTop(line) < -0.5f || label.getLineBottom(line) > label.size.height + 0.5f
        }
        assertFalse(
            "${uiString(id)} size=${label.size} lines=${label.lineCount} width=${label.didOverflowWidth} " +
                "height=${label.didOverflowHeight} ellipsis=${label.isLineEllipsized(label.lineCount - 1)} " +
                "bounds=${label.getLineLeft(0)}..${label.getLineRight(0)} bottom=${label.getLineBottom(0)}",
            label.didOverflowHeight || clipped,
        )
        tab.assertIsDisplayed().performClick()
        waitForIdle()
        tab.assertIsSelected()
    }

    private fun assertNavigationPages() = with(rule) {
        selectTab(R.string.navigation_home)
        uiDescription(R.string.home_master_switch).assertIsDisplayed()
        selectTab(R.string.navigation_place)
        uiText(R.string.place_fence_preview).assertIsDisplayed()
        selectTab(R.string.navigation_schedule)
        uiText(R.string.schedule_window_title).assertIsDisplayed()
        selectTab(R.string.navigation_rules)
        uiText(R.string.place_link_target).assertIsDisplayed()
        selectTab(R.string.navigation_tools)
        uiText(R.string.diagnostics_location_title).assertIsDisplayed()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasUiText(R.string.language_change))
        uiText(R.string.language_change).performScrollTo().assertIsDisplayed().performClick()
        for (name in listOf("简体中文", "日本語", "English")) {
            onNode(hasText(name) and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
        }
        uiText(R.string.language_confirm).assertIsDisplayed()
        uiText(R.string.language_cancel).assertIsDisplayed().performClick()
        onNode(hasScrollToIndexAction()).performScrollToIndex(0)
    }

    private fun assertPrivacyDialog() = with(rule) {
        val privacyLabel = uiString(R.string.navigation_privacy_label)
        onNode(hasClickAction() and (hasText(privacyLabel) or hasContentDescription(privacyLabel)))
            .assertIsDisplayed().performClick()
        uiText(R.string.navigation_privacy_title).assertIsDisplayed()
        uiText(R.string.navigation_privacy_confirm).assertIsDisplayed().performClick()
        uiText(R.string.navigation_privacy_title).assertDoesNotExist()
    }
}
