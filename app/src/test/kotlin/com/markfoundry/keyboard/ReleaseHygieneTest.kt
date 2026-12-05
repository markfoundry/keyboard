package com.markfoundry.keyboard

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** What a release must keep true: nothing leaves the phone by backup, the manifest asks for nothing new, no personal build flag is committed. */
class ReleaseHygieneTest {
    private fun xml(path: String): Element = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.children(tag: String) = getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }

    /** Every folder of [domains] is left out whole: the learned words, the text shortcuts and the pinned clips live in "file". */
    private fun assertExcludes(scope: Element, vararg domains: String) {
        val excluded = scope.children("exclude").filter { it.getAttribute("path") == "." }.map { it.getAttribute("domain") }
        for (d in domains) assertTrue("${scope.tagName} leaves out $d", d in excluded)
        assertTrue("${scope.tagName} includes nothing back", scope.children("include").isEmpty())
    }

    @Test fun neitherBackupNorPhoneTransferTakesTheFilesOrSettings() {
        val rules = xml("src/main/res/xml/data_extraction_rules.xml")
        for (scope in listOf("cloud-backup", "device-transfer")) {
            assertExcludes(rules.children(scope).single(), "file", "device_file", "sharedpref", "device_sharedpref", "database")
        }
        assertExcludes(xml("src/main/res/xml/backup_rules.xml"), "file", "sharedpref", "database")
    }

    @Test fun theManifestTurnsBackupOffPointsAtTheRulesAndAsksOnlyForTheBuzz() {
        val manifest = xml("src/main/AndroidManifest.xml")
        val app = manifest.children("application").single()
        assertEquals("false", app.getAttribute("android:allowBackup"))
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))
        assertEquals("@xml/backup_rules", app.getAttribute("android:fullBackupContent"))
        assertEquals(listOf("android.permission.VIBRATE"), manifest.children("uses-permission").map { it.getAttribute("android:name") })
        val alias = manifest.children("activity-alias").single { it.getAttribute("android:name") == ".LauncherAlias" }
        assertEquals("\${launcherIcon}", alias.getAttribute("android:enabled"))
    }

    @Test fun thePersonalIconFlagIsNeverCommittedToTheGradleProperties() {
        assertFalse(File("../gradle.properties").readText().contains("launcherIcon"))
    }
}
