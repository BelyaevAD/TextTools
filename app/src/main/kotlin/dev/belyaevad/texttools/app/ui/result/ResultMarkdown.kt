package dev.belyaevad.texttools.app.ui.result

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.belyaevad.texttools.domain.MdBlock

private val Ink = Color(0xFF1B1B1B)

@Composable
internal fun MarkdownBlock(block: MdBlock) {
    when (block) {
        is MdBlock.Heading -> {
            Text(
                inlineText(block.text),
                color = Ink,
                fontSize = headingSize(block.level),
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
            )
        }

        is MdBlock.Paragraph -> {
            Text(
                inlineText(block.text),
                color = Ink,
                fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
            )
        }

        is MdBlock.ListBlock -> {
            MarkdownList(block)
        }

        is MdBlock.Table -> {
            MarkdownTable(block)
        }

        is MdBlock.Code -> {
            Text(
                block.text,
                color = Ink,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(8.dp),
            )
        }
    }
}

private fun headingSize(level: Int) =
    when (level) {
        1 -> 20.sp
        2 -> 18.sp
        3 -> 16.sp
        else -> 14.sp
    }

@Composable
private fun MarkdownList(block: MdBlock.ListBlock) {
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp, bottom = 2.dp)) {
        block.items.forEachIndexed { index, item ->
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text(
                    if (block.ordered) "${block.start + index}." else "•",
                    color = Ink,
                    fontSize = 14.sp,
                    modifier = Modifier.widthIn(min = 24.dp),
                )
                Text(inlineText(item), color = Ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MarkdownTable(block: MdBlock.Table) {
    val columns = maxOf(block.header.size, block.rows.maxOfOrNull { it.size } ?: 0)
    if (columns == 0) return
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        TableCells(block.header, columns, header = true)
        block.rows.forEach { row -> TableCells(row, columns, header = false) }
    }
}

@Composable
private fun TableCells(
    cells: List<String>,
    columns: Int,
    header: Boolean,
) {
    Row(Modifier.fillMaxWidth().background(if (header) MaterialTheme.colorScheme.surfaceVariant else Color.White)) {
        for (index in 0 until columns) {
            Text(
                inlineText(cells.getOrElse(index) { "" }),
                color = Ink,
                fontSize = 14.sp,
                fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                modifier =
                    Modifier
                        .weight(1f)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun inlineText(source: String): AnnotatedString {
    val out = AnnotatedString.Builder()
    out.appendInline(source)
    return out.toAnnotatedString()
}

@Composable
private fun AnnotatedString.Builder.appendInline(source: String) {
    var index = 0
    while (index < source.length) {
        val mark = markAt(source, index)
        if (mark == null) {
            append(source[index])
            index += 1
            continue
        }
        when (mark.kind) {
            InlineKind.Code -> {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    append(mark.body)
                }
            }

            InlineKind.Bold -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(mark.body) }
            }

            InlineKind.Italic -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(mark.body) }
            }

            InlineKind.Link -> {
                appendInline(mark.body)
            }
        }
        index = mark.next
    }
}

internal fun markAt(
    source: String,
    index: Int,
): InlineMark? {
    val code = delimited(source, index, "`", "`")?.let { InlineMark(InlineKind.Code, it.first, it.second) }
    val bold = emphasis(source, index, "**")?.let { InlineMark(InlineKind.Bold, it.first, it.second) }
    val link = linkAt(source, index)
    val italic =
        if (source.startsWith("*", index)) {
            emphasis(source, index, "*")
                ?.takeUnless { source.startsWith("*", it.second) }
                ?.let { InlineMark(InlineKind.Italic, it.first, it.second) }
        } else {
            null
        }
    return code ?: bold ?: link ?: italic
}

private fun delimited(
    source: String,
    index: Int,
    open: String,
    close: String,
): Pair<String, Int>? {
    val start = index + open.length
    val end = if (source.startsWith(open, index)) source.indexOf(close, start) else -1
    return if (end > start) source.substring(start, end) to (end + close.length) else null
}

/** A pair of marks counts only when the text inside touches both marks, so `2 * 3 * 4` stays text. */
private fun emphasis(
    source: String,
    index: Int,
    mark: String,
): Pair<String, Int>? =
    delimited(source, index, mark, mark)?.takeIf { (body, _) ->
        !body.first().isWhitespace() && !body.last().isWhitespace()
    }

private fun linkAt(
    source: String,
    index: Int,
): InlineMark? {
    val labelEnd = if (source.startsWith("[", index)) source.indexOf("](", index + 1) else -1
    val urlEnd = if (labelEnd > index + 1) source.indexOf(')', labelEnd + 2) else -1
    return if (urlEnd > labelEnd + 2) {
        InlineMark(InlineKind.Link, source.substring(index + 1, labelEnd), urlEnd + 1)
    } else {
        null
    }
}

internal class InlineMark(
    val kind: InlineKind,
    val body: String,
    val next: Int,
)

internal enum class InlineKind {
    Code,
    Bold,
    Italic,
    Link,
}
