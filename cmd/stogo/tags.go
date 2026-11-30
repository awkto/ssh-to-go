package main

import (
	"fmt"
	"math"
	"net/url"
	"os"
	"sort"
	"strings"

	"golang.org/x/term"
)

// Session tags: free-form labels ("work", "personal") shared with the web
// dashboard. They live in the server's per-session preferences
// (/api/session-icons) and each tag's colour in /api/tag-colors.

// sessionPrefs is one /api/session-icons entry. Raw keeps every field the
// server sent, including ones this client doesn't know about, so a tag edit
// writes back the icon, star, theme and the rest untouched.
type sessionPrefs map[string]any

func (c *apiClient) sessionPrefsAll() (map[string]sessionPrefs, error) {
	var out map[string]sessionPrefs
	err := c.do("GET", "/api/session-icons", nil, &out)
	return out, err
}

func (c *apiClient) tagColors() (map[string]int, error) {
	var out map[string]int
	err := c.do("GET", "/api/tag-colors", nil, &out)
	return out, err
}

func (p sessionPrefs) tags() []string {
	raw, _ := p["tags"].([]any)
	var out []string
	for _, t := range raw {
		if s, ok := t.(string); ok {
			out = append(out, s)
		}
	}
	return out
}

// normalizeTag mirrors the server's keystore.NormalizeTags for one tag.
func normalizeTag(t string) string {
	t = strings.Join(strings.Fields(strings.ToLower(t)), "-")
	if r := []rune(t); len(r) > 32 {
		t = string(r[:32])
	}
	return t
}

// resolveAnySession finds a live session first, then an offloaded one, so
// tags can be edited on either.
func (c *apiClient) resolveAnySession(arg string) (host, session string, err error) {
	host, session, err = c.resolveSession(arg)
	if err == nil {
		return host, session, nil
	}
	if h, off, oerr := c.resolveOffloaded(arg); oerr == nil {
		return h, off.Name, nil
	}
	return "", "", err
}

const tagUsage = `usage: stogo tag <session> [tag ...]     add tags (prefix one with - to remove it)
       stogo untag <session> <tag> ...   remove tags
       stogo tag <session>               show a session's tags`

// isNoTagAPI spots a server from before the /api/tags endpoints; callers
// fall back to the whole-record /api/session-icons write.
func isNoTagAPI(err error) bool {
	return err != nil && strings.Contains(err.Error(), "404 page not found")
}

type sessionTagsResp struct {
	Tags []string `json:"tags"`
}

func sessionTagsPath(host, session string) string {
	return "/api/hosts/" + url.PathEscape(host) + "/sessions/" + url.PathEscape(session) + "/tags"
}

func cmdTag(args []string, remove bool) error {
	if len(args) < 1 || (remove && len(args) < 2) {
		return fmt.Errorf("%s", tagUsage)
	}
	cfg, err := loadConfig()
	if err != nil {
		return err
	}
	c := newClient(cfg)
	host, session, err := c.resolveAnySession(args[0])
	if err != nil {
		return err
	}

	var add, drop []string
	for _, a := range args[1:] {
		rm := remove
		if strings.HasPrefix(a, "-") {
			rm, a = true, a[1:]
		} else {
			a = strings.TrimPrefix(a, "+")
		}
		t := normalizeTag(a)
		if t == "" {
			continue
		}
		if rm {
			drop = append(drop, t)
		} else {
			add = append(add, t)
		}
	}

	path := sessionTagsPath(host, session)
	var resp sessionTagsResp
	if len(add) == 0 && len(drop) == 0 {
		err = c.do("GET", path, nil, &resp)
	} else {
		if len(add) > 0 {
			err = c.do("POST", path, map[string]any{"tags": add}, &resp)
		}
		for _, t := range drop {
			if err != nil {
				break
			}
			err = c.do("DELETE", path+"/"+url.PathEscape(t), nil, &resp)
		}
	}
	if isNoTagAPI(err) {
		return legacyTag(c, host, session, add, drop)
	}
	if err != nil {
		return err
	}
	colors, _ := c.tagColors()
	printTagLine(host, session, resp.Tags, colors)
	return nil
}

// legacyTag edits tags through the whole-record session-icons write, for
// servers older than the tag endpoints.
func legacyTag(c *apiClient, host, session string, add, drop []string) error {
	all, err := c.sessionPrefsAll()
	if err != nil {
		return err
	}
	prefs := all[host+":"+session]
	if prefs == nil {
		prefs = sessionPrefs{}
	}
	if len(add) == 0 && len(drop) == 0 {
		colors, _ := c.tagColors()
		printTagLine(host, session, prefs.tags(), colors)
		return nil
	}
	set := map[string]bool{}
	for _, t := range prefs.tags() {
		set[t] = true
	}
	for _, t := range add {
		set[t] = true
	}
	for _, t := range drop {
		delete(set, t)
	}
	tags := make([]string, 0, len(set))
	for t := range set {
		tags = append(tags, t)
	}
	sort.Strings(tags)
	prefs["tags"] = tags

	path := "/api/session-icons/" + url.PathEscape(host) + "/" + url.PathEscape(session)
	if err := c.do("PUT", path, prefs, nil); err != nil {
		return err
	}
	// New tags get their colour server-side on save; fetch it for display.
	colors, _ := c.tagColors()
	printTagLine(host, session, tags, colors)
	return nil
}

func printTagLine(host, session string, tags []string, colors map[string]int) {
	if len(tags) == 0 {
		fmt.Printf("%s/%s: no tags\n", host, session)
		return
	}
	fmt.Printf("%s/%s: %s\n", host, session, renderTags(tags, colors))
}

const tagsUsage = `usage: stogo tags                         list every tag and how many sessions carry it
       stogo tags new <tag> [colour]      create a tag ahead of use (random colour if none)
       stogo tags rename <tag> <new>      rename a tag on every session (merges into an existing one)
       stogo tags color <tag> <colour>    set a tag's colour
       stogo tags rm <tag>                remove a tag from every session

colour: red orange amber yellow lime green teal cyan blue indigo violet pink, or a hue 0-359`

// tagColourNames are the web UI's swatches (keystore.TagHues).
var tagColourNames = map[string]int{
	"red": 25, "orange": 55, "amber": 75, "yellow": 95, "lime": 125, "green": 150,
	"teal": 180, "cyan": 210, "blue": 245, "indigo": 275, "violet": 305, "purple": 305, "pink": 345,
}

func parseHue(s string) (int, error) {
	if h, ok := tagColourNames[strings.ToLower(s)]; ok {
		return h, nil
	}
	var h int
	if _, err := fmt.Sscanf(s, "%d", &h); err != nil || h < 0 || h > 359 || fmt.Sprint(h) != s {
		return 0, fmt.Errorf("unknown colour %q (a name like green, or a hue 0-359)", s)
	}
	return h, nil
}

type tagInfo struct {
	Name     string `json:"name"`
	Hue      int    `json:"hue"`
	Sessions int    `json:"sessions"`
}

func cmdTags(args []string) error {
	cfg, err := loadConfig()
	if err != nil {
		return err
	}
	c := newClient(cfg)
	if len(args) == 0 {
		return listTags(c)
	}
	tagPath := func(t string) string { return "/api/tags/" + url.PathEscape(normalizeTag(t)) }
	var info tagInfo
	switch args[0] {
	case "new", "create", "add":
		if len(args) < 2 || len(args) > 3 {
			return fmt.Errorf("%s", tagsUsage)
		}
		body := map[string]any{"name": args[1]}
		if len(args) == 3 {
			h, err := parseHue(args[2])
			if err != nil {
				return err
			}
			body["hue"] = h
		}
		err = c.do("POST", "/api/tags", body, &info)
	case "rename", "mv":
		if len(args) != 3 {
			return fmt.Errorf("%s", tagsUsage)
		}
		err = c.do("PATCH", tagPath(args[1]), map[string]any{"name": args[2]}, &info)
	case "color", "colour":
		if len(args) != 3 {
			return fmt.Errorf("%s", tagsUsage)
		}
		h, herr := parseHue(args[2])
		if herr != nil {
			return herr
		}
		err = c.do("PATCH", tagPath(args[1]), map[string]any{"hue": h}, &info)
	case "rm", "delete", "remove":
		if len(args) != 2 {
			return fmt.Errorf("%s", tagsUsage)
		}
		var out struct {
			Sessions int `json:"sessions"`
		}
		if err := c.do("DELETE", tagPath(args[1]), nil, &out); err != nil {
			return tagsErr(err)
		}
		fmt.Printf("deleted %s (removed from %d session%s)\n", normalizeTag(args[1]), out.Sessions, plural(out.Sessions))
		return nil
	case "help", "-h", "--help":
		fmt.Println(tagsUsage)
		return nil
	default:
		return fmt.Errorf("%s", tagsUsage)
	}
	if err != nil {
		return tagsErr(err)
	}
	fmt.Printf("%s  %d\n", renderTags([]string{info.Name}, map[string]int{info.Name: info.Hue}), info.Sessions)
	return nil
}

func tagsErr(err error) error {
	if isNoTagAPI(err) {
		return fmt.Errorf("this server is too old for tag management; upgrade ssh-to-go")
	}
	return err
}

func plural(n int) string {
	if n == 1 {
		return ""
	}
	return "s"
}

func listTags(c *apiClient) error {
	var list []tagInfo
	err := c.do("GET", "/api/tags", nil, &list)
	if isNoTagAPI(err) {
		list, err = legacyTagList(c)
	}
	if err != nil {
		return err
	}
	if len(list) == 0 {
		fmt.Println("No tags yet — add one with: stogo tag <session> <tag>")
		return nil
	}
	sort.Slice(list, func(i, j int) bool { return list[i].Name < list[j].Name })
	for _, t := range list {
		fmt.Printf("%s  %d\n", renderTags([]string{t.Name}, map[string]int{t.Name: t.Hue}), t.Sessions)
	}
	return nil
}

func legacyTagList(c *apiClient) ([]tagInfo, error) {
	all, err := c.sessionPrefsAll()
	if err != nil {
		return nil, err
	}
	colors, _ := c.tagColors()
	counts := map[string]int{}
	for _, p := range all {
		for _, t := range p.tags() {
			counts[t]++
		}
	}
	var out []tagInfo
	for t, n := range counts {
		out = append(out, tagInfo{Name: t, Hue: tagHue(t, colors), Sessions: n})
	}
	return out, nil
}

// cmdCompleteTags feeds bash completion with every known tag.
func cmdCompleteTags() error {
	cfg, err := loadConfig()
	if err != nil {
		return err
	}
	c := newClient(cfg)
	var list []tagInfo
	err = c.do("GET", "/api/tags", nil, &list)
	if isNoTagAPI(err) {
		list, err = legacyTagList(c)
	}
	if err != nil {
		return err
	}
	for _, t := range list {
		fmt.Println(t.Name)
	}
	return nil
}

// renderTags joins tags with commas, each in its dashboard colour when
// stdout is a terminal that hasn't opted out via NO_COLOR.
func renderTags(tags []string, colors map[string]int) string {
	if len(tags) == 0 {
		return "-"
	}
	if !useColor() {
		return strings.Join(tags, ",")
	}
	parts := make([]string, len(tags))
	for i, t := range tags {
		r, g, b := tagRGB(t, colors)
		parts[i] = fmt.Sprintf("\x1b[38;2;%d;%d;%dm%s\x1b[0m", r, g, b, t)
	}
	return strings.Join(parts, ",")
}

func useColor() bool {
	return os.Getenv("NO_COLOR") == "" && term.IsTerminal(int(os.Stdout.Fd()))
}

// tagHue is the tag's stored hue, or the same name hash the web UI falls
// back to for tags created before colours were stored.
func tagHue(tag string, colors map[string]int) int {
	if h, ok := colors[tag]; ok {
		return h
	}
	var h uint32
	for _, c := range tag {
		h = h*31 + uint32(c)
	}
	return int(h % 360)
}

// tagRGB converts the tag's OKLCH colour (the dashboard's chip text colour,
// L 0.78 C 0.12) to 8-bit sRGB.
func tagRGB(tag string, colors map[string]int) (int, int, int) {
	hr := float64(tagHue(tag, colors)) * math.Pi / 180
	L, C := 0.78, 0.12
	a, b := C*math.Cos(hr), C*math.Sin(hr)
	l := math.Pow(L+0.3963377774*a+0.2158037573*b, 3)
	m := math.Pow(L-0.1055613458*a-0.0638541728*b, 3)
	s := math.Pow(L-0.0894841775*a-1.2914855480*b, 3)
	lin := [3]float64{
		4.0767416621*l - 3.3077115913*m + 0.2309699292*s,
		-1.2684380046*l + 2.6097574011*m - 0.3413193965*s,
		-0.0041960863*l - 0.7034186147*m + 1.7076147010*s,
	}
	var out [3]int
	for i, v := range lin {
		v = math.Max(0, math.Min(1, v))
		if v <= 0.0031308 {
			v *= 12.92
		} else {
			v = 1.055*math.Pow(v, 1/2.4) - 0.055
		}
		out[i] = int(math.Round(v * 255))
	}
	return out[0], out[1], out[2]
}

// splitTagList turns "work, Side Project" into normalised tags.
func splitTagList(s string) []string {
	var out []string
	for _, p := range strings.Split(s, ",") {
		if t := normalizeTag(p); t != "" {
			out = append(out, t)
		}
	}
	return out
}
