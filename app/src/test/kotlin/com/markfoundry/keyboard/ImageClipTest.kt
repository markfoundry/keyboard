package com.markfoundry.keyboard

import com.markfoundry.keyboard.ime.ImageClip
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageClipTest {
    @Test fun aFieldThatNamesTheTypeOrAWildcardTakesIt() {
        assertTrue(ImageClip.accepts(arrayOf("image/png"), "image/png"))
        assertTrue(ImageClip.accepts(arrayOf("image/*"), "image/jpeg"))
        assertTrue(ImageClip.accepts(arrayOf("text/plain", "*/*"), "image/webp"))
        assertTrue(ImageClip.accepts(arrayOf("IMAGE/PNG"), "image/png"))
    }

    @Test fun otherwiseItDoesNot() {
        assertFalse(ImageClip.accepts(null, "image/png"))
        assertFalse(ImageClip.accepts(emptyArray(), "image/png"))
        assertFalse(ImageClip.accepts(arrayOf("image/gif"), "image/png"))
        assertFalse(ImageClip.accepts(arrayOf("video/*"), "image/png"))
        assertFalse(ImageClip.accepts(arrayOf("*/*"), "text/plain"))
    }
}
