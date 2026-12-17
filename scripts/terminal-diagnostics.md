# Terminal diagnostics

Run from the repository root on the tmux host. The selected site must already connect to this exact host and tmux user. The runner creates a dedicated random session with a raw Python fixture, attaches Chrome, reloads, checks input, resizes and exits the fixture. It never needs an existing working pane.

Install puppeteer-core and ws in the Node module search path, set CHROME_BIN to a Chrome executable and pipe an API token for the chosen site to stdin. For example, when the test site uses the same token as production,

```sh
bao kv get -field=api_token kv/ssh.pro.dnsif.ca |
  node scripts/terminal-diagnostics.cjs https://ssh2.pro.dnsif.ca pro.dnsif.ca
```

The local loopback WebSocket bridge attaches authentication only for the random test route. The probe prints synthetic input lengths, SHA-256 digests and short sequences in hex. Never type secrets into it. Ctrl-] exits, as does 120 seconds of inactivity.

A nonzero exit signals missing key output, a paste digest mismatch or a failed basic resize check. Key byte differences are reported for review. The two paste fixtures check bracket markers, newline conversion, tabs, Unicode and a payload beyond 64 KiB. Resize checks for remaining output and replacement characters. This does not assess every visual artifact or application-specific shortcut.

For a browser-only regression run without a server or token, use `node scripts/smoke-native.cjs`.

## Remote clipboard trial

On the diagnostics build only, append `?osc52=ask` to a terminal URL to enable the OSC 52 trial. Run this harmless sample in that pane.

```sh
printf '\033]52;c;dHJpYWw=\007'
```

Right-click, select **Review remote copy…** and confirm to copy the word “trial”. The offer expires in 30 seconds. The preview shows the first 300 characters. Accepting copies the complete text, up to 64 KiB. Only accept offers you expect. The handler ignores read requests and never sends local clipboard contents back to the program. A native PTY may have OSC 52 filtered by tmux before the browser sees it.

## Extended keys

The probe first records ordinary input. It then requests xterm modifyOtherKeys level 2, reloads the browser, and checks that Enter, Shift+Enter, Ctrl+Enter and Ctrl+Shift+Enter produce four distinct values. The runner also checks the Alt+Right modifier on non-Apple Chrome. This test expects a tmux server with extended keys enabled and a client advertising extkeys. It leaves server options unchanged. Ctrl+Backspace is recorded for comparison only.

The control relay passes a fixed set of named Enter keys to tmux. In native PTY mode the browser sends xterm extended sequences only after tmux enables them. The receiving program and server configuration determine the final encoding. These changes do not implement the full Kitty keyboard protocol.
