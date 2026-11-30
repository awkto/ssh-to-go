package keystore

import (
	"errors"
	"reflect"
	"testing"
)

func newTagStore(t *testing.T) *SessionIconStore {
	t.Helper()
	s, err := NewSessionIconStore(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	return s
}

func TestEditSessionTagsKeepsIconAndStar(t *testing.T) {
	s := newTagStore(t)
	if err := s.Set("h", "a", SessionIcon{Icon: "bug", Starred: true, Tags: []string{"old"}}); err != nil {
		t.Fatal(err)
	}
	got, err := s.EditSessionTags("h", "a", []string{"Work", "side project"}, []string{"old"}, false)
	if err != nil {
		t.Fatal(err)
	}
	if want := []string{"side-project", "work"}; !reflect.DeepEqual(got, want) {
		t.Fatalf("tags = %v, want %v", got, want)
	}
	e := s.Get("h", "a")
	if e.Icon != "bug" || !e.Starred {
		t.Fatalf("tag edit clobbered the entry: %+v", e)
	}
	if _, ok := s.TagColors()["work"]; !ok {
		t.Fatal("new tag got no colour")
	}
	// replace
	got, _ = s.EditSessionTags("h", "a", []string{"only"}, nil, true)
	if !reflect.DeepEqual(got, []string{"only"}) {
		t.Fatalf("replace = %v", got)
	}
}

func TestCreateListUpdateDeleteTag(t *testing.T) {
	s := newTagStore(t)
	name, created, err := s.CreateTag(" Later ", 150)
	if err != nil || name != "later" || !created {
		t.Fatalf("create = %q %v %v", name, created, err)
	}
	if _, created, _ = s.CreateTag("later", -1); created {
		t.Fatal("second create reported new")
	}
	if _, _, err := s.CreateTag("   ", -1); !errors.Is(err, ErrBadTag) {
		t.Fatalf("empty create err = %v", err)
	}
	_, _ = s.EditSessionTags("h", "a", []string{"work", "infra"}, nil, false)
	_, _ = s.EditSessionTags("h", "b", []string{"work"}, nil, false)

	list := s.ListTags()
	counts := map[string]int{}
	for _, ti := range list {
		counts[ti.Name] = ti.Sessions
	}
	if !reflect.DeepEqual(counts, map[string]int{"later": 0, "work": 2, "infra": 1}) {
		t.Fatalf("list = %+v", list)
	}

	// rename merges into an existing tag on "a", plain rename on "b"
	workHue := s.TagColors()["work"]
	final, n, err := s.UpdateTag("work", "Infra", -1)
	if err != nil || final != "infra" || n != 2 {
		t.Fatalf("rename = %q %d %v", final, n, err)
	}
	if got := s.SessionTags("h", "a"); !reflect.DeepEqual(got, []string{"infra"}) {
		t.Fatalf("merged tags on a = %v", got)
	}
	if got := s.SessionTags("h", "b"); !reflect.DeepEqual(got, []string{"infra"}) {
		t.Fatalf("renamed tags on b = %v", got)
	}
	if _, ok := s.TagColors()["work"]; ok {
		t.Fatal("old name's colour left behind")
	}
	_ = workHue

	// rename onto a fresh name carries the colour
	_, _, _ = s.UpdateTag("infra", "", 305)
	if _, _, err := s.UpdateTag("infra", "ops", -1); err != nil {
		t.Fatal(err)
	}
	if h := s.TagColors()["ops"]; h != 305 {
		t.Fatalf("colour not carried on rename: %d", h)
	}

	if _, _, err := s.UpdateTag("nope", "x", -1); !errors.Is(err, ErrTagNotFound) {
		t.Fatalf("unknown update err = %v", err)
	}

	n, err = s.DeleteTag("ops")
	if err != nil || n != 2 {
		t.Fatalf("delete = %d %v", n, err)
	}
	if got := s.SessionTags("h", "a"); len(got) != 0 {
		t.Fatalf("tags after delete = %v", got)
	}
	if _, ok := s.GetAll()["h:a"]; ok {
		t.Fatal("empty entry not dropped")
	}
	if _, err := s.DeleteTag("ops"); !errors.Is(err, ErrTagNotFound) {
		t.Fatalf("second delete err = %v", err)
	}
	// persisted
	s2, err := NewSessionIconStore(s.path[:len(s.path)-len("/session-icons.json")])
	if err != nil {
		t.Fatal(err)
	}
	if got := s2.ListTags(); len(got) != 1 || got[0].Name != "later" || got[0].Hue != 150 {
		t.Fatalf("reloaded = %+v", got)
	}
}
