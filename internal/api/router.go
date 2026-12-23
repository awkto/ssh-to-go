package api

import (
	"net/http"
	"time"

	"github.com/awkto/ssh-to-go/internal/auth"
	"github.com/awkto/ssh-to-go/internal/execjob"
	"github.com/awkto/ssh-to-go/internal/hub"
	"github.com/awkto/ssh-to-go/internal/keystore"
	"github.com/awkto/ssh-to-go/internal/mcp"
	"github.com/awkto/ssh-to-go/internal/sessionid"
	"github.com/awkto/ssh-to-go/internal/sessionreg"
	"github.com/awkto/ssh-to-go/internal/tmux"
)

type RouterConfig struct {
	Hub          *hub.Hub
	Tmux         *tmux.Manager
	KeyStore     *keystore.Store
	Settings     *keystore.SettingsManager
	SessionIcons *keystore.SessionIconStore
	RecentCmds   *keystore.RecentCommandStore
	Registry     *sessionreg.Store
	SessionIDs   *sessionid.Store
	Auth         *auth.Manager
	ExecJobs     *execjob.Store
	StaticFS     http.FileSystem
	ConfigPath   string
	PollInterval time.Duration
	PollResults  chan<- tmux.PollResult
	Done         <-chan struct{}
	Version      string
}

func NewRouter(rc RouterConfig) http.Handler {
	handlers := &Handlers{
		Hub:          rc.Hub,
		Tmux:         rc.Tmux,
		KeyStore:     rc.KeyStore,
		Settings:     rc.Settings,
		SessionIcons: rc.SessionIcons,
		RecentCmds:   rc.RecentCmds,
		Registry:     rc.Registry,
		SessionIDs:   rc.SessionIDs,
		Auth:         rc.Auth,
		ExecJobs:     rc.ExecJobs,
		ConfigPath:   rc.ConfigPath,
		PollInterval: rc.PollInterval,
		PollResults:  rc.PollResults,
		Done:         rc.Done,
		Version:      rc.Version,
	}
	// Collects throwaway sessions that have been sitting with nothing
	// attached. The per-disconnect check handles the common case; this
	// catches sessions abandoned without a clean detach, and survives a
	// restart because the idle clock is persisted in the registry. The same
	// tick runs the auto-sleep pass (off unless idle_offload_hours is set).
	handlers.StartSweepers()

	mux := http.NewServeMux()

	// Auth API (some routes are public, gated by middleware)
	mux.HandleFunc("POST /api/auth/setup", handlers.AuthSetup)
	mux.HandleFunc("POST /api/auth/login", handlers.AuthLogin)
	mux.HandleFunc("POST /api/auth/logout", handlers.AuthLogout)
	mux.HandleFunc("PUT /api/auth/password", handlers.AuthChangePassword)
	mux.HandleFunc("GET /api/auth/tokens", handlers.AuthListTokens)
	mux.HandleFunc("POST /api/auth/tokens", handlers.AuthCreateToken)
	mux.HandleFunc("DELETE /api/auth/tokens/{name}", handlers.AuthDeleteToken)

	// Session/host API
	mux.HandleFunc("GET /api/sessions", handlers.ListSessions)
	mux.HandleFunc("GET /api/hosts", handlers.ListHosts)
	mux.HandleFunc("POST /api/hosts", handlers.AddHost)
	mux.HandleFunc("PUT /api/hosts/{host}", handlers.UpdateHost)
	mux.HandleFunc("DELETE /api/hosts/{host}", handlers.DeleteHost)
	mux.HandleFunc("POST /api/hosts/{host}/sessions", handlers.CreateSession)
	mux.HandleFunc("POST /api/hosts/{host}/scan", handlers.ScanHost)
	mux.HandleFunc("GET /api/hosts/{host}/screens", handlers.Screens)
	mux.HandleFunc("DELETE /api/hosts/{host}/sessions/{session}", handlers.KillSession)
	mux.HandleFunc("PUT /api/hosts/{host}/sessions/{session}", handlers.RenameSession)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/recreate", handlers.RecreateSession)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/forget", handlers.ForgetSession)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/offload", handlers.OffloadSession)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/duplicate", handlers.DuplicateSession)
	mux.HandleFunc("GET /api/hosts/{host}/sessions/{session}/handoff", handlers.Handoff)
	mux.HandleFunc("GET /api/hosts/{host}/sessions/{session}/cwd", handlers.SessionCwd)
	mux.HandleFunc("GET /api/hosts/{host}/sessions/{session}/clients", handlers.ListClients)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/detach-clients", handlers.DetachClients)
	mux.HandleFunc("POST /api/scan", handlers.ScanAll)

	// Image paste: store an uploaded image on the host and return its path,
	// which the client then pastes into the terminal. See paste.go.
	mux.HandleFunc("POST /api/hosts/{host}/paste-image", handlers.PasteImage)

	// File drop: save files in the session's directory and paste their
	// paths. See files.go.
	mux.HandleFunc("GET /api/hosts/{host}/sessions/{session}/drop-target", handlers.DropTarget)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/files", handlers.UploadFile)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/insert-path", handlers.InsertPath)

	// One-off command execution (async jobs). Lets users and other apps —
	// including LLM agents — run a shell command on a host and poll for
	// status/exit code/output by id.
	mux.HandleFunc("POST /api/exec", handlers.RunCommand)
	mux.HandleFunc("GET /api/exec", handlers.ListExec)
	mux.HandleFunc("GET /api/exec/{id}", handlers.GetExec)
	mux.HandleFunc("GET /api/exec/{id}/output", handlers.GetExecOutput)
	mux.HandleFunc("DELETE /api/exec/{id}", handlers.KillExec)
	mux.HandleFunc("GET /api/pubkey", handlers.PubKey)
	mux.HandleFunc("GET /api/version", handlers.GetVersion)
	mux.HandleFunc("GET /api/me", handlers.Me)

	// Keypair API
	mux.HandleFunc("GET /api/keypairs", handlers.ListKeypairs)
	mux.HandleFunc("POST /api/keypairs", handlers.CreateKeypair)
	mux.HandleFunc("POST /api/keypairs/import", handlers.ImportKeypair)
	mux.HandleFunc("GET /api/keypairs/{name}", handlers.GetKeypair)
	mux.HandleFunc("PUT /api/keypairs/{name}", handlers.RenameKeypair)
	mux.HandleFunc("DELETE /api/keypairs/{name}", handlers.DeleteKeypair)

	// Settings API
	mux.HandleFunc("GET /api/settings", handlers.GetSettings)
	mux.HandleFunc("PUT /api/settings", handlers.UpdateSettings)

	// Session icons API
	mux.HandleFunc("GET /api/session-icons", handlers.GetSessionIcons)
	mux.HandleFunc("PUT /api/session-icons/{host}/{session}", handlers.SetSessionIcon)
	mux.HandleFunc("GET /api/tag-colors", handlers.GetTagColors)
	mux.HandleFunc("PUT /api/tag-colors/{tag}", handlers.SetTagColor)
	mux.HandleFunc("GET /api/tags", handlers.ListTags)
	mux.HandleFunc("POST /api/tags", handlers.CreateTag)
	mux.HandleFunc("PATCH /api/tags/{tag}", handlers.UpdateTag)
	mux.HandleFunc("DELETE /api/tags/{tag}", handlers.DeleteTag)
	mux.HandleFunc("GET /api/hosts/{host}/sessions/{session}/tags", handlers.GetSessionTags)
	mux.HandleFunc("PUT /api/hosts/{host}/sessions/{session}/tags", handlers.SetSessionTags)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/tags", handlers.AddSessionTags)
	mux.HandleFunc("DELETE /api/hosts/{host}/sessions/{session}/tags/{tag}", handlers.RemoveSessionTag)

	// Recent commands. DELETE takes an optional {"command": "..."} body:
	// with one it forgets that command, without one it clears the list.
	// The command is not a path segment because commands contain slashes
	// and spaces, which net/http rewrites before a handler ever sees them.
	mux.HandleFunc("GET /api/recent-commands", handlers.GetRecentCommands)
	mux.HandleFunc("DELETE /api/recent-commands", handlers.DeleteRecentCommands)

	// MCP (Model Context Protocol)
	mcpServer := mcp.NewServer(rc.Hub, rc.Tmux, rc.KeyStore, rc.Settings, rc.Auth, rc.ExecJobs, rc.Version)
	// An agent renaming a session has to update the same registry, icons and
	// incognito hide-list the web UI does. Set here rather than in NewServer
	// so the constructor's argument list stays readable.
	mcpServer.Registry = rc.Registry
	mcpServer.SessionIcons = rc.SessionIcons
	mux.HandleFunc("GET /mcp/sse", mcpServer.HandleSSE)
	mux.HandleFunc("POST /mcp/messages", mcpServer.HandleMessages)
	mux.HandleFunc("GET /mcpdocs", mcpServer.HandleDocs)
	mux.HandleFunc("GET /api/settings/mcp", mcpServer.HandleGetConfig)
	mux.HandleFunc("PUT /api/settings/mcp", mcpServer.HandleSetConfig)

	// WebSocket
	mux.HandleFunc("GET /ws/{host}/{session}", handlers.WebSocket)

	// Static files and pages
	mux.Handle("GET /static/", http.FileServer(rc.StaticFS))
	mux.HandleFunc("GET /login", handlers.LoginPage)
	mux.HandleFunc("GET /terminal/{host}/{session}", handlers.TerminalPage)
	mux.HandleFunc("GET /settings", func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, "/#settings", http.StatusTemporaryRedirect)
	})
	mux.HandleFunc("GET /setup", handlers.SetupPage)
	mux.HandleFunc("GET /", handlers.DashboardPage)

	return auth.Middleware(rc.Auth, mux)
}
