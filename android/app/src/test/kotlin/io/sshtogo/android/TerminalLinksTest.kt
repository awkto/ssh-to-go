package io.sshtogo.android

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import io.sshtogo.android.terminal.visibleWebLinks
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

    @Test fun linksRespectKeyboardViewport() {
        val term = terminal("https://above.org\r\nhttps://visible.org\r\nhttps://below.org")
        assertEquals(listOf("https://visible.org"), term.visibleWebLinks(1, 1))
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

    @Test fun codexTableAndRepaintedDownload() {
        val term = terminal("   Version   1 · Plan first (https://\r\n" +
            "             example.org/ex-launch-\r\n" +
            "             48bc/?view=1)\r\n" +
            "  (https://example.org/download/225494284\r\n" +
            "0596681/workit-2.12.apk)", 46)
        val first = "https://example.org/ex-launch-48bc/?view=1"
        val second = "https://example.org/download/2254942840596681/workit-2.12.apk"
        assertEquals(first, term.webLinkAt(32, 0))
        assertEquals(first, term.webLinkAt(16, 1))
        assertEquals(first, term.webLinkAt(17, 2))
        assertNull(term.webLinkAt(3, 1))
        assertNull(term.webLinkAt(25, 2))
        assertEquals(second, term.webLinkAt(6, 3))
        assertEquals(second, term.webLinkAt(0, 4))
        assertEquals(listOf(first, second), term.visibleWebLinks(0))
    }

    @Test fun visibleLinksOnlyAndNoJoiningUnrelatedUrls() {
        val term = terminal("https://old.org\r\n".repeat(7) +
            "(https://example.org\r\nhttps://next.org)\r\nhttps://next.org")
        assertEquals(listOf("https://old.org"), term.visibleWebLinks(-term.screen.activeTranscriptRows))
        assertEquals(listOf("https://old.org", "https://example.org", "https://next.org"), term.visibleWebLinks(0))
    }
}
