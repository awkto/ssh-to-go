package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/awkto/ssh-to-go/internal/config"
	"github.com/awkto/ssh-to-go/internal/hub"
	"github.com/awkto/ssh-to-go/internal/keystore"
	"github.com/awkto/ssh-to-go/internal/sessionreg"
)

func tagMux(t *testing.T) (*http.ServeMux, *keystore.SessionIconStore) {
	t.Helper()
	icons, err := keystore.NewSessionIconStore(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	reg, err := sessionreg.NewStore(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	_ = reg.Add("h1", "s1", "")
	h := &Handlers{Hub: hub.New([]config.Host{{Name: "h1"}}), Registry: reg, SessionIcons: icons}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/tags", h.ListTags)
	mux.HandleFunc("POST /api/tags", h.CreateTag)
	mux.HandleFunc("PATCH /api/tags/{tag}", h.UpdateTag)
	mux.HandleFunc("DELETE /api/tags/{tag}", h.DeleteTag)
	mux.HandleFunc("GET /api/hosts/{host}/sessions/{session}/tags", h.GetSessionTags)
	mux.HandleFunc("PUT /api/hosts/{host}/sessions/{session}/tags", h.SetSessionTags)
	mux.HandleFunc("POST /api/hosts/{host}/sessions/{session}/tags", h.AddSessionTags)
	mux.HandleFunc("DELETE /api/hosts/{host}/sessions/{session}/tags/{tag}", h.RemoveSessionTag)
	return mux, icons
}

func call(t *testing.T, mux *http.ServeMux, method, path, body string) (int, map[string]any, []any) {
	t.Helper()
	req := httptest.NewRequest(method, path, strings.NewReader(body))
	rec := httptest.NewRecorder()
	mux.ServeHTTP(rec, req)
	var obj map[string]any
	var arr []any
	_ = json.Unmarshal(rec.Body.Bytes(), &obj)
	_ = json.Unmarshal(rec.Body.Bytes(), &arr)
	return rec.Code, obj, arr
}

func TestTagEndpoints(t *testing.T) {
	mux, icons := tagMux(t)
	_ = icons.Set("h1", "s1", keystore.SessionIcon{Icon: "bug", Starred: true})

	if code, obj, _ := call(t, mux, "POST", "/api/hosts/h1/sessions/s1/tags", `{"tags":["Work","infra"]}`); code != 200 || len(obj["tags"].([]any)) != 2 {
		t.Fatalf("add = %d %v", code, obj)
	}
	if e := icons.Get("h1", "s1"); e.Icon != "bug" || !e.Starred {
		t.Fatalf("add clobbered entry: %+v", e)
	}
	if code, obj, _ := call(t, mux, "DELETE", "/api/hosts/h1/sessions/s1/tags/infra", ""); code != 200 || len(obj["tags"].([]any)) != 1 {
		t.Fatalf("remove = %d %v", code, obj)
	}
	if code, _, _ := call(t, mux, "GET", "/api/hosts/h1/sessions/nope/tags", ""); code != 404 {
		t.Fatalf("unknown session = %d", code)
	}
	if code, _, _ := call(t, mux, "GET", "/api/hosts/zz/sessions/s1/tags", ""); code != 404 {
		t.Fatalf("unknown host = %d", code)
	}
	if code, obj, _ := call(t, mux, "PUT", "/api/hosts/h1/sessions/s1/tags", `{"tags":[]}`); code != 200 || len(obj["tags"].([]any)) != 0 {
		t.Fatalf("replace = %d %v", code, obj)
	}

	if code, obj, _ := call(t, mux, "POST", "/api/tags", `{"name":"Later","hue":150}`); code != 201 || obj["name"] != "later" {
		t.Fatalf("create = %d %v", code, obj)
	}
	if code, _, _ := call(t, mux, "POST", "/api/tags", `{"name":"later"}`); code != 200 {
		t.Fatalf("re-create = %d", code)
	}
	if code, _, _ := call(t, mux, "POST", "/api/tags", `{"name":"x","hue":400}`); code != 400 {
		t.Fatalf("bad hue = %d", code)
	}
	_, _, _ = call(t, mux, "POST", "/api/hosts/h1/sessions/s1/tags", `{"tags":["later"]}`)
	if code, obj, _ := call(t, mux, "PATCH", "/api/tags/later", `{"name":"soon","hue":25}`); code != 200 || obj["name"] != "soon" || obj["hue"].(float64) != 25 || obj["sessions"].(float64) != 1 {
		t.Fatalf("update = %d %v", code, obj)
	}
	if code, _, _ := call(t, mux, "PATCH", "/api/tags/nope", `{"hue":25}`); code != 404 {
		t.Fatalf("update unknown = %d", code)
	}
	if code, _, arr := call(t, mux, "GET", "/api/tags", ""); code != 200 || len(arr) != 3 { // work + infra keep their colour at 0 sessions
		t.Fatalf("list = %d %v", code, arr)
	}
	if code, obj, _ := call(t, mux, "DELETE", "/api/tags/soon", ""); code != 200 || obj["sessions"].(float64) != 1 {
		t.Fatalf("delete = %d %v", code, obj)
	}
	if got := icons.SessionTags("h1", "s1"); len(got) != 0 {
		t.Fatalf("tags left after delete: %v", got)
	}
}
