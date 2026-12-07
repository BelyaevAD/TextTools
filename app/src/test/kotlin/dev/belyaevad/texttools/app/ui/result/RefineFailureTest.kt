package dev.belyaevad.texttools.app.ui.result

import dev.belyaevad.texttools.domain.AppException
import dev.belyaevad.texttools.domain.ChatMessage
import dev.belyaevad.texttools.domain.ErrorReason
import dev.belyaevad.texttools.domain.Usage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A refine request that fails or comes back empty leaves a reason for the window to show. */
class RefineFailureTest {
    private fun refine(complete: suspend (String, List<ChatMessage>) -> Pair<String, Usage?>): ResultLive {
        val live = ResultLive("old", emptyList(), raw = false)
        runBlocking {
            val job = kotlinx.coroutines.Job()
            val scope = kotlinx.coroutines.CoroutineScope(job)
            launchRefine(scope, live, "m", "shorter", "", RefineCall(complete, {}, {}))
            job.children.forEach { it.join() }
        }
        return live
    }

    @Test
    fun failedRequestKeepsItsReason() {
        val live = refine { _, _ -> throw AppException(ErrorReason.UNAUTHORIZED, 401) }
        assertEquals(ErrorReason.UNAUTHORIZED, (live.failure as AppException).reason)
        assertFalse(live.busy)
        assertEquals("old", live.text)
    }

    @Test
    fun emptyAnswerReportsEmptyResponse() {
        val live = refine { _, _ -> "  " to null }
        assertEquals(ErrorReason.EMPTY_RESPONSE, (live.failure as AppException).reason)
    }

    @Test
    fun sqlFailureRecordsFailureAndClearsBusy() {
        val live = refine { _, _ -> throw SQLException("sqlite busy") }
        assertIs<SQLException>(live.failure)
        assertFalse(live.busy)
        assertEquals("old", live.text)
    }

    @Test
    fun successClearsNoFailureAndSetsText() {
        val live = refine { _, _ -> "new" to null }
        assertNull(live.failure)
        assertEquals("new", live.text)
    }

    @Test
    fun refineUpdatesTextBeforeDeliveryAndStaysBusyUntilDeliveryCompletes() =
        runBlocking {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val live = ResultLive("old", emptyList(), raw = false)
            live.draft = "draft text"
            var completeCalls = 0
            val job = Job()
            val scope = CoroutineScope(coroutineContext + job)
            val call =
                RefineCall(
                    complete = { _, _ ->
                        completeCalls += 1
                        "new" to null
                    },
                    onDelivered = {
                        entered.complete(Unit)
                        release.await()
                    },
                    onRequest = {},
                )
            launchRefine(scope, live, "m", "shorter", "", call)
            entered.await()
            assertEquals("new", live.text)
            assertEquals(2, live.conversation?.size)
            assertEquals("", live.draft)
            assertTrue(live.busy)

            launchRefine(scope, live, "m", "again", "", call)
            assertEquals(1, completeCalls)

            release.complete(Unit)
            job.children.forEach { it.join() }
            assertFalse(live.busy)
            assertEquals(1, completeCalls)
        }

    @Test
    fun cancelledRefineLeavesNoFailureAndClearsBusy() {
        val live = refine { _, _ -> throw CancellationException("stopped") }
        assertNull(live.failure)
        assertFalse(live.busy)
        assertEquals("old", live.text)
    }
}
