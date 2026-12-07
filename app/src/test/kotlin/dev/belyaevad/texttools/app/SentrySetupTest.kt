package dev.belyaevad.texttools.app

import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The DSN stays in the properties file. A blank file sends nothing. */
class SentrySetupTest {
    @Test
    fun blankFileHasNoDsn() {
        val file = parseSentryConfig(Properties())
        assertEquals("", file.dsn)
    }

    @Test
    fun anOldTracesSampleRateKeyIsIgnored() {
        val props = Properties()
        props.setProperty("dsn", "https://public@example/1")
        props.setProperty("environment", "local")
        props.setProperty("traces-sample-rate", "1")
        val file = parseSentryConfig(props)
        assertTrue(file.dsn.startsWith("https://"))
        assertEquals("local", file.environment)
    }

    @Test
    fun moduleDirectoryUsesTheParentConfigFile() {
        val root = Files.createTempDirectory("tt-sentry")
        val appDir = Files.createDirectories(root.resolve("app"))
        val config = Files.createDirectories(root.resolve("config"))
        Files.writeString(config.resolve("sentry.properties"), "dsn=https://public@example/1\n")
        val found = sentryConfigFile(appDir, root.resolve("data"))
        assertEquals(config.resolve("sentry.properties"), found)
    }

    @Test
    fun reportsDoNotCarryTheMachineName() {
        val options = io.sentry.SentryOptions()
        configureSentryOptions(options, parseSentryConfig(Properties()))
        assertTrue(!options.isAttachServerName)
    }

    @Test
    fun scrubHidesBearerProxyPasswordAndKey() {
        val text = scrubSentryText("Bearer sk-or-v1-abcdefgh1234 https://user:secret@proxy.example:8080/x sk-live-abcdef1234")
        assertEquals("Bearer •••• https://••••@proxy.example:8080/x sk-••••", text)
        assertTrue(!text.contains("secret"))
        assertTrue(!text.contains("abcdefgh"))
        val tokenProxy = scrubSentryText("http://secretToken@proxy.example:8080")
        assertEquals("http://••••@proxy.example:8080", tokenProxy)
        assertTrue("secretToken" !in tokenProxy)
        assertEquals("model risk-assessment-v1", scrubSentryText("model risk-assessment-v1"))
    }

    @Test
    fun loadSentryFileIgnoresMalformedUnicodeEscape() {
        val root = Files.createTempDirectory("tt-sentry-bad")
        try {
            val file = root.resolve("sentry.properties")
            Files.writeString(file, "dsn=C:\\users\\bad\\n")
            assertEquals(SentryFile(), loadSentryFile(file))
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
