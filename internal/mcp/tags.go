package mcp

import (
	"errors"
	"fmt"
	"strings"

	"github.com/awkto/ssh-to-go/internal/keystore"
)

// splitTags accepts a comma/space-separated string or a JSON array.
func splitTags(v any) []string {
	var out []string
	add := func(s string) {
		for _, p := range strings.FieldsFunc(s, func(r rune) bool { return r == ',' }) {
			if p = strings.TrimSpace(p); p != "" {
				out = append(out, p)
			}
		}
	}
	switch t := v.(type) {
	case string:
		add(t)
	case []any:
		for _, e := range t {
			if s, ok := e.(string); ok {
				add(s)
			}
		}
	}
	return out
}

// hueParam reads an optional 0-359 hue; -1 when absent.
func hueParam(args map[string]any) (int, error) {
	v, ok := args["hue"].(float64)
	if !ok {
		return -1, nil
	}
	if v < 0 || v > 359 {
		return 0, fmt.Errorf("hue must be 0-359")
	}
	return int(v), nil
}

func (s *Server) callTagTool(name string, args map[string]any) map[string]any {
	if s.SessionIcons == nil {
		return toolError("tag store unavailable")
	}
	st := s.SessionIcons
	tagErr := func(err error) map[string]any {
		if errors.Is(err, keystore.ErrTagNotFound) {
			return toolError("tag not found")
		}
		return toolError(err.Error())
	}

	switch name {
	case "list_tags":
		return toolResult(st.ListTags(), false)

	case "get_session_tags", "tag_session", "untag_session":
		host, _ := args["host"].(string)
		session, _ := args["session"].(string)
		if host == "" || session == "" {
			return toolError("host and session are required")
		}
		if _, ok := s.Hub.GetHostConfig(host); !ok {
			return toolError("host not found: " + host)
		}
		if !s.nameTaken(host, session) {
			return toolError(fmt.Sprintf("session %q not found on %s", session, host))
		}
		var tags []string
		var err error
		switch name {
		case "get_session_tags":
			tags = st.SessionTags(host, session)
		case "tag_session", "untag_session":
			list := splitTags(args["tags"])
			if len(list) == 0 {
				return toolError("tags is required")
			}
			if name == "tag_session" {
				tags, err = st.EditSessionTags(host, session, list, nil, false)
			} else {
				tags, err = st.EditSessionTags(host, session, nil, list, false)
			}
			if err != nil {
				return toolError(err.Error())
			}
		}
		if tags == nil {
			tags = []string{}
		}
		return toolResult(map[string]any{"host": host, "session": session, "tags": tags}, false)

	case "create_tag", "update_tag", "delete_tag":
		tag, _ := args["tag"].(string)
		if strings.TrimSpace(tag) == "" {
			return toolError("tag is required")
		}
		switch name {
		case "delete_tag":
			n, err := st.DeleteTag(tag)
			if err != nil {
				return tagErr(err)
			}
			return toolText(fmt.Sprintf("Tag %q deleted (removed from %d session(s)).", tag, n))
		}
		hue, err := hueParam(args)
		if err != nil {
			return toolError(err.Error())
		}
		var final string
		if name == "create_tag" {
			final, _, err = st.CreateTag(tag, hue)
		} else {
			newName, _ := args["new_name"].(string)
			if newName == "" && hue < 0 {
				return toolError("give new_name and/or hue")
			}
			final, _, err = st.UpdateTag(tag, newName, hue)
		}
		if err != nil {
			return tagErr(err)
		}
		for _, t := range st.ListTags() {
			if t.Name == final {
				return toolResult(t, false)
			}
		}
		return toolText("ok")
	}
	return toolError("unknown tag tool: " + name)
}
