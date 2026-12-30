package io.sshtogo.android

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import org.junit.Assert.*
import org.junit.Test

class TouchWheelTest {
    @Test fun codexAttachAndReturnToShell() {
        val sent = StringBuilder()
        val output = object : TerminalOutput() {
            override fun write(data: ByteArray, offset: Int, count: Int) { sent.append(String(data, offset, count)) }
            override fun titleChanged(oldTitle: String?, newTitle: String?) {}
            override fun onCopyTextToClipboard(text: String?) {}
            override fun onPasteTextFromClipboard() {}
            override fun onBell() {}
            override fun onColorsChanged() {}
        }
        val term = TerminalEmulator(output, 80, 24, 8, 16, 2000, null)
        fun mode(code: String) {
            val bytes = "\u001b[?$code".toByteArray()
            term.append(bytes, bytes.size)
        }
        assertFalse(term.wantsTouchWheel())
        // Inline Codex must keep local scrolling even with mouse flags set.
        mode("1003h")
        mode("1006h")
        assertFalse(term.wantsTouchWheel())
        mode("1003l")
        mode("1006l")
        mode("1049h")
        assertFalse(term.wantsTouchWheel())
        mode("1003h")
        assertFalse(term.wantsTouchWheel())
        mode("1006h")
        assertTrue(term.wantsTouchWheel())
        assertFalse(term.isMouseTrackingActive)
        term.sendMouseEvent(TerminalEmulator.MOUSE_WHEELUP_BUTTON, 3, 4, true)
        term.sendMouseEvent(TerminalEmulator.MOUSE_WHEELDOWN_BUTTON, 3, 4, true)
        assertEquals("\u001b[<64;3;4M\u001b[<65;3;4M", sent.toString())
        mode("1003l")
        assertFalse(term.wantsTouchWheel())
        mode("1002h")
        assertTrue(term.wantsTouchWheel())
        mode("1049l")
        assertFalse(term.wantsTouchWheel())
    }
}
