// Command stogo is the native terminal client for ssh-to-go.
//
// It talks to a running ssh-to-go server over the same HTTP API the web
// dashboard uses, and attaches to tmux sessions through the websocket
// relay — so a session opened in the browser can be picked up in a real
// terminal and vice versa.
package main

import (
	"fmt"
	"os"
)

// Version is stamped at build time via -ldflags.
var Version = "dev"

const usageText = `stogo — terminal client for ssh-to-go

Usage:
  stogo auth login [-url URL] [-name TOKEN_NAME]   authenticate with a server
  stogo auth logout                                revoke token and forget server
  stogo list | ls [active|offloaded|all]           list sessions: active (default), offloaded, or both
                  [-t|-a|-g] [-tag TAG] [-o json]    (-t by activity, default; -a by name; -g grouped
                                                     by tag; -tag shows one tag, "-tag -" untagged)
  stogo new | create [flags] [name]                create a session and attach (prompts; see below)
  stogo connect | c <session>                      attach to a session (resumes it if offloaded)
  stogo resume [-bg] <session>                     recreate an offloaded session and attach
  stogo offload <session>                          offload a session (stop it, keep it resumable)
  stogo kill <session>                             kill a session
  stogo tag <session> [tag ...]                    show or add tags ("-tag" in the list removes one)
  stogo untag <session> <tag> ...                  remove tags
  stogo tags                                       list every tag and how many sessions carry it
  stogo tags new|rename|color|rm <tag> ...         manage tags themselves (see "stogo tags help")
  stogo paste-image <session> [file]               upload the clipboard image (or file) to the
                                                     session's host and put its path on the clipboard
  stogo status                                     server connectivity and summary
  stogo completion bash                            print bash completion script
  stogo version                                    print client version

Sessions may be addressed as NAME (unique across hosts), HOST/NAME, or the
server-assigned numeric ID shown by "stogo list".

"stogo new" (alias "create") prompts for the name (unless given), host,
directory and launch command, prefilled with remembered defaults — Enter
accepts — then attaches. $name and $date in the directory or command
expand server-side. Flags answer prompts ahead of time: -host H, -dir D,
-cmd C (- for none), -tag a,b; -bg creates without attaching, and -y accepts every
default without prompting. A name that is already tracked as an offloaded
session is resumed instead (same as "stogo resume").

Image paste: when attaching (connect/new/resume) on a desktop with
wl-clipboard or xclip, Ctrl+V with an image on the clipboard uploads it to
the session's host and pastes its path, which Claude Code and similar tools
attach as an image. Other keys pass through. STOGO_IMAGE_PASTE=0 disables.

Config: ~/.config/stogo/config.json (overridable with STOGO_URL / STOGO_TOKEN
environment variables for headless use). The "new" section there holds the
remembered defaults and can be edited directly.
`

func usage() {
	fmt.Fprint(os.Stderr, usageText)
}

func main() {
	if len(os.Args) < 2 {
		usage()
		os.Exit(2)
	}

	var err error
	switch os.Args[1] {
	case "auth":
		err = cmdAuth(os.Args[2:])
	case "list", "ls":
		err = cmdList(os.Args[2:])
	case "new", "create":
		err = cmdNew(os.Args[2:])
	case "connect", "c":
		err = cmdConnect(os.Args[2:])
	case "resume":
		err = cmdResume(os.Args[2:])
	case "offload":
		err = cmdOffload(os.Args[2:])
	case "kill":
		err = cmdKill(os.Args[2:])
	case "tag":
		err = cmdTag(os.Args[2:], false)
	case "untag":
		err = cmdTag(os.Args[2:], true)
	case "tags":
		err = cmdTags(os.Args[2:])
	case "paste-image":
		err = cmdPasteImage(os.Args[2:])
	case "status":
		err = cmdStatus(os.Args[2:])
	case "completion":
		err = cmdCompletion(os.Args[2:])
	case "__sessions": // hidden: feeds bash completion ("all"/"offloaded" widen it)
		err = cmdCompleteSessions(os.Args[2:])
	case "__tags": // hidden: feeds bash completion
		err = cmdCompleteTags()
	case "version", "-v", "--version":
		fmt.Println(Version)
	case "help", "-h", "--help":
		usage()
	default:
		fmt.Fprintf(os.Stderr, "stogo: unknown command %q\n\n", os.Args[1])
		usage()
		os.Exit(2)
	}

	if err != nil {
		fmt.Fprintf(os.Stderr, "stogo: %v\n", err)
		os.Exit(1)
	}
}
