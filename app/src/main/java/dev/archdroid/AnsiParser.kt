package dev.archdroid

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color

/** Parses printable text and common ANSI SGR styling; cursor-control sequences are ignored. */
object AnsiParser {
    private val normal = listOf(
        Color(0xFF202020), Color(0xFFCD3131), Color(0xFF0DBC79), Color(0xFFE5E510),
        Color(0xFF2472C8), Color(0xFFBC3FBC), Color(0xFF11A8CD), Color(0xFFE5E5E5)
    )
    private val bright = listOf(
        Color(0xFF666666), Color(0xFFF14C4C), Color(0xFF23D18B), Color(0xFFF5F543),
        Color(0xFF3B8EEA), Color(0xFFD670D6), Color(0xFF29B8DB), Color(0xFFFFFFFF)
    )

    fun parse(input: String): AnnotatedString = buildAnnotatedString {
        var foreground = Color(0xFFE0E6ED)
        var background: Color? = null
        var bold = false
        var runStart = 0
        var index = 0

        fun flush(end: Int) {
            if (end > runStart) {
                val style = SpanStyle(
                    color = foreground,
                    background = background ?: Color.Transparent,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
                )
                pushStyle(style)
                append(input.substring(runStart, end))
                pop()
            }
            runStart = end
        }

        while (index < input.length) {
            if (input[index] != '\u001B') {
                index++
                continue
            }
            flush(index)
            index++
            if (index >= input.length) break
            when (input[index]) {
                '[' -> {
                    index++
                    val start = index
                    while (index < input.length && input[index] !in '@'..'~') index++
                    val final = if (index < input.length) input[index++] else '\u0000'
                    val sequence = input.substring(start, (index - 1).coerceAtLeast(start))
                    if (final == 'm') {
                        val values = sequence.split(';').map { it.toIntOrNull() ?: 0 }
                        var p = 0
                        while (p < values.size) {
                            when (val code = values[p]) {
                                0 -> { foreground = Color(0xFFE0E6ED); background = null; bold = false }
                                1 -> bold = true
                                22 -> bold = false
                                39 -> foreground = Color(0xFFE0E6ED)
                                49 -> background = null
                                in 30..37 -> foreground = normal[code - 30]
                                in 90..97 -> foreground = bright[code - 90]
                                in 40..47 -> background = normal[code - 40]
                                in 100..107 -> background = bright[code - 100]
                                38, 48 -> {
                                    val isForeground = code == 38
                                    if (p + 2 < values.size && values[p + 1] == 5) {
                                        val color = palette(values[p + 2])
                                        if (isForeground) foreground = color else background = color
                                        p += 2
                                    } else if (p + 4 < values.size && values[p + 1] == 2) {
                                        val color = Color(
                                            values[p + 2].coerceIn(0, 255),
                                            values[p + 3].coerceIn(0, 255),
                                            values[p + 4].coerceIn(0, 255)
                                        )
                                        if (isForeground) foreground = color else background = color
                                        p += 4
                                    }
                                }
                            }
                            p++
                        }
                    }
                }
                ']' -> {
                    index++
                    while (index < input.length && input[index] != '\u0007') {
                        if (input[index] == '\u001B' && index + 1 < input.length && input[index + 1] == '\\') {
                            index++
                            break
                        }
                        index++
                    }
                    if (index < input.length && input[index] == '\u0007') index++
                }
                else -> index++
            }
            runStart = index
        }
        flush(input.length)
    }

    private fun palette(value: Int): Color {
        val n = value.coerceIn(0, 255)
        if (n < 8) return normal[n]
        if (n < 16) return bright[n - 8]
        if (n < 232) {
            val v = n - 16
            fun channel(x: Int) = if (x == 0) 0 else 55 + x * 40
            return Color(channel(v / 36), channel((v / 6) % 6), channel(v % 6))
        }
        val gray = 8 + (n - 232) * 10
        return Color(gray, gray, gray)
    }
}
