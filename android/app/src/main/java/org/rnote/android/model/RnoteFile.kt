package org.rnote.android.model

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class RnoteError(message: String) : Exception(message)

/** Container IO for `.rnote` files: gzip-compressed JSON, atomic replacement. */
object RnoteFile {
    const val FORMAT_VERSION = "0.15.0"
    private const val MAX_DECODED_BYTES = 512L * 1024 * 1024

    fun compress(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(maxOf(bytes.size / 2, 1024))
        GZIPOutputStream(output).use { it.write(bytes) }
        return output.toByteArray()
    }

    fun decompress(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(maxOf(bytes.size * 2, 4096))
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_DECODED_BYTES) {
                    throw RnoteError("The decoded document exceeds the supported size.")
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    fun read(file: File): ByteArray = decompress(file.readBytes())

    /** Writes through a temporary file so a failure cannot truncate the document. */
    fun writeAtomically(file: File, bytes: ByteArray) {
        val parent = file.absoluteFile.parentFile ?: throw RnoteError("Invalid document path.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw RnoteError("Could not create the document folder.")
        }
        val temporary = File.createTempFile(".rnote-", ".tmp", parent)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            if (!temporary.renameTo(file)) {
                file.outputStream().use { it.write(bytes) }
                temporary.delete()
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    fun copyTo(input: InputStream, target: File) {
        writeAtomically(target, input.readBytes())
    }
}
