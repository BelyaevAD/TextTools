package dev.belyaevad.texttools.app.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FieldHeight = 34.dp
private val FieldHorizontalPadding = 12.dp
private val FieldVerticalPadding = 8.dp

/** Compact Material 3 outline. Its decorator does not impose the 280×56 dp default. */
@Composable
fun AppField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    password: Boolean = false,
    singleLine: Boolean = true,
) {
    AppField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        password = password,
        singleLine = singleLine,
        readOnly = false,
        trailingIcon = null,
    )
}

@Composable
internal fun AppField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    password: Boolean,
    singleLine: Boolean,
    readOnly: Boolean,
    trailingIcon: (@Composable () -> Unit)?,
) {
    val state = rememberTextFieldState(value)
    val currentValue by rememberUpdatedState(value)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { changed ->
            if (changed != currentValue) onValueChange(changed)
        }
    }
    LaunchedEffect(state, value) {
        if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    val interactionSource = remember { MutableInteractionSource() }
    val lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine()
    val outputTransformation =
        if (password) {
            OutputTransformation { replace(0, length, "•".repeat(length)) }
        } else {
            null
        }
    BasicTextField(
        state = state,
        modifier = if (singleLine) modifier.height(FieldHeight) else modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp),
        lineLimits = lineLimits,
        interactionSource = interactionSource,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        outputTransformation = outputTransformation,
        decorator =
            OutlinedTextFieldDefaults.decorator(
                state = state,
                enabled = enabled,
                lineLimits = lineLimits,
                outputTransformation = outputTransformation,
                interactionSource = interactionSource,
                trailingIcon = trailingIcon,
                contentPadding =
                    OutlinedTextFieldDefaults.contentPaddingWithoutLabel(
                        start = FieldHorizontalPadding,
                        top = if (singleLine) 0.dp else FieldVerticalPadding,
                        end = FieldHorizontalPadding,
                        bottom = if (singleLine) 0.dp else FieldVerticalPadding,
                    ),
            ),
    )
}

/** Full-width Material 3 tabs with the standard primary indicator. */
@Composable
fun AppTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (labels.isEmpty()) return
    val current = selected.coerceIn(labels.indices)
    PrimaryTabRow(
        selectedTabIndex = current,
        modifier = modifier.fillMaxWidth(),
        indicator = {
            TabRowDefaults.PrimaryIndicator(
                modifier = Modifier.tabIndicatorOffset(current, matchContentSize = false),
            )
        },
    ) {
        labels.forEachIndexed { index, label ->
            Tab(
                selected = current == index,
                onClick = { onSelect(index) },
                text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
fun AppPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    fontSize: TextUnit = TextUnit.Unspecified,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ButtonDefaults.squareShape,
        contentPadding = contentPadding,
    ) {
        ButtonText(text, fontSize)
    }
}

@Composable
fun AppSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    fontSize: TextUnit = TextUnit.Unspecified,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ButtonDefaults.squareShape,
        contentPadding = contentPadding,
    ) {
        ButtonText(text, fontSize)
    }
}

@Composable
fun AppDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    fontSize: TextUnit = TextUnit.Unspecified,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ButtonDefaults.squareShape,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        contentPadding = contentPadding,
    ) {
        ButtonText(text, fontSize)
    }
}

@Composable
private fun ButtonText(
    text: String,
    fontSize: TextUnit,
) {
    Text(text, fontSize = fontSize, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
