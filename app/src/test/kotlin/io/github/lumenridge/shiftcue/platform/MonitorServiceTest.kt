package io.github.lumenridge.shiftcue.platform

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Notification
import android.app.NotificationManager
import android.location.LocationManager
import android.location.LocationManager.GPS_PROVIDER
import android.os.Looper
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.WorkCalendar
import io.github.lumenridge.shiftcue.runtime.*
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS", application = MonitorServiceTest.TestApp::class)
class MonitorServiceTest {
    class TestApp : ShiftApplication() {
        override val runtime by lazy {
            // Freeze the shift inside a working window. Use real settings, service and notifications.
            val storage = object : RuntimePort by port {
                override suspend fun read() = RunState(enabled = true)
                override suspend fun calendar() = WorkCalendar()
                override fun ready() = true
                override suspend fun log(event: LogEvent) {}
            }
            ShiftRuntime(storage) { ZonedDateTime.parse("2026-01-05T09:10:00+08:00") }
        }
    }

    @Test fun languageChangesUpdateOnlyTheActiveNotificationWithoutReplacingTheGpsListener() {
        val app = RuntimeEnvironment.getApplication() as TestApp
        val notices = requireNotNull(app.getSystemService(NotificationManager::class.java))
        shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, POST_NOTIFICATIONS)
        shadowOf(notices).setNotificationsEnabled(true)
        val place = PlaceProfile("Building 7", latitude = 0.0, longitude = 0.0)
        runBlocking { app.port.settings.save(ShiftCueConfig(place)) }

        val controller = Robolectric.buildService(MonitorService::class.java).create()
        val service = controller.get()
        val locations = shadowOf(requireNotNull(service.getSystemService(LocationManager::class.java)))
        locations.setLocationEnabled(true)
        locations.setProviderEnabled(GPS_PROVIDER, true)
        val main = shadowOf(Looper.getMainLooper())
        fun checkStatus(language: String) {
            val status = notices.activeNotifications.single()
            assertEquals(100, status.id)
            assertEquals(language, service.getString(R.string.language_code))
            val extras = status.notification.extras
            assertEquals(service.getString(R.string.notices_monitor_title),
                extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertTrue(extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains(place.placeName))
        }

        try {
            controller.startCommand(0, 1)
            // Let IO registration finish while advancing only work posted to the main thread.
            for (attempt in 1..1000) {
                main.idle()
                if (locations.getLocationUpdateListeners(GPS_PROVIDER).isNotEmpty()) break
                Thread.sleep(5)
            }
            val listener = locations.getLocationUpdateListeners(GPS_PROVIDER).single()
            checkStatus("en")

            RuntimeEnvironment.setQualifiers("+ja-rJP")
            service.onConfigurationChanged(service.resources.configuration)
            checkStatus("ja")
            assertSame(listener, locations.getLocationUpdateListeners(GPS_PROVIDER).single())

            RuntimeEnvironment.setQualifiers("+zh-rCN")
            AppLanguages.refresh(app)
            main.idle()
            checkStatus("zh-CN")
            assertSame(listener, locations.getLocationUpdateListeners(GPS_PROVIDER).single())
        } finally {
            controller.destroy()
        }
        AppLanguages.refresh(app)
        main.idle()
        assertTrue(notices.activeNotifications.isEmpty())
    }
}
