// File drop: files dropped anywhere on the terminal page are saved in the
// directory the session is in, and their path is pasted at the cursor for
// the program there. Server side: internal/api/files.go.
//
// The target (pane, directory, program) is read when the files are dropped
// and stays fixed for the batch. The path is inserted without asking only
// into an agent or a shell; for anything else, or when the user went on
// typing during a long upload, the file is saved and Insert is a button.
window.initFileDrop = function (opts) {
    const MAX_BYTES = 1 << 30;
    // Uploads longer than this don't interrupt someone who is typing.
    const QUICK_MS = 3000;

    const style = document.createElement("style");
    style.textContent = `
        #drop-overlay { position: fixed; inset: 0; z-index: 900; display: none; align-items: center; justify-content: center;
            pointer-events: none; background: rgba(18,18,36,0.72); box-shadow: inset 0 0 0 3px #7c83ff; }
        #drop-overlay div { background: #1e1e38; border: 1px solid #3a3a5a; border-radius: 8px; padding: 14px 22px;
            font: 15px sans-serif; color: #e0e0e8; max-width: calc(100vw - 64px); overflow-wrap: anywhere; text-align: center; }
        #uploads { position: fixed; right: 16px; bottom: 72px; z-index: 950; display: flex; flex-direction: column; gap: 8px;
            width: 340px; max-width: calc(100vw - 32px); font: 13px sans-serif; color: #e0e0e8; }
        .upload { position: relative; overflow: hidden; background: #1e1e38; border: 1px solid #3a3a5a; border-radius: 8px;
            padding: 10px 12px; box-shadow: 0 4px 16px rgba(0,0,0,0.4); }
        .upload.failed { border-color: #a04848; }
        .upload-name { font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
        .upload-note { color: #a8a8bc; margin-top: 2px; overflow-wrap: anywhere; }
        .upload-actions { display: flex; gap: 8px; margin-top: 8px; }
        .upload-actions:empty { display: none; }
        .upload-actions button { background: #2a2a4a; color: #e0e0e8; border: 1px solid #444; border-radius: 4px; padding: 5px 12px;
            font: inherit; cursor: pointer; }
        .upload-actions button:hover { background: #3a3a5a; }
        .upload-actions button.primary { background: #4a50c8; border-color: #4a50c8; color: #fff; }
        .upload-bar { position: absolute; left: 0; bottom: 0; height: 3px; width: 100%; background: #7c83ff;
            transform-origin: left; transform: scaleX(0); }
        @media (pointer: coarse) { .upload-actions button { padding: 10px 16px; } }`;
    document.head.appendChild(style);

    const overlay = document.createElement("div");
    overlay.id = "drop-overlay";
    const overlayText = overlay.appendChild(document.createElement("div"));
    document.body.appendChild(overlay);
    const list = document.createElement("div");
    list.id = "uploads";
    list.setAttribute("aria-live", "polite");
    document.body.appendChild(list);

    const base = function () {
        return "/api/hosts/" + encodeURIComponent(opts.host) + "/sessions/" + encodeURIComponent(opts.session());
    };

    // The server answers in plain text; a proxy in between answers in HTML.
    function errorText(status, body) {
        if (status === 413) return "too large for the server or a proxy in front of it";
        body = (body || "").trim();
        return body && body[0] !== "<" && body.length < 300 ? body : "server error " + status;
    }

    async function getTarget() {
        const res = await fetch(base() + "/drop-target");
        if (!res.ok) throw new Error(errorText(res.status, await res.text()));
        return res.json();
    }

    function shortDir(dir) {
        return dir.length > 60 ? "…" + dir.slice(-58) : dir;
    }

    let lastTyped = 0;
    opts.term.onData(function (data) {
        // Mouse and focus reports come this way too, and aren't typing.
        if (!/^\x1b\[(M|<|I$|O$)/.test(data)) lastTyped = Date.now();
    });

    // One card per file.
    function card(name) {
        const el = document.createElement("div");
        el.className = "upload";
        const title = el.appendChild(document.createElement("div"));
        title.className = "upload-name";
        title.textContent = title.title = name;
        const note = el.appendChild(document.createElement("div"));
        note.className = "upload-note";
        const actions = el.appendChild(document.createElement("div"));
        actions.className = "upload-actions";
        const bar = el.appendChild(document.createElement("div"));
        bar.className = "upload-bar";
        list.appendChild(el);
        const c = {
            name: function (text) { title.textContent = title.title = text; },
            note: function (text) { note.textContent = text; },
            progress: function (part) { bar.style.transform = "scaleX(" + part + ")"; },
            buttons: function (defs) {
                actions.replaceChildren.apply(actions, defs.map(function (d) {
                    const b = document.createElement("button");
                    b.textContent = d[0];
                    if (d[2]) b.className = "primary";
                    // Keep the focus, and a phone's keyboard, as they are.
                    b.addEventListener("mousedown", function (e) { e.preventDefault(); });
                    b.addEventListener("click", d[1]);
                    return b;
                }));
            },
            close: function (ms) { setTimeout(function () { el.remove(); }, ms || 0); },
            fail: function (text) {
                el.classList.add("failed");
                c.progress(0);
                c.note(text);
                c.buttons([["Close", function () { c.close(); }]]);
            },
        };
        return c;
    }

    function upload(file, dir, c) {
        return new Promise(function (resolve, reject) {
            // XMLHttpRequest, because fetch can't report upload progress.
            const xhr = new XMLHttpRequest();
            xhr.open("POST", base() + "/files?dir=" + encodeURIComponent(dir) + "&name=" + encodeURIComponent(file.name));
            xhr.setRequestHeader("Content-Type", "application/octet-stream");
            xhr.upload.onprogress = function (e) {
                if (!e.lengthComputable) return;
                c.progress(e.loaded / e.total);
                c.note(e.loaded < e.total ? "Uploading " + Math.floor(e.loaded / e.total * 100) + "%" : "Saving…");
            };
            xhr.onload = function () {
                if (xhr.status !== 200) return reject(new Error(errorText(xhr.status, xhr.responseText)));
                try { resolve(JSON.parse(xhr.responseText)); } catch (_) { reject(new Error("unexpected answer from the server")); }
            };
            // Also what a folder looks like where the browser can't tell.
            xhr.onerror = function () { reject(new Error("the upload was interrupted")); };
            xhr.onabort = function () { reject(new Error("cancelled")); };
            c.note("Uploading…");
            c.buttons([["Cancel", function () { xhr.abort(); }]]);
            xhr.send(file);
        });
    }

    async function insert(target, name, onlyIfUnchanged) {
        const res = await fetch(base() + "/insert-path", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ pane: target.pane, dir: target.cwd, name: name, command: onlyIfUnchanged ? target.command : "" }),
        });
        if (!res.ok) throw new Error(errorText(res.status, await res.text()));
    }

    function offer(c, target, saved, why) {
        c.note("Saved in " + shortDir(target.cwd) + (why ? " · " + why : ""));
        c.buttons([
            ["Insert path", async function () {
                try {
                    await insert(target, saved.name, false);
                    c.close();
                    opts.term.focus();
                } catch (e) { offer(c, target, saved, e.message); }
            }, true],
            ["Copy path", function () {
                opts.copy(saved.path).then(function () { c.close(); }, function () { c.note(saved.path); });
            }],
            ["Close", function () { c.close(); }],
        ]);
    }

    async function sendOne(file, target, c, since) {
        if (file.size > MAX_BYTES) return c.fail("Too large: the limit is 1 GB");
        const started = Date.now();
        let saved;
        try {
            saved = await upload(file, target.cwd, c);
        } catch (e) {
            if (e.message === "cancelled") return c.close();
            return c.fail("Not uploaded: " + e.message);
        }
        c.progress(0);
        c.name(saved.name);
        if (!target.takes_paths) return offer(c, target, saved, target.command + " is running");
        if (lastTyped > since && Date.now() - started > QUICK_MS) return offer(c, target, saved, "you were typing");
        try {
            await insert(target, saved.name, true);
            c.note("Saved in " + shortDir(target.cwd));
            c.buttons([]);
            c.close(3000);
        } catch (e) {
            offer(c, target, saved, e.message);
        }
    }

    // Batches queue up: paths arrive in the order the files were given.
    let queue = Promise.resolve();
    function send(files) {
        files = Array.from(files);
        if (!files.length) return;
        const since = Date.now();
        const cards = files.map(function (f) { const c = card(f.name); c.note("Waiting…"); return c; });
        const target = getTarget();
        target.catch(function () {}); // reported below, once it's this batch's turn
        queue = queue.then(async function () {
            let t;
            try { t = await target; } catch (e) {
                cards.forEach(function (c) { c.fail("Not uploaded: " + e.message); });
                return;
            }
            for (let i = 0; i < files.length; i++) await sendOne(files[i], t, cards[i], since);
        });
    }

    // Handled for the whole window: a file dropped next to the terminal
    // would otherwise replace this page.
    const hasFiles = function (e) { return e.dataTransfer && Array.from(e.dataTransfer.types).includes("Files"); };
    let shown = false;
    function hide() { shown = false; overlay.style.display = "none"; }
    window.addEventListener("dragenter", function (e) {
        if (!hasFiles(e)) return;
        e.preventDefault();
        if (shown) return;
        shown = true;
        overlayText.textContent = "Drop to add to this session";
        overlay.style.display = "flex";
        getTarget().then(function (t) { overlayText.textContent = "Drop to add to " + shortDir(t.cwd); }, function () {});
    });
    window.addEventListener("dragover", function (e) {
        if (!hasFiles(e)) return;
        e.preventDefault();
        e.dataTransfer.dropEffect = "copy";
    });
    window.addEventListener("dragleave", function (e) { if (!e.relatedTarget) hide(); });
    window.addEventListener("drop", function (e) {
        if (!hasFiles(e)) return;
        e.preventDefault();
        hide();
        const files = [], folders = [];
        Array.from(e.dataTransfer.items || []).forEach(function (it) {
            if (it.kind !== "file") return;
            const entry = it.webkitGetAsEntry && it.webkitGetAsEntry();
            const f = it.getAsFile();
            if (entry && entry.isDirectory) folders.push(entry.name);
            else if (f) files.push(f);
        });
        folders.forEach(function (name) { card(name).fail("Folders can't be uploaded yet. Drop a zip or the files inside."); });
        send(files);
        opts.term.focus();
    });

    const picker = document.createElement("input");
    picker.type = "file";
    picker.multiple = true;
    picker.style.display = "none";
    picker.addEventListener("change", function () { send(picker.files); picker.value = ""; });
    document.body.appendChild(picker);

    return { send: send, pick: function () { picker.click(); } };
};
