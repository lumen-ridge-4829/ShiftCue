package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.update.Release
import io.github.lumenridge.shiftcue.domain.update.ReleaseAsset
import io.github.lumenridge.shiftcue.domain.update.checksumForApk
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class DownloadError {
    MISSING_APK, CHECKSUM_MISMATCH, CHECKSUM_UNREADABLE, CHECKSUM_MISSING,
    CHECKSUM_TOO_LARGE, FILE_TOO_LARGE, FILE_INCOMPLETE,
}

class DownloadFailure(val reason: DownloadError) : IOException(reason.name)

// Activity recreation can start a new request while the old one is still unwinding.
private val downloadLock = Mutex()

class ApkDownloader(
    private val cacheDir: File,
    private val asset: suspend (String, suspend (InputStream) -> Unit) -> Unit = PublicHttps::asset,
) {
    private val directory = File(cacheDir, "updates")
    val readyFile = File(directory, "ShiftCue.apk")
    private val partial = File(directory, "ShiftCue.apk.part")

    suspend fun download(release: Release, onProgress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
        downloadLock.withLock {
            val apk = release.apk ?: throw DownloadFailure(DownloadError.MISSING_APK)
            Files.createDirectories(directory.toPath())
            Files.deleteIfExists(partial.toPath())
            try {
                val expected = release.checksum?.let { readChecksum(it, apk.name) }
                val digest = expected?.let { MessageDigest.getInstance("SHA-256") }
                partial.outputStream().use { output ->
                    transfer(apk) { buffer, count, received ->
                        output.write(buffer, 0, count)
                        digest?.update(buffer, 0, count)
                        onProgress(received, apk.size)
                    }
                }
                if (digest != null && digest.digest().toHexString() != expected) {
                    throw DownloadFailure(DownloadError.CHECKSUM_MISMATCH)
                }
                currentCoroutineContext().ensureActive()
                Files.move(partial.toPath(), readyFile.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                readyFile
            } finally {
                Files.deleteIfExists(partial.toPath())
            }
        }
    }

    private suspend fun readChecksum(file: ReleaseAsset, apkName: String): String {
        val output = ByteArrayOutputStream()
        transfer(file, limit = 1_048_576) { buffer, count, _ -> output.write(buffer, 0, count) }
        val text = try {
            output.toByteArray().decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            throw DownloadFailure(DownloadError.CHECKSUM_UNREADABLE)
        }
        return checksumForApk(text, apkName) ?: throw DownloadFailure(DownloadError.CHECKSUM_MISSING)
    }

    private suspend fun transfer(
        file: ReleaseAsset,
        limit: Long = Long.MAX_VALUE,
        consume: (ByteArray, Int, Long) -> Unit,
    ) {
        var received = 0L
        asset(file.url) { input ->
            val context = currentCoroutineContext()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                context.ensureActive()
                val count = input.read(buffer)
                context.ensureActive()
                if (count < 0) break
                received += count
                if (received > limit) throw DownloadFailure(DownloadError.CHECKSUM_TOO_LARGE)
                if (file.size > 0 && received > file.size) throw DownloadFailure(DownloadError.FILE_TOO_LARGE)
                consume(buffer, count, received)
            }
        }
        if (received == 0L || (file.size > 0 && received != file.size)) {
            throw DownloadFailure(DownloadError.FILE_INCOMPLETE)
        }
    }
}
