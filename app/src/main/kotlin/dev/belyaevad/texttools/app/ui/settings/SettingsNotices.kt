package dev.belyaevad.texttools.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.belyaevad.texttools.app.ui.AppField
import dev.belyaevad.texttools.app.ui.resolveError
import dev.belyaevad.texttools.domain.ErrorReason
import org.jetbrains.compose.resources.stringResource
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.settings_cancel
import texttools.app.generated.resources.settings_clip_bad
import texttools.app.generated.resources.settings_hotkey_bad
import texttools.app.generated.resources.settings_hotkey_empty
import texttools.app.generated.resources.settings_hotkey_same
import texttools.app.generated.resources.settings_lang_code
import texttools.app.generated.resources.settings_lang_dup
import texttools.app.generated.resources.settings_lang_label
import texttools.app.generated.resources.settings_lang_last
import texttools.app.generated.resources.settings_lang_new
import texttools.app.generated.resources.settings_lang_prompt
import texttools.app.generated.resources.settings_model_empty
import texttools.app.generated.resources.settings_models_check
import texttools.app.generated.resources.settings_models_failed
import texttools.app.generated.resources.settings_models_loaded
import texttools.app.generated.resources.settings_models_switched
import texttools.app.generated.resources.settings_models_switched_hint
import texttools.app.generated.resources.settings_ok
import texttools.app.generated.resources.settings_provider_ollama
import texttools.app.generated.resources.settings_proxy_bad
import texttools.app.generated.resources.settings_rec_done
import texttools.app.generated.resources.settings_rec_missing
import texttools.app.generated.resources.settings_rec_unknown
import texttools.app.generated.resources.settings_retarget_done
import texttools.app.generated.resources.settings_role_alt
import texttools.app.generated.resources.settings_role_deep
import texttools.app.generated.resources.settings_role_main
import texttools.app.generated.resources.settings_role_mech
import texttools.app.generated.resources.settings_test_fail
import texttools.app.generated.resources.settings_test_ok

internal data class LangDraft(
    val step: Int,
    val code: String,
    val name: String,
    val value: String,
)

@Composable
internal fun noticeText(notice: SettingsNotice): String = validationNoticeText(notice) ?: networkNoticeText(notice)

@Composable
private fun validationNoticeText(notice: SettingsNotice): String? =
    when (notice) {
        SettingsNotice.HotkeyEmpty -> {
            stringResource(Res.string.settings_hotkey_empty)
        }

        SettingsNotice.HotkeySame -> {
            stringResource(Res.string.settings_hotkey_same)
        }

        is SettingsNotice.HotkeyBad -> {
            stringResource(Res.string.settings_hotkey_bad) + "\n" + notice.value
        }

        SettingsNotice.ModelEmpty -> {
            stringResource(Res.string.settings_model_empty)
        }

        SettingsNotice.ClipBad -> {
            stringResource(Res.string.settings_clip_bad)
        }

        is SettingsNotice.ProxyBad -> {
            if (notice.detail.isBlank()) {
                stringResource(Res.string.settings_proxy_bad)
            } else {
                stringResource(Res.string.settings_proxy_bad) + "\n" + notice.detail
            }
        }

        SettingsNotice.LangLast -> {
            stringResource(Res.string.settings_lang_last)
        }

        SettingsNotice.LangDuplicate -> {
            stringResource(Res.string.settings_lang_dup)
        }

        else -> {
            null
        }
    }

@Composable
private fun networkNoticeText(notice: SettingsNotice): String =
    when (notice) {
        is SettingsNotice.RecommendUnknown -> {
            stringResource(Res.string.settings_rec_unknown) + "\n\n" + notice.url
        }

        is SettingsNotice.RecommendDone -> {
            recommendText(notice)
        }

        is SettingsNotice.LoadReplaced -> {
            stringResource(Res.string.settings_models_switched, notice.count.toString(), notice.previousUrl) +
                "\n\n" +
                stringResource(Res.string.settings_models_switched_hint)
        }

        is SettingsNotice.LoadMerged -> {
            stringResource(
                Res.string.settings_models_loaded,
                notice.providerCount.toString(),
                notice.added.toString(),
                notice.removed.toString(),
            ) +
                "\n\n" +
                stringResource(Res.string.settings_models_check)
        }

        is SettingsNotice.LoadFailed -> {
            stringResource(Res.string.settings_models_failed) + "\n\n" +
                errorNoticeText(notice.reason, notice.httpStatus, notice.detail)
        }

        is SettingsNotice.TestOk -> {
            stringResource(Res.string.settings_test_ok) + "\n\n" + notice.reply
        }

        is SettingsNotice.TestFailed -> {
            failedNotice(notice.reason, notice.httpStatus, notice.detail)
        }

        SettingsNotice.RetargetDone -> {
            stringResource(Res.string.settings_retarget_done)
        }

        is SettingsNotice.RetargetFailed -> {
            failedNotice(notice.reason, notice.httpStatus, notice.detail)
        }

        else -> {
            ""
        }
    }

@Composable
private fun failedNotice(
    reason: ErrorReason,
    status: Int?,
    detail: String,
): String = stringResource(Res.string.settings_test_fail) + "\n\n" + errorNoticeText(reason, status, detail)

@Composable
private fun errorNoticeText(
    reason: ErrorReason,
    status: Int?,
    detail: String,
): String = if (reason == ErrorReason.UNKNOWN) detail else resolveError(reason, status)

@Composable
private fun recommendText(notice: SettingsNotice.RecommendDone): String {
    val done =
        stringResource(
            Res.string.settings_rec_done,
            providerTitle(notice.providerKey),
            notice.picks.size.toString(),
        )
    val missingHeader = stringResource(Res.string.settings_rec_missing)
    val roles =
        mapOf(
            "mech" to stringResource(Res.string.settings_role_mech),
            "main" to stringResource(Res.string.settings_role_main),
            "deep" to stringResource(Res.string.settings_role_deep),
            "alt" to stringResource(Res.string.settings_role_alt),
        )
    return buildString {
        append(done)
        notice.picks.forEach { pick ->
            append("\n  • ")
            append(pick.id)
            append(" — ")
            append(roles[pick.role] ?: pick.role)
        }
        if (notice.missing.isNotEmpty()) {
            append("\n\n")
            append(missingHeader)
            notice.missing.forEach { id ->
                append("\n  • ")
                append(id)
            }
        }
    }
}

@Composable
private fun providerTitle(key: String): String =
    when (key) {
        "openai" -> "OpenAI"
        "openrouter" -> "OpenRouter"
        "anthropic" -> "Anthropic"
        "google" -> "Google Gemini"
        "deepseek" -> "DeepSeek"
        "mistral" -> "Mistral"
        "xai" -> "xAI"
        "ollama" -> stringResource(Res.string.settings_provider_ollama)
        else -> key
    }

@Composable
internal fun LanguageQuestion(
    draft: LangDraft,
    onValue: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val question =
        when (draft.step) {
            0 -> stringResource(Res.string.settings_lang_code)
            1 -> stringResource(Res.string.settings_lang_label)
            else -> stringResource(Res.string.settings_lang_prompt)
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.settings_lang_new)) },
        text = {
            Column {
                Text(question)
                AppField(
                    value = draft.value,
                    onValueChange = onValue,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text(stringResource(Res.string.settings_ok)) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text(stringResource(Res.string.settings_cancel)) }
        },
    )
}
