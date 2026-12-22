const Hosts = ({
  store,
  openNewSession
}) => {
  const HOSTS = store.hosts;
  const [search, setSearch] = React.useState('');
  const [filter, setFilter] = React.useState('all');
  const [editing, setEditing] = React.useState(null);
  const [syncing, setSyncing] = React.useState('');
  const q = search.trim().toLowerCase();
  const tests = {
    all: () => true,
    online: h => h.status === 'online',
    sessions: h => h.sessions > 0
  };
  const filtered = HOSTS.filter(h => tests[filter](h) && (!q || h.fqdn.toLowerCase().includes(q) || h.id.toLowerCase().includes(q)));
  const seg = (id, label) => React.createElement("button", {
    className: `seg-btn ${filter === id ? 'active' : ''}`,
    onClick: () => setFilter(id)
  }, label, " ", React.createElement("span", {
    className: "count"
  }, HOSTS.filter(tests[id]).length));
  const sync = async h => {
    setSyncing(h.id);
    try {
      await scanHost(h.id);
    } catch (err) {
      alert(`sync ${h.id} failed: ${err.message}`);
    } finally {
      setSyncing('');
    }
  };
  const remove = async h => {
    const saved = h.missingSessions.length;
    if (!confirm(`Remove host "${h.id}"? Its running tmux sessions keep running, but ssh-to-go stops tracking them` + (saved ? ` and forgets ${saved} offloaded session${saved === 1 ? '' : 's'}, which can't be resumed afterwards.` : '.'))) return;
    try {
      await deleteHost(h.id);
    } catch (err) {
      alert('remove failed: ' + err.message);
    }
  };
  return React.createElement("div", null, React.createElement("div", {
    className: "page-head"
  }, React.createElement("div", {
    className: "page-title-block"
  }, React.createElement("h1", null, "Hosts"), React.createElement("p", null, HOSTS.length, " hosts registered \xB7 ", HOSTS.filter(h => h.status === 'online').length, " online")), React.createElement("div", {
    className: "page-actions"
  }, React.createElement(Button, {
    variant: "secondary",
    size: "sm",
    icon: IconRefresh,
    onClick: () => scanAll().catch(err => alert(err.message))
  }, "Sync all"), React.createElement(Button, {
    variant: "primary",
    size: "sm",
    icon: IconPlus,
    onClick: () => setEditing('new')
  }, "Add host"))), React.createElement("div", {
    className: "filter-bar"
  }, React.createElement("div", {
    className: "seg"
  }, seg('all', 'All'), seg('online', 'Online'), seg('sessions', 'With sessions')), React.createElement("div", {
    className: "search-sm"
  }, React.createElement(IconSearch, {
    size: 13
  }), React.createElement("input", {
    placeholder: "Filter hosts\u2026",
    value: search,
    onChange: e => setSearch(e.target.value)
  }))), React.createElement("div", {
    className: "panel"
  }, React.createElement("table", {
    className: "tbl host-tbl"
  }, React.createElement("thead", null, React.createElement("tr", null, React.createElement("th", {
    style: {
      width: '28%'
    }
  }, "Host (FQDN)"), React.createElement("th", null, React.createElement("span", {
    className: "wide"
  }, "Sessions"), React.createElement("span", {
    className: "narrow"
  }, "Open")), React.createElement("th", {
    className: "hide-mobile"
  }, "Operating system"), React.createElement("th", {
    className: "hide-mobile"
  }, "Load (60s)"), React.createElement("th", {
    className: "hide-mobile"
  }, "CPU / MEM"), React.createElement("th", {
    className: "hide-mobile"
  }, "Last sync"), React.createElement("th", {
    style: {
      textAlign: 'right'
    }
  }, "Actions"))), React.createElement("tbody", null, filtered.map(h => React.createElement("tr", {
    key: h.id,
    className: "host-row"
  }, React.createElement("td", null, React.createElement("div", {
    className: "row gap-3"
  }, React.createElement(StatusDot, {
    status: h.status === 'online' ? 'active' : 'offline',
    pulse: h.status === 'online'
  }), React.createElement("div", null, React.createElement("div", {
    className: "mono host-name"
  }, h.fqdn), React.createElement("div", {
    className: "host-user"
  }, h.user, "@", h.fqdn.split(':')[0])))), React.createElement("td", null, h.sessions > 0 ? React.createElement(Pill, {
    variant: "accent"
  }, h.sessions, React.createElement("span", {
    className: "wide"
  }, "\xA0sessions")) : React.createElement("span", {
    className: "muted",
    style: {
      fontSize: 12.5
    }
  }, React.createElement("span", {
    className: "wide"
  }, "No sessions"), React.createElement("span", {
    className: "narrow"
  }, "0"))), React.createElement("td", {
    className: "hide-mobile"
  }, React.createElement(OsChip, {
    os: h.os,
    kind: h.osKind
  })), React.createElement("td", {
    className: "hide-mobile"
  }, h.cpu != null ? React.createElement(Sparkline, {
    data: h.load,
    width: 100,
    height: 22
  }) : React.createElement("span", {
    className: "subtle mono",
    style: {
      fontSize: 11
    }
  }, "\u2014")), React.createElement("td", {
    className: "mono num hide-mobile",
    style: {
      fontSize: 12
    }
  }, h.cpu != null ? React.createElement(React.Fragment, null, React.createElement("span", {
    style: {
      color: h.cpu > 60 ? 'var(--warn)' : 'var(--fg-muted)'
    }
  }, h.cpu, "%"), React.createElement("span", {
    className: "muted"
  }, " / "), React.createElement("span", {
    className: "muted"
  }, h.mem, "%")) : React.createElement("span", {
    className: "subtle",
    style: {
      fontSize: 11
    }
  }, "\u2014")), React.createElement("td", {
    className: "muted mono hide-mobile",
    style: {
      fontSize: 12
    }
  }, h.lastSync), React.createElement("td", null, React.createElement("div", {
    className: "actions-cell"
  }, React.createElement("button", {
    className: "action-btn icon primary",
    onClick: () => openNewSession(h.id),
    "data-tip": "New session on this host",
    "aria-label": `New session on ${h.id}`
  }, React.createElement(IconPlus, {
    size: 14
  })), React.createElement("button", {
    className: `action-btn icon ${syncing === h.id ? 'busy' : ''}`,
    onClick: () => sync(h),
    disabled: !!syncing,
    "data-tip": "Sync this host now",
    "aria-label": `Sync ${h.id}`
  }, React.createElement(IconRefresh, {
    size: 14
  })), React.createElement("button", {
    className: "action-btn icon",
    onClick: () => setEditing(h),
    "data-tip": "Edit host",
    "aria-label": `Edit ${h.id}`
  }, React.createElement(IconEdit, {
    size: 14
  })), React.createElement("button", {
    className: "action-btn icon danger",
    onClick: () => remove(h),
    "data-tip": "Remove host",
    "aria-label": `Remove ${h.id}`
  }, React.createElement(IconClose, {
    size: 14
  }))))))))), editing && React.createElement(HostModal, {
    host: editing === 'new' ? null : editing,
    onClose: () => setEditing(null)
  }));
};
const HostModal = ({
  host,
  onClose
}) => {
  const cfg = host && host._raw.config || {};
  const [name, setName] = React.useState(cfg.name || '');
  const [address, setAddress] = React.useState(cfg.address || '');
  const [port, setPort] = React.useState(cfg.port || 22);
  const [user, setUser] = React.useState(cfg.user || '');
  const [busy, setBusy] = React.useState(false);
  const [err, setErr] = React.useState('');
  const submit = async e => {
    e.preventDefault();
    setErr('');
    setBusy(true);
    try {
      if (host) await updateHost(host.id, {
        address,
        port: Number(port) || 22,
        user
      });else await addHost({
        name: name || undefined,
        address,
        port: Number(port) || 22,
        user: user || undefined
      });
      onClose();
    } catch (ex) {
      setErr(ex.message || 'failed');
    } finally {
      setBusy(false);
    }
  };
  return React.createElement("div", {
    className: "modal-backdrop",
    onClick: onClose
  }, React.createElement("div", {
    className: "modal",
    onClick: e => e.stopPropagation()
  }, React.createElement("div", {
    className: "modal-head"
  }, React.createElement("div", {
    style: {
      display: 'flex',
      justifyContent: 'space-between',
      alignItems: 'center',
      gap: 12
    }
  }, React.createElement("div", null, React.createElement("h3", null, host ? 'Edit host' : 'Add host'), React.createElement("p", null, host ? 'Change how ssh-to-go connects to this host.' : 'Register a target host for tmux sessions.')), React.createElement("button", {
    className: "icon-btn",
    onClick: onClose
  }, React.createElement(IconClose, {
    size: 15
  })))), React.createElement("form", {
    onSubmit: submit
  }, React.createElement("div", {
    className: "modal-body"
  }, React.createElement("div", {
    className: "field"
  }, React.createElement("label", null, "Address (host or IP)"), React.createElement("input", {
    className: "input mono",
    value: address,
    onChange: e => setAddress(e.target.value),
    placeholder: "host.example.com",
    required: true,
    autoFocus: true
  })), React.createElement("div", {
    className: "field"
  }, React.createElement("label", null, "Port"), React.createElement("input", {
    className: "input mono",
    type: "number",
    value: port,
    onChange: e => setPort(e.target.value)
  })), React.createElement("div", {
    className: "field"
  }, React.createElement("label", null, "User"), React.createElement("input", {
    className: "input mono",
    value: user,
    onChange: e => setUser(e.target.value),
    placeholder: "leave empty to use default",
    required: !!host
  })), React.createElement("div", {
    className: "field"
  }, React.createElement("label", null, "Name"), React.createElement("input", {
    className: "input mono",
    value: name,
    onChange: e => setName(e.target.value),
    placeholder: "defaults to address",
    disabled: !!host
  })), err && React.createElement("div", {
    style: {
      color: 'var(--err)',
      fontSize: 12.5
    }
  }, err)), React.createElement("div", {
    className: "modal-foot"
  }, React.createElement(Button, {
    variant: "ghost",
    onClick: onClose
  }, "Cancel"), React.createElement(Button, {
    variant: "primary",
    type: "submit",
    disabled: busy
  }, busy ? 'Saving…' : host ? 'Save' : 'Add host')))));
};
Object.assign(window, {
  Hosts,
  HostModal
});