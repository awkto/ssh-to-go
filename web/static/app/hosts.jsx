// Hosts screen

const Hosts = ({ store, openNewSession }) => {
  const HOSTS = store.hosts;
  const [search, setSearch] = React.useState('');
  const [filter, setFilter] = React.useState('all');
  // null when closed, 'new' to add, else the host being edited.
  const [editing, setEditing] = React.useState(null);
  const [syncing, setSyncing] = React.useState('');
  const q = search.trim().toLowerCase();
  const tests = {
    all: () => true,
    online: h => h.status === 'online',
    sessions: h => h.sessions > 0,
  };
  const filtered = HOSTS.filter(h => tests[filter](h) && (!q || h.fqdn.toLowerCase().includes(q) || h.id.toLowerCase().includes(q)));
  const seg = (id, label) => (
    <button className={`seg-btn ${filter === id ? 'active' : ''}`} onClick={() => setFilter(id)}>{label} <span className="count">{HOSTS.filter(tests[id]).length}</span></button>
  );
  const sync = async (h) => {
    setSyncing(h.id);
    try { await scanHost(h.id); } catch (err) { alert(`sync ${h.id} failed: ${err.message}`); }
    finally { setSyncing(''); }
  };
  const remove = async (h) => {
    const saved = h.missingSessions.length;
    if (!confirm(`Remove host "${h.id}"? Its running tmux sessions keep running, but ssh-to-go stops tracking them` +
                 (saved ? ` and forgets ${saved} offloaded session${saved === 1 ? '' : 's'}, which can't be resumed afterwards.` : '.'))) return;
    try { await deleteHost(h.id); } catch (err) { alert('remove failed: ' + err.message); }
  };
  return (
    <div>
      <div className="page-head">
        <div className="page-title-block">
          <h1>Hosts</h1>
          <p>{HOSTS.length} hosts registered · {HOSTS.filter(h=>h.status==='online').length} online</p>
        </div>
        <div className="page-actions">
          <Button variant="secondary" size="sm" icon={IconRefresh} onClick={() => scanAll().catch(err => alert(err.message))}>Sync all</Button>
          <Button variant="primary" size="sm" icon={IconPlus} onClick={() => setEditing('new')}>Add host</Button>
        </div>
      </div>

      <div className="filter-bar">
        <div className="seg">
          {seg('all', 'All')}
          {seg('online', 'Online')}
          {seg('sessions', 'With sessions')}
        </div>
        <div className="search-sm">
          <IconSearch size={13}/>
          <input placeholder="Filter hosts…" value={search} onChange={e=>setSearch(e.target.value)} />
        </div>
      </div>

      <div className="panel">
        <table className="tbl host-tbl">
          <thead>
            <tr>
              <th style={{width:'28%'}}>Host (FQDN)</th>
              <th><span className="wide">Sessions</span><span className="narrow">Open</span></th>
              <th className="hide-mobile">Operating system</th>
              <th className="hide-mobile">Load (60s)</th>
              <th className="hide-mobile">CPU / MEM</th>
              <th className="hide-mobile">Last sync</th>
              <th style={{textAlign:'right'}}>Actions</th>
            </tr>
          </thead>
          <tbody>
            {filtered.map(h => (
              <tr key={h.id} className="host-row">
                <td>
                  <div className="row gap-3">
                    <StatusDot status={h.status==='online'?'active':'offline'} pulse={h.status==='online'} />
                    <div>
                      <div className="mono host-name">{h.fqdn}</div>
                      <div className="host-user">{h.user}@{h.fqdn.split(':')[0]}</div>
                    </div>
                  </div>
                </td>
                <td>
                  {h.sessions > 0
                    ? <Pill variant="accent">{h.sessions}<span className="wide">&nbsp;sessions</span></Pill>
                    : <span className="muted" style={{fontSize:12.5}}><span className="wide">No sessions</span><span className="narrow">0</span></span>}
                </td>
                <td className="hide-mobile"><OsChip os={h.os} kind={h.osKind} /></td>
                <td className="hide-mobile">{h.cpu != null ? <Sparkline data={h.load} width={100} height={22} /> : <span className="subtle mono" style={{fontSize:11}}>—</span>}</td>
                <td className="mono num hide-mobile" style={{fontSize:12}}>
                  {h.cpu != null ? (
                    <>
                      <span style={{color: h.cpu > 60 ? 'var(--warn)' : 'var(--fg-muted)'}}>{h.cpu}%</span>
                      <span className="muted"> / </span>
                      <span className="muted">{h.mem}%</span>
                    </>
                  ) : <span className="subtle" style={{fontSize:11}}>—</span>}
                </td>
                <td className="muted mono hide-mobile" style={{fontSize:12}}>{h.lastSync}</td>
                <td>
                  <div className="actions-cell">
                    <button className="action-btn icon primary" onClick={() => openNewSession(h.id)} data-tip="New session on this host" aria-label={`New session on ${h.id}`}><IconPlus size={14}/></button>
                    <button className={`action-btn icon ${syncing === h.id ? 'busy' : ''}`} onClick={() => sync(h)} disabled={!!syncing} data-tip="Sync this host now" aria-label={`Sync ${h.id}`}><IconRefresh size={14}/></button>
                    <button className="action-btn icon" onClick={() => setEditing(h)} data-tip="Edit host" aria-label={`Edit ${h.id}`}><IconEdit size={14}/></button>
                    <button className="action-btn icon danger" onClick={() => remove(h)} data-tip="Remove host" aria-label={`Remove ${h.id}`}><IconClose size={14}/></button>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {editing && <HostModal host={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
    </div>
  );
};

// Adds a host, or edits `host` when given one. The name is the host's
// identity (URLs, session records), so it can't change once added.
const HostModal = ({ host, onClose }) => {
  const cfg = (host && host._raw.config) || {};
  const [name, setName] = React.useState(cfg.name || '');
  const [address, setAddress] = React.useState(cfg.address || '');
  const [port, setPort] = React.useState(cfg.port || 22);
  const [user, setUser] = React.useState(cfg.user || '');
  const [busy, setBusy] = React.useState(false);
  const [err, setErr] = React.useState('');
  const submit = async (e) => {
    e.preventDefault();
    setErr(''); setBusy(true);
    try {
      if (host) await updateHost(host.id, { address, port: Number(port) || 22, user });
      else await addHost({ name: name || undefined, address, port: Number(port) || 22, user: user || undefined });
      onClose();
    } catch (ex) {
      setErr(ex.message || 'failed');
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e)=>e.stopPropagation()}>
        <div className="modal-head">
          <div style={{display:'flex', justifyContent:'space-between', alignItems:'center', gap:12}}>
            <div>
              <h3>{host ? 'Edit host' : 'Add host'}</h3>
              <p>{host ? 'Change how ssh-to-go connects to this host.' : 'Register a target host for tmux sessions.'}</p>
            </div>
            <button className="icon-btn" onClick={onClose}><IconClose size={15}/></button>
          </div>
        </div>
        <form onSubmit={submit}>
          <div className="modal-body">
            <div className="field"><label>Address (host or IP)</label><input className="input mono" value={address} onChange={e=>setAddress(e.target.value)} placeholder="host.example.com" required autoFocus /></div>
            <div className="field"><label>Port</label><input className="input mono" type="number" value={port} onChange={e=>setPort(e.target.value)} /></div>
            <div className="field"><label>User</label><input className="input mono" value={user} onChange={e=>setUser(e.target.value)} placeholder="leave empty to use default" required={!!host} /></div>
            <div className="field"><label>Name</label><input className="input mono" value={name} onChange={e=>setName(e.target.value)} placeholder="defaults to address" disabled={!!host} /></div>
            {err && <div style={{color:'var(--err)', fontSize:12.5}}>{err}</div>}
          </div>
          <div className="modal-foot">
            <Button variant="ghost" onClick={onClose}>Cancel</Button>
            <Button variant="primary" type="submit" disabled={busy}>{busy ? 'Saving…' : host ? 'Save' : 'Add host'}</Button>
          </div>
        </form>
      </div>
    </div>
  );
};

Object.assign(window, { Hosts, HostModal });
