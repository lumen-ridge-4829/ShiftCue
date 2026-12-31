package io.github.lumenridge.shiftcue.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.CalendarMode
import io.github.lumenridge.shiftcue.domain.calendar.DayException
import io.github.lumenridge.shiftcue.domain.calendar.HolidayRegion
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConfigPersistenceTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private val defaults = ShiftCueConfig()
    private val date = LocalDate.of(2030, 1, 2)
    private val edited = defaults.copy(
        place = defaults.place.copy(
            placeName = "测试地点",
            latitude = 0.0,
            longitude = 0.0,
            radiusMeters = 375,
            maxAccuracyMeters = 40,
            conservativeMode = false,
        ),
        rules = defaults.rules.copy(
            calendar = defaults.rules.calendar.copy(
                mode = CalendarMode.CHINA_STATUTORY,
                region = HolidayRegion.JAPAN,
                sourceUrl = "https://calendar.example.org/japan.json",
                weekdays = setOf(DayOfWeek.SATURDAY),
                exceptions = mapOf(date to DayException.ENABLE, date.plusDays(1) to DayException.SKIP),
            ),
            windowStart = LocalTime.of(7, 30),
            windowEnd = LocalTime.of(8, 15),
            offDutyEnabled = false,
            workDurationMinutes = 465,
            earliestOffDutyTime = LocalTime.of(16, 15),
            useEarliestFloor = false,
            exceptionNotes = mapOf(date to "换班：\"本周\""),
        ),
        targetAppPackage = "example.fixture.app",
    )

    @Test fun backupsRoundTripEverySettingIncludingExplicitNulls() {
        for (config in listOf(defaults, edited)) {
            val json = ConfigCodec.encode(config)
            assertEquals(config, ConfigCodec.decode(json))
            assertFalse(json.contains("\"enabled\""))
        }
    }

    @Test fun priorBackupDefaultsToMainlandWithoutAUrl() {
        val settings = defaults.copy(rules = defaults.rules.copy(
            calendar = defaults.rules.calendar.copy(
                mode = CalendarMode.CHINA_STATUTORY,
                exceptions = mapOf(date to DayException.ENABLE),
            ),
            exceptionNotes = mapOf(date to "换班"),
        ))
        val old = ConfigCodec.encode(settings).replace("\"version\":2", "\"version\":1")
            .replace("\"region\":\"CN_MAINLAND\",\"sourceUrl\":null,", "")
        assertEquals(settings, Backup.read(old.byteInputStream()))
    }

    @Test fun malformedOrIncompleteBackupIsRejectedBeforeSaving() {
        val json = ConfigCodec.encode(defaults)
        val invalidBackups = listOf(
            json.dropLast(1),
            json.replace("\"version\":2", "\"version\":3"),
            json.replace("\"version\":2", "\"version\":1,\"version\":2"),
            json.replace("\"version\":2", "\"enabled\":true,\"version\":2"),
            json.replace("\"sourceUrl\":null", "\"sourceUrl\":\"http://example.org/file\""),
            json.replace("CN_MAINLAND", "INVALID"),
            json.replace("\"region\":\"CN_MAINLAND\",", ""),
            json.replace("\"longitude\":null", "\"longitude\":0"),
            json.replace("\"latitude\":null", "\"latitude\":95"),
            json.replace("\"radiusMeters\":200", "\"radiusMeters\":\"200\""),
            json.replace("\"maxAccuracyMeters\":100", "\"maxAccuracyMeters\":301"),
            json.replace("\"conservativeMode\":true", "\"conservativeMode\":\"true\""),
            json.replace("\"windowStart\":\"09:00\"", "\"windowStart\":\"10:28\""),
            json.replace("\"windowEnd\":\"10:30\"", "\"windowEnd\":\"oops\""),
            json.replace("\"workDurationMinutes\":540", "\"workDurationMinutes\":961"),
            json.replace("\"weekdays\"", "\"missingWeekdays\""),
            json.replace("\"MONDAY\"", "\"SOMEDAY\""),
            json.replace("\"exceptions\":{}", "\"exceptions\":{\"2030-02-30\":\"SKIP\"}"),
            json.replace("\"exceptionNotes\":{}", "\"exceptionNotes\":{\"2030-01-02\":\"note\"}"),
        )
        invalidBackups.forEach { backup ->
            assertThrows(IllegalArgumentException::class.java) { ConfigCodec.decode(backup) }
        }
    }

    @Test fun storedSettingsSurviveReopenAndFailedImport() = runBlocking {
        val file = File(temporaryFolder.root, "settings.preferences_pb")
        withStore(file) { store ->
            assertEquals(defaults, store.config.first())
            store.save(edited)
            val failure = runCatching { store.save(ConfigCodec.decode("{")) }.exceptionOrNull()
            org.junit.Assert.assertTrue(failure is IllegalArgumentException)
            assertEquals(edited, store.config.first())
        }
        withStore(file) { store -> assertEquals(edited, store.config.first()) }
    }

    private suspend fun withStore(file: File, block: suspend (ConfigStore) -> Unit) {
        val job = Job()
        val preferences = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job),
            produceFile = { file },
        )
        try {
            block(ConfigStore(preferences))
        } finally {
            job.cancelAndJoin()
        }
    }
}
