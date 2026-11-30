package api

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"

	"github.com/awkto/ssh-to-go/internal/keystore"
)

// Tag endpoints. Tags also travel inside the whole-record
// PUT /api/session-icons/{host}/{session}, but that replaces the entire entry
// (icon, star, theme...) and races with the web UI. These edit tags alone.
//
//	GET    /api/tags                                   every tag: name, hue, session count
//	POST   /api/tags                {name, hue?}       create a tag ahead of use
//	PATCH  /api/tags/{tag}          {name?, hue?}      rename (everywhere) and/or recolour
//	DELETE /api/tags/{tag}                             remove from every session, forget colour
//	GET    /api/hosts/{host}/sessions/{session}/tags            a session's tags
//	PUT    /api/hosts/{host}/sessions/{session}/tags   {tags}   replace them
//	POST   /api/hosts/{host}/sessions/{session}/tags   {tags}   add some
//	DELETE /api/hosts/{host}/sessions/{session}/tags/{tag}      remove one

type tagBody struct {
	Name *string `json:"name"`
	Hue  *int    `json:"hue"`
}

type sessionTagsBody struct {
	Tags []string `json:"tags"`
}

type sessionTagsResp struct {
	Host    string   `json:"host"`
	Session string   `json:"session"`
	Tags    []string `json:"tags"`
}

func (h *Handlers) tagsReady(w http.ResponseWriter) bool {
	if h.SessionIcons == nil {
		http.Error(w, "tag store unavailable", http.StatusServiceUnavailable)
		return false
	}
	return true
}

// hueArg validates an optional hue: nil means "keep / pick one" (-1).
func hueArg(w http.ResponseWriter, p *int) (int, bool) {
	if p == nil {
		return -1, true
	}
	if *p < 0 || *p > 359 {
		http.Error(w, "hue must be 0-359", http.StatusBadRequest)
		return 0, false
	}
	return *p, true
}

func tagErr(w http.ResponseWriter, err error) {
	switch {
	case errors.Is(err, keystore.ErrTagNotFound):
		http.Error(w, err.Error(), http.StatusNotFound)
	case errors.Is(err, keystore.ErrBadTag):
		http.Error(w, err.Error(), http.StatusBadRequest)
	default:
		http.Error(w, err.Error(), http.StatusInternalServerError)
	}
}

func (h *Handlers) ListTags(w http.ResponseWriter, r *http.Request) {
	if !h.tagsReady(w) {
		return
	}
	writeJSON(w, h.SessionIcons.ListTags())
}

func (h *Handlers) findTag(name string) (keystore.TagInfo, bool) {
	for _, t := range h.SessionIcons.ListTags() {
		if t.Name == name {
			return t, true
		}
	}
	return keystore.TagInfo{}, false
}

func (h *Handlers) CreateTag(w http.ResponseWriter, r *http.Request) {
	if !h.tagsReady(w) {
		return
	}
	var req tagBody
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || req.Name == nil {
		http.Error(w, `body must be {"name": "...", "hue": 0-359 (optional)}`, http.StatusBadRequest)
		return
	}
	hue, ok := hueArg(w, req.Hue)
	if !ok {
		return
	}
	name, created, err := h.SessionIcons.CreateTag(*req.Name, hue)
	if err != nil {
		tagErr(w, err)
		return
	}
	info, _ := h.findTag(name)
	if created {
		w.WriteHeader(http.StatusCreated)
	}
	writeJSON(w, info)
}

func (h *Handlers) UpdateTag(w http.ResponseWriter, r *http.Request) {
	if !h.tagsReady(w) {
		return
	}
	var req tagBody
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || (req.Name == nil && req.Hue == nil) {
		http.Error(w, `body must have "name" (rename) and/or "hue" (0-359)`, http.StatusBadRequest)
		return
	}
	hue, ok := hueArg(w, req.Hue)
	if !ok {
		return
	}
	newName := ""
	if req.Name != nil {
		if newName = *req.Name; keystore.NormalizeTags([]string{newName}) == nil {
			tagErr(w, keystore.ErrBadTag)
			return
		}
	}
	name, _, err := h.SessionIcons.UpdateTag(r.PathValue("tag"), newName, hue)
	if err != nil {
		tagErr(w, err)
		return
	}
	info, _ := h.findTag(name)
	writeJSON(w, info)
}

func (h *Handlers) DeleteTag(w http.ResponseWriter, r *http.Request) {
	if !h.tagsReady(w) {
		return
	}
	n, err := h.SessionIcons.DeleteTag(r.PathValue("tag"))
	if err != nil {
		tagErr(w, err)
		return
	}
	writeJSON(w, map[string]any{"status": "deleted", "sessions": n})
}

// tagSession resolves the path's host/session and refuses unknown ones, so
// a typo can't leave tags on a session that doesn't exist.
func (h *Handlers) tagSession(w http.ResponseWriter, r *http.Request) (string, string, bool) {
	if !h.tagsReady(w) {
		return "", "", false
	}
	host, session := r.PathValue("host"), r.PathValue("session")
	if _, ok := h.Hub.GetHostConfig(host); !ok {
		http.Error(w, "host not found", http.StatusNotFound)
		return "", "", false
	}
	if ok, _ := h.sessionExists(host, session); !ok {
		http.Error(w, "session not found", http.StatusNotFound)
		return "", "", false
	}
	return host, session, true
}

func writeSessionTags(w http.ResponseWriter, host, session string, tags []string) {
	if tags == nil {
		tags = []string{}
	}
	writeJSON(w, sessionTagsResp{Host: host, Session: session, Tags: tags})
}

func (h *Handlers) GetSessionTags(w http.ResponseWriter, r *http.Request) {
	host, session, ok := h.tagSession(w, r)
	if !ok {
		return
	}
	writeSessionTags(w, host, session, h.SessionIcons.SessionTags(host, session))
}

func (h *Handlers) editSessionTags(w http.ResponseWriter, r *http.Request, replace bool) {
	host, session, ok := h.tagSession(w, r)
	if !ok {
		return
	}
	var req sessionTagsBody
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil && !(replace && err == io.EOF) {
		http.Error(w, `body must be {"tags": ["...", ...]}`, http.StatusBadRequest)
		return
	}
	tags, err := h.SessionIcons.EditSessionTags(host, session, req.Tags, nil, replace)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	writeSessionTags(w, host, session, tags)
}

func (h *Handlers) SetSessionTags(w http.ResponseWriter, r *http.Request) {
	h.editSessionTags(w, r, true)
}
func (h *Handlers) AddSessionTags(w http.ResponseWriter, r *http.Request) {
	h.editSessionTags(w, r, false)
}

func (h *Handlers) RemoveSessionTag(w http.ResponseWriter, r *http.Request) {
	host, session, ok := h.tagSession(w, r)
	if !ok {
		return
	}
	tags, err := h.SessionIcons.EditSessionTags(host, session, nil, []string{r.PathValue("tag")}, false)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	writeSessionTags(w, host, session, tags)
}
