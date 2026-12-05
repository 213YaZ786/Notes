package com.yaz.notes.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The door to Store (com.yaz.store), which installs and updates every app of
 * ours. Notes has no updater of its own (no internet, ever): it only tells
 * Store when it opens and when the user leaves it; Store checks, downloads and
 * installs. Nothing is asked of a package that is not Store signed with our
 * certificate, and nothing leaves the phone through the door: a call with no
 * data, to an app on the phone.
 *
 * The manifest asks (app/src/main/AndroidManifest.xml):
 *   <uses-permission android:name="com.yaz.store.permission.DOOR" />
 *   <queries><package android:name="com.yaz.store" /></queries>
 * and, in src/debug/AndroidManifest.xml only (the debug Store is a separate
 * package, invisible without its own line, behind its own permission):
 *   <uses-permission android:name="com.yaz.store.debug.permission.DOOR" />
 *   <queries><package android:name="com.yaz.store.debug" /></queries>
 *
 * Ported from the update kit's StoreLink, as Frontr carries it:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/core/update/StoreLink.kt#StoreLink
 * Its sources: the idea is Google Play's In-App Updates API (the app asks the
 * store, the store updates it: developer.android.com/guide/playcore/in-app-updates);
 * GrapheneOS AppStore, where only the store updates apps
 * (https://github.com/GrapheneOS/AppStore); the check that a package is ours
 * before it is used is the phone kit's Sisters and
 * developer.android.com/privacy-and-security/risks/content-resolver
 * (the provider's package is compared to the one expected). The pages of
 * Android's reference are named below without their scheme: they are read,
 * not ported.
 * not ported: SELF (the key of the "self" setting: Notes never updates itself)
 * not ported: chosen (the user's "self" setting, which Notes has not)
 * not ported: selfUpdates (the same setting: Store is Notes' only updater)
 * not ported: setSelfUpdates (the same setting)
 * not ported: route (which updater runs: Store alone, so present() says it)
 * not ported: viaStore (the same: Store's route is present() here)
 *
 * When to knock, from the update kit's Updates (opened once a launch, left at
 * ProcessLifecycleOwner's ON_STOP) and its gate:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/core/update/Updates.kt#arm
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/core/update/Updates.kt#leave
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/core/update/UpdateGate.kt#storeLeaves
 * not ported: showHeld (Android's confirmation of the app's own install, held for ON_START: Store installs Notes)
 * not ported: commitIfLeft (the app's own install at ON_STOP: Notes downloads nothing)
 * not ported: staged (an APK the app downloaded itself: none here)
 */
object StoreDoor {

    private const val STORE = "com.yaz.store"

    /** Store's debug package, valid in a debug build only (as Sisters.packages treats ".debug"). */
    private const val STORE_DEBUG = "$STORE.debug"

    /**
     * SHA-256 of the YAZ certificate, the one Store is signed with. Notes keeps
     * its own key; Store's door knows it among ours.
     */
    private const val YAZ_CERT = "f006b86dadc9be1c68deab3f53500dc04f7cb03a69d5bbd79daa0cad8160431b"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var busy: () -> Boolean = { false }
    @Volatile private var foreground = true
    /** Store was told this launch that the app opened; only then is it told the app was left. */
    @Volatile private var storeOpened = false
    private var armed = false

    /** The Store packages to look for: the release one, and the debug one in a debug build only. */
    internal fun packages(debug: Boolean): List<String> = if (debug) listOf(STORE, STORE_DEBUG) else listOf(STORE)

    /** Store's door, its provider: `<package>.door`. */
    internal fun authority(pkg: String): String = "$pkg.door"

    /**
     * [hex] as bytes, two digits each. After the common Kotlin idiom for
     * hex strings (chunked(2) and toInt(16)); the stdlib's HexFormat is
     * still experimental in Kotlin 2.x (kotlinlang.org/api/core/kotlin-stdlib/kotlin.text/hex-to-byte-array.html).
     */
    internal fun hexBytes(hex: String): ByteArray = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** The certificate's SHA-256 digest, as PackageManager takes it. */
    internal fun certificate(): ByteArray = hexBytes(YAZ_CERT)

    /**
     * Whether this is the debug build, in place of StoreLink's BuildConfig.DEBUG:
     * Notes has no BuildConfig (AGP's buildConfig feature off), so the flag the
     * build type writes in the manifest, as MainActivity reads it for FLAG_SECURE
     * (developer.android.com/reference/android/content/pm/ApplicationInfo, FLAG_DEBUGGABLE).
     */
    private fun debuggable(context: Context): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /**
     * Store's package when it is installed and signed with our certificate,
     * else null. hasSigningCertificate with CERT_INPUT_SHA256 (API 28)
     * (developer.android.com/reference/android/content/pm/PackageManager, hasSigningCertificate).
     */
    fun storePackage(context: Context): String? {
        val pm = context.packageManager
        return packages(debuggable(context)).firstOrNull { pkg ->
            runCatching {
                pm.getPackageInfo(pkg, 0)
                // Without Store's door permission (Store installed after Notes and the permission not given yet)
                // Store is not called: Context.checkSelfPermission
                // (developer.android.com/reference/android/content/Context, checkSelfPermission).
                context.checkSelfPermission("$pkg.permission.DOOR") == PackageManager.PERMISSION_GRANTED &&
                (pm.hasSigningCertificate(pkg, certificate(), PackageManager.CERT_INPUT_SHA256) ||
                    // The debug Store carries the debug key, as the app's debug build does: in a debug
                    // build only, Store's debug package signed like the app counts (Sisters' rule for
                    // ".debug" names; PackageManager.checkSignatures,
                    // developer.android.com/reference/android/content/pm/PackageManager, checkSignatures).
                    (pkg == STORE_DEBUG &&
                        pm.checkSignatures(context.packageName, pkg) == PackageManager.SIGNATURE_MATCH))
            }.getOrDefault(false)
        }
    }

    /** Whether Store is installed and ours. */
    fun present(context: Context): Boolean = storePackage(context) != null

    /** The app has opened: Store checks it and downloads what is newer. Off the main thread. */
    fun opened(context: Context) = knock(context, "opened")

    /** The user has left the app and it is not busy: Store may install now. Off the main thread. */
    fun left(context: Context) = knock(context, "left")

    /**
     * Calls [method] on Store's door, no argument: Store reads the caller
     * itself. ContentResolver.call by authority (API 29,
     * developer.android.com/reference/android/content/ContentResolver, call),
     * the provider's package compared to Store's first. Whatever fails (Store
     * missing, an old Store without the door, a refusal) is swallowed.
     * Through an unstable client: a call holds Store for a whole download, and
     * Android kills the holder of a stable connection whose provider dies; an
     * unstable one only gets DeadObjectException
     * (developer.android.com/reference/android/content/ContentResolver, acquireUnstableContentProviderClient;
     * https://developer.android.com/reference/android/content/ContentProviderClient#call(java.lang.String,%20java.lang.String,%20android.os.Bundle)).
     * Its Job is returned, so a test waits for the call.
     */
    private fun knock(context: Context, method: String): Job {
        val app = context.applicationContext
        return scope.launch {
            runCatching {
                val pkg = storePackage(app) ?: return@runCatching
                val authority = authority(pkg)
                @Suppress("DEPRECATION")
                val owner = app.packageManager.resolveContentProvider(authority, 0)?.packageName
                if (owner == pkg) {
                    app.contentResolver.acquireUnstableContentProviderClient(authority)?.use { client ->
                        client.call(method, null, null)
                    }
                }
            }
        }
    }

    /**
     * Tells Store the app has opened, once for the process, and starts watching
     * whether the user is in the app: Store is told the app was left at
     * ON_STOP. Main thread. [busy] says whether the app must not be replaced
     * now; it is read off the main thread, so it reads the app's own state,
     * never a composition's. A check that throws counts as busy.
     * Registered on the application, not on a screen: leaving by Back
     * destroys the screen before ProcessLifecycleOwner's delayed ON_STOP.
     * [lifecycle] is ProcessLifecycleOwner's; a test gives its own.
     * Ported from the pattern of
     * https://developer.android.com/reference/androidx/lifecycle/ProcessLifecycleOwner.
     */
    fun arm(
        context: Context,
        busy: () -> Boolean = { false },
        lifecycle: Lifecycle = ProcessLifecycleOwner.get().lifecycle,
    ) {
        this.busy = busy
        val app = context.applicationContext
        // Store's route: the app only says it has opened (off the main thread, the check reads PackageManager).
        if (!storeOpened) scope.launch {
            if (present(app)) {
                storeOpened = true
                opened(app)
            }
        }
        if (armed) return
        armed = true
        foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> foreground = true
                Lifecycle.Event.ON_STOP -> {
                    foreground = false
                    scope.launch { leave(app) }
                }
                else -> Unit
            }
        })
    }

    /**
     * The user has left the app. Store is told, once the app is not busy and
     * only if it was told the app opened. Run off the main thread. Source:
     * ProcessLifecycleOwner's ON_STOP as in [arm]
     * (https://developer.android.com/reference/androidx/lifecycle/ProcessLifecycleOwner).
     */
    internal fun leave(app: Context) {
        if (!present(app)) return
        val busyNow = runCatching { busy() }.getOrDefault(true)
        if (storeOpened && storeLeaves(foreground, busyNow)) left(app)
    }

    /**
     * Whether to tell Store now that the app is left: out of sight and not
     * busy. Source: ProcessLifecycleOwner's ON_STOP
     * (https://developer.android.com/reference/androidx/lifecycle/ProcessLifecycleOwner).
     */
    internal fun storeLeaves(foreground: Boolean, busy: Boolean): Boolean = !foreground && !busy
}
