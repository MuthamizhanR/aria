package com.solstice.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

/**
 * Rich WhatsApp/Telegram-grade inline chat text parser.
 *
 * Converts markdown-like formatting emitted by LLMs or typed by the user into a clean
 * Compose [AnnotatedString] so raw `*asterisks*`, `**bold**`, `_italics_`, `~strike~`,
 * or `` `code` `` markers never bleed into chat bubbles.
 *
 * Also supports case-insensitive in-chat search term highlighting.
 */
object RichChatTextFormatter {

    private val inlineTokenRegex = Regex(
        """(\*\*(.+?)\*\*|__(.+?)__|`([^`]+)`|~([^~\n]+)~|\*([^*\n]+)\*|(?<!\w)_([^_\n]+)_(?!\w))"""
    )

    private val bulletPrefixRegex = Regex("""^(\s*)[-*]\s+""")

    /**
     * Parses raw message text into a formatted [AnnotatedString] with optional search highlight.
     */
    fun parseRichChatAnnotatedString(
        rawText: String,
        codeBackground: Color,
        codeTextColor: Color = Color.Unspecified,
        highlightQuery: String = "",
        highlightBackground: Color = Color.Transparent,
        highlightTextColor: Color = Color.Unspecified
    ): AnnotatedString {
        val normalized = normalizeLines(rawText)
        val formatted = buildAnnotatedString {
            var cursor = 0
            for (match in inlineTokenRegex.findAll(normalized)) {
                if (match.range.first > cursor) {
                    append(normalized.substring(cursor, match.range.first))
                }
                val boldGroup = match.groups[2]?.value ?: match.groups[3]?.value
                val codeGroup = match.groups[4]?.value
                val strikeGroup = match.groups[5]?.value
                val italicGroup = match.groups[6]?.value ?: match.groups[7]?.value

                when {
                    boldGroup != null -> {
                        val start = length
                        append(boldGroup)
                        addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
                    }
                    codeGroup != null -> {
                        val start = length
                        append(" $codeGroup ")
                        addStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.5.sp,
                                background = codeBackground,
                                color = codeTextColor
                            ),
                            start,
                            length
                        )
                    }
                    strikeGroup != null -> {
                        val start = length
                        append(strikeGroup)
                        addStyle(
                            SpanStyle(textDecoration = TextDecoration.LineThrough),
                            start,
                            length
                        )
                    }
                    italicGroup != null -> {
                        val start = length
                        append(italicGroup)
                        addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                    }
                    else -> append(match.value)
                }
                cursor = match.range.last + 1
            }
            if (cursor < normalized.length) {
                append(normalized.substring(cursor))
            }
        }

        val query = highlightQuery.trim()
        if (query.isEmpty() || highlightBackground == Color.Transparent) {
            return formatted
        }

        val plain = formatted.text
        val lowerPlain = plain.lowercase()
        val lowerQuery = query.lowercase()
        return buildAnnotatedString {
            append(formatted)
            var searchStart = 0
            while (searchStart < lowerPlain.length) {
                val idx = lowerPlain.indexOf(lowerQuery, startIndex = searchStart)
                if (idx < 0) break
                addStyle(
                    SpanStyle(
                        background = highlightBackground,
                        color = highlightTextColor,
                        fontWeight = FontWeight.SemiBold
                    ),
                    idx,
                    (idx + lowerQuery.length).coerceAtMost(plain.length)
                )
                searchStart = idx + lowerQuery.length.coerceAtLeast(1)
            }
        }
    }

    /**
     * Produces clean plain text with all markdown wrappers stripped (useful for quoted reply previews,
     * pinned message bars, and clipboard copy).
     */
    fun stripMarkdownForPlainText(rawText: String): String {
        val normalized = normalizeLines(rawText)
        val replaced = inlineTokenRegex.replace(normalized) { match ->
            match.groups[2]?.value
                ?: match.groups[3]?.value
                ?: match.groups[4]?.value
                ?: match.groups[5]?.value
                ?: match.groups[6]?.value
                ?: match.groups[7]?.value
                ?: match.value
        }
        return replaced
            .replace(Regex("""[*_`~]{2,}"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    private fun normalizeLines(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace("\r\n", "\n")
            .split("\n")
            .joinToString("\n") { line ->
                val trimmedStart = line.trimStart()
                if (trimmedStart.startsWith("- ") || trimmedStart.startsWith("* ")) {
                    bulletPrefixRegex.replace(line, "$1• ")
                } else {
                    line
                }
            }
            .trim()
    }
}
