package dev.belyaevad.texttools.app.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import java.awt.Window

private const val MENU_DISMISS_GRACE_NANOS = 200_000_000L
private const val POPUP_RAISE_FRAMES = 4

/** Material 3 select. Editable mode also reports manual text changes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSelect(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    editable: Boolean = false,
    onValueChange: ((String) -> Unit)? = null,
) {
    val expandedState = remember { mutableStateOf(false) }
    var expanded by expandedState
    val openedAt = remember { mutableLongStateOf(0L) }
    var editedValue by remember { mutableStateOf("") }
    val optionsState = rememberUpdatedState(options)
    val shownValue = if (editable) editedValue else options.getOrNull(selected).orEmpty()
    val canOpen = options.isNotEmpty()
    LaunchedEffect(options, selected, editable) {
        if (editable) editedValue = options.getOrNull(selected).orEmpty()
        if (options.isEmpty()) expanded = false
    }
    KeepMenuAboveOwner(expanded && canOpen)
    Box(modifier) {
        SelectInputField(
            shownValue = shownValue,
            editable = editable,
            canOpen = canOpen,
            expandedState = expandedState,
            openedAt = openedAt,
            optionsState = optionsState,
            onValueChange = { changed ->
                editedValue = changed
                onValueChange?.invoke(changed)
            },
        )
        if (!editable) {
            Box(Modifier.matchParentSize().selectGesture(canOpen, expandedState, openedAt, optionsState))
        }
        SelectDropdownMenu(
            options = options,
            expanded = expanded && canOpen,
            openedAt = openedAt,
            onDismiss = { expanded = false },
            onPick = { index, option ->
                editedValue = option
                onSelect(index)
                onValueChange?.takeIf { editable }?.invoke(option)
                expanded = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectInputField(
    shownValue: String,
    editable: Boolean,
    canOpen: Boolean,
    expandedState: MutableState<Boolean>,
    openedAt: MutableLongState,
    optionsState: State<List<String>>,
    onValueChange: (String) -> Unit,
) {
    AppField(
        value = shownValue,
        onValueChange = { changed -> if (editable) onValueChange(changed) },
        modifier =
            Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                val open = canOpen && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown
                if (open) {
                    openedAt.longValue = System.nanoTime()
                    expandedState.value = true
                }
                open
            },
        enabled = editable || canOpen,
        password = false,
        singleLine = true,
        readOnly = !editable,
        trailingIcon = {
            val iconModifier =
                if (editable) Modifier.selectGesture(canOpen, expandedState, openedAt, optionsState) else Modifier
            Box(iconModifier) {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedState.value && canOpen)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectDropdownMenu(
    options: List<String>,
    expanded: Boolean,
    openedAt: MutableLongState,
    onDismiss: () -> Unit,
    onPick: (Int, String) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = {
            if (System.nanoTime() - openedAt.longValue >= MENU_DISMISS_GRACE_NANOS) onDismiss()
        },
    ) {
        options.forEachIndexed { index, option ->
            DropdownMenuItem(
                text = { Text(option, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                onClick = { onPick(index, option) },
                contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
            )
        }
    }
}

/**
 * Compose 1.12 draws [DropdownMenu] in its own window. That window is not always-on-top,
 * so a menu opened from Settings stays behind the settings window until it is raised.
 */
@Composable
private fun KeepMenuAboveOwner(active: Boolean) {
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        repeat(POPUP_RAISE_FRAMES) {
            withFrameNanos { }
            raisePopupsAboveAlwaysOnTopOwners()
        }
    }
}

private fun raisePopupsAboveAlwaysOnTopOwners() {
    Window.getWindows().forEach { popup ->
        val owner = popup.owner ?: return@forEach
        if (popup.type != Window.Type.POPUP || !popup.isVisible) return@forEach
        if (!owner.isAlwaysOnTop || popup.isAlwaysOnTop) return@forEach
        popup.isAlwaysOnTop = true
    }
}

private fun Modifier.selectGesture(
    enabled: Boolean,
    expanded: MutableState<Boolean>,
    openedAt: MutableLongState,
    options: State<List<String>>,
): Modifier =
    if (!enabled) {
        this
    } else {
        pointerInput(enabled) {
            detectTapGestures(
                onPress = {
                    val wasOpen = expanded.value
                    if (tryAwaitRelease()) {
                        if (wasOpen) {
                            expanded.value = false
                        } else if (options.value.isNotEmpty()) {
                            openedAt.longValue = System.nanoTime()
                            expanded.value = true
                        }
                    }
                },
            )
        }
    }
