package api

import (
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"path"
	"regexp"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/awkto/ssh-to-go/internal/sshutil"
	"github.com/awkto/ssh-to-go/internal/tmux"
	"golang.org/x/crypto/ssh"
)

// File drop. A file dropped on the web terminal is saved in the directory
// the session is in, and its path is pasted at the cursor, so the program
// there (Claude Code, a shell) can use it. Three calls:
//
//	GET  .../drop-target      which pane, directory and program that is now
//	POST .../files            save one file in that directory
//	POST .../insert-path      paste its path into that pane
//
// The client reads the target once per drop and passes it to the others, so
// switching windows during a long upload changes neither the directory nor
// the pane. Unlike paste.go, the server does the pasting itself: it can name
// the pane, and it works the same for every terminal mode.

const (
	maxUploadBytes = 1 << 30
	// uploadStall ends an upload that has sent nothing for this long.
	uploadStall = 60 * time.Second
)

// Exit codes of uploadScript.
const (
	uploadNoDir     = 3
	uploadTruncated = 4
	uploadNoName    = 5
)

// uploadScript saves stdin as name in dir and prints the name it got. The
// file only appears under its name once all size bytes have arrived, and an
// existing file is never replaced: "a.txt" becomes "a-1.txt". ln is what
// makes that safe against another upload doing the same; mv -n is for
// filesystems without hard links.
func uploadScript(dir, name string, size int64) string {
	stem, ext := splitName(name)
	script := fmt.Sprintf(`dir=%s stem=%s ext=%s size=%d
cd -- "$dir" || exit %d
tmp=$(mktemp ./.ssh-to-go-upload.XXXXXX) || exit %d
trap 'rm -f "$tmp"' EXIT
trap 'exit 1' HUP INT TERM
cat > "$tmp" || exit 1
[ "$(($(wc -c < "$tmp")))" -eq "$size" ] || exit %d
chmod +rw "$tmp"
i=0
while [ $i -lt 1000 ]; do
  if [ $i -eq 0 ]; then name="$stem$ext"; else name="$stem-$i$ext"; fi
  if [ ! -e "./$name" ] && [ ! -L "./$name" ]; then
    if ln "$tmp" "./$name" 2>/dev/null; then printf '%%s' "$name"; exit 0; fi
    if [ ! -e "./$name" ] && mv -n "$tmp" "./$name" && [ ! -e "$tmp" ]; then printf '%%s' "$name"; exit 0; fi
  fi
  i=$((i+1))
done
exit %d`, shellQuote(dir), shellQuote(stem), shellQuote(ext), size, uploadNoDir, uploadNoDir, uploadTruncated, uploadNoName)
	// The login shell may not be a POSIX one.
	return "exec sh -c " + shellQuote(script)
}

// splitName splits off the extension, keeping double ones such as .tar.gz.
func splitName(name string) (stem, ext string) {
	ext = path.Ext(name)
	stem = strings.TrimSuffix(name, ext)
	if stem == "" { // ".bashrc"
		return name, ""
	}
	if strings.HasSuffix(stem, ".tar") && len(stem) > len(".tar") {
		stem, ext = strings.TrimSuffix(stem, ".tar"), ".tar"+ext
	}
	return stem, ext
}

// cleanUploadName makes a client's file name safe as a single path element.
func cleanUploadName(name string) (string, error) {
	name = name[strings.LastIndexAny(name, `/\`)+1:]
	name = strings.TrimSpace(strings.Map(func(r rune) rune {
		if r < 0x20 || r == 0x7f || r == utf8.RuneError {
			return -1
		}
		return r
	}, name))
	if name == "" || name == "." || name == ".." {
		return "", errors.New("the file has no usable name")
	}
	if len(name) > 240 { // 255 is the usual limit; leave room for "-1"
		return "", errors.New("the file name is too long")
	}
	return name, nil
}

func shellQuote(s string) string {
	return "'" + strings.ReplaceAll(s, "'", `'\''`) + "'"
}

var plainPath = regexp.MustCompile(`^[\p{L}\p{N}_@%+=:,./-]+$`)

// pathReference is what gets pasted for a saved file. Images go by absolute
// path: that is what agents turn into an attached image. Other files get the
// short form while the program is still in that directory.
func pathReference(dir, name, cwd string) string {
	ref := "./" + name
	switch strings.ToLower(path.Ext(name)) {
	case ".png", ".jpg", ".jpeg", ".gif", ".webp":
		ref = path.Join(dir, name)
	default:
		if dir != cwd {
			ref = path.Join(dir, name)
		}
	}
	if !plainPath.MatchString(ref) {
		ref = shellQuote(ref)
	}
	return ref
}

// stallReader gives up on a client that stops sending.
type stallReader struct {
	r  io.Reader
	rc *http.ResponseController
}

func (s stallReader) Read(p []byte) (int, error) {
	_ = s.rc.SetReadDeadline(time.Now().Add(uploadStall))
	return s.r.Read(p)
}

// dialSessionHost connects to the request's host, or answers the request.
func (h *Handlers) dialSessionHost(w http.ResponseWriter, r *http.Request) *ssh.Client {
	hostCfg, ok := h.Hub.GetHostConfig(r.PathValue("host"))
	if !ok {
		http.Error(w, "host not found", http.StatusNotFound)
		return nil
	}
	client, err := sshutil.Dial(hostCfg.DialAddress(), hostCfg.User, h.resolveKey(hostCfg))
	if err != nil {
		http.Error(w, fmt.Sprintf("ssh connect failed: %v", err), http.StatusBadGateway)
		return nil
	}
	return client
}

// DropTarget: GET .../drop-target -> {"pane","command","cwd","takes_paths"}.
func (h *Handlers) DropTarget(w http.ResponseWriter, r *http.Request) {
	client := h.dialSessionHost(w, r)
	if client == nil {
		return
	}
	defer client.Close()
	pane, err := h.Tmux.PaneInfo(client, tmux.SessionTarget(r.PathValue("session")))
	if err != nil {
		http.Error(w, "can't tell which directory the session is in", http.StatusBadGateway)
		return
	}
	writeJSON(w, struct {
		tmux.Pane
		TakesPaths bool `json:"takes_paths"`
	}{pane, pane.TakesPaths()})
}

// UploadFile: POST .../files?dir=/abs&name=a.txt with the file as the body
// -> {"name","path"}.
func (h *Handlers) UploadFile(w http.ResponseWriter, r *http.Request) {
	dir := r.URL.Query().Get("dir")
	if !path.IsAbs(dir) || strings.ContainsRune(dir, 0) {
		http.Error(w, "dir must be an absolute path", http.StatusBadRequest)
		return
	}
	name, err := cleanUploadName(r.URL.Query().Get("name"))
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	if r.ContentLength < 0 {
		http.Error(w, "Content-Length required", http.StatusLengthRequired)
		return
	}
	if r.ContentLength > maxUploadBytes {
		http.Error(w, fmt.Sprintf("file too large (max %d MB)", maxUploadBytes>>20), http.StatusRequestEntityTooLarge)
		return
	}

	client := h.dialSessionHost(w, r)
	if client == nil {
		return
	}
	defer client.Close()

	rc := http.NewResponseController(w)
	defer rc.SetReadDeadline(time.Time{})
	out, stderr, err := sshutil.ExecStream(client, uploadScript(dir, name, r.ContentLength), stallReader{r.Body, rc})
	if err != nil {
		msg := "saving the file failed"
		var exit *ssh.ExitError
		if errors.As(err, &exit) {
			switch exit.ExitStatus() {
			case uploadNoDir:
				msg = "can't write to " + dir
			case uploadTruncated:
				msg = "the upload was cut off"
			case uploadNoName:
				msg = "too many files with this name"
			default:
				if stderr != "" {
					msg += ": " + stderr
				}
			}
		}
		log.Printf("upload %s: %v (%s)", r.PathValue("host"), err, stderr)
		http.Error(w, msg, http.StatusBadGateway)
		return
	}
	writeJSON(w, map[string]string{"name": out, "path": path.Join(dir, out)})
}

// InsertPath: POST .../insert-path {"pane","dir","name","command"} pastes
// the reference to a saved file at the pane's cursor, never pressing Enter.
// With command set, it refuses (409) unless that program is still in front:
// nobody confirmed this paste, so it must not reach something else.
func (h *Handlers) InsertPath(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Pane    string `json:"pane"`
		Dir     string `json:"dir"`
		Name    string `json:"name"`
		Command string `json:"command"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&req); err != nil {
		http.Error(w, "invalid request body", http.StatusBadRequest)
		return
	}
	name, err := cleanUploadName(req.Name)
	if err != nil || name != req.Name || !path.IsAbs(req.Dir) || strings.ContainsAny(req.Dir, "\x00\r\n\x1b") || !paneID.MatchString(req.Pane) {
		http.Error(w, "invalid pane, dir or name", http.StatusBadRequest)
		return
	}
	client := h.dialSessionHost(w, r)
	if client == nil {
		return
	}
	defer client.Close()
	pane, err := h.Tmux.PaneInfo(client, req.Pane)
	if err != nil {
		http.Error(w, "that pane is gone", http.StatusConflict)
		return
	}
	if req.Command != "" && (pane.Command != req.Command || !pane.TakesPaths()) {
		http.Error(w, "another program is in front now", http.StatusConflict)
		return
	}
	text := pathReference(req.Dir, name, pane.Cwd) + " "
	if pane.Glued {
		text = " " + text
	}
	if err := h.Tmux.PasteInto(client, pane.ID, text); err != nil {
		http.Error(w, "pasting the path failed", http.StatusBadGateway)
		return
	}
	writeJSON(w, map[string]string{"inserted": text})
}

var paneID = regexp.MustCompile(`^%\d+$`)
