package io.sshtogo.android.terminal

import com.termux.terminal.TerminalEmulator
import java.net.URI
import java.net.URISyntaxException

private val webLink = Regex("""(?<![\w+.-])https?://[^\s<>"`“”‘’]*""", RegexOption.IGNORE_CASE)
private val continuation = Regex("""\n *([^\s<>"`“”‘’]+)""")
private const val MAX_LINE = 8192
private const val EXTRA_ROWS = 12

private fun validUrl(value: String): String? {
    var url = value.trimEnd('.', ',', ';', ':', '!', '?', '\'')
    val excess = url.count { it == ')' } - url.count { it == '(' }
    if (excess > 0) url = url.dropLast(minOf(excess, url.takeLastWhile { it == ')' }.length))
    if (url.endsWith(']') && '[' !in url) url = url.trimEnd(']')
    val uri = try { URI(url) } catch (_: URISyntaxException) { return null }
    return url.takeIf { uri.host != null && uri.rawUserInfo == null && uri.port <= 65535 }
}

internal fun TerminalEmulator.webLinkAt(column: Int, row: Int): String? {
    if (column !in 0 until mColumns || row !in -screen.activeTranscriptRows until mRows) return null
    return scanLinks(row, row, column).firstOrNull()
}

internal fun TerminalEmulator.visibleWebLinks(top: Int, rows: Int = mRows): List<String> =
    scanLinks(top, minOf(top + rows - 1, mRows - 1), null)

/** Scan once per gesture. Preserve hard breaks until we know they are inside
 * a parenthesized Codex link. Never join arbitrary adjacent shell lines. */
private fun TerminalEmulator.scanLinks(top: Int, bottom: Int, column: Int?): List<String> {
    val buffer = screen
    val oldest = -buffer.activeTranscriptRows
    var first = maxOf(oldest, top - EXTRA_ROWS)
    var last = minOf(mRows - 1, bottom + EXTRA_ROWS)
    while (first > oldest && buffer.getLineWrap(first - 1)) {
        if ((top - first) * mColumns > MAX_LINE) return emptyList()
        first--
    }
    while (last < mRows - 1 && buffer.getLineWrap(last)) {
        if ((last - bottom) * mColumns > MAX_LINE) return emptyList()
        last++
    }
    val text = StringBuilder()
    var start = 0
    var end = 0
    for (y in first..last) {
        val line = buffer.allocateFullLineIfNecessary(buffer.externalToInternalRow(y))
        if (y == top) {
            // A terminal cell can occupy more than one UTF-16 code unit.
            start = text.length + (column?.let { line.findStartOfColumn(it) } ?: 0)
            if (column != null && (start >= text.length + line.spaceUsed ||
                    line.mText[start - text.length].isWhitespace())) return emptyList()
        }
        val offset = text.length
        text.append(line.mText, 0, line.spaceUsed)
        if (!buffer.getLineWrap(y)) {
            while (text.length > offset && text.last() == ' ') text.setLength(text.length - 1)
            text.append('\n')
        }
        if (y == bottom) end = if (column == null) text.length else start + 1
    }

    val links = linkedSetOf<String>()
    for (match in webLink.findAll(text)) {
        if (match.range.first >= end) break
        var value = match.value
        var until = match.range.last + 1
        // Codex tables can break after "https://" and indent every fragment.
        // Require the closing delimiter before accepting a multi-row target.
        if (text.getOrNull(match.range.first - 1) == '(' && ')' !in value) {
            var cursor = until
            val joined = StringBuilder(value)
            for (i in 1..EXTRA_ROWS) {
                val part = continuation.matchAt(text, cursor) ?: break
                val fragment = part.groupValues[1]
                if (fragment.contains("://") || '(' in fragment) break
                cursor = part.range.last + 1
                val close = fragment.indexOf(')')
                if (close >= 0) {
                    joined.append(fragment.substring(0, close))
                    value = joined.toString()
                    until = cursor - (fragment.length - close)
                    break
                }
                joined.append(fragment)
                if (joined.length > MAX_LINE) break
            }
        }
        if (until <= start || value.length > MAX_LINE) continue
        val url = validUrl(value) ?: continue
        if (start < until - (value.length - url.length)) links.add(url)
    }
    return links.toList()
}
