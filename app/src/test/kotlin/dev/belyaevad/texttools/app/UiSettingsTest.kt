package dev.belyaevad.texttools.app

import dev.belyaevad.texttools.app.ui.loadWindowProperties
import dev.belyaevad.texttools.domain.Factory
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiSettingsTest {
    @Test
    fun anOlderFileKeepsStoredValuesAndGainsTheCurrentKeys() {
        val previous = Properties()
        previous.setProperty("baseUrl", "http://localhost:11434/v1")
        previous.setProperty("hotkey", "^!q")
        previous.setProperty("extra", "keep")
        val settings = settingsFromProperties(previous, proxy = "")
        val written = currentUiProperties(previous, settings, persistAutostart = false)
        assertEquals("1", written.getProperty("version"))
        assertEquals("http://localhost:11434/v1", written.getProperty("baseUrl"))
        assertEquals("^!q", written.getProperty("hotkey"))
        assertEquals("keep", written.getProperty("extra"))
        assertEquals(Factory.defaultSettings.defaultModel, written.getProperty("defaultModel"))
        assertEquals(Factory.defaultSettings.hotkeyRepeat, written.getProperty("hotkeyRepeat"))
        assertFalse(written.containsKey("autostart"))
    }

    @Test
    fun aRemovedSentryTracesKeyIsIgnoredOnReadAndKeptOnWrite() {
        val previous = Properties()
        previous.setProperty("sentryTraces", "true")
        val settings = settingsFromProperties(previous, proxy = "")
        assertEquals(Factory.defaultSettings, settings)
        assertEquals("true", currentUiProperties(previous, settings, persistAutostart = false).getProperty("sentryTraces"))
    }

    @Test
    fun aBlankMenuHotkeyBecomesTheFactoryChord() {
        val previous = Properties()
        previous.setProperty("hotkey", "  ")
        val settings = settingsFromProperties(previous, proxy = "http://proxy")
        assertEquals(Factory.defaultSettings.hotkey, settings.hotkey)
        assertEquals(true, settings.proxyOn)
    }

    @Test
    fun aCurrentFileIsNotStaleAndAnEmptyProxyFlagStaysUnset() {
        val props = Properties()
        props.setProperty("version", "1")
        props.setProperty("proxyOn", "")
        assertFalse(uiSettingsStale(props))
        assertNull(settingsFromProperties(props, proxy = "http://proxy").proxyOn)
    }

    @Test
    fun anUnreadableProxyKeepsTheProxyOn() {
        assertEquals(true, settingsFromProperties(Properties(), proxy = "", proxyUnreadable = true).proxyOn)
        val unset = Properties().apply { setProperty("proxyOn", "") }
        assertEquals(true, settingsFromProperties(unset, proxy = "", proxyUnreadable = true).proxyOn)
        val off = Properties().apply { setProperty("proxyOn", "false") }
        assertEquals(false, settingsFromProperties(off, proxy = "", proxyUnreadable = true).proxyOn)
    }

    @Test
    fun aBlankValueDoesNotOverwriteAnUnreadableSecret() {
        assertFalse(secretWritable("", storedUnreadable = true))
        assertTrue(secretWritable("new", storedUnreadable = true))
        assertTrue(secretWritable("", storedUnreadable = true, cleared = true))
        assertTrue(secretWritable("", storedUnreadable = false))
    }

    @Test
    fun replaceUiFileSwapsInTheFinishedText() {
        val dir = Files.createTempDirectory("ui-settings")
        try {
            val file = dir.resolve("ui.properties")
            Files.writeString(file, "old=1\n")
            val props = Properties()
            props.setProperty("baseUrl", "http://localhost:11434/v1")
            writeUiFile(file, props)
            val loaded = Properties()
            Files.newBufferedReader(file, StandardCharsets.UTF_8).use { loaded.load(it) }
            assertEquals("http://localhost:11434/v1", loaded.getProperty("baseUrl"))
            assertFalse(Files.exists(dir.resolve("ui.properties.tmp")))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun prepareUserDataCopiesMissingFilesAndSecretsWithoutOverwriting() {
        val root = Files.createTempDirectory("ui-prepare")
        try {
            val local = root.resolve("local")
            val source = Files.createDirectories(local.resolve("TextTools"))
            val sourceSecrets = Files.createDirectories(source.resolve("secrets"))
            val dest = Files.createDirectories(root.resolve("roaming"))
            val destSecrets = Files.createDirectories(dest.resolve("secrets"))

            Files.writeString(source.resolve("ui.properties"), "baseUrl=from-local\n")
            Files.writeString(source.resolve("TextTools_last.txt"), "last-from-local")
            Files.write(sourceSecrets.resolve("api-key.dpapi"), byteArrayOf(1, 2, 3))
            Files.writeString(sourceSecrets.resolve("ignored.txt"), "skip")

            Files.writeString(dest.resolve("TextTools_last.txt"), "existing-last")
            Files.write(destSecrets.resolve("proxy-url.dpapi"), byteArrayOf(9, 8))

            prepareUserData(dest = dest, localAppData = local.toString())

            assertEquals("baseUrl=from-local\n", Files.readString(dest.resolve("ui.properties")))
            assertEquals("existing-last", Files.readString(dest.resolve("TextTools_last.txt")))
            assertContentEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(destSecrets.resolve("api-key.dpapi")))
            assertContentEquals(byteArrayOf(9, 8), Files.readAllBytes(destSecrets.resolve("proxy-url.dpapi")))
            assertFalse(Files.exists(destSecrets.resolve("ignored.txt")))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun prepareUserDataMovesNewerWindowPositionsAndDropsOlderSource() {
        val root = Files.createTempDirectory("ui-windows-pos")
        try {
            val local = root.resolve("local")
            val source = Files.createDirectories(local.resolve("TextTools"))
            val dest = Files.createDirectories(root.resolve("roaming"))

            val sourceWin = source.resolve("windows.properties")
            val destWin = dest.resolve("windows.properties")

            Files.writeString(destWin, "pos=older-dest\n")
            Files.setLastModifiedTime(destWin, FileTime.fromMillis(1_000_000L))
            Files.writeString(sourceWin, "pos=newer-source\n")
            Files.setLastModifiedTime(sourceWin, FileTime.fromMillis(2_000_000L))

            prepareUserData(dest = dest, localAppData = local.toString())

            assertEquals("pos=newer-source\n", Files.readString(destWin))
            assertFalse(Files.exists(sourceWin))

            Files.setLastModifiedTime(destWin, FileTime.fromMillis(4_000_000L))
            Files.writeString(sourceWin, "pos=older-source\n")
            Files.setLastModifiedTime(sourceWin, FileTime.fromMillis(3_000_000L))

            prepareUserData(dest = dest, localAppData = local.toString())

            assertEquals("pos=newer-source\n", Files.readString(destWin))
            assertFalse(Files.exists(sourceWin))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun readUiAndWriteUiSettingsRoundTrip() {
        val dir = Files.createTempDirectory("ui-roundtrip")
        try {
            val initial = readUi(proxy = "", dataDir = dir)
            assertTrue(initial.rewrite)
            assertNull(initial.autostartStored)
            assertEquals(Factory.defaultSettings, initial.settings)

            val saved =
                Factory.defaultSettings.copy(
                    baseUrl = "http://localhost:11434/v1",
                    defaultModel = "llama3.2",
                    proxy = "http://127.0.0.1:8888",
                    proxyOn = true,
                    hotkey = "^!k",
                    hotkeyRepeat = "^+r",
                    markdown = false,
                    uiLang = "ru",
                    appProfiling = false,
                    clipWaitSeconds = 1.5,
                    sentryErrors = false,
                    autostart = true,
                    profileModel = "gpt-4o-mini",
                )
            writeUiSettings(saved, persistAutostart = true, dataDir = dir)

            val reloaded = readUi(proxy = saved.proxy, dataDir = dir)
            assertFalse(reloaded.rewrite)
            assertEquals(true, reloaded.autostartStored)
            assertEquals(saved, reloaded.settings)

            val unreadableProxy = readUi(proxy = "", proxyUnreadable = true, dataDir = dir)
            assertEquals(true, unreadableProxy.settings.proxyOn)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun prepareUserDataCopiesWalOnlyWithDatabase() {
        val root = Files.createTempDirectory("ui-prepare-wal")
        try {
            val local = root.resolve("local")
            val source = Files.createDirectories(local.resolve("TextTools"))
            Files.write(source.resolve("texttools.db"), byteArrayOf(1, 2, 3))
            Files.write(source.resolve("texttools.db-wal"), byteArrayOf(4, 5))
            Files.write(source.resolve("texttools.db-shm"), byteArrayOf(6, 7))

            val existingDest = Files.createDirectories(root.resolve("existing"))
            Files.write(existingDest.resolve("texttools.db"), byteArrayOf(9))
            prepareUserData(dest = existingDest, localAppData = local.toString())
            assertContentEquals(byteArrayOf(9), Files.readAllBytes(existingDest.resolve("texttools.db")))
            assertFalse(Files.exists(existingDest.resolve("texttools.db-wal")))
            assertFalse(Files.exists(existingDest.resolve("texttools.db-shm")))

            val freshDest = Files.createDirectories(root.resolve("fresh"))
            prepareUserData(dest = freshDest, localAppData = local.toString())
            assertContentEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(freshDest.resolve("texttools.db")))
            assertContentEquals(byteArrayOf(4, 5), Files.readAllBytes(freshDest.resolve("texttools.db-wal")))
            assertContentEquals(byteArrayOf(6, 7), Files.readAllBytes(freshDest.resolve("texttools.db-shm")))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun readUiHandlesMalformedUnicodeEscapeWithoutCrashing() {
        val dir = Files.createTempDirectory("ui-bad-escape")
        try {
            Files.writeString(dir.resolve(UI_FILE), "path=C:\\users\\bad\\n")
            val loaded = readUi(proxy = "", dataDir = dir)
            assertEquals(Factory.defaultSettings, loaded.settings)
            assertFalse(loaded.rewrite)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun writeUiSettingsThrowsWhenExistingFileCannotBeRead() {
        val dir = Files.createTempDirectory("ui-unreadable-write")
        try {
            val file = dir.resolve(UI_FILE)
            val raw = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x80.toByte())
            Files.write(file, raw)
            assertFailsWith<IOException> {
                writeUiSettings(Factory.defaultSettings, persistAutostart = true, dataDir = dir)
            }
            assertContentEquals(raw, Files.readAllBytes(file))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun loadWindowPropertiesHandlesMalformedUnicodeEscape() {
        val dir = Files.createTempDirectory("win-bad-escape")
        try {
            val file = dir.resolve("windows.properties")
            Files.writeString(file, "settings.x=C:\\users\\bad\\n")
            val props = loadWindowProperties(file)
            assertTrue(props.isEmpty)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
