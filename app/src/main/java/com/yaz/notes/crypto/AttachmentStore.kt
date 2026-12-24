package com.yaz.notes.crypto

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Images, audio and files, encrypted one by one with [FileCrypto], inside
 * filesDir, which is private to the app. Notally kept them in the shared
 * media folder, where the media scanner and any app with photo access could
 * read them.
 *
 * Names are random, so a file name tells nothing about the note.
 */
class AttachmentStore(context: Context) {

    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "media")
    private val cache = File(appContext.cacheDir, "media")

    fun newName(): String = UUID.randomUUID().toString().replace("-", "")

    /**
     * Encrypts [input] into a new file and returns its name. The stream stays
     * open: the caller owns it, which matters when it is one entry of a zip.
     * A stream longer than [maxCount] bytes, or without end, is stopped there:
     * [PastLimitException], and no file is left. -1 reads all of it.
     */
    suspend fun write(input: InputStream, maxCount: Long = -1): String = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val name = newName()
        val file = File(directory, name)
        // One byte more than allowed is read, so a stream of exactly the limit passes.
        val bounded = if (maxCount < 0) input else BoundedInputStream(input, maxCount + 1)
        try {
            file.outputStream().use { output ->
                FileCrypto.encrypt(KeyVault.mediaKey(appContext), bounded, output)
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        name
    }

    class PastLimitException : IOException("a stream past its limit")

    /**
     * Apache Commons IO's BoundedInputStream, its onMaxLength throwing: nothing past [maxCount] is pulled.
     * https://raw.githubusercontent.com/apache/commons-io/master/src/main/java/org/apache/commons/io/input/BoundedInputStream.java#L482-L484
     * https://raw.githubusercontent.com/apache/commons-io/master/src/main/java/org/apache/commons/io/input/BoundedInputStream.java#L540-L580
     * https://raw.githubusercontent.com/apache/commons-io/master/src/main/java/org/apache/commons/io/input/BoundedInputStream.java#L635-L637
     * (Apache-2.0, The Apache Software Foundation)
     * not ported: skip, available, afterRead (platform: encryption only reads)
     */
    private class BoundedInputStream(input: InputStream, private val maxCount: Long) : FilterInputStream(input) {
        private var count = 0L

        private fun isMaxCount() = maxCount >= 0 && count >= maxCount

        private fun onMaxLength(): Nothing = throw PastLimitException()

        override fun read(): Int {
            if (isMaxCount()) onMaxLength()
            val b = super.read()
            if (b >= 0) count++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (isMaxCount()) onMaxLength()
            val n = super.read(b, off, toReadLen(len.toLong()).toInt())
            if (n > 0) count += n
            return n
        }

        private fun toReadLen(len: Long) = if (maxCount >= 0) minOf(len, maxCount - count) else len
    }

    /**
     * [name]'s sealed file copied into a new one of its own, whose name is returned, a buffer at a time, never the
     * whole of it in memory nor in clear. The copy opens with the same key, and deleting either leaves the other. A
     * copy that fails leaves nothing behind. Kotlin's File.copyTo, called as it is:
     * https://raw.githubusercontent.com/JetBrains/kotlin/master/libraries/stdlib/jvm/src/kotlin/io/files/Utils.kt#copyTo
     * not ported: copyTo (platform: the standard library's own)
     */
    suspend fun copy(name: String): String = withContext(Dispatchers.IO) {
        val target = newName()
        try {
            File(directory, name).copyTo(target = File(directory, target), overwrite = false)
        } catch (e: Exception) {
            File(directory, target).delete()
            throw e
        }
        target
    }

    /** Writes the clear content of [name] into [output], without holding it in memory. */
    suspend fun copyTo(name: String, output: OutputStream): Unit = withContext(Dispatchers.IO) {
        File(directory, name).inputStream().use { input ->
            FileCrypto.decrypt(KeyVault.mediaKey(appContext), input, output)
        }
    }

    fun names(): List<String> = directory.listFiles()?.map { it.name } ?: emptyList()

    /**
     * The length of [name]'s clear content, told by the sealed file's length without reading it: Tink's plaintext
     * size, on FileCrypto's layout (a header, then a length and a tag around each segment).
     * https://raw.githubusercontent.com/tink-crypto/tink-java/main/src/main/java/com/google/crypto/tink/subtle/StreamingAeadSeekableDecryptingChannel.java#L80-L102
     * (Apache-2.0, Google)
     * not ported: lastCiphertextSegmentSize, firstSegmentOffset (platform: no seeking here)
     */
    fun plaintextSize(name: String): Long {
        val ciphertextChannelSize = File(directory, name).length()
        val ciphertextOffset = FileCrypto.MAGIC.length + FileCrypto.PREFIX_SIZE
        val ciphertextOverhead = Int.SIZE_BYTES + FileCrypto.TAG_BITS / Byte.SIZE_BITS
        val ciphertextSegmentSize = FileCrypto.CHUNK_SIZE + ciphertextOverhead
        val fullSegments = (ciphertextChannelSize - ciphertextOffset) / ciphertextSegmentSize
        val remainder = (ciphertextChannelSize - ciphertextOffset) % ciphertextSegmentSize
        val numberOfSegments = if (remainder > 0) fullSegments + 1 else fullSegments
        val overhead = numberOfSegments * ciphertextOverhead + ciphertextOffset
        if (overhead > ciphertextChannelSize) throw IOException("Ciphertext is too short")
        return ciphertextChannelSize - overhead
    }

    /**
     * Whole file in memory. For images and small files only: past [threshold] bytes it is refused before it is read,
     * and the copy is bounded too.
     */
    suspend fun read(name: String, threshold: Int = MAX_READ): ByteArray = withContext(Dispatchers.IO) {
        if (plaintextSize(name) > threshold) throw IOException("a file past $threshold bytes is not read into memory")
        val output = ThresholdingOutputStream(threshold)
        File(directory, name).inputStream().use { input ->
            FileCrypto.decrypt(KeyVault.mediaKey(appContext), input, output)
        }
        output.toByteArray()
    }

    /**
     * Apache Commons IO's ThresholdingOutputStream, its threshold reached throwing: nothing grows past it.
     * https://raw.githubusercontent.com/apache/commons-io/master/src/main/java/org/apache/commons/io/output/ThresholdingOutputStream.java#L104-L124
     * https://raw.githubusercontent.com/apache/commons-io/master/src/main/java/org/apache/commons/io/output/ThresholdingOutputStream.java#L260-L278
     * (Apache-2.0, The Apache Software Foundation)
     * not ported: thresholdExceeded (platform: the first excess throws)
     * not ported: getStream (platform: ByteArrayOutputStream is it)
     */
    private class ThresholdingOutputStream(private val threshold: Int) : ByteArrayOutputStream() {
        private var written = 0L

        private fun checkThreshold(count: Int) {
            if (written + count > threshold) thresholdReached()
        }

        private fun thresholdReached(): Nothing = throw IOException("a file past $threshold bytes")

        override fun write(b: ByteArray, off: Int, len: Int) {
            checkThreshold(len)
            super.write(b, off, len)
            written += len
        }
    }

    /**
     * Decrypts into the cache folder and returns the file, for players that
     * need to seek. The cache is cleared on every start.
     */
    suspend fun decryptToCache(name: String, suffix: String): File = withContext(Dispatchers.IO) {
        cache.mkdirs()
        val target = File(cache, "$name$suffix")
        if (!target.isFile) {
            val temp = File(cache, "$name$suffix.part")
            try {
                File(directory, name).inputStream().use { input ->
                    temp.outputStream().use { output ->
                        FileCrypto.decrypt(KeyVault.mediaKey(appContext), input, output)
                    }
                }
                temp.renameTo(target)
            } finally {
                temp.delete()
            }
        }
        target
    }

    suspend fun delete(name: String): Boolean = withContext(Dispatchers.IO) {
        File(directory, name).delete()
    }

    suspend fun sizeOf(name: String): Long = withContext(Dispatchers.IO) {
        File(directory, name).length()
    }

    /**
     * Removes files no note points at any more, last modified before [before] (epoch millis): a picture written
     * between the rows read and the folder listed has no row in [keep] yet. Returns how many went.
     */
    suspend fun deleteOrphans(keep: Set<String>, before: Long): Int = withContext(Dispatchers.IO) {
        val files = directory.listFiles() ?: return@withContext 0
        var removed = 0
        for (file in files) {
            if (file.name !in keep && file.lastModified() < before && file.delete()) removed += 1
        }
        removed
    }

    /** Clear text copies never outlive a session. */
    suspend fun clearCache(): Unit = withContext(Dispatchers.IO) {
        cache.listFiles()?.forEach { it.delete() }
    }

    companion object {
        /** The isolated decoder reads no more than this (DecoderService's MAX_INPUT), so nothing larger is a picture. */
        const val MAX_READ = 40 * 1024 * 1024
    }
}
