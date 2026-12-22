package tmux

import (
	"fmt"
	"strconv"
	"strings"

	"golang.org/x/crypto/ssh"

	"github.com/awkto/ssh-to-go/internal/sshutil"
)

// screenMark starts each session's block in screensCmd's output. It is a
// control character, and capture-pane only prints cell contents, so a
// session can't forge one.
const screenMark = "\x1e"

// CaptureScreens returns the visible screen of each named session as plain
// text, trimmed to its last `lines` lines. All of them go over one SSH
// command, so a page of thumbnails costs one connection. A session that
// doesn't exist (any more) is missing from the result rather than an error.
func (m *Manager) CaptureScreens(client *ssh.Client, names []string, lines int) (map[string]string, error) {
	out, err := sshutil.Exec(client, screensCmd(names))
	if err != nil {
		return nil, fmt.Errorf("capture screens: %w", err)
	}
	return parseScreens(out, names, lines), nil
}

// screensCmd prints a mark, the session's index and its screen for each
// name that exists. The "=name:" target is an exact match; a bare name
// would let tmux fall back to a prefix match and show another session.
func screensCmd(names []string) string {
	var b strings.Builder
	for i, n := range names {
		t := shellSingleQuote("=" + n + ":")
		fmt.Fprintf(&b, "tmux has-session -t %s 2>/dev/null && printf '\\036%d\\n' && tmux -u capture-pane -p -t %s 2>/dev/null; ", t, i, t)
	}
	b.WriteString("true")
	return b.String()
}

func parseScreens(out string, names []string, lines int) map[string]string {
	screens := map[string]string{}
	for _, block := range strings.Split(out, screenMark)[1:] {
		idx, body, _ := strings.Cut(block, "\n")
		i, err := strconv.Atoi(idx)
		if err != nil || i < 0 || i >= len(names) {
			continue
		}
		screens[names[i]] = screenTail(body, lines)
	}
	return screens
}

// screenTail drops the empty rows below the last output, then keeps the
// last n lines. Without the first step a mostly empty screen is all blank.
func screenTail(s string, n int) string {
	rows := strings.Split(strings.TrimRight(s, " \t\r\n"), "\n")
	if n > 0 && len(rows) > n {
		rows = rows[len(rows)-n:]
	}
	return strings.Join(rows, "\n")
}
