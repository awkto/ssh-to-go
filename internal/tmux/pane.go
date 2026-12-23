package tmux

import (
	"fmt"
	"regexp"
	"strconv"
	"strings"

	"github.com/awkto/ssh-to-go/internal/relay"
	"github.com/awkto/ssh-to-go/internal/sshutil"
	"golang.org/x/crypto/ssh"
)

// Pane is a session's active pane at one moment.
type Pane struct {
	ID      string `json:"pane"`    // tmux id such as "%5"; stays the same when the user switches windows
	Command string `json:"command"` // foreground program
	Cwd     string `json:"cwd"`
	// Glued reports that text pasted now would touch the word before the
	// cursor. Programs that draw their own cursor (Claude Code) hide the
	// real one; for those it is always true.
	Glued bool `json:"-"`
}

const paneInfoFormat = "#{pane_id}\t#{pane_current_command}\t#{cursor_flag}\t#{cursor_x}\t#{pane_current_path}"

// PaneInfo reads a pane, given a target such as SessionTarget(name) or a pane id.
func (m *Manager) PaneInfo(client *ssh.Client, target string) (Pane, error) {
	t := shellSingleQuote(target)
	// The cursor's line follows, for Glued.
	out, err := sshutil.Exec(client, fmt.Sprintf(
		"tmux -u display-message -p -t %s '%s' && y=$(tmux display-message -p -t %s '#{cursor_y}') && tmux -u capture-pane -p -t %s -S \"$y\" -E \"$y\"",
		t, paneInfoFormat, t, t))
	if err != nil {
		return Pane{}, fmt.Errorf("read pane %s: %w", target, err)
	}
	return parsePaneInfo(out)
}

// SessionTarget is the exact-match tmux target for a session's active pane.
func SessionTarget(name string) string { return "=" + name + ":" }

func parsePaneInfo(out string) (Pane, error) {
	info, row, _ := strings.Cut(out, "\n")
	f := strings.SplitN(info, "\t", 5)
	if len(f) != 5 || !strings.HasPrefix(f[0], "%") || !strings.HasPrefix(f[4], "/") {
		return Pane{}, fmt.Errorf("unexpected tmux reply %q", info)
	}
	p := Pane{ID: f[0], Command: f[1], Cwd: f[4], Glued: true}
	if x, err := strconv.Atoi(f[3]); err == nil && f[2] == "1" {
		cells := []rune(strings.TrimRight(row, "\n"))
		p.Glued = x > 0 && x <= len(cells) && cells[x-1] != ' ' && cells[x-1] != '\u00a0'
	}
	return p, nil
}

var (
	agentCommands = map[string]bool{"claude": true, "codex": true, "opencode": true, "gemini": true, "aider": true}
	// Claude Code's native build runs as a file named after its version.
	versionCommand = regexp.MustCompile(`^\d+\.\d+\.\d+$`)
)

// TakesPaths reports whether a file path pasted at the cursor is safe and
// useful without asking: an agent's input box or a shell prompt. Elsewhere
// it could run as commands (vim, less) or name a file on the wrong machine
// (ssh, docker).
func (p Pane) TakesPaths() bool {
	return shellCommands[p.Command] || agentCommands[p.Command] || versionCommand.MatchString(p.Command)
}

// PasteInto delivers text to a pane as one paste. tmux adds the bracketed
// paste markers when the program asked for them.
func (m *Manager) PasteInto(client *ssh.Client, paneID, text string) error {
	buf := relay.PasteBufferName()
	_, err := sshutil.ExecInput(client, fmt.Sprintf(
		"tmux -u load-buffer -b %s - && tmux -u paste-buffer -p -d -b %s -t %s", buf, buf, shellSingleQuote(paneID)), []byte(text))
	return err
}
