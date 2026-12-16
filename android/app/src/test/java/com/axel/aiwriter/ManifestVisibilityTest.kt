package com.axel.aiwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ManifestVisibilityTest {

    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun parseManifest(): Document {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("android/app/src/main/AndroidManifest.xml")
        )
        val manifestFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate AndroidManifest.xml from ${File(".").absolutePath}")

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(manifestFile)
    }

    private fun childElements(parent: Element, tagName: String): List<Element> {
        val result = mutableListOf<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element && (node.localName == tagName || node.tagName == tagName)) {
                result.add(node)
            }
        }
        return result
    }

    private fun findComponent(doc: Document, tagName: String, androidName: String): Element? {
        val nodes = doc.getElementsByTagName(tagName)
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            if (el.getAttributeNS(androidNs, "name") == androidName) {
                return el
            }
        }
        return null
    }

    @Test
    fun processTextActivityHasCorrectFirstFilterAndTextPlainMimeType() {
        val doc = parseManifest()
        val activity = findComponent(doc, "activity", ".ProcessTextActivity")
        assertNotNull(".ProcessTextActivity must exist in AndroidManifest.xml", activity)
        activity!!

        assertEquals("true", activity.getAttributeNS(androidNs, "exported"))
        assertEquals("@string/app_name", activity.getAttributeNS(androidNs, "label"))

        val filters = childElements(activity, "intent-filter")
        assertTrue(".ProcessTextActivity must have at least one intent-filter", filters.isNotEmpty())

        val firstFilter = filters.first()
        val actions = childElements(firstFilter, "action")
            .map { it.getAttributeNS(androidNs, "name") }
        val categories = childElements(firstFilter, "category")
            .map { it.getAttributeNS(androidNs, "name") }
        val mimeTypes = childElements(firstFilter, "data")
            .map { it.getAttributeNS(androidNs, "mimeType") }
            .filter { it.isNotBlank() }

        assertTrue(
            "First intent-filter on .ProcessTextActivity must be ACTION_PROCESS_TEXT",
            actions.contains("android.intent.action.PROCESS_TEXT")
        )
        assertTrue(
            "PROCESS_TEXT filter must include CATEGORY_DEFAULT",
            categories.contains("android.intent.category.DEFAULT")
        )
        assertTrue(
            "PROCESS_TEXT filter must declare text/plain mimeType",
            mimeTypes.contains("text/plain")
        )
        assertFalse(
            "PROCESS_TEXT filter must not declare wildcard text/*",
            mimeTypes.contains("text/*")
        )
    }

    @Test
    fun mainActivityExposesHttpsBrowsableVisibilityWithoutHijackingDefaultLinks() {
        val doc = parseManifest()
        val mainActivity = findComponent(doc, "activity", ".MainActivity")
        assertNotNull(".MainActivity must exist in AndroidManifest.xml", mainActivity)
        mainActivity!!

        val filters = childElements(mainActivity, "intent-filter")
        val httpsFilter = filters.firstOrNull { filter ->
            val actions = childElements(filter, "action").map { it.getAttributeNS(androidNs, "name") }
            val schemes = childElements(filter, "data").map { it.getAttributeNS(androidNs, "scheme") }
            actions.contains("android.intent.action.VIEW") && schemes.contains("https")
        }

        assertNotNull(
            ".MainActivity must declare an ACTION_VIEW + https intent-filter for Android 11+ cross-app visibility",
            httpsFilter
        )
        httpsFilter!!

        val categories = childElements(httpsFilter, "category")
            .map { it.getAttributeNS(androidNs, "name") }
        val hosts = childElements(httpsFilter, "data")
            .map { it.getAttributeNS(androidNs, "host") }
            .filter { it.isNotBlank() }

        assertTrue(
            "HTTPS visibility filter must include CATEGORY_BROWSABLE",
            categories.contains("android.intent.category.BROWSABLE")
        )
        assertFalse(
            "HTTPS visibility filter must NOT include CATEGORY_DEFAULT so Axel never hijacks web links or acts as a browser",
            categories.contains("android.intent.category.DEFAULT")
        )
        assertTrue(
            "HTTPS visibility filter must NOT specify android:host so it matches third-party apps' hostless <queries>",
            hosts.isEmpty()
        )
    }

    @Test
    fun quickSettingsTileServiceIsExportedWithPermissionAndAction() {
        val doc = parseManifest()
        val service = findComponent(doc, "service", ".AxelQuickTileService")
        assertNotNull(".AxelQuickTileService must exist in AndroidManifest.xml", service)
        service!!

        assertEquals("true", service.getAttributeNS(androidNs, "exported"))
        assertEquals(
            "android.permission.BIND_QUICK_SETTINGS_TILE",
            service.getAttributeNS(androidNs, "permission")
        )
        assertEquals("@string/qs_tile_label", service.getAttributeNS(androidNs, "label"))
        assertEquals("@drawable/ic_qs_axel", service.getAttributeNS(androidNs, "icon"))

        val filters = childElements(service, "intent-filter")
        val actions = filters.flatMap { filter ->
            childElements(filter, "action").map { it.getAttributeNS(androidNs, "name") }
        }
        assertTrue(
            ".AxelQuickTileService must declare android.service.quicksettings.action.QS_TILE",
            actions.contains("android.service.quicksettings.action.QS_TILE")
        )
    }
}
