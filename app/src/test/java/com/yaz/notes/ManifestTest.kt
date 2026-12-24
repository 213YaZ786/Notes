package com.yaz.notes

import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Requests.md point 6, read in the merged manifest the unit tests run on, named by the Android Gradle plugin in
 * com/android/tools/test_config.properties (android_merged_manifest), as Store's ManifestTest reads it
 * https://github.com/213YaZ786/Store/blob/main/app/src/test/java/com/yaz/store/ManifestTest.kt
 * written as Dialer's and Contacts' ManifestTest of the same pass: Store's door as core/StoreDoor.kt asks for it (the
 * permission and Store in the queries; in a debug build the debug Store and its own permission too), enforceIntentFilter
 * on the application while the components our own intents reach keep what they need, and still no network permission.
 * Both builds: the debug build's merged manifest, the main manifest the release build merges alone, and the release
 * build's merged manifest once built.
 * not ported: `only MainActivity and the door are exported, any other exported component needs a permission` (Store's
 * own components; Notes' are checked below by name)
 * not ported: `Store may ask whether Advanced Protection is on` (Store's own permission)
 * not ported: `MainActivity answers Android's App details` (Store's own filter)
 * not ported: `the application turns predictive back off` (ManifestBackTest reads it)
 */
class ManifestTest {

    private val android = "http://schemas.android.com/apk/res/android"

    private fun props(): Properties {
        val props = Properties()
        val stream = javaClass.classLoader!!.getResourceAsStream("com/android/tools/test_config.properties")
        assertNotNull("test_config.properties missing", stream)
        stream!!.use { props.load(it) }
        return props
    }

    private fun parse(file: File): Element {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(file).documentElement
    }

    private fun merged(): Element = parse(File(props().getProperty("android_merged_manifest")))

    // The module's folder: the merged manifest sits under its build/ folder.
    private fun module(): File {
        var dir: File? = File(props().getProperty("android_merged_manifest")).absoluteFile
        while (dir != null && dir.name != "build") dir = dir.parentFile
        return dir!!.parentFile
    }

    private fun Element.attr(name: String): String = getAttributeNS(android, name)

    private fun Element.all(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private val tools = "http://schemas.android.com/tools"

    // A permission the main manifest removes (tools:node="remove") is not asked for.
    private fun Element.permissions(): Set<String> =
        all("uses-permission").filter { it.getAttributeNS(tools, "node") != "remove" }.map { it.attr("name") }.toSet()

    private fun Element.packagesSeen(): Set<String> = all("queries").flatMap { it.all("package") }.map { it.attr("name") }.toSet()

    private fun application(): Element = merged().all("application").single()

    private fun component(tag: String, name: String): Element = application().all(tag).single { it.attr("name") == name }

    private fun actions(component: Element): Set<String> = component.all("action").map { it.attr("name") }.toSet()

    // Every permission that reaches the network, Android's list of normal network permissions
    // (https://developer.android.com/reference/android/Manifest.permission): Notes never asks for one.
    private val network = setOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.CHANGE_NETWORK_STATE",
        "android.permission.ACCESS_WIFI_STATE",
        "android.permission.CHANGE_WIFI_STATE",
        "android.permission.CHANGE_WIFI_MULTICAST_STATE",
        "android.permission.NEARBY_WIFI_DEVICES",
    )

    @Test
    fun `the application enforces intent filters and keeps memtag sync`() {
        val application = application()
        assertEquals("enforceIntentFilter", application.attr("intentMatchingFlags"))
        assertEquals("sync", application.attr("memtagMode"))
    }

    // The unit tests run on the debug build, whose manifest adds the debug Store and its door (src/debug/AndroidManifest.xml).
    @Test
    fun `the debug build asks for both doors and sees both Stores, and no network`() {
        val manifest = merged()
        assertTrue("com.yaz.store.permission.DOOR" in manifest.permissions())
        assertTrue("com.yaz.store.debug.permission.DOOR" in manifest.permissions())
        assertTrue("com.yaz.store" in manifest.packagesSeen())
        assertTrue("com.yaz.store.debug" in manifest.packagesSeen())
        assertTrue(manifest.permissions().intersect(network).isEmpty())
    }

    // The release build merges src/main alone: Store's door and Store, never the debug Store, and the network
    // permissions a library could bring removed.
    @Test
    fun `the release build asks for Store's door and sees Store alone`() {
        val main = parse(File(module(), "src/main/AndroidManifest.xml"))
        assertEquals(setOf("android.permission.USE_BIOMETRIC", "com.yaz.store.permission.DOOR"), main.permissions())
        assertEquals(setOf("com.yaz.store"), main.packagesSeen())
        val removed = main.all("uses-permission").filter { it.getAttributeNS(tools, "node") == "remove" }.map { it.attr("name") }.toSet()
        assertEquals(setOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"), removed)
        assertEquals("enforceIntentFilter", main.all("application").single().attr("intentMatchingFlags"))
    }

    // The release build's merged manifest, read the same way when build.sh has built it, as Store's ManifestTest reads its own;
    // one older than the main manifest is a former build's, left unread. Its permissions are CI's allow list
    // (.github/workflows/build.yml, "Check release permissions"): the lock, Store's door, AndroidX's receiver guard.
    @Test
    fun `the release manifest when built asks for the lock and Store's door alone`() {
        val release = File(module(), "build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml")
        if (!release.isFile || release.lastModified() < File(module(), "src/main/AndroidManifest.xml").lastModified()) return
        val manifest = parse(release)
        assertEquals("enforceIntentFilter", manifest.all("application").single().attr("intentMatchingFlags"))
        assertEquals(
            setOf(
                "android.permission.USE_BIOMETRIC",
                "com.yaz.store.permission.DOOR",
                "com.yaz.notes.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            ),
            manifest.permissions()
        )
        assertEquals(setOf("com.yaz.store"), manifest.packagesSeen())
        assertFalse(manifest.permissions().any { it.startsWith("com.yaz.store.debug") })
    }

    // The launcher's filter, then what a note takes from a share, and no other: no VIEW.
    @Test
    fun `MainActivity takes the launcher and these shares alone`() {
        val main = component("activity", "com.yaz.notes.MainActivity")
        assertEquals("true", main.attr("exported"))
        val filters = main.all("intent-filter").map { filter ->
            Triple(
                actions(filter).single(),
                filter.all("category").map { it.attr("name") }.toSet(),
                filter.all("data").map { it.attr("mimeType") }.toSet(),
            )
        }
        val default = setOf("android.intent.category.DEFAULT")
        assertEquals(
            listOf(
                Triple("android.intent.action.MAIN", setOf("android.intent.category.LAUNCHER"), emptySet()),
                Triple("android.intent.action.SEND", default, setOf("text/plain", "text/markdown", "image/*")),
                Triple("android.intent.action.SEND_MULTIPLE", default, setOf("image/*")),
            ),
            filters,
        )
        assertEquals("@xml/shortcuts", main.all("meta-data").single().attr("resource"))
    }

    // Reached only by the app's own explicit bind (SafeImages): not exported, no filter, so the bind is never checked
    // against one (AOSP's SaferIntentUtils skips a component without filters).
    @Test
    fun `the decoder service has no filter and is not exported`() {
        val decoder = component("service", "com.yaz.notes.core.security.DecoderService")
        assertEquals("false", decoder.attr("exported"))
        assertTrue(decoder.all("intent-filter").isEmpty())
        assertEquals("true", decoder.attr("isolatedProcess"))
    }
}
