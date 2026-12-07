package dev.belyaevad.texttools.platform.win

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Run command is checked as text. This test does not write the registry. */
class AutostartTest {
    @Test
    fun commandQuotesTheInstalledExeAndLeavesTheRegistryAlone() {
        val before = if (windowsHost()) runSnapshot() else null
        val exe = Path.of("C:\\Users\\John Doe\\AppData\\Local\\TextTools\\TextTools.exe")
        val command = installedAutostart(exe)
        assertEquals("HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run", command.key)
        assertEquals("TextTools", command.valueName)
        assertEquals("\"${exe.toAbsolutePath().normalize()}\"", command.command)
        if (before != null) {
            val after = runSnapshot()
            assertEquals(before, after, "autostart registry value changed")
        }
    }

    @Test
    fun aMissingChoiceFollowsTheInstallerAndASavedChoiceWins() {
        assertTrue(autostartEnabled(null, true))
        assertFalse(autostartEnabled(null, false))
        assertTrue(autostartEnabled(true, false))
        assertFalse(autostartEnabled(false, true))
    }

    @Test
    fun aScriptPathIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            installedAutostart(Path.of("C:\\Users\\test\\AppData\\Local\\Scripts\\TextTools\\TextTools.ahk"))
        }
    }

    @Test
    fun nonStringRegistryValueReadsAsNullAndCanBeClearedOrReplaced() {
        val exe = Path.of("C:\\Users\\John Doe\\AppData\\Local\\TextTools\\TextTools.exe")
        val expected = "\"${exe.toAbsolutePath().normalize()}\""
        var deleted = false
        var written: String? = null

        val intKey =
            WindowsRunKey(
                isWindows = { true },
                valueExists = { true },
                readRaw = { 42 },
                writeString = { written = it },
                deleteValue = { deleted = true },
            )
        assertNull(intKey.read())

        val throwingKey =
            WindowsRunKey(
                isWindows = { true },
                valueExists = { true },
                readRaw = { throw RuntimeException("Unexpected registry type 4") },
                writeString = { written = it },
                deleteValue = { deleted = true },
            )
        assertNull(throwingKey.read())

        intKey.apply(enabled = false, exe = exe)
        assertTrue(deleted)
        assertNull(written)

        deleted = false
        intKey.apply(enabled = true, exe = exe)
        assertFalse(deleted)
        assertEquals(expected, written)

        written = null
        throwingKey.apply(enabled = true, exe = exe)
        assertFalse(deleted)
        assertEquals(expected, written)
    }
}

private fun runSnapshot(): Int {
    val process =
        ProcessBuilder(
            "reg",
            "query",
            "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run",
            "/v",
            "TextTools",
        ).redirectErrorStream(true).start()
    val bytes = process.inputStream.readBytes()
    val code = process.waitFor()
    return code * 31 + bytes.contentHashCode()
}
