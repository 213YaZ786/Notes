package com.yaz.notes

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import org.xmlpull.v1.XmlPullParser

/**
 * The icon's two shortcuts, read as the launcher reads them, the debug build's copy by the app's resources and the
 * release's from its file: NotallyX's shortcuts.xml.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/res/xml/shortcuts.xml#shortcuts
 * https://developer.android.com/develop/ui/views/launch/shortcuts/creating-shortcuts
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class ShortcutsTest {

    private val android = "http://schemas.android.com/apk/res/android"

    private data class Shortcut(val id: String, val action: String, val targetClass: String, val targetPackage: String)

    private fun expected(targetPackage: String) = listOf(
        Shortcut("takeNote", ACTION_NEW_NOTE, MainActivity::class.java.name, targetPackage),
        Shortcut("makeList", ACTION_NEW_LIST, MainActivity::class.java.name, targetPackage),
    )

    @Test
    fun `this build's shortcuts start our own MainActivity`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val parser = context.resources.getXml(R.xml.shortcuts)
        val read = mutableListOf<Shortcut>()
        var id = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            fun value(name: String) = parser.getAttributeValue(android, name)
            if (parser.name == "shortcut") id = value("shortcutId")
            if (parser.name == "intent") {
                read += Shortcut(id, value("action"), value("targetClass"), value("targetPackage"))
            }
        }
        assertEquals(expected(context.packageName), read)
    }

    @Test
    fun `the release's shortcuts target the release package`() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val root = factory.newDocumentBuilder().parse(File("src/main/res/xml/shortcuts.xml")).documentElement
        val nodes = root.getElementsByTagName("shortcut")
        val read = (0 until nodes.length).map {
            val shortcut = nodes.item(it) as Element
            val intent = shortcut.getElementsByTagName("intent").item(0) as Element
            Shortcut(
                shortcut.getAttributeNS(android, "shortcutId"),
                intent.getAttributeNS(android, "action"),
                intent.getAttributeNS(android, "targetClass"),
                intent.getAttributeNS(android, "targetPackage"),
            )
        }
        assertEquals(expected("com.yaz.notes"), read)
    }
}
