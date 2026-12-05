package com.markfoundry.keyboard

import kotlin.math.ceil

/** The app-list icon is the LauncherAlias; its manifest default comes from the build (see `launcherIcon` in build.gradle.kts). */
object LauncherIcon {
    /**
     * Whether Settings offers the "Show in Apps" switch: only when the manifest default is hidden, since a default-on icon
     * cannot be hidden again (Android keeps a plain App Info icon). [manifestEnabled] is the alias's `ActivityInfo.enabled`,
     * or null when the alias cannot be found, and then there is nothing to switch.
     */
    fun offerSwitch(manifestEnabled: Boolean?): Boolean = manifestEnabled == false
}

/** The version line of the About card, from what the package manager says. */
object About {
    fun versionLine(name: String?, code: Long): String =
        if (name.isNullOrBlank()) "Version (build $code)" else "Version $name (build $code)"
}

/** Pixel sizes for the settings screen. */
object Sizing {
    /** [dp] in pixels, rounded up: a 48 dp touch target must never come out a fraction of a pixel short at an odd screen density. */
    fun px(dp: Int, density: Float): Int = ceil(dp * density).toInt()
}

/** The tips card, as plain text in one place: each is a gesture and what it does. */
object Tips {
    class Tip(val title: String, val body: String)

    val ALL = listOf(
        Tip("Hold the emoji key", "Slide to the one you want and let go: languages, one-handed mode, the clipboard or these settings."),
        Tip("Swipe left on delete", "Slide the delete key left to select back by words, then lines, and let go to delete them. Slide back to keep them."),
        Tip("Hold the space bar", "It turns into a trackpad: slide to move the cursor."),
        Tip("Hold the copied text", "Hold the copied text at the right of the bar to put it away."),
    )
}
