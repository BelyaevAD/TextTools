package dev.belyaevad.texttools.platform.win

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Non-Windows guards must stop before loading Win32 libraries or calling AWT Robot. */
class NonWindowsGuardTest {
    @Test
    fun awtClipNeverTouchesFocusRobotOrWin32WhenOnWindowsIsFalse() {
        val clip = AwtClip(focus = { error("focus called off Windows") }, onWindows = false)
        assertFalse(clip.activateSource())
        assertFalse(clip.elevatedForeign())
        assertFalse(clip.canAcceptText())
        assertFalse(clip.hasImageOrFiles())
        clip.sendCopy()
        clip.sendPaste()
    }

    @Test
    fun nonWindowsHostGuardsDoNotLoadWin32Libraries() {
        if (windowsHost()) return
        val watch = ForegroundWatch()
        assertNull(watch.sourceNow())
        assertNull(watch.caretNow())
        assertFalse(clipboardHasImageOrFiles())
        windowsClipboard(watch).run {
            assertFalse(activateSource())
            assertFalse(elevatedForeign())
            assertFalse(canAcceptText())
            assertFalse(hasImageOrFiles())
            sendCopy()
            sendPaste()
        }
    }
}
