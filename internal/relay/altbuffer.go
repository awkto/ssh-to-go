package relay

import "bytes"

// altBufferStripper is a stateful byte-stream filter that removes the
// xterm/VT alternate-screen-buffer escape sequences from the SSH stdout
// before forwarding to the client.
//
// Native clients ask for ?mouse=off because they handle scrollback locally.
// Without this filter, TUI programs running inside tmux (claude code, vim,
// htop, less, …) send \x1b[?1049h on attach which flips the client's
// emulator to the alt buffer — a buffer with NO scrollback by design —
// instantly killing the user's ability to scroll into history that was
// just prefilled via tmux capture-pane.
//
// Stripping the alt-buffer switch keeps everything in the main buffer so
// the inner program's output joins the scrollback transcript naturally.
// The visual trade-off is that the shell prompt isn't auto-restored when
// the TUI exits, but for our use case (mostly scrolling, occasional
// commands) that's acceptable.
//
// Sequences stripped (all are CSI ? Pm h/l forms):
//
//	\x1b[?47h  / \x1b[?47l    legacy alt screen
//	\x1b[?1047h / \x1b[?1047l alt screen
//	\x1b[?1049h / \x1b[?1049l alt screen + cursor save/restore
//
// Other CSI ? sequences pass through untouched.
type altBufferStripper struct {
	// pending holds the tail of the previous write when it might be the
	// start of a sequence we'd want to strip; we resume scanning from
	// there on the next Process call so sequences split across reads
	// still match.
	pending []byte
}

// maxSeqLen is the longest sequence we strip ("\x1b[?1049h" / "...l" = 8 bytes).
const maxSeqLen = 8

var stripSequences = [][]byte{
	[]byte("\x1b[?47h"),
	[]byte("\x1b[?47l"),
	[]byte("\x1b[?1047h"),
	[]byte("\x1b[?1047l"),
	[]byte("\x1b[?1049h"),
	[]byte("\x1b[?1049l"),
}

// Process consumes a chunk of bytes from the upstream stream and returns
// the bytes that should be forwarded to the client. If the trailing bytes
// could be the start of a sequence we want to strip, they're held back
// until the next call.
func (s *altBufferStripper) Process(in []byte) []byte {
	var buf []byte
	if len(s.pending) > 0 {
		buf = make([]byte, 0, len(s.pending)+len(in))
		buf = append(buf, s.pending...)
		buf = append(buf, in...)
		s.pending = nil
	} else {
		buf = in
	}

	out := make([]byte, 0, len(buf))
	i := 0
	for i < len(buf) {
		if buf[i] != 0x1b {
			out = append(out, buf[i])
			i++
			continue
		}

		// Possible start of an ESC sequence. Look for an exact full match
		// among stripSequences; if found, drop it.
		matched := false
		for _, seq := range stripSequences {
			if i+len(seq) <= len(buf) && bytes.Equal(buf[i:i+len(seq)], seq) {
				i += len(seq)
				matched = true
				break
			}
		}
		if matched {
			continue
		}

		// Could the bytes from i still grow into one of the strip
		// sequences? If so, hold them back for the next Process call.
		remaining := len(buf) - i
		if remaining < maxSeqLen {
			if mightBeStripPrefix(buf[i:]) {
				s.pending = append(s.pending, buf[i:]...)
				return out
			}
		}

		// Not a strippable sequence and not a deferrable partial: emit ESC
		// and continue. The next iteration will handle whatever follows.
		out = append(out, buf[i])
		i++
	}
	return out
}

// mightBeStripPrefix returns true if any of stripSequences starts with the
// given bytes — i.e., this could grow into a full match.
func mightBeStripPrefix(b []byte) bool {
	if len(b) == 0 {
		return false
	}
	for _, seq := range stripSequences {
		if len(b) < len(seq) && bytes.HasPrefix(seq, b) {
			return true
		}
	}
	return false
}
