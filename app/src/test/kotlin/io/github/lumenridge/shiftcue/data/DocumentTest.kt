package io.github.lumenridge.shiftcue.data

import org.junit.Assert.*
import org.junit.Test

class DocumentTest {
    @Test fun boundedUtf8InputDoesNotTruncateOrReplaceErrors() {
        assertEquals("日历", "\uFEFF日历".byteInputStream().readDocument())
        assertThrows(IllegalArgumentException::class.java) { ByteArray(1_048_577).inputStream().readDocument() }
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            byteArrayOf(0xC0.toByte()).inputStream().readDocument()
        }
    }
}
