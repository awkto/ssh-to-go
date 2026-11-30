package keystore

import (
	"errors"
	"fmt"
	"math/rand"
	"sort"
)

// Tag management. Tags are stored on each session's entry (SessionIcon.Tags)
// and each tag's colour in tag-colors.json. These methods edit only the tags
// of an entry, under the store lock, so a tag change can never overwrite an
// icon, star or theme set at the same moment by another client.

// ErrTagNotFound is returned for a rename/recolour/delete of a tag that no
// session carries and that has no stored colour.
var ErrTagNotFound = errors.New("tag not found")

// ErrBadTag is returned for a tag name that normalises to nothing.
var ErrBadTag = errors.New("tag name is empty")

// TagInfo is one tag with its colour and how many sessions carry it.
type TagInfo struct {
	Name     string `json:"name"`
	Hue      int    `json:"hue"`
	Sessions int    `json:"sessions"`
}

func normOne(tag string) (string, error) {
	n := NormalizeTags([]string{tag})
	if len(n) == 0 {
		return "", ErrBadTag
	}
	return n[0], nil
}

// ListTags returns every known tag: those carried by a session plus those
// with a stored colour but no sessions (created ahead of use, or kept after
// the last session dropped them). Sorted by name.
func (s *SessionIconStore) ListTags() []TagInfo {
	s.mu.RLock()
	defer s.mu.RUnlock()
	counts := map[string]int{}
	for t := range s.tagHues {
		counts[t] = 0
	}
	for _, e := range s.icons {
		for _, t := range e.Tags {
			counts[t]++
		}
	}
	out := make([]TagInfo, 0, len(counts))
	for t, n := range counts {
		hue, ok := s.tagHues[t]
		if !ok {
			hue = fallbackHue(t)
		}
		out = append(out, TagInfo{Name: t, Hue: hue, Sessions: n})
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Name < out[j].Name })
	return out
}

// fallbackHue is the name hash the web UI uses for a tag with no stored
// colour (tags from before colours were stored). Mirrors tagHue() in
// web/static/app/sessions.jsx.
func fallbackHue(tag string) int {
	var h uint32
	for _, c := range tag {
		h = h*31 + uint32(c)
	}
	return int(h % 360)
}

// CreateTag registers a tag before any session carries it, so it shows in
// listings and keeps its colour. hue < 0 picks a random palette colour.
// Returns the normalised name and whether it was new.
func (s *SessionIconStore) CreateTag(tag string, hue int) (string, bool, error) {
	name, err := normOne(tag)
	if err != nil {
		return "", false, err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	_, exists := s.tagHues[name]
	if !exists {
		for _, e := range s.icons {
			if contains(e.Tags, name) {
				exists = true
				break
			}
		}
	}
	if hue >= 0 {
		s.tagHues[name] = hue % 360
		return name, !exists, s.saveTagHues()
	}
	if hasKey(s.tagHues, name) {
		return name, false, nil
	}
	if exists {
		// Carried by a session but from before colours were stored: pin the
		// colour it already shows.
		s.tagHues[name] = fallbackHue(name)
	} else {
		s.tagHues[name] = TagHues[rand.Intn(len(TagHues))]
	}
	return name, !exists, s.saveTagHues()
}

// SessionTags returns one session's tags (nil when it has none).
func (s *SessionIconStore) SessionTags(host, session string) []string {
	s.mu.RLock()
	defer s.mu.RUnlock()
	return append([]string(nil), s.icons[sessionKey(host, session)].Tags...)
}

// EditSessionTags applies add and remove to a session's tags (remove wins
// over add for the same tag) and returns the resulting set. With replace
// set, the session's tags become exactly add.
func (s *SessionIconStore) EditSessionTags(host, session string, add, remove []string, replace bool) ([]string, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	key := sessionKey(host, session)
	e := s.icons[key]
	var next []string
	if !replace {
		next = append(next, e.Tags...)
	}
	next = append(next, add...)
	drop := map[string]bool{}
	for _, t := range NormalizeTags(remove) {
		drop[t] = true
	}
	var kept []string
	for _, t := range NormalizeTags(next) {
		if !drop[t] {
			kept = append(kept, t)
		}
	}
	if len(kept) > maxTags {
		return nil, fmt.Errorf("a session can carry at most %d tags", maxTags)
	}
	e.Tags = kept
	if err := s.colorNewTagsLocked(e.Tags); err != nil {
		return nil, err
	}
	s.putLocked(key, e)
	if err := s.save(); err != nil {
		return nil, err
	}
	return append([]string(nil), e.Tags...), nil
}

// UpdateTag renames a tag on every session and/or sets its colour. An empty
// newName keeps the name; hue < 0 keeps the colour. Renaming onto a tag that
// already exists merges the two (the target keeps its colour). Returns the
// tag's final name and how many sessions carried it.
func (s *SessionIconStore) UpdateTag(tag, newName string, hue int) (string, int, error) {
	from, err := normOne(tag)
	if err != nil {
		return "", 0, err
	}
	to := from
	if newName != "" {
		if to, err = normOne(newName); err != nil {
			return "", 0, err
		}
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	_, known := s.tagHues[from]
	n := 0
	for key, e := range s.icons {
		if !contains(e.Tags, from) {
			continue
		}
		known = true
		n++
		if to == from {
			continue
		}
		tags := make([]string, 0, len(e.Tags))
		for _, t := range e.Tags {
			if t != from {
				tags = append(tags, t)
			}
		}
		e.Tags = NormalizeTags(append(tags, to))
		s.icons[key] = e
	}
	if !known {
		return "", 0, ErrTagNotFound
	}
	if to != from {
		if h, ok := s.tagHues[from]; ok {
			if _, taken := s.tagHues[to]; !taken {
				s.tagHues[to] = h
			}
			delete(s.tagHues, from)
		}
		if err := s.save(); err != nil {
			return "", 0, err
		}
	}
	if hue >= 0 {
		s.tagHues[to] = hue % 360
	} else if _, ok := s.tagHues[to]; !ok {
		s.tagHues[to] = fallbackHue(to)
	}
	return to, n, s.saveTagHues()
}

// DeleteTag removes a tag from every session and forgets its colour.
// Returns how many sessions carried it.
func (s *SessionIconStore) DeleteTag(tag string) (int, error) {
	name, err := normOne(tag)
	if err != nil {
		return 0, err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	_, known := s.tagHues[name]
	n := 0
	for key, e := range s.icons {
		if !contains(e.Tags, name) {
			continue
		}
		n++
		var tags []string
		for _, t := range e.Tags {
			if t != name {
				tags = append(tags, t)
			}
		}
		e.Tags = tags
		s.putLocked(key, e)
	}
	if !known && n == 0 {
		return 0, ErrTagNotFound
	}
	if n > 0 {
		if err := s.save(); err != nil {
			return 0, err
		}
	}
	delete(s.tagHues, name)
	return n, s.saveTagHues()
}

func contains(list []string, s string) bool {
	for _, v := range list {
		if v == s {
			return true
		}
	}
	return false
}

func hasKey(m map[string]int, k string) bool {
	_, ok := m[k]
	return ok
}
