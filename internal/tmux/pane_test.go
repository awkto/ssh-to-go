package tmux

import "testing"

func TestParsePaneInfo(t *testing.T) {
	for _, tc := range []struct {
		name, out string
		want      Pane
		bad       bool
	}{
		{"after a word", "%5\tcodex\t1\t8\t/w/a b\n› please now\n", Pane{"%5", "codex", "/w/a b", true}, false},
		{"after a space", "%5\tbash\t1\t9\t/w\n› please now\n", Pane{"%5", "bash", "/w", false}, false},
		{"line start", "%5\tbash\t1\t0\t/w\n\n", Pane{"%5", "bash", "/w", false}, false},
		{"past the end of the line", "%5\tbash\t1\t4\t/w\n$\n", Pane{"%5", "bash", "/w", false}, false},
		{"hidden cursor", "%5\tclaude\t0\t1\t/w\n  x\n", Pane{"%5", "claude", "/w", true}, false},
		{"no session", "", Pane{}, true},
		{"no directory", "%5\tbash\t1\t0\t\n", Pane{}, true},
	} {
		got, err := parsePaneInfo(tc.out)
		if (err != nil) != tc.bad || got != tc.want {
			t.Errorf("%s: %+v, %v", tc.name, got, err)
		}
	}
}

func TestTakesPaths(t *testing.T) {
	for cmd, want := range map[string]bool{"claude": true, "2.1.357": true, "codex": true, "bash": true, "vim": false, "ssh": false, "less": false, "docker": false, "node": false, "": false} {
		if got := (Pane{Command: cmd}).TakesPaths(); got != want {
			t.Errorf("%q: %v", cmd, got)
		}
	}
}
