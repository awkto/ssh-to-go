package relay

import (
	"os/exec"
	"strings"
	"testing"
)

func TestNativeAttach(t *testing.T) {
	// Replace the final exec with printf to inspect the argument after shell parsing.
	name := "it's a test $HOME"
	cmd := strings.Replace(nativeAttach(name), "exec tmux -u attach-session -t", "printf '%s'", 1)
	out, err := exec.Command("sh", "-c", cmd).Output()
	if err != nil || !strings.HasSuffix(string(out), "\x00="+name) {
		t.Fatalf("unexpected attach target %q: %v", out, err)
	}
}
