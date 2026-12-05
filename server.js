/* Spring Boot adapters: REST backend, server-side chat history (MongoDB or SQL) and browser speech recognition. */
(function () {
  "use strict";
  let clientId = "";
  try { clientId = localStorage.getItem("tn_client") || ""; } catch (e) { /* ignore */ }
  if (!/^[A-Za-z0-9-]{8,64}$/.test(clientId)) {
    clientId = (window.crypto && crypto.randomUUID) ? crypto.randomUUID() : "c-" + Date.now().toString(36) + Math.random().toString(36).slice(2, 10);
    try { localStorage.setItem("tn_client", clientId); } catch (e) { /* ignore */ }
  }
  async function call(method, url, body, signal) {
    const r = await fetch(url, { method, headers: { "Content-Type": "application/json", "X-Client-Id": clientId }, body: body === undefined ? undefined : JSON.stringify(body), signal });
    if (r.status === 204) return null;
    const j = await r.json().catch(() => ({}));
    if (!r.ok) throw new Error(j.error || `Request failed (${r.status})`);
    return j;
  }
  // Reads server-sent events. Resolves with the final "meta" object, or { fallback: true } when the server cannot stream this answer.
  async function sse(body, signal, onDelta) {
    const r = await fetch("/api/chat/stream", { method: "POST", headers: { "Content-Type": "application/json", "X-Client-Id": clientId }, body: JSON.stringify(body), signal });
    if (!r.ok || !r.body) return { fallback: true };
    const reader = r.body.getReader(), dec = new TextDecoder(); let buf = "", meta = {};
    for (;;) {
      const { value, done } = await reader.read(); if (done) return meta;
      buf += dec.decode(value, { stream: true }).replace(/\r\n/g, "\n");
      let i;
      while ((i = buf.indexOf("\n\n")) >= 0) {
        const block = buf.slice(0, i); buf = buf.slice(i + 2);
        let ev = "message", data = "";
        for (const line of block.split("\n")) {
          if (line.startsWith("event:")) ev = line.slice(6).trim();
          else if (line.startsWith("data:")) data += line.slice(5).replace(/^ /, "");
        }
        if (ev === "t") onDelta(JSON.parse(data));
        else if (ev === "meta") meta = JSON.parse(data);
        else if (ev === "fallback") return { fallback: true };
        else if (ev === "error") throw new Error(JSON.parse(data));
        else if (ev === "done") return meta;
      }
    }
  }
  const api = {
    chat: (text, o) => call("POST", "/api/chat", { mode: o.mode, voice: !!o.voice, live: o.live, verify: !!o.verify, messages: [...o.history, { role: "user", content: text, fileIds: o.fileIds || [] }] }, o.signal),
    async upload(file) {
      const fd = new FormData(); fd.append("file", file, file.name);
      const r = await fetch("/api/files", { method: "POST", headers: { "X-Client-Id": clientId }, body: fd });
      const j = await r.json().catch(() => ({}));
      if (!r.ok) throw new Error(j.error || `Upload failed (${r.status})`);
      return j;
    },
    deleteFile: (id) => call("DELETE", "/api/files/" + encodeURIComponent(id)),
    image: (prompt, mode, style, ratio) => call("POST", "/api/image", { prompt, mode, style, ratio }),
    quiz: (subject) => call("POST", "/api/quiz", { subject, count: 5 }),
    warm: () => { fetch("/api/voice/warm", { method: "POST" }).catch(() => {}); },
    // Streaming: voice answers (short, fast model) and typed answers (chat without web search, build, create).
    chatStream: (text, o, onDelta) => sse({ voice: true, messages: [...o.history, { role: "user", content: text }] }, o.signal, onDelta),
    chatTextStream: (text, o, onDelta) => o.mode === "think" ? Promise.resolve({ fallback: true })
      : sse({ mode: o.mode, voice: false, live: o.live, verify: !!o.verify, messages: [...o.history, { role: "user", content: text, fileIds: o.fileIds || [] }] }, o.signal, onDelta),
    summary: () => call("GET", "/api/live/summary"),
    briefing: () => call("GET", "/api/briefing"),
    alert: (text) => call("POST", "/api/alerts", { text }),
    alertsDue: () => call("GET", "/api/alerts/due"),
    feedback: (body) => call("POST", "/api/feedback", body),
    metrics: () => call("GET", "/api/metrics"),
  };
  const convStore = {
    list: () => call("GET", "/api/conversations"),
    get: (id) => call("GET", "/api/conversations/" + encodeURIComponent(id)),
    save: (c) => call("POST", "/api/conversations", c),
    del: (id) => call("DELETE", "/api/conversations/" + encodeURIComponent(id)),
  };
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  const stt = {
    supported: !!SR,
    listen(h) {
      const rec = new SR(); rec.lang = h.lang; rec.interimResults = true; rec.continuous = false;
      let final = "", last = "", err = "", timer = null;
      // The browser waits a second or two of silence before finishing. Ending 0.6 s after the last word is much quicker.
      rec.onresult = (e) => {
        let t = ""; for (const r of e.results) t += r[0].transcript; last = t; h.onPartial(t); clearTimeout(timer);
        if (e.results[e.results.length - 1].isFinal) final = t;
        timer = setTimeout(() => { try { rec.stop(); } catch (er) { /* ignore */ } }, final ? 120 : 600);
      };
      rec.onerror = (e) => { err = e.error; };
      rec.onend = () => { clearTimeout(timer); h.onEnd(final || last, err); };
      try { rec.start(); } catch (e) { setTimeout(() => h.onEnd("", "error"), 0); }
      return { stop() { try { rec.stop(); } catch (e) { /* ignore */ } }, abort() { clearTimeout(timer); try { rec.abort(); } catch (e) { /* ignore */ } } };
    },
  };
  startTechNova(api, stt, { photo: true, hub: true, save: true, greet: false, attach: true }, convStore);
})();
