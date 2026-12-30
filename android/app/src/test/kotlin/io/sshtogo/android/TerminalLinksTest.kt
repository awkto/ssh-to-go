package io.sshtogo.android

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import io.sshtogo.android.terminal.webLinkAt
import org.junit.Assert.*
import org.junit.Test

class TerminalLinksTest {
    private fun terminal(text: String, width: Int = 80): TerminalEmulator {
        val output = object : TerminalOutput() {
            override fun write(data: ByteArray, offset: Int, count: Int) = error("Unexpected input")
            override fun titleChanged(oldTitle: String?, newTitle: String?) {}
            override fun onCopyTextToClipboard(text: String?) {}
            override fun onPasteTextFromClipboard() {}
            override fun onBell() {}
            override fun onColorsChanged() {}
        }
        val term = TerminalEmulator(output, width, 6, 8, 16, 2000, null)
        val bytes = text.toByteArray()
        term.append(bytes, bytes.size)
        return term
    }

    @Test fun codexLinkOnEitherSideOfWrapAndInHistory() {
        val url = "https://example.com/ssh-to-go?source=codex"
        val line = "  $url"
        val term = terminal(line, 28)
        assertEquals(url, term.webLinkAt(12, 0))
        assertEquals(url, term.webLinkAt(14, 1))
        assertNull(term.webLinkAt(16, 1))
        val history = terminal(line + "\r\n".repeat(7), 28)
        val top = -history.screen.activeTranscriptRows
        assertTrue(top < -1)
        assertEquals(url, history.webLinkAt(12, top))
        assertEquals(url, history.webLinkAt(14, top + 1))
        assertNull(history.webLinkAt(12, top - 1))
    }

    @Test fun punctuationAndWideCharacters() {
        val url = "https://example.org/a_(b)"
        val term = terminal("界 e\u0301 ($url). http://localhost:8080/#test")
        assertNull(term.webLinkAt(5, 0))
        assertEquals(url, term.webLinkAt(6, 0))
        assertNull(term.webLinkAt(6 + url.length, 0))
        assertEquals("http://localhost:8080/#test", term.webLinkAt(40, 0))
        assertNull(term.webLinkAt(79, 0))
    }

    @Test fun hardLineBreakAndAlternateScreen() {
        val url = "https://example.org"
        val term = terminal("\u001b[?1049h$url\r\nmore", url.length)
        assertEquals(url, term.webLinkAt(0, 0))
        assertNull(term.webLinkAt(0, 1))
    }

    @Test fun ordinaryTextAndUnsupportedSchemesStayLocal() {
        for (text in listOf("bash", "file:///tmp/a", "javascript:alert(1)", "intent://example",
            "https://", "https://user@host", "https://example:99999", "xhttps://example.org")) {
            assertNull(text, terminal(text).webLinkAt(3, 0))
        }
    }
}
