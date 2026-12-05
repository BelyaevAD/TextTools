package dev.belyaevad.texttools.data

import java.io.File
import java.nio.charset.Charset

private sealed interface IniLine {
    data object Skip : IniLine

    data class Section(
        val name: String,
    ) : IniLine

    data class Entry(
        val key: String,
        val value: String,
    ) : IniLine
}

internal fun readIni(file: File): Map<String, String>? {
    val text = readStoredText(file) ?: return null
    var section = ""
    return buildMap {
        for (raw in text.split('\n')) {
            when (val parsed = iniLine(raw)) {
                IniLine.Skip -> Unit
                is IniLine.Section -> section = parsed.name
                is IniLine.Entry -> put("$section.${parsed.key}", parsed.value)
            }
        }
    }
}

private fun iniLine(raw: String): IniLine {
    val line = raw.trim().trimStart('\uFEFF')
    return when {
        line.isEmpty() || line.startsWith(";") -> {
            IniLine.Skip
        }

        line.startsWith("[") && line.endsWith("]") -> {
            IniLine.Section(line.substring(1, line.length - 1).trim())
        }

        else -> {
            val eq = line.indexOf('=')
            val key = if (eq < 1) "" else line.substring(0, eq).trim()
            if (key.isEmpty()) IniLine.Skip else IniLine.Entry(key, line.substring(eq + 1).trim())
        }
    }
}

/** UTF-16 with a BOM is what the script writes. Anything else must be UTF-8. */
internal fun readStoredText(file: File): String? {
    val bytes = if (file.isFile) file.readBytes() else return null
    val text =
        when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> {
                utf16(bytes, Charsets.UTF_16LE)
            }

            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> {
                utf16(bytes, Charsets.UTF_16BE)
            }

            isUtf8(bytes) -> {
                bytes.toString(Charsets.UTF_8)
            }

            else -> {
                null
            }
        }
    return text?.let { if (it.startsWith("\uFEFF")) it.substring(1) else it }
}

private fun utf16(
    bytes: ByteArray,
    charset: Charset,
): String? {
    val body = bytes.size - 2
    if (body <= 0 || body % 2 != 0) return null
    return bytes.copyOfRange(2, bytes.size).toString(charset)
}

private fun isUtf8(bytes: ByteArray): Boolean {
    var index = 0
    var valid = true
    while (valid && index < bytes.size) {
        val lead = bytes[index].toInt() and 0xFF
        val width =
            when (lead) {
                in 0x00..0x7F -> 1
                in 0xC2..0xDF -> 2
                in 0xE0..0xEF -> 3
                in 0xF0..0xF4 -> 4
                else -> 0
            }
        if (width == 0 || index + width > bytes.size) {
            valid = false
        } else {
            val continuationsOk =
                (1 until width).all { offset ->
                    (bytes[index + offset].toInt() and 0xFF) in 0x80..0xBF
                }
            if (continuationsOk) index += width else valid = false
        }
    }
    return valid
}

/** JsonUnesc from the AHK client: `\\`, `\"`, `\n`, `\r`, `\t`, and `\uXXXX`, including surrogate pairs. */
internal fun jsonUnesc(raw: String): String {
    if (!raw.contains('\\')) return raw
    val out = StringBuilder()
    var index = 0
    while (index < raw.length) {
        index = appendEscapedOrChar(raw, index, out)
    }
    return out.toString()
}

private fun appendEscapedOrChar(
    raw: String,
    index: Int,
    out: StringBuilder,
): Int =
    when {
        raw[index] != '\\' -> {
            out.append(raw[index])
            index + 1
        }

        index + 1 >= raw.length -> {
            out.append('\\')
            raw.length
        }

        else -> {
            val mark = raw[index + 1]
            val simple =
                when (mark) {
                    'n' -> '\n'
                    'r' -> '\r'
                    't' -> '\t'
                    'b' -> '\b'
                    'f' -> '\u000C'
                    else -> null
                }
            when {
                simple != null -> {
                    out.append(simple)
                    index + 2
                }

                mark == 'u' -> {
                    appendUnicode(raw, index, out)
                }

                else -> {
                    out.append(mark)
                    index + 2
                }
            }
        }
    }

private fun appendUnicode(
    raw: String,
    index: Int,
    out: StringBuilder,
): Int =
    if (index + 6 > raw.length || !isHex4(raw.substring(index + 2, index + 6))) {
        out.append("\\u")
        index + 2
    } else {
        val point = raw.substring(index + 2, index + 6).toInt(16)
        val trail = highSurrogateTrail(raw, index, point)
        if (trail != null) {
            val full = 0x10000 + ((point - 0xD800) shl 10) + (trail - 0xDC00)
            out.append(Character.toChars(full))
            index + 12
        } else {
            out.append(point.toChar())
            index + 6
        }
    }

private fun highSurrogateTrail(
    raw: String,
    index: Int,
    point: Int,
): Int? {
    val hasPrefix =
        point in 0xD800..0xDBFF &&
            index + 12 <= raw.length &&
            raw[index + 6] == '\\' &&
            raw[index + 7] == 'u'
    val trailText = if (hasPrefix) raw.substring(index + 8, index + 12) else ""
    return if (hasPrefix && isHex4(trailText)) trailText.toInt(16).takeIf { it in 0xDC00..0xDFFF } else null
}

private fun isHex4(text: String): Boolean = text.length == 4 && text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
