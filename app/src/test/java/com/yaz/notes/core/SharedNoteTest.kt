package com.yaz.notes.core

import android.app.Application
import android.content.Intent
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import android.text.SpannableString
import android.text.style.URLSpan
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.crypto.KeyVault
import com.yaz.notes.model.NoteRules
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.lang.reflect.Modifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

/**
 * What another app shares, read as hostile: NotallyX's generateBaseNote as ported (core/SharedNote.kt), over the
 * intents and streams a sender can write, its providers registered as Robolectric's ShadowContentResolver and
 * ShadowPackageManager take them.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/ModelExtensions.kt#generateBaseNote
 * https://developer.android.com/privacy-and-security/risks/content-resolver
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class SharedNoteTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(60)
    private val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(60)

    /** A stream without end, counting what is pulled from it. */
    private class Endless : InputStream() {
        var pulled = 0L
        override fun read(): Int {
            pulled++
            return 'a'.code
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            b.fill('a'.code.toByte(), off, off + len)
            pulled += len
            return len
        }
    }

    private fun provider(authority: String, owner: String) {
        shadowOf(application.packageManager).addOrUpdateProvider(
            ProviderInfo().apply {
                this.authority = authority
                packageName = owner
                name = "$owner.Provider"
                applicationInfo = android.content.pm.ApplicationInfo().also { it.packageName = owner }
            },
        )
    }

    private fun stream(uri: String, bytes: ByteArray): Uri = Uri.parse(uri).also {
        shadowOf(application.contentResolver).registerInputStreamSupplier(it) { ByteArrayInputStream(bytes) }
    }

    @Before
    fun setUp() {
        provider("gallery", "org.other")
        provider("com.yaz.notes.own", application.packageName)
        ShadowToast.reset()
    }

    private fun send(type: String = "text/plain", build: Intent.() -> Unit = {}): Intent =
        Intent(Intent.ACTION_SEND).setType(type).apply(build)

    private fun pictures(uris: List<Uri>): Intent = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))

    private fun read(intent: Intent): SharedNote = intent.generateBaseNote(application)

    private fun said(): String? {
        ShadowLooper.idleMainLooper()
        return ShadowToast.getTextOfLatestToast()
    }

    @Test
    fun `the subject is the title and the text the body`() {
        val note = read(
            send {
                putExtra(Intent.EXTRA_SUBJECT, "A\ntitle\u0007")
                putExtra(Intent.EXTRA_TEXT, "Words\n\tkept\u0000\r")
            },
        )
        assertEquals("A title", note.title)
        assertEquals("Words\n\tkept", note.text)
        assertNull(said())
    }

    @Test
    fun `a long title is cut to 200 characters, never through one`() {
        val note = read(send { putExtra(Intent.EXTRA_SUBJECT, "a".repeat(199) + "\uD83C\uDF3F" + "tail") })
        assertEquals("a".repeat(199), note.title)
    }

    @Test
    fun `a styled text comes as its plain words`() {
        val styled = SpannableString("See here").apply { setSpan(URLSpan("https://example.org"), 4, 8, 0) }
        assertEquals("See here", read(send { putExtra(Intent.EXTRA_TEXT, styled) }).text)
    }

    @Test
    fun `a text file is read, bad UTF-8 as the replacement character`() {
        val uri = stream("content://gallery/a.md", "ok ".toByteArray() + byteArrayOf(0xC3.toByte(), 0x28))
        val note = read(send("text/markdown") { putExtra(Intent.EXTRA_STREAM, uri) })
        assertEquals("ok \uFFFD(", note.text)
        assertTrue(note.images.isEmpty())
    }

    @Test
    fun `a text past the longest body is cut there and said`() {
        val note = read(send { putExtra(Intent.EXTRA_TEXT, "a".repeat(NoteRules.MAX_BODY_CHAR_LENGTH + 5)) })
        assertEquals(393_216, NoteRules.MAX_BODY_CHAR_LENGTH)
        assertEquals(NoteRules.MAX_BODY_CHAR_LENGTH, note.text.length)
        assertEquals("Too long, the end was left out", said())
    }

    @Test
    fun `an endless stream is pulled no further than the longest body`() {
        val endless = Endless()
        val uri = Uri.parse("content://gallery/endless.txt")
        shadowOf(application.contentResolver).registerInputStream(uri, endless)
        val note = read(send { putExtra(Intent.EXTRA_STREAM, uri) })
        assertEquals(NoteRules.MAX_BODY_CHAR_LENGTH, note.text.length)
        assertTrue("pulled ${endless.pulled}", endless.pulled <= NoteRules.MAX_BODY_CHAR_LENGTH + 32 * 1024)
    }

    @Test
    fun `an endless picture is stopped at the limit and its file deleted`() {
        val key = KeyVault::class.java.getDeclaredField("mediaCache").apply { isAccessible = true }
        key.set(if (Modifier.isStatic(key.modifiers)) null else KeyVault, ByteArray(32) { it.toByte() })
        try {
            val media = File(application.filesDir, "media").apply { deleteRecursively() }
            val endless = Endless()
            val store = AttachmentStore(application)
            val refused = runCatching { runBlocking { store.write(endless, 100_000) } }.exceptionOrNull()
            assertTrue(refused is AttachmentStore.PastLimitException)
            assertTrue(media.listFiles().orEmpty().isEmpty())
            assertEquals(100_001L, endless.pulled)
            // One exactly at the limit is kept.
            val name = runBlocking { store.write(ByteArrayInputStream(ByteArray(100_000)), 100_000) }
            assertEquals(100_000L, store.plaintextSize(name))
        } finally {
            KeyVault.forgetCache()
        }
    }

    @Test
    fun `thirty pictures at most, and the rest is said`() {
        val uris = (1..31).map { stream("content://gallery/$it", jpeg) }
        val note = read(pictures(uris))
        assertEquals(uris.take(30), note.images)
        assertEquals("Only 30 pictures kept", said())
    }

    @Test
    fun `a file address, our own provider and one that cannot be resolved are refused`() {
        val own = File(application.filesDir, "secret").apply { writeBytes(jpeg) }
        val refused = listOf(
            Uri.fromFile(own),
            stream("content://com.yaz.notes.own/secret", jpeg),
            stream("content://0@com.yaz.notes.own/secret", jpeg),
            stream("content://10%40com.yaz.notes.own/secret", jpeg),
            stream("content://nobody/secret", jpeg),
            stream("android.resource://gallery/secret", jpeg),
        )
        for (uri in refused) {
            ShadowToast.reset()
            val note = read(pictures(listOf(uri)))
            assertEquals(uri.toString(), emptyList<Uri>(), note.images)
            assertEquals("That picture could not be added", said())
            assertEquals("", read(send { putExtra(Intent.EXTRA_STREAM, uri) }).text)
        }
        // Another app's, its user named, is taken.
        val theirs = stream("content://0@gallery/1", jpeg)
        assertEquals(listOf(theirs), read(pictures(listOf(theirs))).images)
    }

    @Test
    fun `what the bytes say is not a picture is refused, whatever the sender says`() {
        val dressed = stream("content://gallery/photo.jpg", zip)
        val real = stream("content://gallery/real", jpeg)
        val note = read(pictures(listOf(dressed, real)))
        assertEquals(listOf(real), note.images)
        assertEquals("That picture could not be added", said())
    }

    @Test
    fun `extras of the wrong type are nothing`() {
        val note = read(
            send("image/*") {
                putExtra(Intent.EXTRA_SUBJECT, 7)
                putExtra(Intent.EXTRA_TEXT, Bundle())
                putExtra(Intent.EXTRA_STREAM, "content://gallery/1")
            },
        )
        assertTrue(note.isEmpty)
        assertEquals("Nothing to add", said())
        val list = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf<Parcelable>(Bundle()))
        assertTrue(read(list).isEmpty)
    }

    // A Parcelable of a class this app does not have: a known one marshalled, its name then changed in the bytes.
    // https://developer.android.com/reference/android/os/Parcel#marshall()
    @Test
    fun `a Parcelable of an unknown class is nothing`() {
        val sent = Intent(Intent.ACTION_SEND).setType("image/*")
            .putExtra(Intent.EXTRA_STREAM, android.graphics.Rect(1, 2, 3, 4))
            .putExtra(Intent.EXTRA_TEXT, "kept or not")
        val out = Parcel.obtain()
        sent.writeToParcel(out, 0)
        var bytes = out.marshall()
        var changed = 0
        for (charset in listOf(Charsets.UTF_16LE, Charsets.UTF_8)) {
            val name = "android.graphics.Rect".toByteArray(charset)
            val other = "android.graphics.Nope".toByteArray(charset)
            for (at in 0..bytes.size - name.size) {
                if (name.indices.all { bytes[at + it] == name[it] }) {
                    other.copyInto(bytes, at)
                    changed++
                }
            }
        }
        assertTrue("the class name was not found", changed > 0)
        val parcel = Parcel.obtain()
        parcel.unmarshall(bytes, 0, bytes.size)
        parcel.setDataPosition(0)
        val received = Intent.CREATOR.createFromParcel(parcel)
        assertTrue(read(received).images.isEmpty())
        out.recycle()
        parcel.recycle()
    }

    @Test
    fun `an empty share is empty and said`() {
        assertTrue(read(send { putExtra(Intent.EXTRA_TEXT, "  \n") }).isEmpty)
        assertEquals("Nothing to add", said())
    }
}
