package tmux

import (
	"os/exec"
	"reflect"
	"strings"
	"testing"
)

func TestParseScreens(t *testing.T) {
	names := []string{"a", "gone", "b"}
	out := "\x1e0\none\ntwo\nthree\n\n\n\x1e2\n$ \n\n"
	got := parseScreens(out, names, 2)
	want := map[string]string{"a": "two\nthree", "b": "$"}
	if !reflect.DeepEqual(got, want) {
		t.Errorf("got %q, want %q", got, want)
	}
	if got := parseScreens("", names, 2); len(got) != 0 {
		t.Errorf("empty output gave %q", got)
	}
	if got := parseScreens("\x1e9\nx\n\x1ezz\nx\n", names, 2); len(got) != 0 {
		t.Errorf("bad indexes gave %q", got)
	}
}

// Session names reach a shell on the host, so run the generated command
// through a real one with tmux stubbed out.
func TestScreensCmdQuoting(t *testing.T) {
	names := []string{"it's; echo pwned", "$(echo pwned)", "plain"}
	stub := `tmux() { if [ "$1" = capture-pane ]; then printf '%s\n' "$4"; fi; }; `
	out, err := exec.Command("sh", "-c", stub+screensCmd(names)).CombinedOutput()
	if err != nil {
		t.Fatalf("%v: %s", err, out)
	}
	for i, body := range parseScreens(string(out), names, 0) {
		if want := "=" + i + ":"; body != want {
			t.Errorf("target for %q = %q, want %q", i, body, want)
		}
	}
	if n := strings.Count(string(out), screenMark); n != len(names) {
		t.Errorf("%d blocks, want %d: %q", n, len(names), out)
	}
}
