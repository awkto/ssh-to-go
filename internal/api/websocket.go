package api

import (
	"log"
	"net/http"
	"strconv"

	"github.com/awkto/ssh-to-go/internal/relay"
	"nhooyr.io/websocket"
)

func (h *Handlers) WebSocket(w http.ResponseWriter, r *http.Request) {
	hostName := r.PathValue("host")
	sessionName := r.PathValue("session")

	hostCfg, ok := h.Hub.GetHostConfig(hostName)
	if !ok {
		http.Error(w, "host not found", http.StatusNotFound)
		return
	}

	// Refuse to attach to a session that was just killed or offloaded. The
	// attach runs `tmux new-session -A`, so serving this would recreate what
	// the user deliberately ended — the resurrection bug. See terminate.go.
	if h.recentlyTerminated(hostName, sessionName) {
		http.Error(w, "session was just terminated", http.StatusConflict)
		return
	}

	ws, err := websocket.Accept(w, r, nil)
	if err != nil {
		log.Printf("websocket accept: %v", err)
		return
	}
	defer ws.CloseNow()

	// Increase read limit for terminal data
	ws.SetReadLimit(64 * 1024)

	mouse := r.URL.Query().Get("mouse")
	mode := r.URL.Query().Get("mode")
	cols, _ := strconv.Atoi(r.URL.Query().Get("cols"))
	rows, _ := strconv.Atoi(r.URL.Query().Get("rows"))

	history, _ := strconv.Atoi(r.URL.Query().Get("history"))
	existing := r.URL.Query().Get("existing") == "1"

	log.Printf("terminal attached: host=%s session=%s mouse=%q mode=%q", hostName, sessionName, mouse, mode)

	err = relay.RelayWithOptions(
		r.Context(), ws,
		hostCfg.DialAddress(), hostCfg.User, h.resolveKey(hostCfg),
		sessionName, h.Settings.TmuxWindowSize(),
		relay.Options{
			Cols: cols, Rows: rows, Mouse: mouse, Mode: mode,
			HistoryLimit: h.Settings.ScrollbackLines(), Prefill: history, ExistingOnly: existing, Host: hostName,
		},
	)
	if err != nil {
		log.Printf("relay error: %v", err)
	}
	// relay.Relay already sends close code 4000; don't send another close
	log.Printf("terminal detached: host=%s session=%s", hostName, sessionName)
	// A throwaway is collected once the LAST client leaves. This fires per
	// connection, so the check asks tmux how many are left rather than
	// assuming this was the only one.
	h.onClientDetached(hostName, sessionName)
}
