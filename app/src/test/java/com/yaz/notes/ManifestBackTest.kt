package com.yaz.notes

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Predictive back off. The manifest opts out (enableOnBackInvokedCallback), the user's rule of 2026-12-04:
 * predictive back off in every app. Ported from Frontr's test, its manifest case:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/navigation/FrontrBackTest.kt#FrontrBackTest
 * not ported: start (drives Frontr's NavHost, Notes has no navigation-compose)
 * not ported: stop (drives Frontr's NavHost, Notes has no navigation-compose)
 * not ported: `back from a post's page returns to the feed` (drives Frontr's NavHost, Notes has no navigation-compose)
 * not ported: `on Home's first tab no back handler is enabled, the system takes the gesture` (drives Frontr's NavHost)
 * not ported: openPost (drives Frontr's NavHost, Notes has no navigation-compose)
 * not ported: hasEnabledBack (drives Frontr's NavHost, Notes has no navigation-compose)
 * not ported: onScreen (drives Frontr's NavHost, Notes has no navigation-compose)
 * not ported: settle (drives Frontr's NavHost, Notes has no navigation-compose)
 * not ported: waitUntil (drives Frontr's NavHost, Notes has no navigation-compose)
 * Notes' back goes through BackHandler in MainActivity and NoteEditorScreen.
 */
class ManifestBackTest {

    @Test
    fun `the manifest keeps predictive back off`() {
        val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as org.w3c.dom.Element
        assertEquals("false", application.getAttributeNS(ANDROID, "enableOnBackInvokedCallback"))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
