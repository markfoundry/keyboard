package com.markfoundry.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsInfoTest {
    @Test fun showInAppsIsOfferedOnlyWhereTheManifestHidesTheIcon() {
        assertTrue(LauncherIcon.offerSwitch(manifestEnabled = false))
        assertFalse(LauncherIcon.offerSwitch(manifestEnabled = true)) // the default build: the icon is already there
        assertFalse(LauncherIcon.offerSwitch(manifestEnabled = null)) // no alias, nothing to switch
    }

    @Test fun theVersionLineNamesTheVersionAndTheBuild() {
        assertEquals("Version 0.2.0 (build 2)", About.versionLine("0.2.0", 2))
        assertEquals("Version (build 7)", About.versionLine(null, 7))
        assertEquals("Version (build 7)", About.versionLine(" ", 7))
    }

    @Test fun aTouchTargetNeverComesOutBelowItsSizeInDp() {
        for (density in listOf(1f, 1.5f, 2.6f, 2.625f, 2.8125f, 3.3f, 3.5f)) for (dp in listOf(1, 48, 56)) {
            val px = Sizing.px(dp, density)
            assertTrue("$dp dp at $density", px >= dp * density && px < dp * density + 1)
        }
    }

    @Test fun everyTipHasATitleAndABodyAndNothingNamesAnotherPlatform() {
        assertTrue(Tips.ALL.size >= 4)
        for (t in Tips.ALL) {
            assertTrue(t.title.isNotBlank() && t.body.isNotBlank())
            assertFalse(Regex("(?i)ios|apple|iphone").containsMatchIn(t.title + t.body))
        }
    }
}
