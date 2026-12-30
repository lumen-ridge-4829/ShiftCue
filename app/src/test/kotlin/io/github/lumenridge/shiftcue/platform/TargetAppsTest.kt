package io.github.lumenridge.shiftcue.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetAppsTest {
    private val ownPackage = "example.reminders"
    private val calendar = LaunchableApp(packageName = "example.calendar", label = "示例日历")
    private val notes = LaunchableApp(packageName = "example.journal", label = "Notes")
    private val apps = listOf(
        calendar,
        LaunchableApp(packageName = ownPackage, label = "日历提醒"),
        notes,
        calendar,
    )

    @Test
    fun listsOtherAppsOncePerPackage() {
        val result = TargetApps.list(apps, ownPackage, query = "")

        assertEquals(2, result.size)
        assertEquals(setOf(calendar, notes), result.toSet())
    }

    @Test
    fun searchesByLabelAndExcludesTheCurrentApp() {
        assertEquals(listOf(calendar), TargetApps.list(apps, ownPackage, query = " 日历 "))
    }

    @Test
    fun searchesByPackageNameIgnoringCase() {
        assertEquals(listOf(notes), TargetApps.list(apps, ownPackage, query = "JOURNAL"))
    }

    @Test
    fun opensTheSelectedAppWithoutReturningHome() {
        val opened = TargetApps.open(
            packageName = calendar.packageName,
            tryLaunch = { it == calendar.packageName },
            openHome = { error("Successful launches should stay in the target app") },
            showMissing = { error("The target app is available") },
        )

        assertTrue(opened)
    }

    @Test
    fun reminderOnlyReturnsHomeAndAllowsRecordingTheNotificationClick() {
        var homeOpened = false
        val opened = TargetApps.open(
            packageName = null,
            tryLaunch = { error("Reminder-only mode has no target app") },
            openHome = { homeOpened = true },
            showMissing = { error("Reminder-only mode does not report a missing app") },
        )

        assertTrue(opened)
        assertTrue(homeOpened)
    }

    @Test
    fun missingAppShowsTheConfigurationHintAndReturnsHomeWithoutRecordingTheClick() {
        var homeOpened = false
        var message: String? = null
        val opened = TargetApps.open(
            packageName = calendar.packageName,
            tryLaunch = { false },
            openHome = { homeOpened = true },
            showMissing = { message = it },
        )

        assertFalse(opened)
        assertTrue(homeOpened)
        assertEquals("未找到所选应用，请重新配置", message)
    }
}
