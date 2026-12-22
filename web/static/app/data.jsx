// Live data store — replaces the design bundle's mock data.
// Fetches from /api/* on boot and every N seconds; components subscribe via useStore().

const STORE = {
  hosts: [],
  sessions: [],
  keypairs: [],
  settings: {},
  icons: {},
  tagColors: {},
  recentCommands: [],
  pubkey: null,
  version: '',
  loading: true,
  error: null,
  _listeners: new Set(),
  _lastRefresh: 0,
};

function notify() { STORE._listeners.forEach(fn => { try { fn(); } catch(e) {} }); }

async function authFetch(url, opts) {
  const res = await fetch(url, opts);
  if (res.status === 401) { window.location.href = '/login'; throw new Error('unauthorized'); }
  return res;
}

async function refresh() {
  try {
    const [h, s, k, st, ic, rc, tc] = await Promise.all([
      authFetch('/api/hosts').then(r => r.json()),
      authFetch('/api/sessions').then(r => r.json()),
      authFetch('/api/keypairs').then(r => r.json()),
      authFetch('/api/settings').then(r => r.json()),
      authFetch('/api/session-icons').then(r => r.json()).catch(() => ({})),
      // Tolerated separately: an older server without the endpoint should
      // still boot the rest of the dashboard.
      authFetch('/api/recent-commands').then(r => r.json()).catch(() => []),
      authFetch('/api/tag-colors').then(r => r.json()).catch(() => ({})),
    ]);
    STORE.hosts = h || [];
    STORE.sessions = s || [];
    STORE.keypairs = k || [];
    STORE.settings = st || {};
    STORE.icons = ic || {};
    STORE.recentCommands = rc || [];
    STORE.tagColors = tc || {};
    STORE.loading = false;
    STORE.error = null;
    STORE._lastRefresh = Date.now();
    notify();
  } catch (e) {
    STORE.error = e.message || 'fetch failed';
    STORE.loading = false;
    notify();
  }
}

function iconFor(hostName, sessionName) {
  const key = `${hostName}:${sessionName}`;
  const icon = STORE.icons[key];
  if (icon) return icon;
  const host = STORE.hosts.find(h => (h.config && h.config.name) === hostName);
  if (host && host.config) return { icon: host.config.icon || '', color: host.config.icon_color || '' };
  return { icon: '', color: '' };
}

function adaptHosts() {
  return STORE.hosts.map(h => {
    const cfg = h.config || {};
    const fqdnBase = cfg.address || cfg.name || '';
    const port = (cfg.port && cfg.port !== 22) ? `:${cfg.port}` : '';
    const os = h.detected_os || cfg.os || '';
    const osKind = detectOsKind(os);
    const sessionCount = (h.sessions || []).length;
    const metrics = h.metrics || null;
    return {
      id: cfg.name,
      fqdn: fqdnBase + port,
      user: cfg.user || '',
      status: h.online ? 'online' : 'offline',
      os: os || 'unknown',
      osKind,
      sessions: sessionCount,
      lastSync: h.last_poll ? timeAgo(new Date(h.last_poll)) : '—',
      load: h.load_history && h.load_history.length ? h.load_history : Array(20).fill(0),
      cpu: metrics ? metrics.cpu : null,
      mem: metrics ? metrics.mem : null,
      disk: metrics ? metrics.disk : null,
      load1: metrics ? metrics.load1 : null,
      tags: cfg.tags || [],
      missingSessions: (h.missing_sessions || []).map(m => ({
        name: m.name,
        workingDir: m.working_dir || '',
        createdAt: m.created_at || '',
        lastSeenAt: m.last_seen_at || '',
      })),
      _raw: h,
    };
  });
}

function allMissingSessions() {
  const out = [];
  for (const h of STORE.hosts || []) {
    const hostName = h.config && h.config.name;
    if (!hostName) continue;
    if (!h.online) continue;
    for (const m of (h.missing_sessions || [])) {
      out.push({
        hostName,
        host: (h.config.address || hostName),
        name: m.name,
        workingDir: m.working_dir || '',
        command: m.command || '',
        autoOffloaded: !!m.auto_offloaded,
        createdAt: m.created_at || '',
        lastSeenAt: m.last_seen_at || '',
      });
    }
  }
  return out;
}

function adaptSessions() {
  const now = Date.now();
  const live = STORE.sessions.map(entry => {
    const s = entry.session || {};
    const hostName = entry.host_name;
    const host = STORE.hosts.find(x => (x.config && x.config.name) === hostName);
    const hostAddress = host ? (host.config.address || host.config.name) : hostName;
    const createdMs = s.created ? new Date(s.created).getTime() : now;
    const uptimeSec = Math.max(0, Math.floor((now - createdMs) / 1000));
    const icon = iconFor(hostName, s.name);
    // tmux's #{session_activity} (server-side, in tmux.Session.Activity)
    // is the timestamp of the last user/program activity in the session.
    // Falls back to createdMs for older tmux builds that don't emit it.
    const activityMs = s.activity ? new Date(s.activity).getTime() : createdMs;
    const idleSec = Math.max(0, Math.floor((now - activityMs) / 1000));
    // attached => "active", otherwise "idle" — purely a UI label.
    const activity = s.attached ? 'active' : 'idle';
    const lastAccessedMs = icon.last_accessed ? new Date(icon.last_accessed).getTime() : 0;
    return {
      id: s.name,
      host: hostAddress,
      hostName,
      uptime: formatUptime(uptimeSec),
      activity,
      lastInput: s.attached ? 'attached' : timeAgo(new Date(activityMs)),
      idle: activity === 'active' ? 0 : idleSec,
      // working | waiting | idle, from pane output over the last few polls
      // (tmux.Session.Classify). Empty when the host didn't report it.
      state: s.state || '',
      lastOutputMs: s.last_output ? new Date(s.last_output).getTime() : 0,
      // How many tmux clients (browser tabs, apps, plain `tmux attach`) are
      // attached right now.
      clients: s.attached_clients || 0,
      iconKind: icon.icon || 'terminal',
      iconColor: icon.color || 'indigo',
      starred: !!icon.starred,
      // Exempt from idle auto-offload. Only surfaced when the setting is on.
      keepAwake: !!icon.keep_awake,
      // Free-form labels (work, personal, …) the Sessions page filters and
      // groups by. Stored normalised server-side: lowercase, sorted.
      tags: icon.tags || [],
      createdMs,
      activityMs,
      lastAccessedMs,
      status: 'live',
      workingDir: '',
      command: '',
      _raw: entry,
    };
  });

  // Append offloaded / resumable sessions (sessionreg entries that the host
  // poller no longer sees in tmux) into the same flat list so the table can
  // render and sort them alongside live sessions. Status field distinguishes
  // them in the UI; sort comparators put status:'offloaded' last.
  const offloaded = [];
  for (const h of (STORE.hosts || [])) {
    const hostName = h.config && h.config.name;
    if (!hostName || !h.online) continue;
    const hostAddress = h.config.address || hostName;
    for (const m of (h.missing_sessions || [])) {
      const icon = iconFor(hostName, m.name);
      const createdMs = m.created_at ? new Date(m.created_at).getTime() : 0;
      const activityMs = m.last_seen_at ? new Date(m.last_seen_at).getTime() : createdMs;
      const lastAccessedMs = icon.last_accessed ? new Date(icon.last_accessed).getTime() : 0;
      offloaded.push({
        id: m.name,
        host: hostAddress,
        hostName,
        uptime: '—',
        activity: 'offloaded',
        lastInput: activityMs ? ('off ' + timeAgo(new Date(activityMs))) : 'offloaded',
        idle: 0,
        clients: 0,
        iconKind: icon.icon || 'terminal',
        iconColor: icon.color || 'indigo',
        starred: !!icon.starred,
        keepAwake: !!icon.keep_awake,
        tags: icon.tags || [],
        createdMs,
        activityMs,
        lastAccessedMs,
        status: 'offloaded',
        workingDir: m.working_dir || '',
        // What the session was launched with; replayed on recreate.
        command: m.command || '',
        // True when the idle sweeper slept it rather than a person
        // offloading it — otherwise a session moving here overnight looks
        // like a bug.
        autoOffloaded: !!m.auto_offloaded,
        _raw: m,
      });
    }
  }
  return live.concat(offloaded);
}

function adaptKeypairs() {
  const defaultName = STORE.settings.default_keypair;
  return STORE.keypairs.map(k => ({
    name: k.name,
    type: k.type,
    imported: k.source === 'imported',
    fp: k.fingerprint,
    isDefault: k.name === defaultName,
    createdAt: k.created_at,
    _raw: k,
  }));
}

function timeAgo(d) {
  const diff = Math.max(0, Date.now() - d.getTime());
  const s = Math.floor(diff / 1000);
  if (s < 10) return 'just now';
  if (s < 60) return `${s}s ago`;
  const m = Math.floor(s / 60);
  if (m < 60) return `${m}m ago`;
  const h = Math.floor(m / 60);
  if (h < 48) return `${h}h ago`;
  const dd = Math.floor(h / 24);
  return `${dd}d ago`;
}

function formatUptime(s) {
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  if (m < 60) return `${m}m`;
  const h = Math.floor(m / 60);
  if (h < 48) return `${h}h`;
  const dd = Math.floor(h / 24);
  return `${dd}d`;
}

function detectOsKind(os) {
  const lower = (os || '').toLowerCase();
  if (lower.includes('ubuntu')) return 'ubuntu';
  if (lower.includes('debian')) return 'debian';
  if (lower.includes('alpine')) return 'alpine';
  return 'ubuntu';
}

function useStore() {
  const [, setTick] = React.useState(0);
  React.useEffect(() => {
    const fn = () => setTick(t => t + 1);
    STORE._listeners.add(fn);
    return () => STORE._listeners.delete(fn);
  }, []);
  return {
    hosts: adaptHosts(),
    sessions: adaptSessions(),
    missingSessions: allMissingSessions(),
    keypairs: adaptKeypairs(),
    settings: STORE.settings,
    icons: STORE.icons,
    recentCommands: STORE.recentCommands,
    loading: STORE.loading,
    error: STORE.error,
    refresh,
    raw: STORE,
  };
}

// opts: { createDir } makes cwd when missing, { command } is typed into the
// session once it starts, { throwaway } self-destructs it once nothing is
// attached, { incognito } hides it from the UI. All omitted keeps the old
// behaviour.
async function createSession(hostName, name, cwd, opts) {
  const o = opts || {};
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/sessions`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      name, cwd: cwd || '', create_dir: !!o.createDir, command: o.command || '',
      throwaway: !!o.throwaway, incognito: !!o.incognito,
    }),
  });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
  return r.json();
}

async function killSession(hostName, name) {
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/sessions/${encodeURIComponent(name)}`, { method: 'DELETE' });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

async function recreateSession(hostName, name) {
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/sessions/${encodeURIComponent(name)}/recreate`, { method: 'POST' });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
  return r.json();
}

async function forgetSession(hostName, name) {
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/sessions/${encodeURIComponent(name)}/forget`, { method: 'POST' });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

async function offloadSession(hostName, name) {
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/sessions/${encodeURIComponent(name)}/offload`, { method: 'POST' });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

async function renameSession(hostName, oldName, newName) {
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/sessions/${encodeURIComponent(oldName)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ new_name: newName }),
  });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

// Forgets a single remembered command, or every one of them when called
// with no argument. Refreshes so every open view drops the chip at once.
async function forgetRecentCommand(command) {
  const body = command ? JSON.stringify({ command }) : undefined;
  const r = await authFetch('/api/recent-commands', {
    method: 'DELETE',
    headers: body ? { 'Content-Type': 'application/json' } : undefined,
    body,
  });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

async function getHandoff(hostName, sessionName) {
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/sessions/${encodeURIComponent(sessionName)}/handoff`);
  if (!r.ok) throw new Error(await r.text());
  const j = await r.json();
  return j.command;
}

async function setSessionIconPatch(hostName, sessionName, patch) {
  const current = STORE.icons[`${hostName}:${sessionName}`] || {};
  const next = { ...current, ...patch };
  const r = await authFetch(`/api/session-icons/${encodeURIComponent(hostName)}/${encodeURIComponent(sessionName)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(next),
  });
  if (!r.ok) throw new Error(await r.text());
  STORE.icons[`${hostName}:${sessionName}`] = next;
  notify();
}

// A per-session on/off preference (star, keep-awake) for a row button.
// Flips at once, follows the stored value when another tab or client changes
// it, and goes back if the save fails.
function useSessionFlag(session, value, key) {
  const [on, setOn] = React.useState(!!value);
  React.useEffect(() => { setOn(!!value); }, [value]);
  const toggle = (e) => {
    e.stopPropagation();
    const next = !on;
    setOn(next);
    setSessionIconPatch(session.hostName, session.id, { [key]: next }).catch(err => {
      setOn(!next);
      alert('saving failed: ' + err.message);
    });
  };
  return [on, toggle];
}

// Every tag in use across the given sessions, with how many carry it,
// sorted by name. Drives the tag filter and the tag editor's suggestions.
function tagCounts(sessions) {
  const counts = {};
  for (const s of sessions) for (const t of (s.tags || [])) counts[t] = (counts[t] || 0) + 1;
  return Object.keys(counts).sort().map(tag => ({ tag, count: counts[tag] }));
}

// Mirrors keystore.NormalizeTags so the UI shows what the server will store.
function normalizeTag(t) {
  return (t || '').toLowerCase().trim().split(/\s+/).join('-').slice(0, 32);
}

async function setSessionTags(hostName, sessionName, tags) {
  const clean = [...new Set(tags.map(normalizeTag).filter(Boolean))].sort();
  // Tags-only write: unlike the whole-record session-icons PUT it can't
  // clobber an icon/star change, or a tag edit made from stogo/MCP meanwhile.
  const key = `${hostName}:${sessionName}`;
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/sessions/${encodeURIComponent(sessionName)}/tags`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ tags: clean }),
  });
  if (!r.ok) throw new Error(await r.text());
  const saved = (await r.json()).tags || [];
  STORE.icons[key] = { ...(STORE.icons[key] || {}), tags: saved };
  notify();
  // The server gives a tag it hasn't seen before a random colour; pick it up.
  if (clean.some(t => !(t in STORE.tagColors))) {
    try {
      STORE.tagColors = await authFetch('/api/tag-colors').then(r => r.json()) || {};
      notify();
    } catch (e) {}
  }
}

// Recolours a tag everywhere it appears. hue is an OKLCH hue, 0-359.
async function setTagColor(tag, hue) {
  STORE.tagColors = { ...STORE.tagColors, [tag]: hue };
  notify();
  const r = await authFetch(`/api/tag-colors/${encodeURIComponent(tag)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ hue }),
  });
  if (!r.ok) throw new Error(await r.text());
}

async function addHost(payload) {
  const r = await authFetch('/api/hosts', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

// The PUT replaces key, OS and icon outright, so start from what the host has.
async function updateHost(hostName, patch) {
  const h = STORE.hosts.find(x => x.config && x.config.name === hostName);
  const c = (h && h.config) || {};
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      address: c.address, port: c.port, user: c.user, key_name: c.key_name,
      os: c.os, icon: c.icon, icon_color: c.icon_color, ...patch,
    }),
  });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

async function deleteHost(hostName) {
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}`, { method: 'DELETE' });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

async function scanHost(hostName) {
  const r = await authFetch(`/api/hosts/${encodeURIComponent(hostName)}/scan`, { method: 'POST' });
  // A failed scan still marks the host offline server-side; show that too.
  const err = r.ok ? null : await r.text();
  await refresh();
  if (err) throw new Error(err);
}

async function scanAll() {
  const r = await authFetch('/api/scan', { method: 'POST' });
  if (!r.ok) throw new Error(await r.text());
  await refresh();
}

function terminalURL(hostName, sessionName) {
  return `/terminal/${encodeURIComponent(hostName)}/${encodeURIComponent(sessionName)}`;
}
function openTerminal(hostName, sessionName) {
  window.open(terminalURL(hostName, sessionName), '_blank');
}

refresh();
setInterval(refresh, 10000);

authFetch('/api/version').then(r => r.json()).then(v => { STORE.version = v.version || ''; notify(); }).catch(() => {});

Object.assign(window, {
  STORE, useStore, refresh,
  createSession, killSession, offloadSession, recreateSession, forgetSession,
  renameSession, getHandoff, forgetRecentCommand,
  setSessionIconPatch, setSessionTags, setTagColor, tagCounts, normalizeTag,
  addHost, updateHost, deleteHost, scanHost, scanAll, useSessionFlag, openTerminal, terminalURL,
  timeAgo, formatUptime,
});
