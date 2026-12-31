package io.github.lumenridge.shiftcue.platform

import android.Manifest.permission.*
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.NotificationManager.*
import android.location.LocationManager
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.WorkCalendar
import io.github.lumenridge.shiftcue.runtime.*
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationChannelTest {
    // Set up the simulated OS before the first channel registration, as on an upgrade.
    private val app = RuntimeEnvironment.getApplication()
    private val runtime = AndroidRuntime(app)
    private val manager = requireNotNull(app.getSystemService(NotificationManager::class.java))
    private val config = ShiftCueConfig(place = PlaceProfile(latitude = 0.0, longitude = 0.0))

    @Before fun grantPermissions() {
        shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION, POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(requireNotNull(app.getSystemService(LocationManager::class.java))).setLocationEnabled(true)
    }

    private fun channels(arrival: Int, departure: Int = arrival, silent: Boolean = false) {
        fun create(id: String, importance: Int) {
            manager.createNotificationChannel(NotificationChannel(id, id, importance).apply {
                if (silent) setSound(null, null)
            })
        }
        create(ReminderNotifications.ARRIVAL, arrival)
        create(ReminderNotifications.OFF_DUTY, departure)
    }

    private fun send(offDuty: Boolean, test: Boolean) =
        ReminderNotifications.send(app, config, LocalDate.now(), offDuty, test)

    private suspend fun enable() {
        // Keep Android's real permission/channel checks; isolate persistence and alarm side effects.
        var saved = RunState()
        val port = object : RuntimePort by runtime {
            override suspend fun config() = config
            override suspend fun calendar() = WorkCalendar()
            override suspend fun read() = saved
            override suspend fun write(value: RunState) { saved = value }
            override fun alarm(kind: Alarm, time: ZonedDateTime?) {}
            override fun stop() {}
            override suspend fun log(event: LogEvent) {}
        }
        ShiftRuntime(port).enable()
        assertTrue(saved.enabled)
    }

    @Test fun newChannelsStillRequestHighImportance() {
        ReminderNotifications.createChannels(app)
        for (id in listOf(ReminderNotifications.ARRIVAL, ReminderNotifications.OFF_DUTY)) {
            assertEquals(IMPORTANCE_HIGH, manager.getNotificationChannel(id).importance)
        }
        assertEquals(IMPORTANCE_LOW, manager.getNotificationChannel(ReminderNotifications.MONITOR).importance)
    }

    @Test fun silentHighImportanceChannelIsAnAdvisoryNotADenial() {
        channels(IMPORTANCE_HIGH, silent = true)
        val health = ReminderNotifications.health(app)
        assertTrue(health.ready)
        assertTrue(health.departure.suggestAdjustment)
        send(true, false)
        assertEquals(1, manager.activeNotifications.size)
    }

    @Test fun defaultImportanceAllowsMasterSwitch() = runBlocking {
        channels(IMPORTANCE_DEFAULT)
        assertEquals(IMPORTANCE_DEFAULT, manager.getNotificationChannel(ReminderNotifications.ARRIVAL).importance)
        assertEquals(listOf(true, true, true, true, true), runtime.health())
        assertTrue(ReminderNotifications.health(app).arrival.suggestAdjustment)
        enable()
    }

    @Test fun defaultImportanceDeliversBothFormalAndBothTestNotifications() {
        channels(IMPORTANCE_DEFAULT)
        for (kind in ReminderKind.entries) send(kind.offDuty, kind.test)
        assertEquals(setOf(101, 102, 103, 104), manager.activeNotifications.map { it.id }.toSet())
        for (item in manager.activeNotifications) {
            val expected = if (item.id == 102 || item.id == 104) ReminderNotifications.OFF_DUTY
                else ReminderNotifications.ARRIVAL
            assertEquals(expected, item.notification.channelId)
        }
    }

    @Test fun lowAndMinimumImportanceWithNoSoundAreNonBlocking() = runBlocking {
        channels(IMPORTANCE_LOW, IMPORTANCE_MIN, silent = true)
        enable()
        for (kind in ReminderKind.entries) send(kind.offDuty, kind.test)
        assertEquals(4, manager.activeNotifications.size)
    }

    @Test fun disabledChannelBlocksEnablingAndItsOwnPostsOnly() = runBlocking {
        channels(IMPORTANCE_NONE, IMPORTANCE_DEFAULT)
        assertFalse(runtime.health()[2])
        assertTrue(runCatching { enable() }.exceptionOrNull() is IllegalStateException)
        for (test in listOf(false, true)) {
            assertThrows(IllegalStateException::class.java) { send(false, test) }
            send(true, test)
        }
        assertEquals(setOf(102, 104), manager.activeNotifications.map { it.id }.toSet())
    }

    @Test fun systemNotificationSwitchAndRuntimePermissionStillBlockBothKinds() {
        channels(IMPORTANCE_HIGH)
        fun blocked() {
            assertFalse(ReminderNotifications.ready(app))
            for (kind in ReminderKind.entries) {
                assertThrows(IllegalStateException::class.java) { send(kind.offDuty, kind.test) }
            }
            assertTrue(manager.activeNotifications.isEmpty())
        }
        shadowOf(manager).setNotificationsEnabled(false)
        blocked()
        shadowOf(manager).setNotificationsEnabled(true)
        shadowOf(app).denyPermissions(POST_NOTIFICATIONS)
        blocked()
    }
}
