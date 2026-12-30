/* Ponte do painel com o app no Windows. Mesma interface do bridge.js do Android. */
"use strict";
(() => {
  const webview = window.chrome.webview, waiting = new Map();
  let next = 0;
  webview.addEventListener("message", ({ data }) => {
    const p = data && waiting.get(data.id);
    if (!p) return;
    waiting.delete(data.id);
    if (data.error) p.reject(new Error(data.error)); else p.resolve(data.value);
  });
  const send = (type, args) => new Promise((resolve, reject) => { const id = ++next; waiting.set(id, { resolve, reject }); webview.postMessage({ id, type, args: args || {} }); });
  /* O app entrega o pedido cru; a classificação por empresa usa a mesma lista do Android. */
  const known = (r) => (r ? { ...r, ...SMCore.classify(r.url, r.page || r.url, []) } : r);
  window.SMBridge = {
    platform: "windows",
    async call(type, args) {
      const value = await send(type, args);
      if (type === "requests") value.list = value.list.map(known);
      if (type === "request") return known(value);
      if (type === "export") return value.map(known);
      if (type === "context") value.apis = value.apis.filter((a) => Object.prototype.hasOwnProperty.call(SMCore.APIS, a.api));
      return value;
    }
  };
})();
