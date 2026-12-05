/* TechNova AI chat UI. Backend, speech input and history storage are injected, so the same code runs on the
   Spring Boot app and in the claude.ai preview.
   api:  { chat(text,{history,mode,voice,live,verify,signal}), image(prompt,mode,style,ratio), quiz(subject), + hub calls }
   stt:  { supported, listen({lang,onPartial,onEnd(text,err)}) -> {stop(),abort()} }
   opts: { photo, hub, save, greet }   convStore: { list(), get(id), save({id,title,mode,messages}), del(id) } (optional) */
function startTechNova(api, stt, opts, convStore) {
  "use strict";
  const $ = (id) => document.getElementById(id);
  const icon = (n) => `<svg class="i" aria-hidden="true"><use href="#i-${n}"/></svg>`;
  const esc = (s) => String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;").replace(/'/g, "&#39;");
  const store = {
    get(k, d) { try { const v = localStorage.getItem(k); return v ? JSON.parse(v) : d; } catch (e) { return d; } },
    set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch (e) { /* storage unavailable */ } },
  };

  /* ---------- history storage (default: this browser) ---------- */
  function localConvStore() {
    const K = "tn_convs";
    const all = () => { const v = store.get(K, []); return Array.isArray(v) ? v : []; };
    return {
      async list() { return all().map((c) => ({ id: c.id, title: c.title, mode: c.mode, updatedAt: c.updatedAt })).sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)).slice(0, 30); },
      async get(id) { return all().find((c) => c.id === id) || null; },
      async save(c) {
        const list = all(); const id = c.id || "c" + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
        const rec = { id, title: c.title, mode: c.mode, updatedAt: new Date().toISOString(), messages: c.messages };
        const i = list.findIndex((x) => x.id === id); if (i >= 0) list[i] = rec; else list.unshift(rec);
        store.set(K, list.slice(0, 30)); return { id };
      },
      async del(id) { store.set(K, all().filter((c) => c.id !== id)); },
    };
  }
  const conv = convStore || localConvStore();

  const MODES = {
    chat: { title: "Chat", sub: "Ask anything", ph: "How can I help you today?", pills: [
      { t: "Explain how UPI works" }, { t: opts.hub ? "What is the USD to INR rate right now?" : "What is a P/E ratio?" },
      { t: "Draw a realistic photo of a rainy street at dusk" }, { t: "Quiz me on Java collections" }] },
    think: { title: "Think", sub: "Solved twice, then cross-checked by a reviewer", ph: "Describe a problem to solve carefully…", pills: [
      { t: "A shop gives 15% off, then a further 10% off the reduced price. What is the total discount?" },
      { t: "Find two numbers in an array that add up to a target. What is the best algorithm and why?" },
      { t: "Is 2027 a prime number? Show the reasoning." }, { t: "Plan a monthly budget for a 60,000 rupee salary" }] },
    build: { title: "Build", sub: "Architecture plus complete, runnable files", ph: "Describe what to build…", pills: [
      { t: "Build a Spring Boot REST API for a library system with tests" }, { t: "Create a to-do web app with HTML, CSS and JavaScript" },
      { t: "Design a PostgreSQL schema for an online clothing store" }, { t: "Write a Java LRU cache with unit tests" }] },
    create: { title: "Create", sub: "Realistic images and polished writing", ph: "Describe what to create…", pills: [
      { t: "A realistic photo of a rainy street at dusk", k: "image" }, { t: "A cinematic portrait of a robot barista in a small cafe", k: "image" },
      { t: "Write a cover letter for a junior Java developer role", k: "write" }, { t: "Write a LinkedIn post announcing my first full-stack project", k: "write" }] },
  };
  const savedMode = store.get("tn_mode", "chat");
  const S = {
    chat: [], convId: null, mode: MODES[savedMode] ? savedMode : "chat", createKind: "image", ratio: store.get("tn_ratio", "square"),
    files: [], pendingFiles: null, busy: false, ctl: null, rid: 0, th: null, pending: false, stream: null, hubRows: null, hubAt: 0,
    live: store.get("tn_live", "auto"), verify: store.get("tn_verify", false), style: store.get("tn_style", "realistic"),
    vlang: store.get("tn_vlang", "en-IN"), vrate: store.get("tn_vrate", 1),
  };
  const savedTheme = store.get("tn_theme", null);
  if (savedTheme) document.documentElement.dataset.theme = savedTheme;

  const col = $("col"), input = $("in"), main = $("main");
  const toBottom = () => { main.scrollTop = main.scrollHeight; };
  const plain = () => S.chat.filter((m) => !m.type && m.content).map((m) => ({ role: m.role, content: m.content, fileIds: (m.files || []).map((f) => f.id).filter(Boolean) }));
  const fmtTime = (iso) => new Date(iso).toLocaleString([], { hour: "numeric", minute: "2-digit", day: "numeric", month: "short" });
  const safeHost = (url) => { try { const u = new URL(url); return /^https?:$/.test(u.protocol) ? u.hostname.replace(/^www\./, "") : null; } catch (e) { return null; } };

  /* ---------- markdown: escape first, then a safe subset ---------- */
  function inline(s) {
    return s.replace(/\*\*(.+?)\*\*/g, "<strong>$1</strong>").replace(/`([^`]+)`/g, "<code>$1</code>")
      .replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
  }
  const cells = (l) => l.trim().replace(/^\||\|$/g, "").split("|").map((c) => c.trim());
  function prose(t) {
    if (!t.trim()) return "";
    const lines = esc(t).split("\n"); let out = "", list = "", i = 0;
    const close = () => { if (list) { out += `</${list}>`; list = ""; } };
    while (i < lines.length) {
      const l = lines[i], tl = l.trim();
      if (tl.startsWith("|") && lines[i + 1] && lines[i + 1].trim().startsWith("|") && cells(lines[i + 1]).every((c) => /^:?-{2,}:?$/.test(c))) {
        close(); const head = cells(l); let j = i + 2; let rows = "";
        while (j < lines.length && lines[j].trim().startsWith("|")) { rows += "<tr>" + cells(lines[j]).map((c) => `<td>${inline(c)}</td>`).join("") + "</tr>"; j++; }
        out += `<div class="tw"><table><thead><tr>${head.map((c) => `<th>${inline(c)}</th>`).join("")}</tr></thead><tbody>${rows}</tbody></table></div>`; i = j; continue;
      }
      const u = tl.match(/^[-*]\s+(.*)/), o = tl.match(/^\d+[.)]\s+(.*)/), h = tl.match(/^#{1,4}\s+(.*)/);
      if (u || o) { const k = u ? "ul" : "ol"; if (list !== k) { close(); out += `<${k}>`; list = k; } out += `<li>${inline((u || o)[1])}</li>`; }
      else { close(); if (h) out += `<p><strong>${inline(h[1])}</strong></p>`; else if (tl) out += `<p>${inline(l)}</p>`; }
      i++;
    }
    close(); return out;
  }
  function codeBlock(info, body) {
    const parts = info.trim().split(/\s+/); const lang = parts[0] || "";
    let file = parts.slice(1).join(" ").replace(/^(path|title|file)=/i, "").replace(/^["']|["']$/g, "");
    if (!file && /[\/.]/.test(lang) && !/^[a-z+#]+$/i.test(lang)) file = lang;
    if (!/^[\w.\-\/ ]{1,120}$/.test(file) || file.includes("..") || file.startsWith("/")) file = "";
    return `<div class="code" data-file="${esc(file)}"><div class="codehead"><span class="fname">${esc(file || lang || "code")}</span><span class="cact"><button type="button" data-c>Copy</button>${file && opts.save ? '<button type="button" data-s>Save</button>' : ""}</span></div><pre><code>${esc(body.replace(/\n$/, ""))}</code></pre></div>`;
  }
  function md(t) {
    let out = "", last = 0, m; const re = /```([^\n`]*)\n([\s\S]*?)```/g;
    while ((m = re.exec(t))) { out += prose(t.slice(last, m.index)) + codeBlock(m[1], m[2]); last = m.index + m[0].length; }
    return out + prose(t.slice(last));
  }

  /* ---------- zip (store method) for downloading a built project ---------- */
  const CRC = (() => { const t = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? (c >>> 1) ^ 0xEDB88320 : c >>> 1; t[n] = c >>> 0; } return t; })();
  const crc32 = (b) => { let c = 0xFFFFFFFF; for (let i = 0; i < b.length; i++) c = CRC[(c ^ b[i]) & 0xFF] ^ (c >>> 8); return (c ^ 0xFFFFFFFF) >>> 0; };
  function makeZip(files) {
    const enc = new TextEncoder(), parts = [], central = []; let offset = 0;
    const u16 = (v) => [v & 255, (v >>> 8) & 255], u32 = (v) => [v & 255, (v >>> 8) & 255, (v >>> 16) & 255, (v >>> 24) & 255];
    files.forEach((f) => {
      const name = enc.encode(f.name), data = enc.encode(f.content), crc = crc32(data);
      const local = new Uint8Array([...u32(0x04034b50), ...u16(20), ...u16(0x0800), ...u16(0), ...u16(0), ...u16(0x21), ...u32(crc), ...u32(data.length), ...u32(data.length), ...u16(name.length), ...u16(0)]);
      parts.push(local, name, data);
      central.push(new Uint8Array([...u32(0x02014b50), ...u16(20), ...u16(20), ...u16(0x0800), ...u16(0), ...u16(0), ...u16(0x21), ...u32(crc), ...u32(data.length), ...u32(data.length), ...u16(name.length), ...u16(0), ...u16(0), ...u16(0), ...u16(0), ...u32(0), ...u32(offset)]), name);
      offset += local.length + name.length + data.length;
    });
    const cd = central.reduce((n, p) => n + p.length, 0);
    const end = new Uint8Array([...u32(0x06054b50), ...u16(0), ...u16(0), ...u16(files.length), ...u16(files.length), ...u32(cd), ...u32(offset), ...u16(0)]);
    return new Blob([...parts, ...central, end], { type: "application/zip" });
  }
  function saveBlob(name, blob) { const a = document.createElement("a"); a.href = URL.createObjectURL(blob); a.download = name; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 4000); }
  function wireCode(root, body) {
    const blocks = [...root.querySelectorAll(".code")];
    blocks.forEach((bl) => {
      const text = () => bl.querySelector("code").textContent, copy = bl.querySelector("[data-c]"), sv = bl.querySelector("[data-s]");
      copy.onclick = () => { navigator.clipboard?.writeText(text()); copy.textContent = "Copied"; setTimeout(() => (copy.textContent = "Copy"), 1200); };
      if (sv) sv.onclick = () => saveBlob(bl.dataset.file.split("/").pop(), new Blob([text()], { type: "text/plain" }));
    });
    const files = blocks.filter((b) => b.dataset.file).map((b) => ({ name: b.dataset.file, content: b.querySelector("code").textContent }));
    if (opts.save && files.length >= 2) {
      const z = document.createElement("button"); z.className = "zip"; z.textContent = `Download project (${files.length} files, .zip)`;
      z.onclick = () => saveBlob("technova-project.zip", makeZip(files)); body.appendChild(z);
    }
  }

  /* ---------- message rendering ---------- */
  function ensureChat() { if (!S.chat.length && col.querySelector(".home")) col.innerHTML = ""; }
  const SAFE_THUMB = /^data:image\/jpeg;base64,[A-Za-z0-9+/=]+$/;
  function fileChip(f, cls) {
    const c = document.createElement("span"); c.className = cls;
    const ico = document.createElement("span"); ico.className = "fico";
    if (f.thumb && SAFE_THUMB.test(f.thumb)) { const im = document.createElement("img"); im.src = f.thumb; im.alt = ""; ico.appendChild(im); } else ico.innerHTML = icon("file");
    const n = document.createElement("span"); n.className = "n"; n.textContent = f.name; c.appendChild(ico); c.appendChild(n); return c;
  }
  function addUser(text, files) {
    const w = document.createElement("div"); w.className = "msg u"; w.innerHTML = '<div class="bub"></div>'; const b = w.firstChild;
    if (files && files.length) { const g = document.createElement("div"); g.className = "ufiles"; files.forEach((f) => g.appendChild(fileChip(f, "ufile"))); b.appendChild(g); }
    const p = document.createElement("p"); p.innerHTML = esc(text).replace(/\n/g, "<br>"); b.appendChild(p); col.appendChild(w); toBottom();
  }
  function shell() {
    const w = document.createElement("div"); w.className = "msg a";
    w.innerHTML = `<div class="av">${icon("logo")}</div><div class="body"></div>`; col.appendChild(w);
    return { wrap: w, body: w.querySelector(".body") };
  }
  const WORKING = { think: "Solving twice, then cross-checking…", build: "Designing and writing the project…", create: "Writing…" };
  function typing(label) {
    const s = shell(); s.body.innerHTML = '<div class="bub"><span class="dots"><span></span><span></span><span></span></span><span class="working"></span></div>';
    s.body.querySelector(".working").textContent = label || ""; toBottom(); return s.wrap;
  }
  function showError(msg) { const d = document.createElement("div"); d.className = "err"; d.textContent = msg; col.appendChild(d); toBottom(); }
  function addAssistant(item) { const { body } = shell(); fillAssistant(body, item, null); }
  // Fills an assistant message with its text, tags, actions and follow-up chips. "existing" is a bubble already filled by streaming.
  function fillAssistant(body, item, existing) {
    const b = existing || document.createElement("div"); b.className = "bub"; b.innerHTML = md(item.content); if (!existing) body.appendChild(b); wireCode(b, body);
    const tags = [];
    if (item.note) tags.push(item.note);
    if (item.dataUsed && item.dataAsOf) tags.push(`TechNova data store, updated ${fmtTime(item.dataAsOf)}`);
    if (item.live && item.asOf) tags.push(`Live web, as of ${fmtTime(item.asOf)}${item.cached ? " (saved result)" : ""}`);
    const links = (item.sources || []).filter((x) => safeHost(x.url));
    if (tags.length || links.length) {
      const m = document.createElement("div"); m.className = "meta";
      tags.forEach((t) => { const tag = document.createElement("span"); tag.className = "tag"; tag.textContent = t; m.appendChild(tag); });
      if (links.length) {
        const d = document.createElement("span"); d.className = "src";
        links.slice(0, 5).forEach((x) => { const a = document.createElement("a"); a.href = x.url; a.target = "_blank"; a.rel = "noopener noreferrer"; a.textContent = safeHost(x.url); a.title = x.title || x.url; d.appendChild(a); });
        m.appendChild(d);
      }
      body.appendChild(m);
    }
    const a = document.createElement("div"); a.className = "acts";
    a.innerHTML = `<button data-k="c">${icon("copy")}<span>Copy</span></button><button data-k="s">${icon("sound")}<span>Listen</span></button>`;
    a.querySelector('[data-k="c"]').onclick = (e) => { const s2 = e.currentTarget.querySelector("span"); navigator.clipboard?.writeText(item.content); s2.textContent = "Copied"; setTimeout(() => (s2.textContent = "Copy"), 1200); };
    a.querySelector('[data-k="s"]').onclick = () => speakPlain(item.content);
    const isLast = S.chat[S.chat.length - 1] === item;
    if (isLast && item.q && S.chat[S.chat.length - 2] && S.chat[S.chat.length - 2].role === "user") {
      const rt = document.createElement("button"); rt.innerHTML = `${icon("retry")}<span>Retry</span>`;
      rt.onclick = () => { if (S.busy) return; const um = S.chat[S.chat.length - 2]; S.chat.splice(S.chat.length - 2, 2); S.files = (um.files || []).map((f) => ({ ...f, status: "ready" })); renderTray(); render(); send(item.q); };
      a.appendChild(rt);
    }
    if (opts.hub && item.q) {
      [[1, "Helpful answer"], [-1, "Not helpful"]].forEach(([val, label]) => {
        const bt = document.createElement("button"); bt.className = "fb"; bt.title = label; bt.setAttribute("aria-label", label); bt.innerHTML = icon("up");
        bt.onclick = async () => {
          try { await api.feedback({ question: item.q, rating: val, live: !!item.live }); } catch (e) { return; }
          a.querySelectorAll(".fb").forEach((x) => x.remove());
          const t = document.createElement("span"); t.className = "thanks"; t.textContent = "Thanks for the feedback"; a.appendChild(t);
        };
        a.appendChild(bt);
      });
    }
    body.appendChild(a);
    if (isLast && item.followups && item.followups.length) {
      const f = document.createElement("div"); f.className = "fups";
      item.followups.forEach((t) => { const bt = document.createElement("button"); bt.className = "fup"; bt.textContent = t; bt.onclick = () => send(t); f.appendChild(bt); });
      body.appendChild(f);
    }
    toBottom();
  }
  // The model ends chat answers with a "Follow-ups:" line; turn it into tappable suggestions.
  function splitFollowups(t) {
    const m = t.match(/\n+\s*(?:\*\*)?Follow-?ups?:?(?:\*\*)?:?\s*([^\n]+)\s*$/i);
    if (!m) return { text: t, followups: [] };
    const list = m[1].split("|").map((x) => x.replace(/^[\s\-•*"“]+|[\s"”]+$/g, "")).filter((x) => x.length > 3 && x.length < 120).slice(0, 3);
    return { text: t.slice(0, m.index).trimEnd(), followups: list };
  }

  /* ---------- home screen ---------- */
  const GREETINGS = ["Good morning", "Good afternoon", "Good evening"];
  const nf = new Intl.NumberFormat("en-IN", { maximumFractionDigits: 2 });
  const fmtVal = (u, v) => (u === "₹" ? "₹" + nf.format(v) : u === "°C" ? v.toFixed(1) + "°C" : u === "%" ? Math.round(v) + "%" : nf.format(v) + " " + u);
  function spark(vals) {
    if (!vals || vals.length < 2) return "";
    const min = Math.min(...vals), max = Math.max(...vals), span = max - min || 1;
    const pts = vals.map((v, i) => `${((i / (vals.length - 1)) * 100).toFixed(1)},${(26 - ((v - min) / span) * 24).toFixed(1)}`).join(" ");
    return `<svg class="sp" viewBox="0 0 100 28" preserveAspectRatio="none" aria-hidden="true"><polyline fill="none" stroke="currentColor" stroke-width="1.6" vector-effect="non-scaling-stroke" points="${pts}"/></svg>`;
  }
  async function loadHub() {
    const strip = $("strip"); if (!strip) return;
    $("briefBtn").onclick = async () => {
      const out = $("briefOut"); out.innerHTML = '<div class="dots" style="padding:12px 0"><span></span><span></span><span></span></div>';
      try {
        const j = await api.briefing(); out.innerHTML = "";
        const d = document.createElement("div"); d.className = "brief"; d.innerHTML = `<div class="bub">${md(j.text)}</div>`;
        if (j.asOf) { const sm = document.createElement("small"); sm.textContent = `Based on data stored by TechNova, from ${fmtTime(j.asOf)}`; d.appendChild(sm); }
        out.appendChild(d);
      } catch (e) { out.innerHTML = ""; const er = document.createElement("div"); er.className = "err"; er.textContent = e.message || "Could not load the briefing."; out.appendChild(er); }
    };
    try {
      const rows = await api.summary(); S.hubRows = rows; S.hubAt = Date.now(); if (!$("strip")) return;
      if (!rows.length) { strip.innerHTML = '<p class="hint" style="margin:0">Live data is loading. Check back in a minute.</p>'; return; }
      strip.innerHTML = "";
      rows.forEach((r) => {
        const b = document.createElement("button"); b.className = "mcard";
        const arrow = r.changePct > 0 ? "▲" : r.changePct < 0 ? "▼" : "•";
        b.innerHTML = '<span class="ml"></span><span class="mv"></span><span class="mc"></span>' + spark(r.spark);
        b.querySelector(".ml").textContent = r.label; b.querySelector(".mv").textContent = fmtVal(r.unit, r.value);
        b.querySelector(".mc").textContent = `${arrow} ${Math.abs(r.changePct).toFixed(2)}% in 24h`;
        b.title = `Updated ${fmtTime(r.ts)}`; b.setAttribute("aria-label", `${r.label} ${fmtVal(r.unit, r.value)}, ${arrow} ${Math.abs(r.changePct).toFixed(2)} percent in 24 hours`);
        b.onclick = () => send(r.unit === "₹" ? `Why is ${r.label} moving today?` : `What is the ${r.label.toLowerCase()} right now, and what does it mean?`);
        strip.appendChild(b);
      });
    } catch (e) { strip.innerHTML = ""; }
  }
  function home() {
    const h = new Date().getHours(), g = GREETINGS[h < 12 ? 0 : h < 17 ? 1 : 2], M = MODES[S.mode];
    const hub = opts.hub && S.mode === "chat" ? '<div class="hub"><div class="strip" id="strip"></div><button class="briefbtn" id="briefBtn">Today’s briefing</button><div id="briefOut"></div></div>' : "";
    col.innerHTML = `<div class="home"><div class="big">${icon("logo")}</div><h1>${S.mode === "chat" ? g : M.title}</h1><p>${S.mode === "chat" ? "How can I help you today?" : esc(M.sub)}</p>${hub}<div class="pills"></div></div>`;
    M.pills.forEach((p) => {
      const b = document.createElement("button"); b.className = "pill"; b.textContent = p.t;
      b.onclick = () => { if (p.k) { S.createKind = p.k; paintCreate(); } send(p.t); }; col.querySelector(".pills").appendChild(b);
    });
    if (opts.hub && S.mode === "chat") loadHub();
  }
  function render() {
    col.innerHTML = "";
    if (!S.chat.length) { home(); return; }
    S.chat.forEach((m) => (m.type === "image" ? imageCard(m) : m.role === "user" ? addUser(m.content, m.files) : addAssistant(m)));
    toBottom();
  }

  /* ---------- modes, sidebar, history ---------- */
  function paintCreate() {
    document.querySelectorAll("#createBar [data-k]").forEach((b) => b.classList.toggle("on", b.dataset.k === S.createKind));
    document.querySelectorAll("#createBar [data-r]").forEach((b) => { b.classList.toggle("on", b.dataset.r === S.ratio); b.hidden = S.createKind !== "image"; });
    $("createBar").querySelector(".sep").hidden = S.createKind !== "image";
    if (S.mode === "create") input.placeholder = S.createKind === "image" ? "Describe the image you want…" : "What should I write?";
  }
  function setMode(m, rerender) {
    S.mode = m; store.set("tn_mode", m);
    document.querySelectorAll(".mode").forEach((b) => b.classList.toggle("on", b.dataset.mode === m));
    $("ptitle").textContent = MODES[m].title; $("psub").textContent = MODES[m].sub; input.placeholder = MODES[m].ph;
    $("createBar").hidden = m !== "create"; paintCreate();
    if (rerender && !S.chat.length) render();
  }
  document.querySelectorAll(".mode").forEach((b) => (b.onclick = () => { setMode(b.dataset.mode, true); closeNav(); input.focus(); }));
  document.querySelectorAll("#createBar [data-k]").forEach((b) => (b.onclick = () => { S.createKind = b.dataset.k; paintCreate(); }));
  document.querySelectorAll("#createBar [data-r]").forEach((b) => (b.onclick = () => { S.ratio = b.dataset.r; store.set("tn_ratio", S.ratio); paintCreate(); }));
  const openNav = () => document.body.classList.add("navopen"), closeNav = () => document.body.classList.remove("navopen");
  $("menuBtn").onclick = openNav; $("closeSide").onclick = closeNav; $("navScrim").onclick = closeNav;

  let saveTimer = null, saving = false, dirty = false;
  const save = () => { clearTimeout(saveTimer); saveTimer = setTimeout(doPersist, 400); };
  async function doPersist() {
    if (!S.chat.length) return;
    if (saving) { dirty = true; return; }
    saving = true;
    try {
      const first = S.chat.find((m) => m.role === "user"), title = (first ? first.content : "New chat").slice(0, 60);
      const msgs = S.chat.slice(-60).filter((m) => !(m.type === "image" && !m.url && !m.svg));
      const r = await conv.save({ id: S.convId, title, mode: S.mode, messages: msgs });
      if (r && r.id) S.convId = r.id; loadRecent();
    } catch (e) { /* history is best-effort */ }
    finally { saving = false; if (dirty) { dirty = false; doPersist(); } }
  }
  async function loadRecent() {
    const box = $("recent"); let list = [];
    try { list = await conv.list(); } catch (e) { return; }
    box.innerHTML = ""; if (!list.length) { box.innerHTML = '<div class="rnone">No chats yet</div>'; return; }
    list.forEach((c) => {
      const row = document.createElement("div"); row.className = "rc" + (c.id === S.convId ? " on" : "");
      const t = document.createElement("button"); t.className = "rt"; t.textContent = c.title || "Chat"; t.onclick = () => openConv(c.id);
      const d = document.createElement("button"); d.className = "rd"; d.setAttribute("aria-label", "Delete chat"); d.innerHTML = icon("trash");
      d.onclick = async (e) => {
        e.stopPropagation(); if (!confirm("Delete this chat?")) return;
        try { await conv.del(c.id); } catch (er) { /* ignore */ }
        if (S.convId === c.id) { S.chat = []; S.convId = null; render(); } loadRecent();
      };
      row.appendChild(t); row.appendChild(d); box.appendChild(row);
    });
  }
  async function openConv(id) {
    if (S.busy) stopGen(true);
    try { const c = await conv.get(id); if (!c) return; S.chat = Array.isArray(c.messages) ? c.messages : []; S.convId = c.id; setMode(MODES[c.mode] ? c.mode : "chat", false); render(); loadRecent(); closeNav(); }
    catch (e) { showError("Could not open that chat."); }
  }
  $("newBtn").onclick = () => { if (S.busy) stopGen(true); S.files = []; S.chat = []; S.convId = null; render(); loadRecent(); closeNav(); input.focus(); };
  $("themeBtn").onclick = () => {
    const cur = document.documentElement.dataset.theme || (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light");
    const next = cur === "dark" ? "light" : "dark"; document.documentElement.dataset.theme = next; store.set("tn_theme", next);
  };

  /* ---------- composer and menu ---------- */
  function updateSend() {
    const b = $("send"); b.innerHTML = icon(S.busy ? "stop" : "send"); b.setAttribute("aria-label", S.busy ? "Stop generating" : "Send message");
    b.disabled = !S.busy && (S.files.some((f) => f.status === "uploading") || (!input.value.trim() && !S.files.some((f) => f.status === "ready")));
  }
  const autosize = () => { input.style.height = "auto"; input.style.height = Math.min(input.scrollHeight, 200) + "px"; };
  input.addEventListener("input", () => { autosize(); updateSend(); });
  input.addEventListener("keydown", (e) => { if (e.key === "Enter" && !e.shiftKey && !e.isComposing) { e.preventDefault(); send(); } });
  const setBusy = (b) => { S.busy = b; updateSend(); };
  function stopGen(hard) {
    if (!hard && S.stream && S.stream.acc.trim() && S.ctl) { S.stream.stopped = true; try { S.ctl.abort(); } catch (e) { /* ignore */ } return; } // keep what was written so far
    S.rid++; try { S.ctl?.abort(); } catch (e) { /* ignore */ }
    S.stream = null;
    S.th?.remove(); S.th = null; S.ctl = null;
    if (S.pending) { S.chat.pop(); S.pending = false; if (S.pendingFiles) { S.files = S.pendingFiles; S.pendingFiles = null; renderTray(); } }
    setBusy(false);
  }
  $("send").onclick = () => { if (S.busy) stopGen(); else send(); };
  $("voiceBtn").onclick = () => voiceOpen(); $("voiceTop").onclick = () => voiceOpen();

  const menu = $("menu");
  const LIVE_LABEL = { auto: "Live web search: Auto", on: "Live web search: On", off: "Live web search: Off" };
  const STYLE_ORDER = ["realistic", "cinematic", "illustration", "3d", "anime", "sketch", "logo"];
  const cap = (t) => (t === "3d" ? "3D" : t[0].toUpperCase() + t.slice(1));
  if (!opts.hub) document.querySelectorAll("[data-hub]").forEach((b) => (b.hidden = true));
  const paintMenu = () => {
    if (!opts.hub) return;
    $("liveTxt").textContent = LIVE_LABEL[S.live]; $("verifyTxt").textContent = `Double-check answers: ${S.verify ? "On" : "Off"}`; $("styleTxt").textContent = `Image style: ${cap(S.style)}`;
  };
  const closeMenu = () => { menu.hidden = true; $("plus").setAttribute("aria-expanded", "false"); };
  $("plus").onclick = (e) => { e.stopPropagation(); menu.hidden = !menu.hidden; $("plus").setAttribute("aria-expanded", String(!menu.hidden)); };
  document.addEventListener("click", (e) => { if (!menu.hidden && !menu.contains(e.target)) closeMenu(); });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") { closeMenu(); closeNav(); }
    else if (e.key === "/" && !/^(TEXTAREA|INPUT|SELECT)$/.test((document.activeElement && document.activeElement.tagName) || "")) { e.preventDefault(); input.focus(); }
  });
  document.querySelectorAll("[data-a]").forEach((b) => (b.onclick = () => {
    const a = b.dataset.a;
    if (a === "live") { S.live = { auto: "on", on: "off", off: "auto" }[S.live]; store.set("tn_live", S.live); }
    else if (a === "verify") { S.verify = !S.verify; store.set("tn_verify", S.verify); }
    else if (a === "imgstyle") { S.style = STYLE_ORDER[(STYLE_ORDER.indexOf(S.style) + 1) % STYLE_ORDER.length]; store.set("tn_style", S.style); }
    else if (a === "quality") { closeMenu(); closeNav(); showQuality(); return; }
    else { closeMenu(); setMode("chat", false); input.value = a === "image" ? "Draw " : "Quiz me on "; input.focus(); autosize(); updateSend(); return; }
    paintMenu();
  }));

  /* ---------- attachments (images, PDF, DOCX, text and code) ---------- */
  const MAX_FILES = 4, MAX_BYTES = 10 * 1024 * 1024;
  const TEXT_EXT = /\.(txt|md|markdown|csv|tsv|json|xml|html?|css|jsx?|tsx?|java|py|c|cpp|h|cs|go|rs|rb|php|sql|ya?ml|toml|ini|log|sh|kt|swift|r)$/i;
  const fmtSize = (n) => (n >= 1048576 ? (n / 1048576).toFixed(1) + " MB" : Math.max(1, Math.round(n / 1024)) + " KB");
  const fileKind = (f) => (/^image\/(png|jpe?g|gif|webp)$/.test(f.type) || /\.(png|jpe?g|gif|webp)$/i.test(f.name) ? "image" : f.type === "application/pdf" || /\.pdf$/i.test(f.name) ? "pdf" : /\.docx$/i.test(f.name) || TEXT_EXT.test(f.name) ? "text" : null);
  // Photos are resized in the browser (max 1600 px, JPEG): faster upload, cheaper analysis, and well under the 5 MB image limit.
  async function prepImage(file) {
    const bmp = await createImageBitmap(file);
    const k = Math.min(1, 1600 / Math.max(bmp.width, bmp.height)), w = Math.max(1, Math.round(bmp.width * k)), h = Math.max(1, Math.round(bmp.height * k));
    const draw = (cw, ch) => { const cv = document.createElement("canvas"); cv.width = cw; cv.height = ch; const c = cv.getContext("2d"); c.fillStyle = "#fff"; c.fillRect(0, 0, cw, ch); c.drawImage(bmp, 0, 0, cw, ch); return cv; };
    const blob = await new Promise((res) => draw(w, h).toBlob(res, "image/jpeg", 0.86));
    const tk = Math.min(1, 96 / Math.max(w, h));
    const thumb = draw(Math.max(1, Math.round(w * tk)), Math.max(1, Math.round(h * tk))).toDataURL("image/jpeg", 0.6);
    if (bmp.close) bmp.close();
    return { blob, thumb, name: file.name.replace(/\.[^.]+$/, "") + ".jpg" };
  }
  async function addFiles(list) {
    if (!opts.attach) return;
    for (const file of Array.from(list)) {
      if (S.files.length >= MAX_FILES) { showError(`You can attach up to ${MAX_FILES} files per message.`); break; }
      const kind = fileKind(file);
      if (!kind) { showError(`${file.name}: unsupported type. Use images, PDF, DOCX or text files.`); continue; }
      if (file.size > MAX_BYTES) { showError(`${file.name} is larger than 10 MB.`); continue; }
      const entry = { name: file.name, kind, size: file.size, status: "uploading", thumb: "" };
      S.files.push(entry); renderTray(); updateSend();
      try {
        let upload = file;
        if (kind === "image") { const p = await prepImage(file); upload = new File([p.blob], p.name, { type: "image/jpeg" }); entry.thumb = p.thumb; entry.name = p.name; entry.size = p.blob.size; renderTray(); }
        const info = await api.upload(upload);
        Object.assign(entry, { id: info.id, kind: info.kind, mime: info.mime, size: info.size, name: info.name, status: "ready" });
      } catch (e) { entry.status = "error"; entry.err = e.message || "Upload failed"; }
      renderTray(); updateSend();
    }
  }
  function renderTray() {
    const t = $("tray"); t.innerHTML = ""; t.hidden = !S.files.length;
    S.files.forEach((f) => {
      const c = document.createElement("div"); c.className = "fchip " + f.status;
      const ico = document.createElement("span"); ico.className = "fico";
      if (f.thumb && SAFE_THUMB.test(f.thumb)) { const im = document.createElement("img"); im.src = f.thumb; im.alt = ""; ico.appendChild(im); } else ico.innerHTML = icon("file");
      const meta = document.createElement("span"); meta.className = "fmeta";
      const n = document.createElement("b"); n.textContent = f.name; const sm = document.createElement("small");
      sm.textContent = f.status === "uploading" ? "Uploading…" : f.status === "error" ? f.err || "Failed" : fmtSize(f.size);
      meta.appendChild(n); meta.appendChild(sm);
      const x = document.createElement("button"); x.className = "fx"; x.setAttribute("aria-label", "Remove " + f.name); x.innerHTML = icon("x"); x.onclick = () => removeFile(f);
      c.appendChild(ico); c.appendChild(meta); c.appendChild(x); t.appendChild(c);
    });
  }
  function removeFile(f) {
    S.files = S.files.filter((x) => x !== f); if (f.id && api.deleteFile) api.deleteFile(f.id).catch(() => {});
    renderTray(); updateSend();
  }
  $("attach").hidden = !opts.attach;
  if (opts.attach) {
    let depth = 0; const hasFiles = (e) => e.dataTransfer && Array.from(e.dataTransfer.types || []).includes("Files");
    document.addEventListener("dragenter", (e) => { if (hasFiles(e)) { depth++; $("drop").hidden = false; } });
    document.addEventListener("dragover", (e) => { if (hasFiles(e)) e.preventDefault(); });
    document.addEventListener("dragleave", () => { depth = Math.max(0, depth - 1); if (!depth) $("drop").hidden = true; });
    document.addEventListener("drop", (e) => { depth = 0; $("drop").hidden = true; if (e.dataTransfer && e.dataTransfer.files.length) { e.preventDefault(); addFiles(e.dataTransfer.files); } });
    input.addEventListener("paste", (e) => { const fs = Array.from((e.clipboardData && e.clipboardData.files) || []); if (fs.length) { e.preventDefault(); addFiles(fs); } });
    $("attach").onclick = () => $("fileIn").click();
    $("fileIn").onchange = (e) => { addFiles(e.target.files); e.target.value = ""; };
  }

  /* ---------- sending ---------- */
  const IMG_RE = /^\s*(please\s+|can you\s+|could you\s+)*(draw|paint|sketch|generate|create|make|imagine|design|show me)\s+(me\s+)?((an?|the)\s+)?(image|picture|photo|illustration|logo|poster|wallpaper|painting|drawing|art|artwork)\b|^\s*(draw|paint|sketch|imagine)\s+/i;
  const IMG_STRIP = /^\s*(please\s+|can you\s+|could you\s+)*(draw|paint|sketch|generate|create|make|imagine|design|show me)\s+(me\s+)?((an?|the)\s+)?(image|picture|photo|illustration|logo|poster|wallpaper|painting|drawing|art|artwork)?\s*(of|for|showing)?\s*/i;
  const ALERT_RE = /^\s*(alert|notify|remind)\s+me\b/i;
  const QUIZ_RE = /^\s*(?:please\s+)?(?:quiz\s+me|test\s+me|give\s+me\s+a\s+quiz)(?:\s+(?:on|about))?\s*(.*)$/i;
  const imagePrompt = (t) => t.replace(IMG_STRIP, "").trim() || t;
  const liveFlag = () => ({ auto: undefined, on: true, off: false })[S.live];

  async function send(raw) {
    let text = (raw ?? input.value).trim();
    const ready = S.files.filter((f) => f.status === "ready");
    if ((!text && !ready.length) || S.busy || S.files.some((f) => f.status === "uploading")) return;
    const attached = ready.map((f) => ({ id: f.id, name: f.name, kind: f.kind, mime: f.mime, size: f.size, thumb: f.thumb || "" }));
    if (!text) text = attached.every((f) => f.kind === "image") ? "Describe this image." : "Summarize the attached file.";
    S.pendingFiles = ready; S.files = []; renderTray();
    input.value = ""; autosize(); updateSend();
    const mode = S.mode;
    if (!attached.length) {
      if (opts.hub && mode === "chat" && ALERT_RE.test(text)) { S.pendingFiles = null; runAlert(text); return; }
      if (mode === "create" && S.createKind === "image") { S.pendingFiles = null; makeImage(text); return; }
      if (mode !== "build" && IMG_RE.test(text)) { S.pendingFiles = null; makeImage(imagePrompt(text)); return; }
      const q = text.match(QUIZ_RE); if (q && mode !== "build") { S.pendingFiles = null; startQuiz(q[1].trim() || "general knowledge", text); return; }
    }
    ensureChat(); addUser(text, attached);
    const history = plain().slice(-12); S.chat.push({ role: "user", content: text, files: attached }); S.pending = true;
    const rid = ++S.rid; setBusy(true); const th = (S.th = typing(WORKING[mode])); const ctl = (S.ctl = new AbortController());
    const st = (S.stream = { acc: "", shell: null, bub: null, stopped: false, raf: 0 });
    const paint = () => {
      if (!st.bub || st.raf) return;
      st.raf = (window.requestAnimationFrame || setTimeout)(() => { st.raf = 0; st.bub.innerHTML = md(st.acc.split(/\n+\s*(?:\*\*)?Follow-?ups?/i)[0]); toBottom(); });
    };
    const onDelta = (d) => {
      if (rid !== S.rid) return;
      if (!st.shell) { th.remove(); S.th = null; st.shell = shell(); st.bub = document.createElement("div"); st.bub.className = "bub streaming"; st.shell.body.appendChild(st.bub); }
      st.acc += d; paint();
    };
    const finalize = (meta, note) => {
      const sp = splitFollowups(st.acc);
      const item = { role: "assistant", content: sp.text, followups: sp.followups, sources: [], live: !!meta.live, asOf: meta.asOf || new Date().toISOString(), cached: false, dataUsed: !!meta.dataUsed, dataAsOf: meta.dataAsOf || "", verified: false, note: note || meta.note || "", q: text };
      S.chat.push(item); S.pending = false; S.pendingFiles = null; st.bub.classList.remove("streaming"); fillAssistant(st.shell.body, item, st.bub); save();
    };
    try {
      let meta = null;
      if (api.chatTextStream) meta = await api.chatTextStream(text, { history, mode, live: liveFlag(), verify: S.verify, fileIds: attached.map((f) => f.id), signal: ctl.signal }, onDelta);
      if (rid !== S.rid) return;
      if (meta && !meta.fallback) {
        if (!st.shell) throw new Error("The answer was empty. Please try again.");
        finalize(meta);
      } else {
        const j = await api.chat(text, { history, mode, voice: false, live: liveFlag(), verify: S.verify, fileIds: attached.map((f) => f.id), signal: ctl.signal });
        if (rid !== S.rid) return;
        th.remove(); S.th = null;
        const sp = splitFollowups(j.reply);
        const item = { role: "assistant", content: sp.text, followups: sp.followups, sources: j.sources || [], live: !!j.live, asOf: j.asOf, cached: !!j.cached, dataUsed: !!j.dataUsed, dataAsOf: j.dataAsOf || "", verified: !!j.verified, note: j.note || "", q: text };
        S.chat.push(item); S.pending = false; S.pendingFiles = null; addAssistant(item); save();
      }
    } catch (e) {
      if (rid !== S.rid) return;
      if (st.shell && st.acc.trim()) finalize({}, st.stopped ? "Stopped" : "Interrupted");
      else { th.remove(); S.th = null; S.chat.pop(); S.pending = false; if (S.pendingFiles) { S.files = S.pendingFiles; S.pendingFiles = null; renderTray(); updateSend(); } if (!st.stopped) showError(e.message || "Something went wrong."); }
    } finally { if (rid === S.rid) { S.ctl = null; S.stream = null; setBusy(false); } }
  }

  /* ---------- alerts, quality ---------- */
  async function runAlert(text) {
    ensureChat(); S.chat.push({ role: "user", content: text }); addUser(text);
    try { const j = await api.alert(text); const item = { role: "assistant", content: j.message, sources: [], live: false }; S.chat.push(item); addAssistant(item); save(); }
    catch (e) { S.chat.pop(); showError(e.message || "Could not set the alert."); }
  }
  async function checkAlerts() {
    try {
      const due = await api.alertsDue();
      due.forEach((d) => { ensureChat(); const item = { role: "assistant", content: d.message, sources: [], live: false }; S.chat.push(item); addAssistant(item); });
      if (due.length) save();
    } catch (e) { /* offline or restarting: try again next tick */ }
  }
  async function showQuality() {
    ensureChat();
    try {
      const m = await api.metrics(), bm = m.byMode || {};
      const lines = [m.ratings ? `**${m.helpfulPct}% of rated answers were helpful** (${m.ratings} ratings)${m.liveRatings ? `, ${m.liveHelpfulPct}% for live answers` : ""}.` : "No ratings yet. Use the thumbs under an answer and this figure will start to measure real accuracy.",
        `- Questions answered: ${m.chats} (chat ${bm.chat || 0}, think ${bm.think || 0}, build ${bm.build || 0}, create ${bm.create || 0}), average ${Math.round((m.avgLatencyMs || 0) / 100) / 10}s`,
        `- Stored readings: ${m.dataPoints}, headlines: ${m.headlines}, saved answers: ${m.storedAnswers}`,
        `- Images created: ${m.images} (provider: ${m.imageProvider}), active alerts: ${m.activeAlerts}, chat history stored in: ${m.conversationStore}`];
      addAssistant({ role: "assistant", content: lines.join("\n"), sources: [] });
    } catch (e) { showError(e.message || "Could not load quality stats."); }
  }
  if (opts.hub) { setTimeout(checkAlerts, 4000); setInterval(checkAlerts, 60000); }

  /* ---------- images ---------- */
  const svgUrl = (s) => "data:image/svg+xml;charset=utf-8," + encodeURIComponent(s);
  function imageCard(item, target) {
    const wrap = document.createElement("div"); wrap.className = "imgcard";
    wrap.innerHTML = `<div class="imgbox"><div class="shim">Creating image…</div><img alt=""></div><div class="cap"></div><div class="acts"></div>`;
    const img = wrap.querySelector("img"), shim = wrap.querySelector(".shim"), acts = wrap.querySelector(".acts");
    wrap.querySelector(".cap").textContent = (item.orig || item.prompt) + (item.provider ? ` · ${item.provider}` : ""); wrap.querySelector(".cap").title = item.prompt; img.alt = item.orig || item.prompt;
    img.onload = () => { img.classList.add("ok"); shim.remove(); };
    img.onerror = () => { shim.textContent = "Could not load this image. Try Again or Vector version."; };
    img.src = item.kind === "svg" ? svgUrl(item.svg) : item.url;
    const add = (label, fn) => { const b = document.createElement("button"); b.textContent = label; b.onclick = fn; acts.appendChild(b); };
    if (opts.save) add("Save", async () => {
      try { const blob = item.kind === "svg" ? new Blob([item.svg], { type: "image/svg+xml" }) : await (await fetch(item.url)).blob(); saveBlob("technova-image." + (item.kind === "svg" ? "svg" : "png"), blob); }
      catch (e) { window.open(item.kind === "svg" ? svgUrl(item.svg) : item.url, "_blank", "noopener"); }
    });
    add("Again", () => makeImage(item.orig || item.prompt, item.kind));
    if (opts.photo && item.kind === "photo") add("Vector version", () => makeImage(item.orig || item.prompt, "svg"));
    if (target) { target.appendChild(wrap); return; }
    const s = shell(); s.body.appendChild(wrap); toBottom();
  }
  async function makeImage(prompt, mode, target) {
    mode = mode || (opts.photo ? "photo" : "svg");
    if (!target) { ensureChat(); S.chat.push({ role: "user", content: "Image: " + prompt }); addUser("Image: " + prompt); }
    const th = target ? null : typing("Creating image…");
    try {
      const j = await api.image(prompt, mode, S.style, S.ratio); th?.remove();
      const item = { type: "image", role: "assistant", kind: j.type || mode, prompt: j.prompt || prompt, orig: prompt, url: j.url || "", svg: j.svg || "", provider: j.provider || "" };
      imageCard(item, target);
      if (!target && item.svg.length < 40000) { S.chat.push(item); save(); }
      return true;
    } catch (e) {
      th?.remove(); if (target) target.textContent = e.message; else showError(e.message || "Image failed."); return false;
    }
  }

  /* ---------- quiz (inline in the chat) ---------- */
  async function startQuiz(subject, label) {
    ensureChat(); S.chat.push({ role: "user", content: label }); addUser(label);
    const th = typing("Writing your quiz…");
    try {
      const qs = await api.quiz(subject); th.remove();
      if (!Array.isArray(qs) || !qs.length || !qs.every((x) => x && x.q && Array.isArray(x.options))) throw new Error("Could not build the quiz. Try again.");
      const s = shell(); runQuiz(s.body, qs, subject);
    } catch (e) { th.remove(); S.chat.pop(); showError(e.message || "Could not build the quiz."); }
  }
  function runQuiz(box, qs, subject) {
    let i = 0, score = 0;
    const show = () => {
      if (i >= qs.length) {
        const msg = `Quiz on ${subject}: ${score} of ${qs.length} correct.`;
        box.innerHTML = '<div class="qc"><h4></h4><p class="ex"></p></div>'; box.querySelector("h4").textContent = msg;
        box.querySelector(".ex").textContent = score === qs.length ? "Perfect score." : score >= qs.length / 2 ? "Good work. Review the misses and try again." : "Keep practising. Ask me to explain any topic.";
        S.chat.push({ role: "assistant", content: msg }); save(); toBottom(); return;
      }
      const x = qs[i];
      box.innerHTML = `<div class="qc"><div class="prog">${qs.map((_, k) => `<i class="${k <= i ? "d" : ""}"></i>`).join("")}</div><h4></h4></div>`;
      const c = box.querySelector(".qc"); c.querySelector("h4").textContent = `${i + 1}. ${x.q}`;
      x.options.forEach((o, k) => {
        const b = document.createElement("button"); b.className = "opt"; b.innerHTML = "<span></span>"; b.firstChild.textContent = o;
        b.onclick = () => {
          c.querySelectorAll(".opt").forEach((el, n) => { el.disabled = true; if (n === x.answer) { el.classList.add("ok"); el.insertAdjacentHTML("beforeend", icon("check")); } });
          if (k === x.answer) score++; else { b.classList.add("bad"); b.insertAdjacentHTML("beforeend", icon("x")); }
          const e = document.createElement("p"); e.className = "ex"; e.textContent = x.explain || ""; c.appendChild(e);
          const n = document.createElement("button"); n.className = "cta"; n.textContent = i + 1 < qs.length ? "Next question" : "See result"; n.onclick = () => { i++; show(); }; c.appendChild(n); toBottom();
        };
        c.appendChild(b);
      });
      toBottom();
    };
    show();
  }

  /* ---------- voice assistant ---------- */
  const v = { on: false, state: "idle", lastPartial: 0, waitMs: 0, mark: null, tok: 0, gen: 0, speakId: 0, noSpeech: 0, session: null, utter: null };
  $("vlang").value = S.vlang; $("vrate").value = S.vrate;
  $("vlang").onchange = (e) => { S.vlang = e.target.value; store.set("tn_vlang", S.vlang); };
  $("vrate").oninput = (e) => { S.vrate = +e.target.value; store.set("tn_vrate", S.vrate); };
  const LABEL = { idle: "Tap the orb to talk", listening: "Listening… speak now", thinking: "Thinking…", speaking: "Speaking. Tap to interrupt" };
  const vSet = (s, t) => { v.state = s; $("orb").dataset.s = s; $("eq").dataset.s = s; $("vstat").textContent = t || LABEL[s]; };
  const synth = () => window.speechSynthesis;

  // Chrome can drop speech when speak() directly follows cancel() and can lose onend, so: short delay + watchdogs.
  function say(text, done) {
    if (!synth()) { done && done(); return; }
    const id = ++v.speakId; let fin = false, started = false, wd, mx;
    const end = () => { if (fin || id !== v.speakId) return; fin = true; clearTimeout(wd); clearTimeout(mx); done && done(); };
    const u = new SpeechSynthesisUtterance(text.replace(/[`*#_>]/g, "")); v.utter = u; u.lang = S.vlang; u.rate = S.vrate;
    // On-device voices start instantly; network voices add a noticeable delay before the first word.
    const vs = synth().getVoices(), base = S.vlang.slice(0, 2);
    const pick = vs.find((x) => x.lang === S.vlang && x.localService) || vs.find((x) => x.lang.startsWith(base) && x.localService) || vs.find((x) => x.lang === S.vlang) || vs.find((x) => x.lang.startsWith(base));
    if (pick) u.voice = pick;
    u.onstart = () => { started = true; clearTimeout(wd); if (v.mark) { const f = v.mark; v.mark = null; f(); } }; u.onend = u.onerror = end;
    wd = setTimeout(() => { if (!started) { synth().cancel(); end(); } }, 3500);
    mx = setTimeout(end, 9000 + text.length * 90);
    const go = () => { if (id !== v.speakId) return; try { synth().resume(); } catch (e) { /* ignore */ } synth().speak(u); };
    if (synth().speaking || synth().pending) { synth().cancel(); setTimeout(go, 40); } else go(); // Chrome drops speech if speak() directly follows cancel()
  }
  // A very short, quiet tick the moment you stop talking: the assistant feels responsive while the answer is on its way.
  let audioCtx = null;
  function unlockAudio() { try { audioCtx = audioCtx || new (window.AudioContext || window.webkitAudioContext)(); audioCtx.resume(); } catch (e) { /* ignore */ } }
  function tick() {
    try {
      if (!audioCtx) return; const o = audioCtx.createOscillator(), g = audioCtx.createGain();
      o.frequency.value = 880; g.gain.value = 0.035; o.connect(g); g.connect(audioCtx.destination); o.start(); o.stop(audioCtx.currentTime + 0.055);
    } catch (e) { /* ignore */ }
  }
  function speakPlain(t) { v.speakId++; if (synth()) { synth().cancel(); const u = new SpeechSynthesisUtterance(t.replace(/[`*#_>]/g, "")); u.rate = S.vrate; synth().speak(u); } }

  // Questions a phone answers instantly: no network, no waiting. Anything else goes to the model.
  function localAnswer(raw) {
    const s = raw.toLowerCase().replace(/[?.!,]/g, " ").replace(/\s+/g, " ").trim(); let m;
    if (/^(hi|hello|hey|hey nova|hi nova|hello nova|good (morning|afternoon|evening))$/.test(s)) return "Hi! What can I do for you?";
    if (/^(thanks|thank you|thanks nova|thank you nova)$/.test(s)) return "Anytime.";
    if (/^how are you( doing)?( today)?$/.test(s)) return "I am doing well, thanks. What would you like to know?";
    if (/^(who are you|what is your name|what are you)$/.test(s)) return "I am Nova, the TechNova AI assistant.";
    if (/^what can you do$/.test(s)) return "I can answer questions, solve problems, write code, create images, and track rates and weather. Just ask.";
    if (/^(what time is it|what'?s the time|what is the time|tell me the time|current time|time now)( right now| now| please)?$/.test(s)) return "It is " + new Date().toLocaleTimeString([], { hour: "numeric", minute: "2-digit" }) + ".";
    if (/^(what'?s|what is) (the )?(date|day)( today| is it)?$|^what day is it( today)?$|^today'?s date$|^(what'?s|what is) today'?s date$/.test(s)) return "Today is " + new Date().toLocaleDateString([], { weekday: "long", day: "numeric", month: "long", year: "numeric" }) + ".";
    const num = (x) => { const r = Math.round(x * 1e6) / 1e6; return String(r); };
    if ((m = s.match(/^(?:what is |what'?s |calculate |compute )?(\d+(?:\.\d+)?) ?(%|percent) of (\d+(?:\.\d+)?)$/))) return `${m[1]} percent of ${m[3]} is ${num((+m[1] / 100) * +m[3])}.`;
    if ((m = s.match(/^(?:what is |what'?s |calculate |compute )?(-?\d+(?:\.\d+)?) ?(plus|\+|minus|-|times|x|\*|multiplied by|divided by|over|\/) ?(-?\d+(?:\.\d+)?)$/))) {
      const a = +m[1], b = +m[3], op = m[2];
      if (/divided|over|\//.test(op)) return b === 0 ? "I cannot divide by zero." : `${m[1]} divided by ${m[3]} is ${num(a / b)}.`;
      if (/plus|\+/.test(op)) return `${m[1]} plus ${m[3]} is ${num(a + b)}.`;
      if (/minus|^-$/.test(op)) return `${m[1]} minus ${m[3]} is ${num(a - b)}.`;
      return `${m[1]} times ${m[3]} is ${num(a * b)}.`;
    }
    if (S.hubRows && S.hubRows.length && s.split(" ").length <= 9 && !/\b(why|how|should|will|predict|forecast|compare|trend)\b/.test(s)) {
      const find = (id) => S.hubRows.find((r) => r.metric === id); let row = null, lead = "";
      if (/\b(usd|dollar|dollars)\b/.test(s) && /\b(inr|rupee|rupees)\b/.test(s)) { row = find("usd_inr"); lead = "One US dollar is"; }
      else if (/\b(eur|euro|euros)\b/.test(s) && /\b(inr|rupee|rupees)\b/.test(s)) { row = find("eur_inr"); lead = "One euro is"; }
      else if (/\b(gbp|pound|pounds)\b/.test(s) && /\b(inr|rupee|rupees)\b/.test(s)) { row = find("gbp_inr"); lead = "One pound is"; }
      else if (/\b(bitcoin|btc)\b/.test(s)) { row = find("btc_inr"); lead = "Bitcoin is"; }
      else if (/\b(ethereum|eth)\b/.test(s)) { row = find("eth_inr"); lead = "Ethereum is"; }
      else if (/\b(temperature|weather)\b/.test(s)) row = S.hubRows.find((r) => r.unit === "°C" && s.includes(r.label.split(" ")[0].toLowerCase()));
      if (row) {
        const val = row.unit === "₹" ? `${nf.format(row.value >= 1000 ? Math.round(row.value) : row.value)} rupees` : `${Math.round(row.value)} degrees Celsius`;
        const chg = row.unit === "₹" && Math.abs(row.changePct) >= 0.01 ? `, ${row.changePct > 0 ? "up" : "down"} ${Math.abs(row.changePct).toFixed(1)} percent in 24 hours` : "";
        return `${lead || row.label + " is"} ${val}${chg}. From TechNova data, updated ${new Date(row.ts).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}.`;
      }
    }
    return null;
  }
  function voiceOpen() {
    if (!stt.supported) { alert("Voice input needs Chrome, Edge or Safari. You can still type your question."); return; }
    v.on = true; v.noSpeech = 0; $("vo").classList.add("open"); $("vtext").textContent = ""; $("vimg").innerHTML = "";
    unlockAudio(); if (api.warm) api.warm(); $("vlat").textContent = "";
    if (!opts.greet) { try { if (synth()) { const w = new SpeechSynthesisUtterance("."); w.volume = 0; synth().speak(w); } } catch (e) { /* ignore */ } } // wakes the speech engine so the first answer starts instantly
    if (opts.hub && Date.now() - S.hubAt > 300000) api.summary().then((r) => { S.hubRows = r; S.hubAt = Date.now(); }).catch(() => {});
    if (opts.greet) { vSet("speaking", "Hi, I am Nova"); say("Hi, I am Nova. What would you like to ask?", vListen); } else vListen();
  }
  function voiceClose() { v.on = false; v.gen++; v.speakId++; v.tok++; try { v.session?.abort(); } catch (e) { /* ignore */ } synth()?.cancel(); vSet("idle"); $("vo").classList.remove("open"); render(); }
  $("vclose").onclick = voiceClose;
  $("orb").onclick = () => {
    if (v.state === "speaking") { v.gen++; v.speakId++; synth()?.cancel(); vListen(); }
    else if (v.state === "listening") { try { v.session?.stop(); } catch (e) { /* ignore */ } }
    else if (v.state === "idle") { v.on = true; v.noSpeech = 0; vListen(); }
  };
  function vListen() {
    if (!v.on) return; vSet("listening"); $("vtext").textContent = ""; const tok = ++v.tok;
    v.session = stt.listen({
      lang: S.vlang,
      onPartial: (t) => { if (tok === v.tok) { $("vtext").textContent = t; v.lastPartial = performance.now(); } },
      onEnd: (text, err) => {
        if (tok !== v.tok || !v.on || v.state !== "listening") return;
        if (text) { v.noSpeech = 0; v.waitMs = v.lastPartial ? performance.now() - v.lastPartial : 0; vHandle(text); }
        else if (err === "not-allowed" || err === "service-not-allowed") vSet("idle", "Microphone blocked. Allow access, then tap the orb");
        else if (err === "error") vSet("idle", "Your turn. Tap the orb to reply");
        else if (++v.noSpeech >= 2) vSet("idle", "Tap the orb when you are ready");
        else vListen();
      },
    });
  }
  async function vHandle(text) {
    if (/^\s*(stop|exit|close|goodbye|bye)\b/i.test(text)) { voiceClose(); return; }
    vSet("thinking"); $("vimg").innerHTML = ""; tick(); const t0 = performance.now(); $("vlat").textContent = "";
    if (IMG_RE.test(text)) {
      const ok = await makeImage(imagePrompt(text), undefined, $("vimg"));
      if (!v.on) return; vSet("speaking"); say(ok ? "Here is your image." : "Sorry, I could not create that image.", vListen); return;
    }
    const showLat = (instant) => { $("vlat").textContent = (instant ? "Instant answer, no network" : `First word in ${((performance.now() - t0) / 1000).toFixed(1)} s`) + (v.waitMs ? ` · waited ${(v.waitMs / 1000).toFixed(1)} s after you spoke` : ""); };
    // Fast path: speak each sentence as soon as it arrives instead of waiting for the whole answer.
    const history = plain().slice(-6), gen = ++v.gen, q = [];
    let full = "", buf = "", streamDone = false, speaking = false, early = false;
    const finish = () => {
      if (gen !== v.gen || !v.on) return;
      if (!full.trim()) { vSet("idle", "I did not get an answer. Tap the orb to try again"); return; }
      ensureChat(); S.chat.push({ role: "user", content: text }, { role: "assistant", content: full.trim(), sources: [], live: false, q: text }); save();
      vListen();
    };
    const pump = () => {
      if (gen !== v.gen || !v.on || speaking) return;
      const sentence = q.shift();
      if (!sentence) { if (streamDone) finish(); return; }
      speaking = true; vSet("speaking"); say(sentence, () => { speaking = false; pump(); });
    };
    const feed = (d) => {
      full += d; buf += d; $("vtext").textContent = full;
      let m;
      while ((m = buf.match(/^[\s\S]*?[.!?](?:["')\]]*)\s/)) || (buf.length > 150 && (m = buf.match(/^[\s\S]*?,\s/)))) { q.push(m[0].trim()); buf = buf.slice(m[0].length); early = true; }
      if (!early && buf.length >= 36) { const cut = buf.lastIndexOf(" "); if (cut > 20) { q.push(buf.slice(0, cut).trim()); buf = buf.slice(cut + 1); early = true; } } // first words out as early as possible
      pump();
    };
    const local = localAnswer(text);
    if (local) { full = local; $("vtext").textContent = local; q.push(local); streamDone = true; v.mark = () => showLat(true); pump(); return; }
    v.mark = () => showLat(false);
    const viaRegular = async () => {
      const j = await api.chat(text, { history, mode: "chat", voice: true, live: false });
      if (gen !== v.gen || !v.on) return false;
      full = j.reply; $("vtext").textContent = full; q.push(full); return true;
    };
    try {
      if (api.chatStream) {
        try { const r = await api.chatStream(text, { history }, feed); if (r && r.fallback && !full && !(await viaRegular())) return; }
        catch (e) { if (!full && !(await viaRegular())) return; }
        if (buf.trim()) q.push(buf.trim());
        buf = "";
      } else if (!(await viaRegular())) return;
      streamDone = true; pump();
    } catch (e) {
      if (gen !== v.gen || !v.on) return;
      $("vtext").textContent = e.message; vSet("speaking"); say("Sorry, something went wrong.", () => vSet("idle"));
    }
  }

  /* ---------- start ---------- */
  setMode(S.mode, false); paintMenu(); render(); updateSend(); loadRecent();
}
