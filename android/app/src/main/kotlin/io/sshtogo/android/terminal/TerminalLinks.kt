package io.sshtogo.android.terminal

import com.termux.terminal.TerminalEmulator
import java.net.URI
import java.net.URISyntaxException

private val webLink = Regex("""(?<![\w+.-])https?://[^\s<>"`“”‘’]+""", RegexOption.IGNORE_CASE)
private const val MAX_LINE = 8192

/** Only join rows marked as soft wraps. A full-width line can still end in a newline. */
internal fun TerminalEmulator.webLinkAt(column: Int, row: Int): String? {
    val buffer = screen
    val oldest = -buffer.activeTranscriptRows
    if (column !in 0 until mColumns || row !in oldest until mRows) return null
    var first = row
    while (first > oldest && buffer.getLineWrap(first - 1)) {
        first--
        if ((row - first) * mColumns > MAX_LINE) return null
    }

    val text = StringBuilder()
    var offset = -1
    for (y in first until mRows) {
        val line = buffer.allocateFullLineIfNecessary(buffer.externalToInternalRow(y))
        // UTF-16 indices differ from terminal columns after wide or combining characters.
        if (y == row) offset = text.length + line.findStartOfColumn(column)
        text.append(line.mText, 0, line.spaceUsed)
        if (text.length > MAX_LINE) return null
        if (!buffer.getLineWrap(y)) break
    }

    val match = webLink.findAll(text).firstOrNull { offset in it.range } ?: return null
    var url = match.value.trimEnd('.', ',', ';', ':', '!', '?', '\'')
    // Preserve balanced parentheses in paths such as Wikipedia articles.
    val excess = url.count { it == ')' } - url.count { it == '(' }
    if (excess > 0) url = url.dropLast(minOf(excess, url.takeLastWhile { it == ')' }.length))
    if (url.endsWith(']') && '[' !in url) url = url.trimEnd(']')
    if (offset >= match.range.first + url.length) return null
    val uri = try { URI(url) } catch (_: URISyntaxException) { return null }
    return url.takeIf { uri.host != null && uri.rawUserInfo == null && uri.port <= 65535 }
}
