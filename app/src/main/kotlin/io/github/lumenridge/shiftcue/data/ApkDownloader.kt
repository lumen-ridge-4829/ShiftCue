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

class DownloadFailure(val reason: String) : IOException(reason)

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
            val apk = release.apk ?: throw DownloadFailure("此版本未提供 APK")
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
                    throw DownloadFailure("APK 的 SHA-256 校验失败，请重新下载")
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
            throw DownloadFailure("无法读取 SHA-256 校验文件")
        }
        return checksumForApk(text, apkName) ?: throw DownloadFailure("未找到此 APK 的有效 SHA-256 校验值")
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
                if (received > limit) throw DownloadFailure("校验文件超过 1 MiB")
                if (file.size > 0 && received > file.size) throw DownloadFailure("下载文件超过声明大小")
                consume(buffer, count, received)
            }
        }
        if (received == 0L || (file.size > 0 && received != file.size)) throw DownloadFailure("下载文件不完整")
    }
}
