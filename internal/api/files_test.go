package api

import (
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"testing"
)

// runUpload runs the generated command in a real shell.
func runUpload(dir, name, body string, size int) (string, int) {
	cmd := exec.Command("sh", "-c", uploadScript(dir, name, int64(size)))
	cmd.Stdin = strings.NewReader(body)
	out, err := cmd.Output()
	var exit *exec.ExitError
	if errors.As(err, &exit) {
		return string(out), exit.ExitCode()
	}
	return string(out), 0
}

func TestUploadScript(t *testing.T) {
	dir := filepath.Join(t.TempDir(), "it's $(touch pwned) dir ")
	os.Mkdir(dir, 0o755)
	names := []string{"notes.txt", "-rf", "it's; $(touch pwned) `x`.txt", ".env", "a.tar.gz", "ü 100%.md"}
	for _, n := range names {
		for i, want := range []string{n, ""} {
			got, code := runUpload(dir, n, "body", 4)
			if i == 0 && got != want || code != 0 || i == 1 && got == n {
				t.Errorf("%q try %d: got %q code %d", n, i, got, code)
			}
			if b, _ := os.ReadFile(filepath.Join(dir, got)); string(b) != "body" {
				t.Errorf("%q: file holds %q", got, b)
			}
		}
	}
	if _, err := os.Stat(filepath.Join(dir, "a-1.tar.gz")); err != nil {
		t.Error(err)
	}
	if _, code := runUpload(dir, "cut.txt", "half", 8); code != uploadTruncated {
		t.Errorf("truncated upload: code %d", code)
	}
	if _, code := runUpload(dir+"/gone", "x", "", 0); code != uploadNoDir {
		t.Errorf("missing dir: code %d", code)
	}
	// A dangling symlink must not be written through or replaced.
	os.Symlink("/nonexistent/target", filepath.Join(dir, "link.txt"))
	if got, _ := runUpload(dir, "link.txt", "body", 4); got != "link-1.txt" {
		t.Errorf("symlink: saved as %q", got)
	}
	entries, _ := os.ReadDir(dir)
	for _, e := range entries {
		if e.Name() == "pwned" || e.Name() == "cut.txt" || strings.HasPrefix(e.Name(), ".ssh-to-go-upload") {
			t.Errorf("left behind: %q", e.Name())
		}
	}
}

func TestUploadScriptConcurrent(t *testing.T) {
	dir := t.TempDir()
	var wg sync.WaitGroup
	for i := 0; i < 12; i++ {
		wg.Add(1)
		go func(body string) {
			defer wg.Done()
			got, code := runUpload(dir, "same.txt", body, len(body))
			if b, _ := os.ReadFile(filepath.Join(dir, got)); code != 0 || string(b) != body {
				t.Errorf("%q: code %d holds %q, want %q", got, code, b, body)
			}
		}(strings.Repeat("x", i+1))
	}
	wg.Wait()
	if e, _ := os.ReadDir(dir); len(e) != 12 {
		t.Errorf("%d files, want 12", len(e))
	}
}

func TestCleanUploadName(t *testing.T) {
	for in, want := range map[string]string{
		"a.txt": "a.txt", "../../etc/passwd": "passwd", `C:\x\b.txt`: "b.txt", "a\nb\x1b.txt": "ab.txt",
		"": "", "..": "", "x/": "", strings.Repeat("a", 300): "",
	} {
		if got, err := cleanUploadName(in); got != want || (err == nil) != (want != "") {
			t.Errorf("%q -> %q, %v", in, got, err)
		}
	}
}

func TestPathReference(t *testing.T) {
	for _, tc := range [][4]string{
		{"/w", "notes.txt", "/w", "./notes.txt"},
		{"/w", "my report (1).txt", "/w", "'./my report (1).txt'"},
		{"/w", "it's.txt", "/w", `'./it'\''s.txt'`},
		{"/w", "notes.txt", "/other", "/w/notes.txt"},
		{"/w", "Shot.PNG", "/w", "/w/Shot.PNG"},
		{"/w", "résumé.pdf", "/w", "./résumé.pdf"},
	} {
		if got := pathReference(tc[0], tc[1], tc[2]); got != tc[3] {
			t.Errorf("%v: got %s", tc, got)
		}
	}
}
