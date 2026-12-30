package io.github.lumenridge.shiftcue.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChecksumTest {
    private val apk = "ShiftCue.apk"
    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun acceptsSingleDigestInEitherCaseWithOptionalBom() {
        assertEquals(hash, checksumForApk("\uFEFF${hash.uppercase()}\r\n", apk))
    }

    @Test fun picksTheExactApkFromTextBinaryAndBsdListings() {
        val other = "0".repeat(64)
        for (entry in listOf("$hash  $apk", "$hash *$apk", "$hash ./$apk", "SHA256 ($apk) = $hash")) {
            val listing = "$other  Other$apk\n$entry\n$other  $apk.sig"
            assertEquals(entry, hash, checksumForApk(listing, apk))
        }
    }

    @Test fun rejectsWrongNamesMalformedDigestsAndConflictingEntries() {
        val other = "0".repeat(64)
        for (listing in listOf(
            "$hash  Other$apk", "SHA256 ($apk.sig) = $hash", "${hash.drop(1)}  $apk",
            "$hash\n$other  Other.apk", "$hash\n$other", "$hash  $apk\n$other *$apk",
        )) {
            assertNull(listing, checksumForApk(listing, apk))
        }
    }
}
