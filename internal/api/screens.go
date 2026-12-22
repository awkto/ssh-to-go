package api

import (
	"fmt"
	"net/http"
	"strconv"

	"github.com/awkto/ssh-to-go/internal/sshutil"
)

const (
	// maxScreens bounds one request; a phone shows about eight thumbnails.
	maxScreens         = 40
	defaultScreenLines = 12
	maxScreenLines     = 200
)

// Screens returns what sessions on a host are showing right now, as plain
// text: GET /api/hosts/{host}/screens?session=a&session=b&lines=12. It backs
// the Android app's thumbnail view, which asks only for the tiles on screen.
func (h *Handlers) Screens(w http.ResponseWriter, r *http.Request) {
	hostCfg, ok := h.Hub.GetHostConfig(r.PathValue("host"))
	if !ok {
		http.Error(w, "host not found", http.StatusNotFound)
		return
	}
	names := r.URL.Query()["session"]
	if len(names) == 0 || len(names) > maxScreens {
		http.Error(w, fmt.Sprintf("pass 1 to %d session parameters", maxScreens), http.StatusBadRequest)
		return
	}
	lines := defaultScreenLines
	if v := r.URL.Query().Get("lines"); v != "" {
		n, err := strconv.Atoi(v)
		if err != nil || n < 1 || n > maxScreenLines {
			http.Error(w, fmt.Sprintf("lines must be 1 to %d", maxScreenLines), http.StatusBadRequest)
			return
		}
		lines = n
	}

	client, err := sshutil.Dial(hostCfg.DialAddress(), hostCfg.User, h.resolveKey(hostCfg))
	if err != nil {
		http.Error(w, fmt.Sprintf("ssh connect failed: %v", err), http.StatusBadGateway)
		return
	}
	defer client.Close()

	screens, err := h.Tmux.CaptureScreens(client, names, lines)
	if err != nil {
		http.Error(w, err.Error(), http.StatusInternalServerError)
		return
	}
	writeJSON(w, map[string]any{"screens": screens})
}
