package dev.belyaevad.texttools.app.ui.run

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.data.PriceCache
import dev.belyaevad.texttools.data.TextToolsStore
import dev.belyaevad.texttools.data.db.TextToolsDatabase
import dev.belyaevad.texttools.domain.CatalogEntry
import dev.belyaevad.texttools.domain.RequestMetric
import dev.belyaevad.texttools.domain.Usage
import dev.belyaevad.texttools.domain.costOf
import dev.belyaevad.texttools.platform.win.GlobalChord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_request_running
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionFlowTest {
    @Test
    fun catalogEntriesAndRequestCostAgreeWhenDescriptionMentionsPrompt() {
        val body =
            """
            {"data":[
              {"id":"openai/gpt-4o","description":"Use \"prompt\": 999 inside notes",
              "context_length":8192,"pricing":{"prompt":"0.001","completion":"0.002"}}
            ]}
            """.trimIndent()

        val entry = catalogEntries(body).single()
        assertEquals("openai/gpt-4o", entry.id)
        assertEquals(0.001, entry.promptPerToken)
        assertEquals(0.002, entry.completionPerToken)
        assertEquals(8192, entry.contextLength)

        val usage = Usage(promptTokens = 100, completionTokens = 50)
        val expected = costOf(entry, usage.promptTokens, usage.completionTokens)
        val actual = requestCost(body, "gpt-4o", "https://api.openai.com/v1", usage)
        assertEquals(expected!!, actual!!, 1e-9)
        assertEquals(0.2, actual, 1e-9)
    }

    @Test
    fun catalogEntriesAndRequestCostHandleBlankMissingPricingAndMalformedJson() {
        assertTrue(catalogEntries(null).isEmpty())
        assertTrue(catalogEntries("  \n\t ").isEmpty())
        assertTrue(catalogEntries("{broken-json").isEmpty())
        assertTrue(catalogEntries("""{"data":[{"id":"unterminated""").isEmpty())

        val missingPricing = """{"data":[{"id":"m1","description":"no price","context_length":4096}]}"""
        assertEquals(listOf(CatalogEntry("m1", null, null, 4096)), catalogEntries(missingPricing))
        assertNull(requestCost(missingPricing, "m1", "", Usage(10, 20)))
    }

    @Test
    fun measureProviderCallRecordsSuccessFailureAndCancellation() =
        runBlocking {
            val metrics = mutableListOf<RequestMetric>()
            var nowNanos = 10_000_000L
            var startedModel = ""
            var observedUsage: Usage? = null

            val successCall =
                measureProviderCall(
                    kind = "refine",
                    inputChars = { 10 },
                    extraChars = { 4 },
                    clock = { 1_234L },
                    monotonic = {
                        val value = nowNanos
                        nowNanos += 5_000_000L
                        value
                    },
                    onStart = { startedModel = it },
                    onUsage = { observedUsage = it },
                    onRequest = { metrics += it },
                    complete = { _, _ -> "  hello  " to Usage(12, 34) },
                )

            val answer = successCall("m1", emptyList())
            assertEquals("  hello  ", answer.first)
            assertEquals("m1", startedModel)
            assertEquals(Usage(12, 34), observedUsage)

            val successMetric = metrics.single()
            assertEquals("success", successMetric.outcome)
            assertEquals(5, successMetric.outputChars)
            assertEquals(10, successMetric.inputChars)
            assertEquals(4, successMetric.extraChars)
            assertEquals(12, successMetric.promptTokens)
            assertEquals(34, successMetric.completionTokens)
            assertEquals(5L, successMetric.durationMs)
            assertEquals(1_234L, successMetric.atEpochMs)
            assertEquals("refine", successMetric.kind)
            assertEquals("m1", successMetric.model)

            val stored = successMetric.toStored()
            assertEquals(successMetric.atEpochMs, stored.atEpochMs)
            assertEquals(successMetric.kind, stored.kind)
            assertEquals(successMetric.model, stored.model)
            assertEquals(successMetric.outcome, stored.outcome)
            assertEquals(successMetric.inputChars, stored.inputChars)
            assertEquals(successMetric.extraChars, stored.extraChars)
            assertEquals(successMetric.outputChars, stored.outputChars)
            assertEquals(successMetric.durationMs, stored.durationMs)
            assertEquals(successMetric.promptTokens, stored.promptTokens)
            assertEquals(successMetric.completionTokens, stored.completionTokens)

            val blankCall =
                measureProviderCall(
                    kind = "profile",
                    inputChars = { 7 },
                    onRequest = { metrics += it },
                    complete = { _, _ -> " \n\t " to null },
                )
            blankCall("m2", emptyList())
            assertEquals("failure", metrics.last().outcome)
            assertEquals(0, metrics.last().outputChars)
            assertNull(metrics.last().promptTokens)
            assertNull(metrics.last().completionTokens)

            val cancelledCall =
                measureProviderCall(
                    kind = "action",
                    inputChars = { 3 },
                    onRequest = { metrics += it },
                    complete = { _, _ -> throw CancellationException("cancelled") },
                )
            assertFailsWith<CancellationException> {
                cancelledCall("m3", emptyList())
            }
            assertEquals("cancelled", metrics.last().outcome)
            assertEquals(0, metrics.last().outputChars)
        }

    @Test
    fun recordRunResultPersistsHistoryUsageLastFileAndLogLines() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        TextToolsDatabase.Schema.create(driver)
        val store = TextToolsStore(driver)
        val dir = Files.createTempDirectory("texttools-actionflow-")
        try {
            store.savePrices(
                PriceCache(
                    """{"data":[{"id":"openai/gpt-4o","pricing":{"prompt":"0.5","completion":"1.0"}}]}""",
                    100L,
                ),
            )
            recordRunResult(
                store = store,
                dataDir = dir,
                entry =
                    RecordedRun(
                        atEpochMs = 2_000L,
                        actionName = "Proofread",
                        model = "gpt-4o",
                        baseUrl = "https://api.openai.com/v1",
                        source = "src-1",
                        result = "res-1",
                        usage = Usage(2, 3),
                        logLines = listOf("first-line", "second-line"),
                    ),
            )
            val firstRow = store.history().single()
            assertEquals("Proofread", firstRow.actionName)
            assertEquals("res-1", firstRow.result)
            assertEquals(4.0, firstRow.cost!!, 1e-9)
            assertEquals(1, store.usage().size)
            assertEquals("res-1", Files.readString(dir.resolve(LAST_FILE)))

            recordRunResult(
                store = store,
                dataDir = dir,
                entry =
                    RecordedRun(
                        atEpochMs = 3_000L,
                        actionName = "Summarize",
                        model = "gpt-4o",
                        baseUrl = "https://api.openai.com/v1",
                        source = "src-2",
                        result = "res-2",
                        usage = null,
                        logLines = listOf("third-line"),
                    ),
            )
            assertEquals(2, store.history().size)
            assertEquals("Summarize", store.history().first().actionName)
            assertNull(store.history().first().cost)
            assertEquals(1, store.usage().size)
            assertEquals("res-2", Files.readString(dir.resolve(LAST_FILE)))

            val logText = Files.readString(dir.resolve(LOG_FILE))
            val firstPos = logText.indexOf("first-line")
            val secondPos = logText.indexOf("second-line")
            val thirdPos = logText.indexOf("third-line")
            assertTrue(firstPos >= 0 && secondPos > firstPos && thirdPos > secondPos)

            val fileInsteadOfDir = dir.resolve("not-a-dir")
            Files.writeString(fileInsteadOfDir, "occupied")
            writeLastFile(fileInsteadOfDir, "ignored")
            appendLogLine(fileInsteadOfDir, 4_000L, "ignored")
        } finally {
            driver.close()
            deleteRecursively(dir)
        }
    }

    @Test
    fun handleChordsSkipsOpenMenuFlashesWhenBusyAndDispatchesWhenIdle() =
        runBlocking {
            val commands = Channel<GlobalChord>(Channel.UNLIMITED)
            var isMenuOpen = true
            var isBusy = false
            val flashed = mutableListOf<UiText>()
            var menuCalls = 0
            var repeatCalls = 0

            commands.send(GlobalChord.Menu)
            commands.close()
            handleChords(
                commands = commands,
                menuOpen = { isMenuOpen },
                busy = { isBusy },
                flash = { flashed += it },
                onMenu = { menuCalls++ },
                onRepeat = { repeatCalls++ },
            )
            assertEquals(0, menuCalls)
            assertEquals(0, repeatCalls)
            assertTrue(flashed.isEmpty())

            val busyAndIdle = Channel<GlobalChord>(Channel.UNLIMITED)
            isMenuOpen = false
            isBusy = true
            busyAndIdle.send(GlobalChord.Repeat)
            busyAndIdle.close()
            handleChords(
                commands = busyAndIdle,
                menuOpen = { isMenuOpen },
                busy = { isBusy },
                flash = { flashed += it },
                onMenu = { menuCalls++ },
                onRepeat = { repeatCalls++ },
            )
            assertEquals(listOf(Res.string.app_request_running), flashed.map { it.resource })
            assertEquals(0, repeatCalls)

            val idle = Channel<GlobalChord>(Channel.UNLIMITED)
            isBusy = false
            idle.send(GlobalChord.Menu)
            idle.send(GlobalChord.Repeat)
            idle.close()
            handleChords(
                commands = idle,
                menuOpen = { isMenuOpen },
                busy = { isBusy },
                flash = { flashed += it },
                onMenu = { menuCalls++ },
                onRepeat = { repeatCalls++ },
            )
            assertEquals(1, menuCalls)
            assertEquals(1, repeatCalls)
        }

    @Test
    fun trackBannerClearsWhenHiddenAndPollsWhileVisible() =
        runBlocking {
            val updates = mutableListOf<RunStatus?>()
            var polls = 0
            trackBanner(
                visible = { false },
                setBanner = { updates += it },
                current = {
                    polls++
                    RunStatus(RunPhase.Preparing, 0)
                },
            )
            assertEquals(listOf<RunStatus?>(null), updates)
            assertEquals(0, polls)

            updates.clear()
            var remaining = 2
            trackBanner(
                visible = { remaining > 0 },
                setBanner = { updates += it },
                current = {
                    remaining--
                    RunStatus(RunPhase.Preparing, (2 - remaining) * 100L)
                },
            )
            assertEquals(2, updates.size)
            assertEquals(100L, updates[0]?.elapsedMillis)
            assertEquals(200L, updates[1]?.elapsedMillis)
        }

    @Test
    fun profileDescriptionFormatsEmptyAndNonEmptyTitle() {
        assertEquals("Added automatically", profileDescription("", "Added automatically", "(window: %1\$s)"))
        assertEquals(
            "Added automatically (window: Jira)",
            profileDescription("Jira", "Added automatically", "(window: %1\$s)"),
        )
    }
}

private fun deleteRecursively(root: Path) {
    if (!Files.exists(root)) return
    Files.walk(root).use { walk ->
        walk.sorted(compareByDescending { it.nameCount }).forEach { Files.deleteIfExists(it) }
    }
}
