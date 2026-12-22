// New Session modal — design option 5a.
//
// One screen, no stepper and no "Advanced" drawer: the host lives in the
// header, name and directory share a row, the two consequential choices
// ("start in what?", "then what?") are segmented controls with a live
// preview beside them, and the four per-row hints of the old form collapse
// into one sentence in the footer that describes the whole session.
//
// The modal's height is deliberately constant across every combination of
// toggles — nothing appears or disappears, only text and colour change. The
// old form grew and shrank as you touched it, which made it feel unstable.

// Choices the user is likely to repeat are remembered locally rather than in
// server settings: they're per-browser habits, not deployment config. Two
// exceptions: the working directory seeds from a server setting so it's the
// same on every device, and the recent-command chips come from the server so
// they reflect what actually ran — including sessions started from another
// device, the HTTP API, or an agent over MCP.
const NS_LS = {
  createDir: 's2g:newsession:create-dir',
  launch: 's2g:newsession:launch',
  command: 's2g:newsession:command',
  after: 's2g:newsession:after',
  host: 's2g:newsession:host',
};
const nsGet = (k, fallback) => {
  try { const v = localStorage.getItem(k); return v === null ? fallback : v; } catch (_) { return fallback; }
};
const nsSet = (k, v) => { try { localStorage.setItem(k, v); } catch (_) {} };

// The name the session gets when the field is left empty. Generated once per
// modal (and again when Throwaway flips, because the prefix differs) so the
// placeholder, the ssh preview and the session that actually gets created all
// agree — rolling it at submit time would show one name and create another.
const nsAutoName = (throwaway) =>
  (throwaway ? 'tmp-' : 'session-') + Math.random().toString(36).slice(2, 6);

// --- $name / $date preview -------------------------------------------------
//
// A deliberately small mirror of internal/sessionvars (Go) and of
// sanitizeSessionName. PREVIEW ONLY: the server does the substitution that
// actually creates the session. This exists because the feature is invisible
// otherwise — you discover it by watching $name turn into the name you just
// typed. Keep the two in step: same variables, same word boundary, and above
// all the same rule that every OTHER $-form is left for the remote shell.
const NS_VARS = ['name', 'date'];
const NS_VARS_HINT =
  '$name = this session’s name, $date = today as YYYY-MM-DD. ' +
  '${name} works too. Any other $VAR is left for the shell.';
const nsIdent = (c) => /[A-Za-z0-9_]/.test(c);
// Mirrors sanitizeSessionName: $name is the name tmux will really use, so a
// typed "my session" previews as ~/sessions/my-session, not with a space.
const nsSanitize = (s) => s.trim().replace(/[ \t]+/g, '-');
const nsValue = (v, name) => (name === 'name' ? v : new Date().toLocaleDateString('en-CA'));
// Returns the variable's name and how many characters the reference spans,
// or null when it is not one of ours.
const nsMatch = (s) => {
  if (s.length < 2 || s[0] !== '$') return null;
  if (s[1] === '{') {
    const end = s.indexOf('}');
    if (end < 0) return null;
    const name = s.slice(2, end);
    return NS_VARS.includes(name) ? { name, len: end + 1 } : null;
  }
  for (const name of NS_VARS) {
    if (!s.startsWith(name, 1)) continue;
    const rest = s.slice(1 + name.length);
    if (rest && nsIdent(rest[0])) return null; // $nameless is not $name
    return { name, len: 1 + name.length };
  }
  return null;
};
const nsExpand = (s, sessionName) => {
  if (!s || s.indexOf('$') < 0) return s;
  let out = '';
  for (let i = 0; i < s.length; ) {
    // \$name keeps the dollar literal for the shell; \$HOME is the shell's
    // own escape and stays exactly as typed.
    if (s[i] === '\\' && s[i + 1] === '$') {
      const esc = nsMatch(s.slice(i + 1));
      if (esc) { out += s.substr(i + 1, esc.len); i += 1 + esc.len; continue; }
    }
    if (s[i] === '$') {
      const m = nsMatch(s.slice(i));
      if (m) { out += nsValue(sessionName, m.name); i += m.len; continue; }
    }
    out += s[i];
    i++;
  }
  return out;
};

// --- agent presets -----------------------------------------------------------
//
// One tap fills in the command; the field stays editable. The dangerous-mode
// checkbox has no state of its own: it reads and rewrites the flag in the
// command text, so it can't disagree with what will actually run.
//
// Codex has no option to name a session at launch, so its preset sends
// /rename as the first message, which the model carries out. OpenCode session
// IDs must start with "ses"; starting the same ID again reopens that session.
// Icons are from Simple Icons (CC0); Codex uses the OpenAI mark.
const NS_AGENTS = [
  { id: 'claude', icon: 'm4.7144 15.9555 4.7174-2.6471.079-.2307-.079-.1275h-.2307l-.7893-.0486-2.6956-.0729-2.3375-.0971-2.2646-.1214-.5707-.1215-.5343-.7042.0546-.3522.4797-.3218.686.0608 1.5179.1032 2.2767.1578 1.6514.0972 2.4468.255h.3886l.0546-.1579-.1336-.0971-.1032-.0972L6.973 9.8356l-2.55-1.6879-1.3356-.9714-.7225-.4918-.3643-.4614-.1578-1.0078.6557-.7225.8803.0607.2246.0607.8925.686 1.9064 1.4754 2.4893 1.8336.3643.3035.1457-.1032.0182-.0728-.164-.2733-1.3539-2.4467-1.445-2.4893-.6435-1.032-.17-.6194c-.0607-.255-.1032-.4674-.1032-.7285L6.287.1335 6.6997 0l.9957.1336.419.3642.6192 1.4147 1.0018 2.2282 1.5543 3.0296.4553.8985.2429.8318.091.255h.1579v-.1457l.1275-1.706.2368-2.0947.2307-2.6957.0789-.7589.3764-.9107.7468-.4918.5828.2793.4797.686-.0668.4433-.2853 1.8517-.5586 2.9021-.3643 1.9429h.2125l.2429-.2429.9835-1.3053 1.6514-2.0643.7286-.8196.85-.9046.5464-.4311h1.0321l.759 1.1293-.34 1.1657-1.0625 1.3478-.8804 1.1414-1.2628 1.7-.7893 1.36.0729.1093.1882-.0183 2.8535-.607 1.5421-.2794 1.8396-.3157.8318.3886.091.3946-.3278.8075-1.967.4857-2.3072.4614-3.4364.8136-.0425.0304.0486.0607 1.5482.1457.6618.0364h1.621l3.0175.2247.7892.522.4736.6376-.079.4857-1.2142.6193-1.6393-.3886-3.825-.9107-1.3113-.3279h-.1822v.1093l1.0929 1.0686 2.0035 1.8092 2.5075 2.3314.1275.5768-.3218.4554-.34-.0486-2.2039-1.6575-.85-.7468-1.9246-1.621h-.1275v.17l.4432.6496 2.3436 3.5214.1214 1.0807-.17.3521-.6071.2125-.6679-.1214-1.3721-1.9246L14.38 17.959l-1.1414-1.9428-.1397.079-.674 7.2552-.3156.3703-.7286.2793-.6071-.4614-.3218-.7468.3218-1.4753.3886-1.9246.3157-1.53.2853-1.9004.17-.6314-.0121-.0425-.1397.0182-1.4328 1.9672-2.1796 2.9446-1.7243 1.8456-.4128.164-.7164-.3704.0667-.6618.4008-.5889 2.386-3.0357 1.4389-1.882.929-1.0868-.0062-.1579h-.0546l-6.3385 4.1164-1.1293.1457-.4857-.4554.0608-.7467.2307-.2429 1.9064-1.3114Z',
    label: 'Claude', command: 'claude --name $name',
    flag: '--dangerously-skip-permissions', aliases: [],
    effect: 'Skips every permission prompt' },
  { id: 'opencode', icon: 'M22 24H2V0h20zM17 4.8H7v14.4h10z',
    label: 'OpenCode', command: 'opencode --session ses_$name',
    flag: '--auto', aliases: [],
    effect: 'Approves everything your config does not explicitly deny' },
  { id: 'codex', icon: 'M22.2819 9.8211a5.9847 5.9847 0 0 0-.5157-4.9108 6.0462 6.0462 0 0 0-6.5098-2.9A6.0651 6.0651 0 0 0 4.9807 4.1818a5.9847 5.9847 0 0 0-3.9977 2.9 6.0462 6.0462 0 0 0 .7427 7.0966 5.98 5.98 0 0 0 .511 4.9107 6.051 6.051 0 0 0 6.5146 2.9001A5.9847 5.9847 0 0 0 13.2599 24a6.0557 6.0557 0 0 0 5.7718-4.2058 5.9894 5.9894 0 0 0 3.9977-2.9001 6.0557 6.0557 0 0 0-.7475-7.0729zm-9.022 12.6081a4.4755 4.4755 0 0 1-2.8764-1.0408l.1419-.0804 4.7783-2.7582a.7948.7948 0 0 0 .3927-.6813v-6.7369l2.02 1.1686a.071.071 0 0 1 .038.052v5.5826a4.504 4.504 0 0 1-4.4945 4.4944zm-9.6607-4.1254a4.4708 4.4708 0 0 1-.5346-3.0137l.142.0852 4.783 2.7582a.7712.7712 0 0 0 .7806 0l5.8428-3.3685v2.3324a.0804.0804 0 0 1-.0332.0615L9.74 19.9502a4.4992 4.4992 0 0 1-6.1408-1.6464zM2.3408 7.8956a4.485 4.485 0 0 1 2.3655-1.9728V11.6a.7664.7664 0 0 0 .3879.6765l5.8144 3.3543-2.0201 1.1685a.0757.0757 0 0 1-.071 0l-4.8303-2.7865A4.504 4.504 0 0 1 2.3408 7.872zm16.5963 3.8558L13.1038 8.364 15.1192 7.2a.0757.0757 0 0 1 .071 0l4.8303 2.7913a4.4944 4.4944 0 0 1-.6765 8.1042v-5.6772a.79.79 0 0 0-.407-.667zm2.0107-3.0231l-.142-.0852-4.7735-2.7818a.7759.7759 0 0 0-.7854 0L9.409 9.2297V6.8974a.0662.0662 0 0 1 .0284-.0615l4.8303-2.7866a4.4992 4.4992 0 0 1 6.6802 4.66zM8.3065 12.863l-2.02-1.1638a.0804.0804 0 0 1-.038-.0567V6.0742a4.4992 4.4992 0 0 1 7.3757-3.4537l-.142.0805L8.704 5.459a.7948.7948 0 0 0-.3927.6813zm1.0976-2.3654l2.602-1.4998 2.6069 1.4998v2.9994l-2.5974 1.4997-2.6067-1.4997Z',
    label: 'Codex', command: 'codex "/rename $name"',
    flag: '--dangerously-bypass-approvals-and-sandbox', aliases: ['--yolo'],
    effect: 'Skips every prompt and turns off the sandbox' },
];
const nsAgent = (cmd) => NS_AGENTS.find(a => a.id === cmd.trim().split(/\s+/)[0]) || null;
const nsFlagRe = (agent) => new RegExp(`\\s+(?:${[agent.flag, ...agent.aliases].join('|')})(?=\\s|$)`, 'g');
const nsIsDangerous = (agent, cmd) => !!agent && nsFlagRe(agent).test(cmd);
const nsSetDangerous = (agent, cmd, on) => {
  const bare = cmd.trim().replace(nsFlagRe(agent), '');
  return on ? bare.replace(agent.id, `${agent.id} ${agent.flag}`) : bare;
};

// --- name → directory link -------------------------------------------------
//
// The directory field follows the session name: typing "Kubernetes Lab"
// shows ~/sessions/kubernetes-lab live, so the common case is typed once.
// The link holds only until the user edits the directory field themselves —
// from that keystroke on the field is entirely theirs. Directory names are a
// stricter alphabet than session names (they land in shell commands and
// prompts), hence the lowercase slug rather than the session's own sanitize.
const NS_SLUG_MAX = 40;
const nsDirSlug = (s) =>
  s
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9._-]+/g, '-') // spaces and specials collapse to one dash
    .replace(/-{2,}/g, '-')
    .replace(/^[-.]+|[-.]+$/g, '')
    .slice(0, NS_SLUG_MAX)
    .replace(/[-.]+$/, '');
const nsJoinDir = (base, slug) =>
  !slug ? base : base + (base.endsWith('/') ? '' : '/') + slug;

// Which host the form opens on: the one whose + was clicked, else the default
// host from Settings, else the host last used on this device. A device that
// has never created a session goes by the newest session anywhere. Names that
// no longer match a host are skipped, so removing a host can't break the form.
const nsPickHost = (store, initialHost) => {
  const known = (id) => id && store.hosts.some(h => h.id === id);
  const newest = [...(store.sessions || [])].sort((a, b) => (b.createdMs || 0) - (a.createdMs || 0))[0];
  return [
    initialHost,
    store.settings && store.settings.default_host,
    nsGet(NS_LS.host, ''),
    newest && newest.hostName,
  ].find(known) || (store.hosts[0] ? store.hosts[0].id : '');
};

const NewSession = ({ store, initialHost, onClose }) => {
  const HOSTS = store.hosts;
  const defaultDir = (store.settings && store.settings.new_session_dir) || '~/sessions/';
  const [host, setHost] = React.useState(() => nsPickHost(store, initialHost));
  const [name, setName] = React.useState('');
  const [cwd, setCwd] = React.useState(defaultDir);
  const [createDir, setCreateDir] = React.useState(nsGet(NS_LS.createDir, '1') === '1');
  const [launch, setLaunch] = React.useState(nsGet(NS_LS.launch, 'shell') === 'command' ? 'command' : 'shell');
  const [command, setCommand] = React.useState(() => {
    // The command is remembered, dangerous mode is not: like throwaway below,
    // it should be a decision made for each session.
    const last = nsGet(NS_LS.command, '');
    const a = nsAgent(last);
    return nsIsDangerous(a, last) ? nsSetDangerous(a, last, false) : last;
  });
  const [after, setAfter] = React.useState(nsGet(NS_LS.after, 'attach') === 'handoff' ? 'handoff' : 'attach');
  // Deliberately NOT persisted, unlike the fields above: both are
  // consequential enough that they should be a per-create decision rather
  // than something yesterday's session left switched on.
  const [throwaway, setThrowaway] = React.useState(false);
  const [incognito, setIncognito] = React.useState(false);
  const [autoName, setAutoName] = React.useState(() => nsAutoName(false));
  const [busy, setBusy] = React.useState(false);
  const [err, setErr] = React.useState('');
  const [copied, setCopied] = React.useState(false);
  const [sshCmd, setSshCmd] = React.useState('');
  const [hostMenu, setHostMenu] = React.useState(false);
  // cwdEdited is the name→directory link breaker: false means the directory
  // is still derived from the name, true means the user has taken the field
  // over. State, not a ref — the derived value renders.
  const [cwdEdited, setCwdEdited] = React.useState(false);
  const copyTimer = React.useRef(null);

  const hostObj = HOSTS.find(h => h.id === host) || HOSTS[0] || null;
  const effName = name.trim() || autoName;
  // What $name expands to: the sanitized form, because that is the name the
  // server will give tmux.
  const varName = nsSanitize(effName);
  const isCommand = launch === 'command';
  const isHandoff = after === 'handoff';

  React.useEffect(() => { if (!host && HOSTS[0]) setHost(nsPickHost(store, initialHost)); }, [HOSTS.length]);

  // Settings can land after the modal mounts (first paint of a cold load).
  // Adopt the configured default then — but never overwrite typing.
  React.useEffect(() => { if (!cwdEdited) setCwd(defaultDir); }, [defaultDir]);

  // The directory the form is actually working with. While the link holds it
  // is derived: default + slug of the typed name. A default that itself uses
  // $name/$date is already a per-name scheme the user chose — the link
  // defers to it and the template flows through untouched. Once the user
  // edits the field, effCwd IS the field.
  const defaultHasVar = nsExpand(defaultDir, 'x') !== defaultDir;
  const effCwd = cwdEdited || defaultHasVar ? cwd : nsJoinDir(defaultDir, nsDirSlug(name));

  React.useEffect(() => { nsSet(NS_LS.createDir, createDir ? '1' : '0'); }, [createDir]);
  React.useEffect(() => { nsSet(NS_LS.launch, launch); }, [launch]);
  React.useEffect(() => { nsSet(NS_LS.command, command); }, [command]);
  React.useEffect(() => { nsSet(NS_LS.after, after); }, [after]);
  React.useEffect(() => () => clearTimeout(copyTimer.current), []);

  // Throwaway sessions are named tmp-* so they read as disposable at a
  // glance in tmux. Only the generated name changes — a name you typed is
  // still yours.
  React.useEffect(() => { setAutoName(nsAutoName(throwaway)); }, [throwaway]);

  // The real ssh command comes from the server, which knows the port and any
  // proxy details the browser doesn't. Until it lands (and if the request
  // fails) fall back to a locally-built string so the line is never empty —
  // an empty line would collapse and change the modal's height.
  const fallbackSsh = React.useMemo(() => {
    if (!hostObj) return '';
    const [addr, port] = String(hostObj.fqdn || '').split(':');
    const p = port && port !== '22' ? `-p ${port} ` : '';
    return `ssh -t ${p}${hostObj.user}@${addr} 'tmux set-option -s escape-time 200 \\; set-option -t "${varName}" mouse on 2>/dev/null; exec tmux attach-session -t "${varName}"'`;
  }, [hostObj && hostObj.fqdn, hostObj && hostObj.user, varName]);

  React.useEffect(() => {
    if (!host) return;
    let cancelled = false;
    setSshCmd('');
    const t = setTimeout(() => {
      getHandoff(host, varName)
        .then(cmd => { if (!cancelled) setSshCmd(cmd); })
        .catch(() => {});
    }, 250);
    return () => { cancelled = true; clearTimeout(t); };
  }, [host, varName]);

  const shownSsh = sshCmd || fallbackSsh;

  // Focusing the path field must never wipe it — the point of prefilling
  // "~/sessions/" is that you type the project name onto the end. A click
  // already lands the caret where you click; this only collapses the
  // select-all that tab/programmatic focus produces.
  const caretToEnd = (e) => {
    const el = e.target;
    if (el.selectionStart === 0 && el.selectionEnd === el.value.length) {
      const n = el.value.length;
      try { el.setSelectionRange(n, n); } catch (_) {}
    }
  };

  const copySsh = async () => {
    try { await navigator.clipboard.writeText(shownSsh); } catch (_) {}
    setCopied(true);
    clearTimeout(copyTimer.current);
    copyTimer.current = setTimeout(() => setCopied(false), 1600);
  };

  const recents = (store.recentCommands || []).slice(0, 4);
  const pickRecent = (cmd) => { setCommand(cmd); setLaunch('command'); };
  const agent = isCommand ? nsAgent(command) : null;
  const dangerous = nsIsDangerous(agent, command);
  const forgetRecent = async (cmd) => {
    try { await forgetRecentCommand(cmd); } catch (ex) { setErr(ex.message || 'could not forget that command'); }
  };

  // The directory and command with $name/$date filled in — what the session
  // will actually get. Shown wherever the raw field would otherwise be
  // echoed back, so typing a name visibly resolves the variables.
  const shownCwd = nsExpand(effCwd.trim(), varName);
  const shownCommand = nsExpand(command.trim(), varName);

  // One sentence describing the session that is about to exist, recomposed
  // from state. It replaces the four hint paragraphs the old form carried.
  const summary = (() => {
    const head = isCommand
      ? `Runs ${shownCommand || '…'}`
      : 'Opens a shell';
    const where = `in ${shownCwd || '~'} on ${hostObj ? hostObj.fqdn : 'this host'}`;
    const tail = [throwaway ? 'ends when you detach' : 'keeps running until killed'];
    if (incognito) tail.push('untracked');
    tail.push(isHandoff ? 'hands off to your terminal' : 'attaches in a web tab');
    return `${head} ${where} · ${tail.join(', ')}.`;
  })();

  const submit = async (e) => {
    if (e && e.preventDefault) e.preventDefault();
    if (!host) { setErr('Pick a host first.'); return; }
    const runCmd = isCommand ? command.trim() : '';
    if (isCommand && !runCmd) { setErr('Type a command, or switch back to shell.'); return; }
    setErr(''); setBusy(true);
    try {
      await createSession(host, effName, effCwd.trim() || '', { createDir, command: runCmd, throwaway, incognito });
      nsSet(NS_LS.host, host);
      if (isHandoff) {
        // Copy before closing: the modal owns the string, and the session
        // is useless to hand off if you can't paste it.
        try { await navigator.clipboard.writeText(shownSsh); } catch (_) {}
      }
      onClose();
      if (!isHandoff) openTerminal(host, varName);
    } catch (ex) {
      setErr(ex.message || 'failed');
    } finally {
      setBusy(false);
    }
  };

  // Shorten a hostname to its first label the way a shell prompt would —
  // but leave an IP alone, since "127" is not a shorter way to say anything.
  const shortHost = (() => {
    if (!hostObj) return 'host';
    const addr = String(hostObj.fqdn).split(':')[0];
    return /^[\d.]+$/.test(addr) ? addr : addr.split('.')[0];
  })();
  const seg = (active) => `ns-seg${active ? ' active' : ''}`;

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e)=>{ e.stopPropagation(); setHostMenu(false); }}>
        <form onSubmit={submit}>
          <div className="ns-head">
            <h3>New session</h3>
            <div className="ns-hostpick">
              <button
                type="button"
                className="ns-hostchip"
                disabled={HOSTS.length <= 1}
                onClick={(e)=>{ e.stopPropagation(); setHostMenu(v => !v); }}
                title={HOSTS.length > 1 ? 'Choose a host' : undefined}
              >
                <StatusDot status={hostObj && hostObj.status === 'online' ? 'active' : 'offline'} />
                <span className="mono">{hostObj ? hostObj.fqdn : 'no hosts'}</span>
                {HOSTS.length > 1 && <IconChevronDown size={12} />}
              </button>
              {hostMenu && (
                <div className="ns-hostmenu" onClick={(e)=>e.stopPropagation()}>
                  {HOSTS.map(h => (
                    <button
                      type="button"
                      key={h.id}
                      className={`ns-hostopt${h.id === host ? ' active' : ''}`}
                      onClick={()=>{ setHost(h.id); setHostMenu(false); }}
                    >
                      <StatusDot status={h.status === 'online' ? 'active' : 'offline'} />
                      <span className="mono" style={{flex:1}}>{h.fqdn}</span>
                      <span className="ns-hostopt-sub">{h.sessions} sess</span>
                    </button>
                  ))}
                </div>
              )}
            </div>
            <div style={{flex:1}} />
            <button type="button" className="ns-close" onClick={onClose} aria-label="Close"><IconClose size={15}/></button>
          </div>

          <div className="ns-body">
            <div className="ns-grid">
              <div style={{minWidth:0}}>
                <label className="ns-label" htmlFor="ns-name">Name</label>
                <input
                  id="ns-name"
                  className="ns-input mono"
                  placeholder={autoName}
                  value={name}
                  onChange={e=>setName(e.target.value)}
                  spellCheck={false}
                  autoFocus
                />
              </div>
              <div style={{minWidth:0}}>
                <label className="ns-label" htmlFor="ns-dir">Directory</label>
                <div className="ns-fieldbox">
                  <input
                    id="ns-dir"
                    className="ns-bare mono"
                    value={effCwd}
                    onChange={e=>{ setCwdEdited(true); setCwd(e.target.value); }}
                    onFocus={caretToEnd}
                    placeholder="~/"
                    title={NS_VARS_HINT}
                    spellCheck={false}
                  />
                  <button
                    type="button"
                    className={`ns-mkdir${createDir ? ' on' : ''}`}
                    onClick={()=>setCreateDir(v => !v)}
                    aria-pressed={createDir}
                    title="Create the directory if it doesn't exist yet"
                  >mkdir</button>
                </div>
              </div>
            </div>

            <div>
              <div className="ns-labelline">
                <label className="ns-label" style={{marginRight:'auto'}}>Start in</label>
                {recents.map(rc => (
                  <span className="ns-chip" key={rc.command} title={`${rc.command} — used ${rc.count}×`}>
                    <button type="button" className="ns-chip-pick mono" onClick={()=>pickRecent(rc.command)}>{rc.command}</button>
                    <button
                      type="button"
                      className="ns-chip-forget"
                      onClick={()=>forgetRecent(rc.command)}
                      aria-label={`Forget ${rc.command}`}
                      title={`Forget ${rc.command}`}
                    >×</button>
                  </span>
                ))}
              </div>
              <div className="ns-control">
                <div className="ns-segs">
                  <button type="button" className={seg(!isCommand)} onClick={()=>setLaunch('shell')}>shell</button>
                  <button type="button" className={seg(isCommand)} onClick={()=>setLaunch('command')}>command</button>
                </div>
                <div className="ns-slot">
                  {isCommand ? (
                    <>
                      <span className="ns-dollar mono">$</span>
                      <input
                        className="ns-bare mono"
                        value={command}
                        onChange={e=>setCommand(e.target.value)}
                        onFocus={caretToEnd}
                        placeholder="claude"
                        title={NS_VARS_HINT}
                        spellCheck={false}
                      />
                    </>
                  ) : (
                    <span className="ns-ghost mono">{hostObj ? hostObj.user : 'you'}@{shortHost}:{shownCwd || '~'}$<i className="ns-caret" /></span>
                  )}
                </div>
              </div>
              {/* Always rendered, checkbox disabled when it doesn't apply, so
                  picking a preset never changes the modal's height. */}
              <div className="ns-presets">
                {NS_AGENTS.map(a => (
                  <button
                    type="button"
                    key={a.id}
                    className={`ns-flag${agent === a ? ' on' : ''}`}
                    aria-pressed={agent === a}
                    onClick={()=>pickRecent(a.command)}
                    title={a.command}
                  ><svg width="13" height="13" viewBox="0 0 24 24" fill="currentColor" fillRule="evenodd" aria-hidden="true"><path d={a.icon}/></svg>{a.label}</button>
                ))}
                <label className={`ns-danger${dangerous ? ' on' : ''}${agent ? '' : ' off'}`}
                       title={agent ? `${agent.effect} (${agent.flag})` : 'Pick Claude, OpenCode or Codex first'}>
                  <input
                    type="checkbox"
                    checked={dangerous}
                    disabled={!agent}
                    onChange={e=>setCommand(nsSetDangerous(agent, command, e.target.checked))}
                  />
                  Dangerous mode
                </label>
              </div>
            </div>

            <div>
              <div className="ns-labelline">
                <label className="ns-label" style={{marginRight:'auto'}}>Then</label>
                <button
                  type="button"
                  className={`ns-flag${throwaway ? ' on' : ''}`}
                  aria-pressed={throwaway}
                  onClick={()=>setThrowaway(v => !v)}
                  title="Removed as soon as you leave it"
                ><IconClock size={13}/>throwaway</button>
                <button
                  type="button"
                  className={`ns-flag${incognito ? ' on' : ''}`}
                  aria-pressed={incognito}
                  onClick={()=>setIncognito(v => !v)}
                  title="Not tracked in the app"
                ><IconMoon size={13}/>incognito</button>
              </div>
              <div className="ns-control">
                <div className="ns-segs">
                  <button type="button" className={seg(!isHandoff)} onClick={()=>setAfter('attach')}>attach here</button>
                  <button type="button" className={seg(isHandoff)} onClick={()=>setAfter('handoff')}>hand off</button>
                </div>
                <div className="ns-slot">
                  <span className="ns-dest">
                    {isHandoff ? <IconTerminal size={13}/> : <IconExternalLink size={13}/>}
                    {isHandoff ? 'your own terminal' : 'new web-terminal tab'}
                  </span>
                </div>
              </div>
              {/* Always rendered, dimmed in attach mode — hiding it would
                  change the modal's height every time you flip the segment. */}
              <div className={`ns-ssh${isHandoff ? ' lit' : ''}`}>
                <span className="ns-ssh-cmd mono">{shownSsh}</span>
                <button type="button" className="ns-copy mono" onClick={copySsh}>
                  <IconCopy size={12}/>{copied ? 'copied' : 'copy'}
                </button>
              </div>
            </div>
          </div>

          <div className="ns-foot">
            {/* The error takes the summary's slot rather than adding a row,
                so a failed create doesn't resize the modal. Two lines are
                reserved and the text is clamped to them; the title carries
                the full string when a long command overruns. */}
            <div className={`ns-summary${err ? ' err' : ''}`} title={err || summary}>
              <span>{err || summary}</span>
            </div>
            <button type="button" className="ns-cancel" onClick={onClose}>Cancel</button>
            <button type="submit" className="ns-primary" disabled={busy || !host}>
              {isHandoff ? <IconCopy size={14}/> : <IconPlay size={14}/>}
              {busy ? 'Creating…' : (isHandoff ? 'Create & copy ssh' : 'Create & attach')}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};

Object.assign(window, { NewSession });
