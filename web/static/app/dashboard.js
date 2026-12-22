const Dashboard = ({
  store,
  setView,
  openSession,
  openNewSession
}) => {
  const HOSTS = store.hosts;
  const SESSIONS = store.sessions;
  const KEYPAIRS = store.keypairs;
  const openCount = SESSIONS.filter(s => s.status !== 'offloaded').length;
  const offloadedCount = SESSIONS.length - openCount;
  const workingCount = SESSIONS.filter(s => s.state === 'working').length;
  const waitingCount = SESSIONS.filter(s => s.state === 'waiting').length;
  const onlineCount = HOSTS.filter(h => h.status === 'online').length;
  const offlineCount = HOSTS.length - onlineCount;
  const attached = SESSIONS.filter(s => s.clients > 0).length;
  const totalHostLoad = HOSTS.length ? HOSTS.reduce((sum, h) => sum.map((v, i) => v + (h.load[i] || 0)), Array(20).fill(0)).map(v => v / HOSTS.length) : Array(20).fill(0);
  return React.createElement("div", null, React.createElement("div", {
    className: "page-head"
  }, React.createElement("div", {
    className: "page-title-block"
  }, React.createElement("h1", null, "Dashboard"), React.createElement("p", null, onlineCount, " of ", HOSTS.length, " hosts online \xB7 ", openCount, " sessions open \xB7 ", waitingCount, " waiting \xB7 ", attached, " with clients attached")), React.createElement("div", {
    className: "page-actions"
  }, React.createElement(Button, {
    variant: "secondary",
    size: "sm",
    icon: IconRefresh,
    onClick: () => store.refresh()
  }, "Refresh"), React.createElement(Button, {
    variant: "primary",
    size: "sm",
    icon: IconPlus,
    onClick: openNewSession
  }, "New session"))), React.createElement("div", {
    className: "stats-grid"
  }, React.createElement(StatCard, {
    label: "Hosts",
    value: HOSTS.length,
    sub: React.createElement(React.Fragment, null, React.createElement("span", {
      className: `dot ${offlineCount ? 'err' : 'ok'}`,
      style: {
        width: 6,
        height: 6,
        boxShadow: 'none',
        display: 'inline-block',
        marginRight: 5
      }
    }), offlineCount ? `${offlineCount} offline` : 'All online'),
    delta: null,
    spark: React.createElement(Sparkline, {
      data: totalHostLoad,
      width: 70,
      height: 20
    })
  }), React.createElement(StatCard, {
    label: "Open sessions",
    value: React.createElement(React.Fragment, null, openCount, React.createElement("span", {
      style: {
        fontSize: 14,
        color: 'var(--fg-subtle)',
        fontWeight: 500,
        marginLeft: 6
      }
    }, "of ", SESSIONS.length)),
    sub: React.createElement("span", null, workingCount, " working \xB7 ", waitingCount, " waiting", offloadedCount > 0 && React.createElement(React.Fragment, null, " \xB7 ", offloadedCount, " offloaded")),
    delta: null
  }), React.createElement(StatCard, {
    label: "Attached clients",
    value: React.createElement(React.Fragment, null, SESSIONS.reduce((n, s) => n + s.clients, 0), React.createElement("span", {
      style: {
        fontSize: 14,
        color: 'var(--fg-subtle)',
        fontWeight: 500,
        marginLeft: 6
      }
    }, "across ", attached)),
    sub: React.createElement("span", null, "browser tabs, apps and terminals"),
    delta: null
  }), React.createElement(StatCard, {
    label: "SSH keypairs",
    value: KEYPAIRS.length,
    sub: (() => {
      const def = KEYPAIRS.find(k => k.isDefault) || KEYPAIRS[0];
      return React.createElement("span", {
        className: "mono",
        style: {
          fontSize: 11.5
        }
      }, def ? `default: ${def.name} · ${def.type}` : 'no keypairs yet');
    })(),
    delta: null,
    icon: React.createElement(IconKey, {
      size: 13
    })
  })), React.createElement("div", {
    className: "grid-2"
  }, React.createElement("div", {
    className: "panel"
  }, React.createElement("div", {
    className: "panel-head"
  }, React.createElement("div", {
    className: "row gap-3"
  }, React.createElement("h2", null, "Recent sessions"), React.createElement("div", {
    className: "seg"
  }, React.createElement("button", {
    className: "seg-btn active",
    onClick: () => setView('sessions', 'all')
  }, "All ", React.createElement("span", {
    className: "count"
  }, SESSIONS.length)), React.createElement("button", {
    className: "seg-btn",
    onClick: () => setView('sessions', 'open')
  }, "Open ", React.createElement("span", {
    className: "count"
  }, openCount)), React.createElement("button", {
    className: "seg-btn",
    onClick: () => setView('sessions', 'waiting')
  }, "Waiting ", React.createElement("span", {
    className: "count"
  }, waitingCount)), React.createElement("button", {
    className: "seg-btn",
    onClick: () => setView('sessions', 'working')
  }, "Working ", React.createElement("span", {
    className: "count"
  }, workingCount)), React.createElement("button", {
    className: "seg-btn",
    onClick: () => setView('sessions', 'attached')
  }, "Attached ", React.createElement("span", {
    className: "count"
  }, attached)))), React.createElement("button", {
    className: "btn btn-ghost btn-sm",
    onClick: () => setView('sessions')
  }, "View all ", React.createElement(IconArrowRight, {
    size: 12
  }))), React.createElement("div", {
    className: "tbl-scroll",
    style: {
      maxHeight: 640,
      overflowY: 'auto'
    }
  }, React.createElement("table", {
    className: "tbl tbl-fixed"
  }, React.createElement("thead", null, React.createElement("tr", null, React.createElement("th", {
    style: {
      width: '30%'
    }
  }, "Session"), React.createElement("th", {
    className: "col-h3"
  }, "Host"), React.createElement("th", {
    className: "col-act"
  }, "Activity"), React.createElement("th", {
    className: "col-h2"
  }, "Clients"), React.createElement("th", {
    className: "col-h4"
  }, "Up"), React.createElement("th", {
    style: {
      textAlign: 'right'
    }
  }, "Actions"))), React.createElement("tbody", null, SESSIONS.slice().sort((a, b) => {
    if (a.status === 'offloaded' !== (b.status === 'offloaded')) {
      return a.status === 'offloaded' ? 1 : -1;
    }
    if (a.starred !== b.starred) return a.starred ? -1 : 1;
    const aRecent = Math.max(a.activityMs || 0, a.lastAccessedMs || 0);
    const bRecent = Math.max(b.activityMs || 0, b.lastAccessedMs || 0);
    if (bRecent !== aRecent) return bRecent - aRecent;
    return b.createdMs - a.createdMs;
  }).slice(0, 20).map(s => React.createElement(SessionRow, {
    key: `${s.hostName}:${s.id}`,
    session: s,
    onOpen: () => openSession(s)
  })))))), React.createElement("div", {
    style: {
      display: 'flex',
      flexDirection: 'column',
      gap: 16
    }
  }, React.createElement("div", {
    className: "panel"
  }, React.createElement("div", {
    className: "panel-head"
  }, React.createElement("h2", null, "Host load"), React.createElement("span", {
    className: "muted",
    style: {
      fontSize: 11.5,
      fontFamily: 'var(--font-mono)'
    }
  }, "cpu \xB7 mem")), React.createElement("div", {
    className: "host-mini-grid"
  }, HOSTS.map(h => React.createElement("div", {
    key: h.id,
    className: "host-mini"
  }, React.createElement("div", {
    className: "host-mini-head"
  }, React.createElement(StatusDot, {
    status: h.status === 'online' ? 'active' : 'offline'
  }), React.createElement("span", {
    className: "host-mini-name truncate"
  }, h.fqdn)), React.createElement("div", {
    className: "host-bar-row"
  }, React.createElement(HostBar, {
    label: "CPU",
    value: h.cpu
  }), React.createElement(HostBar, {
    label: "MEM",
    value: h.mem
  })))))), store.settings.show_pub_key && React.createElement(PubKeyPanel, {
    keypair: store.settings.default_keypair
  }))));
};
const HostBar = ({
  label,
  value
}) => {
  const has = value != null && !isNaN(value);
  const pct = has ? Math.max(0, Math.min(100, Number(value))) : 0;
  const color = !has ? 'transparent' : pct < 60 ? 'var(--ok)' : pct < 85 ? 'var(--warn)' : 'var(--err)';
  return React.createElement("div", {
    className: "host-bar"
  }, React.createElement("div", {
    className: "host-bar-track"
  }, React.createElement("div", {
    className: "host-bar-fill",
    style: {
      height: pct + '%',
      background: color
    }
  })), React.createElement("div", {
    className: "host-bar-label"
  }, label), React.createElement("div", {
    className: "host-bar-value mono",
    style: {
      color: has ? 'var(--fg)' : 'var(--fg-faint)'
    }
  }, has ? `${Math.round(pct)}%` : '—'));
};
const PubKeyPanel = ({
  keypair
}) => {
  const [key, setKey] = React.useState(null);
  const [err, setErr] = React.useState('');
  const [copied, setCopied] = React.useState(false);
  React.useEffect(() => {
    let live = true;
    setErr('');
    fetch('/api/pubkey').then(async r => {
      if (!r.ok) throw new Error(await r.text());
      return r.json();
    }).then(k => {
      if (live) setKey(k);
    }).catch(e => {
      if (live) setErr(e.message);
    });
    return () => {
      live = false;
    };
  }, [keypair]);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(key.public_key);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    } catch (e) {
      alert('copy failed: ' + e.message);
    }
  };
  return React.createElement("div", {
    className: "panel"
  }, React.createElement("div", {
    className: "panel-head"
  }, React.createElement("h2", null, "Public key"), key && React.createElement(Button, {
    variant: "secondary",
    size: "sm",
    icon: IconCopy,
    onClick: copy
  }, copied ? 'Copied' : 'Copy')), React.createElement("div", {
    className: "panel-body mono",
    style: {
      fontSize: 11.5,
      wordBreak: 'break-all',
      color: 'var(--fg-muted)'
    }
  }, err || (key ? key.public_key : 'Loading…')));
};
const StatCard = ({
  label,
  value,
  sub,
  delta,
  spark,
  icon
}) => React.createElement("div", {
  className: "stat"
}, React.createElement("div", {
  className: "stat-label"
}, icon, label), React.createElement("div", {
  className: "stat-value"
}, React.createElement("span", null, value), delta && React.createElement("span", {
  className: `stat-delta ${delta.dir}`
}, delta.val)), React.createElement("div", {
  className: "stat-sub"
}, sub), spark && React.createElement("div", {
  className: "stat-spark"
}, spark));
const MissingSessionsPanel = ({
  missing
}) => {
  const [busy, setBusy] = React.useState({});
  const action = async (fn, m, label) => {
    const key = `${m.hostName}:${m.name}`;
    setBusy(b => ({
      ...b,
      [key]: label
    }));
    try {
      await fn(m.hostName, m.name);
    } catch (err) {
      alert(`${label} failed: ${err.message}`);
    } finally {
      setBusy(b => {
        const n = {
          ...b
        };
        delete n[key];
        return n;
      });
    }
  };
  return React.createElement("div", {
    className: "panel",
    style: {
      marginBottom: 16,
      borderColor: 'var(--warn, #c89b3c)'
    }
  }, React.createElement("div", {
    className: "panel-head"
  }, React.createElement("div", {
    className: "row gap-3"
  }, React.createElement("h2", {
    style: {
      color: 'var(--warn, #c89b3c)'
    }
  }, "Resumable sessions"), React.createElement("span", {
    className: "muted",
    style: {
      fontSize: 12
    }
  }, "tracked but not running \u2014 either you offloaded them or the host rebooted")), React.createElement("span", {
    className: "muted mono",
    style: {
      fontSize: 12
    }
  }, missing.length)), React.createElement("table", {
    className: "tbl"
  }, React.createElement("thead", null, React.createElement("tr", null, React.createElement("th", {
    style: {
      width: '24%'
    }
  }, "Session"), React.createElement("th", null, "Host"), React.createElement("th", {
    className: "hide-mobile"
  }, "Resumes as"), React.createElement("th", {
    style: {
      textAlign: 'right'
    }
  }, "Actions"))), React.createElement("tbody", null, missing.map(m => {
    const key = `${m.hostName}:${m.name}`;
    const b = busy[key];
    return React.createElement("tr", {
      key: key
    }, React.createElement("td", null, React.createElement("span", {
      className: "mono"
    }, m.name), m.autoOffloaded && React.createElement(Pill, {
      variant: "muted"
    }, "slept")), React.createElement("td", {
      className: "muted mono",
      style: {
        fontSize: 12.5
      }
    }, m.host), React.createElement("td", {
      className: "mono muted hide-mobile",
      style: {
        fontSize: 12
      }
    }, m.workingDir || '—', m.command ? ` · ${m.command}` : ''), React.createElement("td", null, React.createElement("div", {
      className: "actions-cell"
    }, React.createElement("button", {
      className: "action-btn primary",
      disabled: !!b,
      onClick: () => action(recreateSession, m, 'recreate')
    }, b === 'recreate' ? '…' : 'Recreate'), React.createElement("button", {
      className: "action-btn",
      disabled: !!b,
      onClick: () => action(forgetSession, m, 'forget')
    }, b === 'forget' ? '…' : 'Forget'))));
  }))));
};
const SessionRow = ({
  session: s,
  onOpen
}) => {
  const [starred, toggleStar] = useSessionFlag(s, s.starred, 'starred');
  const [recreating, setRecreating] = React.useState(false);
  const [busy, setBusy] = React.useState(null);
  const onHandoff = async e => {
    e.stopPropagation();
    try {
      const cmd = await getHandoff(s.hostName, s.id);
      await navigator.clipboard.writeText(cmd);
    } catch (err) {
      alert('handoff failed: ' + err.message);
    }
  };
  const onKill = async e => {
    e.stopPropagation();
    if (busy) return;
    if (!confirm(`End session "${s.id}"? This forgets it entirely.`)) return;
    setBusy('ending');
    try {
      await killSession(s.hostName, s.id);
    } catch (err) {
      alert('end failed: ' + err.message);
    } finally {
      setBusy(null);
    }
  };
  const onOffload = async e => {
    e.stopPropagation();
    if (busy) return;
    if (!confirm(`Offload session "${s.id}"? The tmux session is killed but ssh-to-go keeps the working directory so you can resume it from the table below.`)) return;
    setBusy('offloading');
    try {
      await offloadSession(s.hostName, s.id);
    } catch (err) {
      alert('offload failed: ' + err.message);
    } finally {
      setBusy(null);
    }
  };
  const onPickIcon = e => {
    e.stopPropagation();
    if (!window.showIconPicker) return;
    window.showIconPicker(e.currentTarget, s.iconKind || 'terminal', (iconName, colorName) => {
      setSessionIconPatch(s.hostName, s.id, {
        icon: iconName,
        color: colorName
      });
    }, s.iconColor || 'default');
  };
  const onRename = async e => {
    e.stopPropagation();
    const next = prompt(`Rename session "${s.id}" to:`, s.id);
    if (!next || next === s.id) return;
    try {
      await renameSession(s.hostName, s.id, next);
    } catch (err) {
      alert('rename failed: ' + err.message);
    }
  };
  const onRecreate = async e => {
    e.stopPropagation();
    if (recreating) return;
    setRecreating(true);
    try {
      await recreateSession(s.hostName, s.id);
      openTerminal(s.hostName, s.id);
    } catch (err) {
      alert('recreate failed: ' + err.message);
    } finally {
      setRecreating(false);
    }
  };
  const onForget = async e => {
    e.stopPropagation();
    if (!confirm(`Forget session "${s.id}"? ssh-to-go drops the saved working directory; it can't be resumed afterwards.`)) return;
    try {
      await forgetSession(s.hostName, s.id);
    } catch (err) {
      alert('forget failed: ' + err.message);
    }
  };
  const offloaded = s.status === 'offloaded';
  return React.createElement("tr", {
    style: offloaded ? {
      opacity: 0.65
    } : null
  }, React.createElement("td", null, React.createElement("div", {
    className: "cell-session"
  }, React.createElement("button", {
    className: "sess-icon-btn",
    onClick: onPickIcon,
    title: "Change icon"
  }, React.createElement(SessIcon, {
    kind: s.iconKind,
    color: s.iconColor
  })), offloaded ? React.createElement("span", {
    className: "mono name",
    onClick: onRecreate,
    style: {
      cursor: 'pointer'
    }
  }, s.id) : React.createElement("a", {
    className: "mono name",
    href: terminalURL(s.hostName, s.id),
    target: "_blank",
    rel: "noopener"
  }, s.id), !offloaded && React.createElement("button", {
    className: "rename-btn",
    onClick: onRename,
    "data-tip": "Rename this session",
    "aria-label": "Rename session"
  }, React.createElement(IconEdit, {
    size: 12
  })), offloaded && React.createElement(Pill, {
    variant: "muted"
  }, s.autoOffloaded ? 'slept' : 'offloaded')), offloaded && React.createElement(OffloadedNote, {
    session: s
  })), React.createElement("td", {
    className: "muted mono col-h3",
    style: {
      fontSize: 12.5
    }
  }, s.host), React.createElement("td", {
    className: "col-act"
  }, offloaded ? React.createElement("span", {
    className: "muted",
    style: {
      fontSize: 12
    }
  }, "\u2014") : React.createElement(ActivityCell, {
    session: s
  })), React.createElement("td", {
    className: "col-h2"
  }, offloaded ? React.createElement("span", {
    className: "muted",
    style: {
      fontSize: 12
    }
  }, "\u2014") : React.createElement(ClientCount, {
    count: s.clients
  })), React.createElement("td", {
    className: "muted num col-h4"
  }, s.uptime), React.createElement("td", null, React.createElement("div", {
    className: "actions-cell"
  }, offloaded ? React.createElement(React.Fragment, null, React.createElement(StarButton, {
    starred: starred,
    onClick: toggleStar,
    disabled: recreating
  }), React.createElement("button", {
    className: "action-btn primary",
    onClick: onRecreate,
    disabled: recreating,
    title: "Bring the tmux session back at its saved working directory and open it in a new tab"
  }, recreating ? 'Recreating…' : 'Recreate'), React.createElement("button", {
    className: "action-btn icon danger",
    onClick: onForget,
    disabled: recreating,
    "data-tip": "Forget it: drop the saved working directory",
    "aria-label": "Forget session"
  }, React.createElement(IconClose, {
    size: 14
  }))) : React.createElement(React.Fragment, null, React.createElement(StarButton, {
    starred: starred,
    onClick: toggleStar,
    disabled: !!busy
  }), React.createElement("button", {
    className: "action-btn icon",
    onClick: onHandoff,
    disabled: !!busy,
    "data-tip": "Copy the SSH command to attach from your own terminal",
    "aria-label": "Copy SSH command"
  }, React.createElement(IconCopy, {
    size: 14
  })), React.createElement(KeepAwakeButton, {
    session: s,
    disabled: !!busy
  }), React.createElement("button", {
    className: `action-btn icon ${busy === 'offloading' ? 'busy' : ''}`,
    onClick: onOffload,
    disabled: !!busy,
    "data-tip": "Offload: stop it now, resume later in the same directory",
    "aria-label": "Offload session"
  }, React.createElement(IconMoon, {
    size: 14
  })), React.createElement("button", {
    className: `action-btn icon danger ${busy === 'ending' ? 'busy' : ''}`,
    onClick: onKill,
    disabled: !!busy,
    "data-tip": "Kill the session and stop tracking it",
    "aria-label": "Kill session"
  }, React.createElement(IconClose, {
    size: 14
  }))))));
};
Object.assign(window, {
  Dashboard,
  StatCard,
  SessionRow,
  HostBar,
  MissingSessionsPanel
});
