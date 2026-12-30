/* Roda num mundo isolado da página, só quando o painel pede. O app troca ACTION pelo pedido. */
(async () => {
  "use strict";
  const MAX = 4000;
  const dump = (area) => {
    const out = [];
    try {
      const store = window[area];
      for (let i = 0; i < Math.min(store.length, 500); i++) {
        const key = store.key(i), value = store.getItem(key) || "";
        out.push({ key, size: key.length + value.length, value: value.slice(0, MAX) });
      }
    } catch (_) { /* armazenamento bloqueado para este site */ }
    return out;
  };
  const quiet = async (fn) => { try { return await fn(); } catch (_) { return []; } };
  if ("ACTION" === "page") {
    const html = document.documentElement ? document.documentElement.outerHTML : "";
    return { url: location.href, title: document.title, html: html.slice(0, 3000000), truncated: html.length > 3000000 };
  }
  return {
    origin: location.origin,
    local: dump("localStorage"),
    session: dump("sessionStorage"),
    databases: await quiet(async () => (await indexedDB.databases()).map((d) => ({ name: d.name, version: d.version }))),
    caches: await quiet(() => caches.keys()),
    workers: await quiet(async () => (await navigator.serviceWorker.getRegistrations()).map((r) => ({ scope: r.scope, script: (r.active || r.waiting || r.installing || {}).scriptURL || "" }))),
    usage: await quiet(async () => { const e = await navigator.storage.estimate(); return [e.usage || 0, e.quota || 0]; })
  };
})()
