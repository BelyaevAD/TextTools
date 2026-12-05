package dev.belyaevad.texttools.app.ui.settings

import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import dev.belyaevad.texttools.app.reportFailure
import dev.belyaevad.texttools.app.scrubSentryText
import dev.belyaevad.texttools.domain.errorHttpStatus
import dev.belyaevad.texttools.domain.errorReason
import dev.belyaevad.texttools.domain.providerOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException
import java.sql.SQLException

internal data class SettingsStatus(
    val text: String,
    val error: Boolean,
)

internal data class SettingsBindings(
    val accepting: MutableState<Boolean>,
    val tab: MutableIntState,
    val apiStatus: MutableState<SettingsStatus?>,
    val dialog: MutableState<SettingsNotice?>,
    val ask: MutableState<LangDraft?>,
)

internal data class SettingsCopy(
    val proxyBad: String,
    val pickRow: String,
    val defaultSet: String,
    val busyText: String,
    val loadingText: String,
    val testingText: String,
)

internal class SettingsNetworkOps(
    private val form: SettingsForm,
    private val scope: CoroutineScope,
    private val callbacks: SettingsCallbacks,
    private val bindings: SettingsBindings,
    private val copy: SettingsCopy,
    private val showProxy: (String) -> Unit,
) {
    fun loadModels() {
        startProbe(copy.loadingText) { probe -> finishLoad(probe) }
    }

    fun testApi() {
        startProbe(copy.testingText) { probe -> finishTest(probe) }
    }

    fun recommend() {
        if (!bindings.accepting.value || !isFormIdle(form, bindings, copy)) return
        val url = form.baseUrl.trim()
        val picks = recommendedModels(url)
        if (picks.isEmpty()) {
            bindings.dialog.value = SettingsNotice.RecommendUnknown(url)
        } else {
            val missing = form.applyRecommended(picks)
            bindings.dialog.value = SettingsNotice.RecommendDone(providerOf(url), picks, missing)
        }
    }

    fun retarget() {
        if (!bindings.accepting.value || !isFormIdle(form, bindings, copy)) return
        val url = form.baseUrl.trim()
        form.busy = true
        scope.launch { finishRetarget(url) }
    }

    fun makeDefault(index: Int?) {
        val id = index?.let(form::makeDefault)
        bindings.apiStatus.value =
            if (id == null) {
                SettingsStatus(copy.pickRow, error = true)
            } else {
                SettingsStatus(fill(copy.defaultSet, id), error = false)
            }
    }

    fun dismissError() {
        if (bindings.apiStatus.value?.error == true) bindings.apiStatus.value = null
    }

    private fun startProbe(
        statusText: String,
        run: suspend (SettingsProbe) -> Unit,
    ) {
        if (!bindings.accepting.value) return
        when (val read = form.readProxy()) {
            is ProxyRead.Bad -> {
                showProxy(redactSecret(read.detail, form.apiKey))
            }

            is ProxyRead.Ok -> {
                if (!isFormIdle(form, bindings, copy)) return
                val probe = form.probe(read.proxy, read.enabled)
                form.busy = true
                bindings.apiStatus.value = SettingsStatus(statusText, error = false)
                scope.launch { run(probe) }
            }
        }
    }

    private suspend fun finishLoad(probe: SettingsProbe) {
        runSafely(
            onFailure = { error ->
                SettingsNotice.LoadFailed(
                    redactNoticeText(error.message, probe.apiKey, form.apiKey),
                    error.errorReason(),
                    error.errorHttpStatus(),
                )
            },
        ) {
            val outcome = form.applyLoaded(callbacks.onLoadModels(probe))
            if (bindings.accepting.value) {
                bindings.apiStatus.value = null
                bindings.dialog.value = loadedNotice(outcome)
            }
        }
    }

    private suspend fun finishTest(probe: SettingsProbe) {
        runSafely(
            onFailure = { error ->
                SettingsNotice.TestFailed(
                    redactNoticeText(error.message, probe.apiKey, form.apiKey),
                    error.errorReason(),
                    error.errorHttpStatus(),
                )
            },
        ) {
            val reply = callbacks.onTestApi(probe)
            if (bindings.accepting.value) {
                bindings.apiStatus.value = null
                bindings.dialog.value = SettingsNotice.TestOk(redactNoticeText(reply, probe.apiKey, form.apiKey))
            }
        }
    }

    private suspend fun finishRetarget(url: String) {
        runSafely(
            onFailure = { error ->
                SettingsNotice.RetargetFailed(
                    redactNoticeText(error.message, form.apiKey, form.apiKey),
                    error.errorReason(),
                    error.errorHttpStatus(),
                )
            },
        ) {
            val ids = callbacks.onRetarget(url)
            if (bindings.accepting.value) {
                form.retargetedUrl = url
                form.tickModels(ids)
                bindings.dialog.value = SettingsNotice.RetargetDone
            }
        }
    }

    private suspend fun runSafely(
        onFailure: (Throwable) -> SettingsNotice,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            reportNetworkFailure(bindings, error, onFailure)
        } catch (error: IllegalStateException) {
            reportNetworkFailure(bindings, error, onFailure)
        } catch (error: IllegalArgumentException) {
            reportNetworkFailure(bindings, error, onFailure)
        } catch (error: SQLException) {
            reportNetworkFailure(bindings, error, onFailure)
        } finally {
            form.busy = false
        }
    }
}

private fun isFormIdle(
    form: SettingsForm,
    bindings: SettingsBindings,
    copy: SettingsCopy,
): Boolean {
    if (!form.busy) return true
    bindings.apiStatus.value = SettingsStatus(copy.busyText, error = false)
    return false
}

private fun reportNetworkFailure(
    bindings: SettingsBindings,
    error: Throwable,
    onFailure: (Throwable) -> SettingsNotice,
) {
    reportFailure(error)
    if (!bindings.accepting.value) return
    bindings.apiStatus.value = null
    bindings.dialog.value = onFailure(error)
}

private fun redactNoticeText(
    text: String?,
    sentKey: String,
    formKey: String,
): String = scrubSentryText(redactSecret(redactSecret(text.orEmpty(), sentKey), formKey))

private fun loadedNotice(outcome: LoadOutcome): SettingsNotice =
    when (outcome) {
        is LoadOutcome.Replaced -> SettingsNotice.LoadReplaced(outcome.count, outcome.previousUrl)
        is LoadOutcome.Merged -> SettingsNotice.LoadMerged(outcome.providerCount, outcome.added, outcome.removed)
    }
