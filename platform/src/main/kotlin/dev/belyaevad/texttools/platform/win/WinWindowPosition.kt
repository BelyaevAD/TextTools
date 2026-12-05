package dev.belyaevad.texttools.platform.win

import java.awt.GraphicsEnvironment
import java.awt.Toolkit

private const val MENU_MARGIN_PX = 6
private const val RESULT_GAP_PX = 12

/** Screen point in pixels. */
data class ScreenPoint(
    val x: Int,
    val y: Int,
)

/** One monitor work area. Right and bottom are exclusive, as in AHK `MonitorGetWorkArea`. */
data class WorkArea(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    fun containsX(x: Int): Boolean = x >= left && x < right

    fun containsY(y: Int): Boolean = y >= top && y < bottom
}

/**
 * Screen rectangle of the window the user was typing in.
 * Right and bottom are exclusive, as in [WorkArea].
 */
data class WindowBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    fun contains(point: ScreenPoint): Boolean = point.x >= left && point.x < right && point.y >= top && point.y < bottom
}

/**
 * Where a popup should open so it stays on [cursor]'s screen and does not cover [target].
 * Right, left, below and above are tried. The side nearest the cursor wins.
 * shortcut: a target that fills the work area is covered, because no side fits.
 */
fun popupBeside(
    target: WindowBounds,
    width: Int,
    height: Int,
    areas: List<WorkArea>,
    cursor: ScreenPoint,
): ScreenPoint {
    val centerX = (target.left + target.right) / 2
    val centerY = (target.top + target.bottom) / 2
    val area =
        areas.firstOrNull { it.containsX(cursor.x) && it.containsY(cursor.y) }
            ?: areas.firstOrNull { it.containsX(centerX) && it.containsY(centerY) }
            ?: nearestWorkArea(cursor.x, cursor.y, areas)
            ?: return ScreenPoint(target.right + RESULT_GAP_PX, target.top)
    val minX = area.left + MENU_MARGIN_PX
    val minY = area.top + MENU_MARGIN_PX
    val maxX = (area.right - width - MENU_MARGIN_PX).coerceAtLeast(minX)
    val maxY = (area.bottom - height - MENU_MARGIN_PX).coerceAtLeast(minY)
    val candidates =
        listOf(
            ScreenPoint(target.right + RESULT_GAP_PX, cursor.y.coerceIn(minY, maxY)),
            ScreenPoint(target.left - width - RESULT_GAP_PX, cursor.y.coerceIn(minY, maxY)),
            ScreenPoint(cursor.x.coerceIn(minX, maxX), target.bottom + RESULT_GAP_PX),
            ScreenPoint(cursor.x.coerceIn(minX, maxX), target.top - height - RESULT_GAP_PX),
        )
    val open =
        candidates.filter { point ->
            point.x in minX..maxX && point.y in minY..maxY && !overlapsTarget(point, width, height, target)
        }
    val chosen = (if (open.isNotEmpty()) open else candidates).minBy { squaredGapTo(it, width, height, cursor) }
    return if (open.isNotEmpty()) chosen else ScreenPoint(chosen.x.coerceIn(minX, maxX), chosen.y.coerceIn(minY, maxY))
}

private fun overlapsTarget(
    point: ScreenPoint,
    width: Int,
    height: Int,
    target: WindowBounds,
): Boolean = point.x < target.right && point.x + width > target.left && point.y < target.bottom && point.y + height > target.top

private fun squaredGapTo(
    point: ScreenPoint,
    width: Int,
    height: Int,
    cursor: ScreenPoint,
): Long {
    val dx = axisGap(cursor.x, point.x, point.x + width)
    val dy = axisGap(cursor.y, point.y, point.y + height)
    return dx * dx + dy * dy
}

private fun axisGap(
    coord: Int,
    start: Int,
    end: Int,
): Long =
    when {
        coord < start -> (start - coord).toLong()
        coord > end -> (coord - end).toLong()
        else -> 0L
    }

/**
 * The rectangle the popup must avoid.
 * An input field wins. A caret inside the window is a short line in that field.
 * A page selection uses the cursor.
 */
fun anchorBox(
    field: WindowBounds?,
    caret: ScreenPoint?,
    cursor: ScreenPoint,
    window: WindowBounds?,
): WindowBounds {
    val mark = caret?.takeUnless { it.x == 0 && it.y == 0 }
    return when {
        field != null && !pageSized(field, window) -> field
        mark != null && (window == null || window.contains(mark)) -> WindowBounds(mark.x, mark.y, mark.x + 2, mark.y + 20)
        else -> WindowBounds(cursor.x, cursor.y, cursor.x + 1, cursor.y + 1)
    }
}

private fun pageSized(
    box: WindowBounds,
    window: WindowBounds?,
): Boolean {
    val frameW = if (window == null) 0 else window.right - window.left
    val frameH = if (window == null) 0 else window.bottom - window.top
    val wide = box.right - box.left
    val high = box.bottom - box.top
    return frameW > 0 && frameH > 0 && wide * 100 >= frameW * 85 && high * 100 >= frameH * 85
}

/** Work areas of the attached monitors, in the same pixels as [java.awt.MouseInfo]. */
fun currentWorkAreas(): List<WorkArea> {
    val toolkit = Toolkit.getDefaultToolkit()
    return GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { device ->
        val bounds = device.defaultConfiguration.bounds
        val insets = toolkit.getScreenInsets(device.defaultConfiguration)
        WorkArea(
            left = bounds.x + insets.left,
            top = bounds.y + insets.top,
            right = bounds.x + bounds.width - insets.right,
            bottom = bounds.y + bounds.height - insets.bottom,
        )
    }
}

internal fun nearestWorkArea(
    x: Int,
    y: Int,
    areas: List<WorkArea>,
): WorkArea? =
    areas.minByOrNull { area ->
        val dx =
            when {
                x < area.left -> area.left - x
                x >= area.right -> x - (area.right - 1)
                else -> 0
            }
        val dy =
            when {
                y < area.top -> area.top - y
                y >= area.bottom -> y - (area.bottom - 1)
                else -> 0
            }
        dx.toLong() + dy.toLong()
    }
