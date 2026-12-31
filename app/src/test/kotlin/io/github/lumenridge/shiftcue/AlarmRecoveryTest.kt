package io.github.lumenridge.shiftcue

import android.Manifest.permission.*
import android.app.AlarmManager
import android.app.NotificationManager
import android.location.LocationManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.domain.RuleProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.CalendarRules
import io.github.lumenridge.shiftcue.domain.calendar.WorkCalendar
import io.github.lumenridge.shiftcue.platform.AppLanguages
import io.github.lumenridge.shiftcue.platform.ReminderNotifications
import io.github.lumenridge.shiftcue.platform.ShiftApplication
import io.github.lumenridge.shiftcue.runtime.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = AlarmRecoveryTest.TestApp::class)
class AlarmRecoveryTest {
    // Control only the clock and saved shift. Keep Android permission checks, scheduling and posting.
    class TestApp : ShiftApplication() {
        private val zone = ZoneId.systemDefault()
        private val day = LocalDate.now(zone)
        var now: ZonedDateTime = day.atTime(19, 41).atZone(zone)
        private val settings = ShiftCueConfig(
            place = PlaceProfile(latitude = 0.0, longitude = 0.0),
            rules = RuleProfile(calendar = CalendarRules(weekdays = DayOfWeek.values().toSet())),
        )
        var saved = RunState(
            enabled = true,
            start = Start(day, day.atTime(10, 44).atZone(zone).toInstant(), manual = true),
        )
        val posted = Channel<Unit>(Channel.UNLIMITED)
        val scheduled = Channel<Unit>(Channel.UNLIMITED)

        override val runtime by lazy {
            val storage = object : RuntimePort by port {
                override suspend fun config() = settings
                override suspend fun calendar() = WorkCalendar(settings.rules.calendar)
                override suspend fun read() = saved
                override suspend fun write(value: RunState) { saved = value }
                override suspend fun log(event: LogEvent) {}
                override fun alarm(kind: Alarm, time: ZonedDateTime?) {
                    port.alarm(kind, time)
                    if (kind == Alarm.DUE) scheduled.trySend(Unit)
                }
                override fun notify(config: ShiftCueConfig, day: LocalDate, offDuty: Boolean) {
                    port.notify(config, day, offDuty)
                    posted.trySend(Unit)
                }
            }
            ShiftRuntime(storage) { now }
        }
    }

    @Test fun languageChangeRetainsReservationAndTheThreeAlarmTimes() {
        val app = RuntimeEnvironment.getApplication() as TestApp
        val alarms = requireNotNull(app.getSystemService(AlarmManager::class.java))
        val notices = requireNotNull(app.getSystemService(NotificationManager::class.java))
        shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION, POST_NOTIFICATIONS)
        shadowOf(notices).setNotificationsEnabled(true)
        shadowOf(requireNotNull(app.getSystemService(LocationManager::class.java))).setLocationEnabled(true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val before = app.saved.copy(
            arrival = Delivery(app.now.toLocalDate(), app.now.minusHours(10).toInstant(), submitted = false),
        )
        app.saved = before
        @Suppress("DEPRECATION")
        fun pending() = shadowOf(alarms).scheduledAlarms.associate {
            shadowOf(it.operation).savedIntent.action to it.triggerAtMs
        }
        fun awaitSchedule() = runBlocking { withTimeout(10_000) { app.scheduled.receive() } }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitSchedule()
            val original = pending()
            assertEquals(setOf("START", "END", "DUE"), original.keys)
            scenario.onActivity { activity ->
                AppLanguages.select(activity, "ja") { assertTrue(it) }
                assertEquals("ja", AppLanguages.selection(activity))
            }
            scenario.recreate()
            awaitSchedule()
            assertEquals(original, pending())
            assertEquals(before, app.saved)
            assertTrue(notices.activeNotifications.isEmpty())
        }
    }

    @Test fun returningWithoutBroadcastRearmsFutureDueAndFreshLaunchCatchesUpOnce() {
        val app = RuntimeEnvironment.getApplication() as TestApp
        val alarms = requireNotNull(app.getSystemService(AlarmManager::class.java))
        val notices = requireNotNull(app.getSystemService(NotificationManager::class.java))
        shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION, POST_NOTIFICATIONS)
        shadowOf(notices).setNotificationsEnabled(true)
        shadowOf(requireNotNull(app.getSystemService(LocationManager::class.java))).setLocationEnabled(true)
        val tomorrow = app.now.plusDays(1)
        val window = mapOf(
            "START" to tomorrow.withHour(9).withMinute(0).toInstant().toEpochMilli(),
            "END" to tomorrow.withHour(10).withMinute(30).toInstant().toEpochMilli(),
        )
        fun await(signal: Channel<Unit>) = runBlocking { withTimeout(10_000) { signal.receive() } }
        // Robolectric exposes the actual PendingIntent only through this field.
        @Suppress("DEPRECATION")
        fun pending() = shadowOf(alarms).scheduledAlarms.associate {
            shadowOf(it.operation).savedIntent.action to it.triggerAtMs
        }

        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await(app.scheduled)
            assertTrue(pending().isEmpty())
            scenario.moveToState(Lifecycle.State.CREATED)
            ShadowAlarmManager.setCanScheduleExactAlarms(true) // No broadcast is dispatched.
            assertTrue(pending().isEmpty())
            scenario.moveToState(Lifecycle.State.RESUMED)
            await(app.scheduled)
            assertEquals(window + ("DUE" to app.now.withMinute(44).toInstant().toEpochMilli()), pending())
            assertTrue(notices.activeNotifications.isEmpty())
        }

        // OEM skipped the grant broadcast again. The previous Activity is gone and
        // the OS cleared the alarms, but the saved shift still belongs to today.
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        alarms.cancelAll()
        app.now = app.now.plusMinutes(4)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await(app.scheduled)
            await(app.posted)
            assertEquals(window, pending())
            val notice = notices.activeNotifications.single()
            assertEquals(102, notice.id)
            assertEquals(ReminderNotifications.OFF_DUTY, notice.notification.channelId)
            notices.cancel(102)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            await(app.scheduled)
            assertEquals(window, pending())
            assertTrue(notices.activeNotifications.isEmpty())
        }
    }
}
