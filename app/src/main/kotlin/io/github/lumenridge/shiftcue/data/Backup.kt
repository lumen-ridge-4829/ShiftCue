package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import java.io.InputStream
import java.io.OutputStream

/** Streams come from SAF. No runtime keys, logs, or permissions are portable. */
object Backup {
    fun read(input: InputStream): ShiftCueConfig = ConfigCodec.decode(input.readDocument())

    fun write(config: ShiftCueConfig, output: OutputStream) = output.use {
        val bytes = ConfigCodec.encode(config).encodeToByteArray()
        require(bytes.size <= 1_048_576) { "Backup exceeds 1 MiB" }
        it.write(bytes)
    }
}
