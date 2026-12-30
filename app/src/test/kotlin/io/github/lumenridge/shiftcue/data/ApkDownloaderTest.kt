package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.update.Release
import io.github.lumenridge.shiftcue.domain.update.ReleaseAsset
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkDownloaderTest {
    @get:Rule val cache = TemporaryFolder()
    private val apk = ReleaseAsset("ShiftCue.apk", "https://example.org/app", 3L)
    private val release = Release("v2", "ShiftCue", "", "", apk, null)
    private val checksum = ReleaseAsset("SHA256SUMS", "https://example.org/sums", 0L)
    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    private fun withSums(sums: String) = ApkDownloader(cache.root) { url, consume ->
        val content = when (url) {
            apk.url -> "abc"
            checksum.url -> sums
            else -> error("Unexpected asset")
        }
        consume(content.byteInputStream())
    }

    @Test fun validatesTheApkAgainstItsOwnEntry() = runBlocking {
        val sums = "${"0".repeat(64)}  other.apk\n$hash *ShiftCue.apk\n"
        val downloader = withSums(sums)
        val checked = release.copy(checksum = checksum.copy(size = sums.length.toLong()))
        assertEquals("abc", downloader.download(checked) { _, _ -> }.readText())
    }

    @Test fun checksumMismatchMissingEntryAndExcessDataAllFailClosed() {
        for (sums in listOf("0".repeat(64), "$hash  other.apk", "invalid", hash + " ".repeat(1_048_576))) {
            val downloader = withSums(sums)
            assertThrows(DownloadFailure::class.java) {
                runBlocking { downloader.download(release.copy(checksum = checksum)) { _, _ -> } }
            }
            assertTrue(cache.root.walk().none { it.isFile })
        }
    }

    @Test fun truncatedChecksumCannotBeUsedEvenWithACompleteDigest() {
        val downloader = withSums(hash)
        val checked = release.copy(checksum = checksum.copy(size = 120))
        assertThrows(DownloadFailure::class.java) {
            runBlocking { downloader.download(checked) { _, _ -> } }
        }
        assertTrue(cache.root.walk().none { it.isFile })
    }

    @Test fun unreadableChecksumIsReportedAsAValidationFailure() {
        val downloader = ApkDownloader(cache.root) { _, consume ->
            consume(byteArrayOf(0xC0.toByte()).inputStream())
        }
        assertThrows(DownloadFailure::class.java) {
            runBlocking { downloader.download(release.copy(checksum = checksum)) { _, _ -> } }
        }
        assertTrue(cache.root.walk().none { it.isFile })
    }

    @Test fun streamsToFixedCachePathAndPublishesOnlyAfterCompletion() = runBlocking {
        val bytes = ByteArray(200_000) { it.toByte() }
        val downloader = ApkDownloader(cache.root) { _, consume -> consume(bytes.inputStream()) }
        val asset = apk.copy(name = "../../outside.apk", size = bytes.size.toLong())
        val progress = mutableListOf<Long>()
        val ready = downloader.download(release.copy(apk = asset)) { received, total ->
            assertFalse(downloader.readyFile.exists())
            assertEquals(asset.size, total)
            progress += received
        }
        assertTrue(progress.size > 1)
        assertTrue(progress.zipWithNext().all { (a, b) -> a < b })
        assertEquals(asset.size, progress.last())
        assertEquals(downloader.readyFile, ready)
        assertEquals(File(cache.root, "updates").canonicalFile, ready.canonicalFile.parentFile)
        assertTrue(ready.readBytes().contentEquals(bytes))
    }

    @Test fun unknownSizeAcceptsNonEmptyDataAndReplacesOldPackage() = runBlocking {
        val downloader = ApkDownloader(cache.root) { _, consume -> consume("abc".byteInputStream()) }
        val directory = cache.newFolder("updates")
        val unrelated = File(directory, "another.part").apply { writeText("keep") }
        downloader.readyFile.writeText("old")
        val ready = downloader.download(release.copy(apk = apk.copy(size = 0))) { _, total ->
            assertEquals(0L, total)
            assertEquals("old", downloader.readyFile.readText())
        }
        assertEquals("abc", ready.readText())
        assertEquals("keep", unrelated.readText())
    }

    @Test fun rejectsTruncationOverflowAndEmptyUnknownSizeWithoutLeavingFiles() {
        for ((size, content) in listOf(3L to "ab", 3L to "abcd", 0L to "")) {
            val downloader = ApkDownloader(cache.root) { _, consume -> consume(content.byteInputStream()) }
            assertThrows(DownloadFailure::class.java) {
                runBlocking { downloader.download(release.copy(apk = apk.copy(size = size))) { _, _ -> } }
            }
            assertTrue(cache.root.walk().none { it.isFile })
        }
    }

    @Test fun interruptedNetworkKeepsTheLastGoodPackageAndCleansOnlyItsPartialFile() {
        val downloader = ApkDownloader(cache.root) { _, consume ->
            consume("abc".byteInputStream())
            throw IOException("connection lost")
        }
        val directory = cache.newFolder("updates")
        val unrelated = File(directory, "another.part").apply { writeText("keep") }
        File(directory, "ShiftCue.apk.part").writeText("abandoned")
        downloader.readyFile.writeText("old")
        assertThrows(IOException::class.java) {
            runBlocking { downloader.download(release) { _, _ -> } }
        }
        assertEquals("old", downloader.readyFile.readText())
        assertEquals(setOf(unrelated, downloader.readyFile), directory.listFiles()!!.toSet())
    }

    @Test fun cancellationStopsReadingAndDiscardsPartialPackage() {
        val downloader = ApkDownloader(cache.root) { _, consume -> consume(ByteArray(200_000).inputStream()) }
        var callbacks = 0
        assertThrows(CancellationException::class.java) {
            runBlocking {
                downloader.download(release.copy(apk = apk.copy(size = 0))) { _, _ ->
                    callbacks++
                    cancel()
                }
            }
        }
        assertEquals(1, callbacks)
        assertTrue(cache.root.walk().none { it.isFile })
    }
}
