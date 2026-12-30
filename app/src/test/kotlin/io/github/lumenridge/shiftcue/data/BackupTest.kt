package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.*
import java.io.ByteArrayOutputStream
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
}
