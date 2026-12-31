package io.github.lumenridge.shiftcue

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.platform.LaunchableApp
import io.github.lumenridge.shiftcue.ui.LinkScreen
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueSpacing
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-rUS-w320dp-h720dp-xhdpi")
class TargetSummaryTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app = LaunchableApp("example.clock", "Office Clock")

    @Test fun reminderOnlyKeepsTheFullSummaryReadable() =
        checkSummary(null, emptyList(), "No app opens", "Reminder only")

    @Test fun installedBadgeFollowsAppNameAndPackage() =
        checkSummary(app.packageName, listOf(app), app.label, "Installed")

    @Test fun unavailableBadgeFollowsWarningAndPackage() =
        checkSummary(app.packageName, emptyList(), "Selected app unavailable", "Unavailable")

    @Test fun narrowWindowAloneStacksTheBadge() =
        checkSummary(null, emptyList(), "No app opens", "Reminder only", fontScale = 1f)

    @Test @Config(qualifiers = "en-rUS-w390dp-h850dp-xhdpi")
    fun largeFontAloneStacksTheBadge() =
        checkSummary(null, emptyList(), "No app opens", "Reminder only", width = 390, fontScale = 1.3f)

    @Test @Config(qualifiers = "en-rUS-w390dp-h850dp-xhdpi")
    fun regularWindowKeepsTheBadgeInline() =
        checkSummary(null, emptyList(), "No app opens", "Reminder only", width = 390, fontScale = 1f, stacked = false)

    private fun checkSummary(
        target: String?,
        apps: List<LaunchableApp>,
        title: String,
        status: String,
        width: Int = 320,
        fontScale: Float = 1.5f,
        stacked: Boolean = true,
    ) {
        RuntimeEnvironment.setFontScale(fontScale)
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val config = activity.resources.configuration
            assertEquals(width, config.screenWidthDp)
            assertEquals(fontScale, config.fontScale, 0f)
            activity.setContent {
                ShiftCueTheme {
                    Box(Modifier.padding(horizontal = ShiftCueSpacing.screenHorizontalPadding)) {
                        LinkScreen(ShiftCueConfig(targetAppPackage = target), apps) {}
                    }
                }
            }
            val label = rule.onNodeWithText(title).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            val badgeNode = rule.onNodeWithText(status).assertIsDisplayed()
            val badge = badgeNode.fetchSemanticsNode().boundsInRoot
            val lastLine = rule.onNodeWithText(target ?: title).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("$title: ${layout.lineCount} lines, ${layout.size.width}px wide", layout.lineCount <= 2)
            if (target == null && stacked) assertEquals("Empty state should fit on one line", 1, layout.lineCount)
            assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
            val badgeLayouts = mutableListOf<TextLayoutResult>()
            badgeNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(badgeLayouts) }
            assertEquals("Badge text should fit on one line", 1, badgeLayouts.single().lineCount)
            if (stacked) {
                assertTrue("Expected $status below $lastLine, got $badge", badge.top >= lastLine.bottom)
            } else {
                assertTrue(badge.left >= lastLine.right && badge.top < lastLine.bottom && badge.bottom > lastLine.top)
            }
        }
    }
}
