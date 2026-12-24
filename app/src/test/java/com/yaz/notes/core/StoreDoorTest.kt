package com.yaz.notes.core

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.LongJob
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplicationPackageManager

/**
 * Requests.md point 6: Store's door on the JVM. Robolectric's package manager holds the Store packages, each with its
 * signer and its door, a provider used only for call() as Store's DoorProvider
 * https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/door/DoorProvider.kt
 * which keeps the methods it is called with. The configuration is Store's DoorProviderTest's (sdk 36, a plain
 * Application)
 * https://github.com/213YaZ786/Store/blob/main/app/src/test/java/com/yaz/store/data/door/DoorProviderTest.kt
 * and the signed packages are Frontr's SignedPackages and SigningPackageManager
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/core/link/SignedPackages.kt
 * The cases without Android come from Frontr's StoreLinkTest
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/core/update/StoreLinkTest.kt
 * not ported: digest (OurReaders' upper case table; the test holds the YAZ digest in StoreDoor's own form)
 * The unit tests run on the debug build (com.yaz.notes.debug, debuggable), so the debug Store counts here.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36], shadows = [StoreDoorTest.SigningPackageManager::class])
class StoreDoorTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        FakeDoor.calls.clear()
        SigningPackageManager.yaz.clear()
        // StoreDoor is an object, kept from one test to the next: its two flags go back to a new process's.
        // https://developer.android.com/reference/androidx/lifecycle/ProcessLifecycleOwner
        for (flag in listOf("armed", "storeOpened")) {
            StoreDoor::class.java.getDeclaredField(flag).apply { isAccessible = true }.setBoolean(StoreDoor, false)
        }
    }

    // Frontr's StoreLinkTest, its cases on StoreDoor.

    @Test
    fun `a release build looks for Store's release package only`() {
        assertEquals(listOf("com.yaz.store"), StoreDoor.packages(debug = false))
    }

    @Test
    fun `a debug build looks for the debug Store after the release one`() {
        assertEquals(listOf("com.yaz.store", "com.yaz.store.debug"), StoreDoor.packages(debug = true))
    }

    @Test
    fun `the door is the store package's own authority`() {
        assertEquals("com.yaz.store.door", StoreDoor.authority("com.yaz.store"))
        assertEquals("com.yaz.store.debug.door", StoreDoor.authority("com.yaz.store.debug"))
    }

    // The YAZ certificate's SHA-256, the one Store is signed with (Frontr's StoreLink.YAZ_CERT).
    @Test
    fun `the certificate is the YAZ certificate's SHA-256 digest of 32 bytes`() {
        val digest = StoreDoor.certificate()
        assertEquals(32, digest.size)
        assertEquals(0xf0, digest[0].toInt() and 0xff)
        assertEquals(0x1b, digest[31].toInt() and 0xff)
        assertArrayEquals(StoreDoor.hexBytes(YAZ), digest)
    }

    @Test
    fun `hex reads two digits a byte, upper or lower case`() {
        assertArrayEquals(byteArrayOf(0, 1, 127, -1), StoreDoor.hexBytes("00017fff"))
        assertArrayEquals(byteArrayOf(-86, -69), StoreDoor.hexBytes("AAbb"))
        assertTrue(StoreDoor.hexBytes("").isEmpty())
    }

    @Test
    fun `a name that is not Store's is not looked for`() {
        assertFalse("com.yaz.store.evil" in StoreDoor.packages(debug = true))
        assertFalse("com.yaz.store.debug" in StoreDoor.packages(debug = false))
    }

    // The gate of the update kit's UpdateGateTest: Store is told the app is left only out of sight and not busy.
    @Test
    fun `Store is told the app is left only out of sight and not busy`() {
        assertTrue(StoreDoor.storeLeaves(foreground = false, busy = false))
        assertFalse(StoreDoor.storeLeaves(foreground = true, busy = false))
        assertFalse(StoreDoor.storeLeaves(foreground = false, busy = true))
    }

    // Robolectric: the calls that reach Store's door, and those that never do.

    @Test
    fun `opened and left reach Store signed with our certificate`() {
        install(STORE, door = doorOf(STORE))
        SigningPackageManager.yaz += STORE
        grantDoor(STORE)
        assertEquals(STORE, StoreDoor.storePackage(app))
        runBlocking {
            StoreDoor.opened(app).join()
            StoreDoor.left(app).join()
        }
        assertEquals(listOf("opened", "left"), FakeDoor.calls.toList())
    }

    @Test
    fun `in a debug build the debug Store signed like the app is told`() {
        assertTrue(app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        signThisApp(OURS)
        install(STORE_DEBUG, OURS, door = doorOf(STORE_DEBUG))
        grantDoor(STORE_DEBUG)
        assertEquals(STORE_DEBUG, StoreDoor.storePackage(app))
        runBlocking {
            StoreDoor.opened(app).join()
            StoreDoor.left(app).join()
        }
        assertEquals(listOf("opened", "left"), FakeDoor.calls.toList())
    }

    @Test
    fun `nothing is sent when Store is absent`() {
        assertNull(StoreDoor.storePackage(app))
        assertFalse(StoreDoor.present(app))
        runBlocking {
            StoreDoor.opened(app).join()
            StoreDoor.left(app).join()
        }
        assertTrue(FakeDoor.calls.isEmpty())
    }

    // Store and the debug Store, each with its door and its permission given, but signed by a key that is not ours.
    @Test
    fun `nothing is sent to a Store signed by another key`() {
        signThisApp(OURS)
        install(STORE, OTHER, door = doorOf(STORE))
        install(STORE_DEBUG, OTHER, door = doorOf(STORE_DEBUG))
        grantDoor(STORE)
        grantDoor(STORE_DEBUG)
        assertNull(StoreDoor.storePackage(app))
        runBlocking {
            StoreDoor.opened(app).join()
            StoreDoor.left(app).join()
        }
        assertTrue(FakeDoor.calls.isEmpty())
    }

    // Store ours, but Android has not given Notes the door's permission (Store installed after Notes).
    @Test
    fun `nothing is sent while the door's permission is not held`() {
        install(STORE, door = doorOf(STORE))
        SigningPackageManager.yaz += STORE
        assertNull(StoreDoor.storePackage(app))
        runBlocking { StoreDoor.opened(app).join() }
        assertTrue(FakeDoor.calls.isEmpty())
    }

    // Store ours, but its door's authority declared by another package: the provider's package is compared first.
    @Test
    fun `nothing is sent to a door another package declares`() {
        install(STORE)
        SigningPackageManager.yaz += STORE
        grantDoor(STORE)
        install(SQUATTER, OTHER, door = doorOf(STORE, owner = SQUATTER))
        assertEquals(STORE, StoreDoor.storePackage(app))
        runBlocking {
            StoreDoor.opened(app).join()
            StoreDoor.left(app).join()
        }
        assertTrue(FakeDoor.calls.isEmpty())
    }

    // The wiring as NotesApplication arms it, on a lifecycle the test moves in place of ProcessLifecycleOwner's:
    // opened once at start, nothing while the app is in front, left at ON_STOP.
    @Test
    fun `Store is told the app opened, and left at ON_STOP once out of sight`() {
        install(STORE, door = doorOf(STORE))
        SigningPackageManager.yaz += STORE
        grantDoor(STORE)
        val owner = Owner()
        owner.registry.currentState = Lifecycle.State.CREATED
        StoreDoor.arm(app, lifecycle = owner.lifecycle)
        assertEquals("opened", FakeDoor.calls.poll(5, TimeUnit.SECONDS))
        owner.registry.currentState = Lifecycle.State.RESUMED
        StoreDoor.leave(app)
        assertNull(FakeDoor.calls.poll(300, TimeUnit.MILLISECONDS))
        owner.registry.currentState = Lifecycle.State.CREATED
        assertEquals("left", FakeDoor.calls.poll(5, TimeUnit.SECONDS))
        assertNull(FakeDoor.calls.poll(300, TimeUnit.MILLISECONDS))
    }

    // NotesApplication's busy: a backup, restore or import running (AppGraph's LongJob).
    // https://developer.android.com/reference/androidx/lifecycle/ProcessLifecycleOwner
    @Test
    fun `a running job holds left, and its end out of sight sends it`() {
        install(STORE, door = doorOf(STORE))
        SigningPackageManager.yaz += STORE
        grantDoor(STORE)
        val owner = Owner()
        owner.registry.currentState = Lifecycle.State.RESUMED
        val jobs = LongJob(CoroutineScope(Dispatchers.Default)) { StoreDoor.leave(app) }
        val end = CompletableDeferred<Unit>()
        StoreDoor.arm(app, busy = { jobs.isWorking.value }, lifecycle = owner.lifecycle)
        assertEquals("opened", FakeDoor.calls.poll(5, TimeUnit.SECONDS))
        assertTrue(jobs.launch { end.await() })
        assertFalse("one job at a time", jobs.launch { })
        owner.registry.currentState = Lifecycle.State.CREATED
        assertNull(FakeDoor.calls.poll(500, TimeUnit.MILLISECONDS))
        end.complete(Unit)
        assertEquals("left", FakeDoor.calls.poll(5, TimeUnit.SECONDS))
    }

    /** Installs [packageName] signed by [signers], with its [door] if any (SignedPackages.install). */
    private fun install(packageName: String, vararg signers: Signature, door: ProviderInfo? = null) {
        val signingInfo = Shadow.newInstanceOf(SigningInfo::class.java)
        shadowOf(signingInfo).setSignatures(arrayOf(*signers))
        val application = ApplicationInfo().apply { this.packageName = packageName }
        val info = PackageInfo().apply {
            this.packageName = packageName
            this.signingInfo = signingInfo
            @Suppress("DEPRECATION")
            signatures = arrayOf(*signers)
            applicationInfo = application
            if (door != null) providers = arrayOf(door.also { it.applicationInfo = application })
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    /** Signs the app running the test with [signer], so a debug Store signed alike matches (SignedPackages.signThisApp). */
    private fun signThisApp(signer: Signature) {
        val signingInfo = Shadow.newInstanceOf(SigningInfo::class.java)
        shadowOf(signingInfo).setSignatures(arrayOf(signer))
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).apply {
            this.signingInfo = signingInfo
            @Suppress("DEPRECATION")
            signatures = arrayOf(signer)
        }
    }

    /** Grants this app the door of Store's [storePackage], as Android does once both are installed (SignedPackages.grantDoor). */
    private fun grantDoor(storePackage: String) {
        shadowOf(app).grantPermissions("$storePackage.permission.DOOR")
    }

    /** Store's door as Store's manifest declares it: `<package>.door`, held by [owner]. */
    private fun doorOf(storePackage: String, owner: String = storePackage) = ProviderInfo().apply {
        authority = "$storePackage.door"
        packageName = owner
        name = FakeDoor::class.java.name
        exported = true
    }

    /** A lifecycle the test moves, in place of ProcessLifecycleOwner's. */
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    /**
     * Store's door: a provider used only for call(), every table method empty, as Store's DoorProvider; it keeps the
     * methods it was called with and answers a state, as Store's Door does.
     */
    class FakeDoor : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            calls.add(method)
            return Bundle().apply { putString("state", "none") }
        }

        // Not a table: nothing can be read back through it.
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

        companion object {
            val calls = LinkedBlockingQueue<String>()
        }
    }

    /**
     * PackageManager.hasSigningCertificate, which Robolectric leaves to a package service it does not have (the call
     * fails): whether the package's signers hold [certificate], as raw X.509 bytes or their SHA-256, the platform's
     * SigningDetails.hasCertificate on Robolectric's installed packages (Frontr's SigningPackageManager). A package in
     * [yaz] is signed with the YAZ key, whose certificate the test does not hold, only its SHA-256: Android answers
     * true for that digest, as it does for Store signed with our key.
     */
    @Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
    class SigningPackageManager : ShadowApplicationPackageManager() {

        @Implementation
        protected fun hasSigningCertificate(packageName: String, certificate: ByteArray, type: Int): Boolean {
            val info = runCatching {
                RuntimeEnvironment.getApplication().packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }.getOrNull() ?: return false
            if (packageName in yaz && type == PackageManager.CERT_INPUT_SHA256 && certificate.contentEquals(StoreDoor.hexBytes(YAZ))) return true
            val signers = info.signingInfo?.apkContentsSigners ?: return false
            return signers.any { signer ->
                when (type) {
                    PackageManager.CERT_INPUT_SHA256 -> MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).contentEquals(certificate)
                    PackageManager.CERT_INPUT_RAW_X509 -> signer.toByteArray().contentEquals(certificate)
                    else -> false
                }
            }
        }

        companion object {
            /** The packages signed with the YAZ key. */
            val yaz = mutableSetOf<String>()
        }
    }

    private companion object {
        const val STORE = "com.yaz.store"
        const val STORE_DEBUG = "com.yaz.store.debug"
        const val SQUATTER = "org.example.squatter"
        // The YAZ certificate's SHA-256, as Store's door and the update kit know it.
        const val YAZ = "f006b86dadc9be1c68deab3f53500dc04f7cb03a69d5bbd79daa0cad8160431b"
        // A signer of ours for the tests, and another one. Any bytes make a Signature; only their digest is compared.
        val OURS = Signature(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val OTHER = Signature(byteArrayOf(9, 9, 9, 9))
    }
}
