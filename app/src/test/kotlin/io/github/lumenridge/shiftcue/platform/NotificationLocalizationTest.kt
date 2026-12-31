package io.github.lumenridge.shiftcue.platform

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.res.Configuration
import android.net.Uri
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.domain.RuleProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationLocalizationTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = requireNotNull(app.getSystemService(NotificationManager::class.java))

    @Before fun allowNotifications() {
        shadowOf(app).grantPermissions(POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
    }

    private fun localized(locale: Locale) = app.createConfigurationContext(Configuration().apply { setLocale(locale) })

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun Notification.body() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private data class Copy(
        val locale: Locale,
        val monitorTitle: String,
        val monitorBody: String,
        val arrivalTitle: String,
        val arrivalBody: String,
        val departureTitle: String,
        val departureBody: String,
        val testArrivalTitle: String,
        val testDepartureTitle: String,
    )

    @Test fun monitorFormalAndTestRemindersUseTheDisplayLanguage() {
        val config = ShiftCueConfig(
            place = PlaceProfile(placeName = "Building 7"),
            rules = RuleProfile(workDurationMinutes = 61),
            targetAppPackage = "example.clock",
        )
        val cases = listOf(
            Copy(
                Locale.US,
                monitorTitle = "Checking for arrival",
                monitorBody = "Waiting for arrival at Building 7. Monitoring stops at 10:30.",
                arrivalTitle = "Arrived at Building 7",
                arrivalBody = "Tap to open the selected app and start the clock-out timer",
                departureTitle = "Work hours complete",
                departureBody = "You’ve worked 1 hour 1 minute today (earliest clock-out: 18:00). Tap to open the selected app",
                testArrivalTitle = "[Test] Arrival reminder",
                testDepartureTitle = "[Test] Off-duty reminder",
            ),
            Copy(
                Locale.SIMPLIFIED_CHINESE,
                monitorTitle = "上班位置监听中",
                monitorBody = "正在等待到达「Building 7」（10:30 自动结束）",
                arrivalTitle = "已到达「Building 7」",
                arrivalBody = "点击打开目标应用并开始下班计时",
                departureTitle = "已满工时，可以下班啦",
                departureBody = "今日已满1小时1分钟（不早于 18:00），点击打开目标应用",
                testArrivalTitle = "[测试] 上班到岗提醒",
                testDepartureTitle = "[测试] 下班提醒",
            ),
            Copy(
                Locale.JAPAN,
                monitorTitle = "勤務地への到着を確認中",
                monitorBody = "「Building 7」への到着を待っています（10:30 に自動終了）。",
                arrivalTitle = "「Building 7」に到着しました",
                arrivalBody = "タップして選択したアプリを開き、退勤までの計測を開始",
                departureTitle = "退勤できる時間になりました",
                departureBody = "今日の勤務時間が 1時間1分 に達しました（退勤は 18:00 以降）。タップして選択したアプリを開く",
                testArrivalTitle = "[テスト] 出勤リマインダー",
                testDepartureTitle = "[テスト] 退勤リマインダー",
            ),
        )

        for (copy in cases) {
            val localized = localized(copy.locale)
            val monitor = ReminderNotifications.monitor(localized, config)
            assertEquals(copy.monitorTitle, monitor.title())
            assertEquals(copy.monitorBody, monitor.body())

            for (kind in ReminderKind.entries) {
                ReminderNotifications.send(localized, config, LocalDate.now(), kind.offDuty, kind.test)
            }
            val notices = manager.activeNotifications.associate { it.id to it.notification }
            val arrival = notices.getValue(ReminderKind.ARRIVAL.notificationId)
            assertEquals(copy.arrivalTitle, arrival.title())
            assertEquals(copy.arrivalBody, arrival.body())
            val departure = notices.getValue(ReminderKind.OFF_DUTY.notificationId)
            assertEquals(copy.departureTitle, departure.title())
            assertEquals(copy.departureBody, departure.body())
            assertEquals(copy.testArrivalTitle, notices.getValue(ReminderKind.TEST_ARRIVAL.notificationId).title())
            assertEquals(copy.testDepartureTitle, notices.getValue(ReminderKind.TEST_OFF_DUTY.notificationId).title())
        }
    }

    @Test fun englishDepartureFormatsPluralUnitsWithoutTheEarliestClockOut() {
        val localized = localized(Locale.US)
        val durations = mapOf(0 to "0 minutes", 1 to "1 minute", 60 to "1 hour", 122 to "2 hours 2 minutes")
        for ((minutes, formatted) in durations) {
            val config = ShiftCueConfig(rules = RuleProfile(workDurationMinutes = minutes, useEarliestFloor = false))
            ReminderNotifications.send(localized, config, LocalDate.now(), offDuty = true)
            val notification = manager.activeNotifications.single().notification
            assertEquals("You’ve worked $formatted today. Tap to return to Home", notification.body())
        }
    }

    @Test fun changingLanguageRefreshesChannelMetadataAndRetainsSettings() {
        val monitor = ReminderNotifications.MONITOR
        val arrival = ReminderNotifications.ARRIVAL
        val departure = ReminderNotifications.OFF_DUTY
        val names = mapOf(
            monitor to R.string.notices_channel_monitor,
            arrival to R.string.notices_channel_arrival,
            departure to R.string.notices_channel_departure,
        )
        val descriptions = mapOf(
            monitor to R.string.notices_channel_monitor_description,
            arrival to R.string.notices_channel_arrival_description,
            departure to R.string.notices_channel_departure_description,
        )
        val importance = mapOf(
            monitor to NotificationManager.IMPORTANCE_DEFAULT,
            arrival to NotificationManager.IMPORTANCE_NONE,
            departure to NotificationManager.IMPORTANCE_LOW,
        )
        val customSound = Uri.parse("content://example.sounds/shift")
        for ((id, level) in importance) {
            manager.createNotificationChannel(NotificationChannel(id, id, level).apply {
                enableVibration(id == monitor)
                setSound(if (id == monitor) customSound else null, null)
                setShowBadge(false)
            })
        }

        val seenNames = mutableSetOf<String>()
        val seenDescriptions = mutableSetOf<String>()
        for (locale in listOf(Locale.SIMPLIFIED_CHINESE, Locale.JAPAN, Locale.US)) {
            val localized = localized(locale)
            ReminderNotifications.createChannels(localized)
            assertEquals(importance.keys, manager.notificationChannels.map { it.id }.toSet())
            for ((id, level) in importance) {
                val channel = manager.getNotificationChannel(id)
                val name = localized.getString(names.getValue(id))
                val description = localized.getString(descriptions.getValue(id))
                assertEquals(name, channel.name.toString())
                assertEquals(description, channel.description)
                assertTrue(seenNames.add(name))
                assertTrue(seenDescriptions.add(description))
                assertEquals(level, channel.importance)
                assertEquals(id == monitor, channel.shouldVibrate())
                assertEquals(if (id == monitor) customSound else null, channel.sound)
                assertFalse(channel.canShowBadge())
            }
        }
    }
}
