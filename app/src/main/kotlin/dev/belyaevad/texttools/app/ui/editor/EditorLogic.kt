package dev.belyaevad.texttools.app.ui.editor

import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.AppProfile
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.KeyConflict
import dev.belyaevad.texttools.domain.QuickRefine
import dev.belyaevad.texttools.domain.duplicateFactory
import dev.belyaevad.texttools.domain.yieldMenuKey

internal const val EMPTY_MARK = "\u2014"

internal const val APP_TITLE = "TextTools"

internal data class Labeled(
    val id: String,
    val label: String,
)

internal fun normalizedKey(key: String?): String? = key?.trim()?.lowercase()?.ifEmpty { null }

internal fun freeMenuKey(actions: List<Action>): String? {
    val used = actions.mapNotNull { normalizedKey(it.menuKey) }.toSet()
    return Factory.menuKeys.firstOrNull { it.lowercase() !in used }
}

internal fun occupantIndex(
    actions: List<Action>,
    key: String?,
    self: Int,
): Int {
    val wanted = normalizedKey(key) ?: return -1
    return actions.indices.firstOrNull { index ->
        index != self && normalizedKey(actions[index].menuKey) == wanted
    } ?: -1
}

/** The menu must keep one action. */
internal fun canDeleteAction(count: Int): Boolean = count > 1

internal fun <T> moveItem(
    items: List<T>,
    index: Int,
    delta: Int,
): Pair<List<T>, Int>? {
    val target = index + delta
    if (index !in items.indices || target !in items.indices) return null
    val next = items.toMutableList()
    val item = next.removeAt(index)
    next.add(target, item)
    return next to target
}

/** A duplicate drops the factory id, takes the next free key, and is inserted after the source. */
internal fun duplicated(
    actions: List<Action>,
    index: Int,
    suffix: String,
): List<Action>? {
    val source = actions.getOrNull(index) ?: return null
    val copy =
        duplicateFactory(source).copy(
            name = source.name + suffix,
            menuKey = freeMenuKey(actions),
        )
    val next = actions.toMutableList()
    next.add(index + 1, copy)
    return next
}

/**
 * Writes [edited] after yielding the occupant's key.
 * Swap with no key of its own returns null. Cancel and a missing occupant return null.
 * An [index] outside the list appends the row.
 */
internal fun commitAction(
    actions: List<Action>,
    index: Int,
    edited: Action,
    occupant: Int,
    oldKey: String?,
    mode: KeyConflict?,
): List<Action>? {
    val swapWithoutKey = mode == KeyConflict.Swap && oldKey.isNullOrBlank()
    val base =
        when {
            occupant < 0 -> actions
            mode == null || mode == KeyConflict.Cancel || swapWithoutKey -> null
            else -> yieldMenuKey(actions, occupant, oldKey, mode)
        }
    return base?.let { current ->
        current.toMutableList().apply {
            if (index in indices) this[index] = edited else add(edited)
        }
    }
}

/** An empty name or instruction does not save. */
internal fun savedQuick(
    label: String,
    instruction: String,
): QuickRefine? {
    val name = label.trim()
    val text = instruction.trim()
    if (name.isEmpty() || text.isEmpty()) return null
    return QuickRefine(name, text)
}

/** An empty process does not save. A blank name is stored as the process. */
internal fun savedApp(
    proc: String,
    title: String,
    name: String,
    description: String,
    hint: String,
): AppProfile? {
    val process = proc.trim()
    if (process.isEmpty()) return null
    return AppProfile(
        process,
        title.trim(),
        name.trim().ifEmpty { process },
        description.trim(),
        hint.trim(),
    )
}
