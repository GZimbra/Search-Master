/* Mundo isolado: lê o que o site guardou e o que a página expõe, só quando o painel pede. */
"use strict";
(() => {
  const MAX_VALUE = 4000;
  const top = window === window.top;

  window.addEventListener("sm-probe", (event) => {
    if (typeof event.detail !== "string" || event.detail.length > 20000) return;
    let list;
    try { list = JSON.parse(event.detail); } catch (_) { return; }
    if (Array.isArray(list)) browser.runtime.sendMessage({ type: "probe", list: list.slice(0, 40) }).catch(() => {});
  });

  const dump = (area) => {
    const out = [];
    try {
      const store = window[area];
      for (let i = 0; i < Math.min(store.length, 500); i++) {
        const key = store.key(i);
        const value = store.getItem(key) || "";
        out.push({ key, size: key.length + value.length, value: value.slice(0, MAX_VALUE) });
      }
    } catch (_) { /* armazenamento bloqueado para este site */ }
    return out;
  };

  const storage = async () => {
    const quiet = async (fn) => { try { return await fn(); } catch (_) { return []; } };
    return {
      origin: location.origin,
      local: dump("localStorage"),
      session: dump("sessionStorage"),
      databases: await quiet(async () => (await indexedDB.databases()).map((d) => ({ name: d.name, version: d.version }))),
      caches: await quiet(async () => await caches.keys()),
      workers: await quiet(async () => (await navigator.serviceWorker.getRegistrations()).map((r) => ({
        scope: r.scope, script: (r.active || r.waiting || r.installing || {}).scriptURL || ""
      }))),
      usage: await quiet(async () => { const e = await navigator.storage.estimate(); return [e.usage || 0, e.quota || 0]; })
    };
  };

  browser.runtime.onMessage.addListener((message) => {
    if (!top || !message) return undefined;
    if (message.type === "storage") return storage();
    if (message.type === "clear-storage") {
      try { localStorage.clear(); sessionStorage.clear(); } catch (_) { /* bloqueado */ }
      return Promise.resolve(true);
    }
    if (message.type === "page") {
      const html = document.documentElement ? document.documentElement.outerHTML : "";
      return Promise.resolve({ url: location.href, title: document.title, html: html.slice(0, 3000000), truncated: html.length > 3000000 });
    }
    return undefined;
  });
})();
