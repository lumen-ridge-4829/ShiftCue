package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.*
import io.github.lumenridge.shiftcue.domain.calendar.CalendarRules
import io.github.lumenridge.shiftcue.domain.calendar.DayException
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BackupTest {
    @Test fun roundTripRestoresUserFieldsWithoutRuntimeState() = runBlocking {
        val input = ShiftCueConfig(PlaceProfile("示例点", 0.0, 0.0), targetAppPackage = "example.demo")
        val buffer = ByteArrayOutputStream()
        Backup.write(input, buffer)
        val text = buffer.toString("UTF-8")
        assertFalse(text.contains("arrival"))
        assertFalse(text.contains("enabled"))
        assertEquals(input, Backup.read(text.byteInputStream()))
    }

    @Test fun malformedDocumentsNeverReachTheWriteTransaction() {
        for (document in listOf("{}", "{", "null", ConfigCodec.encode(ShiftCueConfig()).replace("540", "961"))) {
            assertThrows(IllegalArgumentException::class.java) { Backup.read(document.byteInputStream()) }
        }
    }

    @Test fun exceptionNoteWithFiftyCharactersRoundTripsAndFiftyOneAreRejected() {
        val date = LocalDate.of(2030, 1, 2)
        val calendar = CalendarRules(exceptions = mapOf(date to DayException.SKIP))
        val note = "勤務📅".repeat(16) + "例外"
        val input = ShiftCueConfig(rules = RuleProfile(calendar = calendar, exceptionNotes = mapOf(date to note)))
        val buffer = ByteArrayOutputStream()
        Backup.write(input, buffer)
        val text = buffer.toString("UTF-8")
        assertEquals(input, Backup.read(text.byteInputStream()))

        val tooLong = note + "日"
        val invalidBackup = text.replace(note, tooLong)
        assertNotEquals(text, invalidBackup)
        assertThrows(IllegalArgumentException::class.java) { Backup.read(invalidBackup.byteInputStream()) }
        assertThrows(IllegalArgumentException::class.java) {
            input.rules.copy(exceptionNotes = mapOf(date to tooLong))
        }
    }
}
