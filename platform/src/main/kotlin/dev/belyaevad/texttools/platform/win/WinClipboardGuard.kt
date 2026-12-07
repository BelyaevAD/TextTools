package dev.belyaevad.texttools.platform.win

import com.sun.jna.NativeLibrary
import com.sun.jna.platform.win32.Advapi32
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference

private const val CF_BITMAP = 2

/** A maximized or normal window is only focused. Restoring it would shrink a maximized one. */
internal fun shouldRestoreWindow(iconic: Boolean): Boolean = iconic

internal fun isIconic(hwnd: HWND): Boolean {
    val iconic = NativeLibrary.getInstance("user32").getFunction("IsIconic")
    return iconic.invokeInt(arrayOf<Any>(hwnd)) != 0
}

internal fun sameWindow(
    live: HWND?,
    expected: HWND,
): Boolean = live != null && live == expected

/**
 * A foreign window blocks paste when it is elevated or its token cannot be read.
 * The same process is never treated as foreign.
 */
internal fun blocksPaste(
    sameProcess: Boolean,
    elevated: Boolean?,
): Boolean = !sameProcess && elevated != false

@Suppress("TooGenericExceptionCaught") // JNA wraps a refused Structure field in Error; unreadable token blocks paste safely.
internal fun elevationOf(pid: Int): Boolean? =
    try {
        readElevation(pid)
    } catch (_: Throwable) {
        null
    }

private fun readElevation(pid: Int): Boolean? {
    val process =
        Kernel32.INSTANCE.OpenProcess(WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, pid)
            ?: return null
    return try {
        readTokenElevation(process)
    } finally {
        Kernel32.INSTANCE.CloseHandle(process)
    }
}

private fun readTokenElevation(process: WinNT.HANDLE): Boolean? {
    val token = WinNT.HANDLEByReference()
    if (!Advapi32.INSTANCE.OpenProcessToken(process, WinNT.TOKEN_QUERY, token)) return null
    return try {
        val info = WinNT.TOKEN_ELEVATION()
        val returned = IntByReference()
        val ok =
            Advapi32.INSTANCE.GetTokenInformation(
                token.value,
                WinNT.TOKEN_INFORMATION_CLASS.TokenElevation,
                info,
                info.size(),
                returned,
            )
        if (ok) {
            info.read()
            info.TokenIsElevated != 0
        } else {
            null
        }
    } finally {
        Kernel32.INSTANCE.CloseHandle(token.value)
    }
}

internal fun clipboardHasImageOrFiles(): Boolean {
    if (!windowsHost()) return false
    val formats =
        intArrayOf(
            CF_BITMAP,
            WinUser.CF_DIB,
            WinUser.CF_DIBV5,
            WinUser.CF_TIFF,
            WinUser.CF_ENHMETAFILE,
            WinUser.CF_HDROP,
            pngFormat(),
        )
    return formats.any { format -> format != 0 && clipboardFormatAvailable(format) }
}

private fun pngFormat(): Int = User32.INSTANCE.RegisterClipboardFormat("PNG")

private fun clipboardFormatAvailable(format: Int): Boolean {
    val available = NativeLibrary.getInstance("user32").getFunction("IsClipboardFormatAvailable")
    return available.invokeInt(arrayOf<Any>(format)) != 0
}
