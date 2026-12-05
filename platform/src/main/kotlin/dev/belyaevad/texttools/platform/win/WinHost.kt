package dev.belyaevad.texttools.platform.win

import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window
import kotlin.math.ceil

private const val ERROR_ALREADY_EXISTS = 183
private const val MUTEX_NAME = "Local\\TextTools"

private val shellClasses =
    setOf(
        "Shell_TrayWnd",
        "Shell_SecondaryTrayWnd",
        "Progman",
        "WorkerW",
        "#32768",
        "Windows.UI.Core.CoreWindow",
        "XamlExplorerHostIslandWindow",
        "Xaml_WindowedPopupClass",
    )

/** True for the Windows shell windows the old tracker ignored. */
fun isShellClass(className: String): Boolean = className in shellClasses

/** True on a Windows JVM. Hotkeys and key injection stay here. */
internal fun windowsHost(): Boolean = windowsHost(System.getProperty("os.name").orEmpty())

internal fun windowsHost(osName: String): Boolean = osName.lowercase().contains("win")

/** File name at the end of a Windows or POSIX path. */
fun exeFileName(path: String): String {
    val trimmed = path.trim().trimEnd('\\', '/')
    val cut = maxOf(trimmed.lastIndexOf('\\'), trimmed.lastIndexOf('/'))
    return if (cut < 0) trimmed else trimmed.substring(cut + 1)
}

/**
 * Claims `Local\TextTools`. True when this process is the first; the second caller gets false and does not own the mutex.
 * A failure to create the mutex continues, so this process does not kill anyone else. Nothing here stops another process.
 */
fun claimFirstInstance(): Boolean {
    if (!windowsHost()) return true
    val kernel = Kernel32.INSTANCE
    kernel.SetLastError(0)
    val created = kernel.CreateMutex(null, true, MUTEX_NAME)
    val duplicate = created != null && kernel.GetLastError() == ERROR_ALREADY_EXISTS
    if (duplicate) kernel.CloseHandle(created)
    return !duplicate
}

/**
 * Pixels of the invisible resize border that Windows adds around a decorated window.
 * [GetWindowRect] includes them and the visible frame from DWM does not.
 * A window that is not on screen yet, and every non-Windows host, returns zero.
 */
fun decoratedFrameSlack(window: Window): Pair<Int, Int> {
    if (!windowsHost() || !window.isDisplayable || !window.isShowing) return 0 to 0
    return try {
        measureFrameSlack(window) ?: (0 to 0)
    } catch (_: UnsatisfiedLinkError) {
        0 to 0
    } catch (_: Win32Exception) {
        0 to 0
    } catch (_: IllegalStateException) {
        0 to 0
    } catch (_: IllegalArgumentException) {
        0 to 0
    }
}

private fun measureFrameSlack(window: Window): Pair<Int, Int>? {
    val pointer = Native.getComponentPointer(window) ?: return null
    val hwnd = HWND(pointer)
    val outer = RECT()
    val visible = RECT()
    val hasRects =
        User32.INSTANCE.GetWindowRect(hwnd, outer) &&
            DwmapiLib.INSTANCE.DwmGetWindowAttribute(
                hwnd,
                DwmapiLib.EXTENDED_FRAME_BOUNDS,
                visible,
                visible.size(),
            ) == 0
    return if (hasRects) {
        val transform = window.graphicsConfiguration.defaultTransform
        frameSlack(
            outer.right - outer.left,
            outer.bottom - outer.top,
            visible.right - visible.left,
            visible.bottom - visible.top,
            transform.scaleX,
            transform.scaleY,
        )
    } else {
        null
    }
}

/**
 * Non-negative gap from an outer rectangle down to the visible one, both in device pixels,
 * returned in AWT user space (divided by the window's scale, rounded up so the frame is never short).
 */
internal fun frameSlack(
    outerWidth: Int,
    outerHeight: Int,
    visibleWidth: Int,
    visibleHeight: Int,
    scaleX: Double,
    scaleY: Double,
): Pair<Int, Int> =
    ceil((outerWidth - visibleWidth).coerceAtLeast(0) / scaleX).toInt() to
        ceil((outerHeight - visibleHeight).coerceAtLeast(0) / scaleY).toInt()

private interface DwmapiLib : StdCallLibrary {
    @Suppress("ktlint:standard:function-naming", "FunctionNaming")
    fun DwmGetWindowAttribute(
        hwnd: HWND,
        attribute: Int,
        rect: RECT,
        size: Int,
    ): Int

    companion object {
        val INSTANCE: DwmapiLib = Native.load("dwmapi", DwmapiLib::class.java)
        const val EXTENDED_FRAME_BOUNDS = 9
    }
}
