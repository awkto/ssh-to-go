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
