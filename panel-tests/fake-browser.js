/* API de extensão de mentira: roda o background.js real com tráfego sintético (Node ou Chromium). */
(function (root) {
  const event = () => { const l = new Set(); return { addListener: (f) => l.add(f), removeListener: (f) => l.delete(f), fire: (...a) => [...l].map((f) => f(...a)) }; };
  const wr = {};
  for (const n of ["onBeforeRequest", "onSendHeaders", "onHeadersReceived", "onResponseStarted", "onBeforeRedirect", "onCompleted", "onErrorOccurred"]) wr[n] = event();
  wr.getSecurityInfo = async () => ({ state: "secure", protocolVersion: "TLSv1.3", cipherSuite: "TLS_AES_128_GCM_SHA256", keaGroupName: "mlkem768x25519", certificateTransparencyStatus: "policy_compliant", certificates: [{ subject: "CN=loja.exemplo.com.br", issuer: "CN=E7, O=Let's Encrypt", validity: { start: 1780000000000, end: 1800000000000 }, fingerprint: { sha256: "AA:BB:CC" } }] });
  const SELF = "moz-extension://painel/";
  const onMessage = event(), port = { onMessage: event() };
  const cookies = [
    { name: "_ga", value: "GA1.3.123456789.1790000000", domain: ".exemplo.com.br", path: "/", secure: false, httpOnly: false, sameSite: "no_restriction", expirationDate: 1840000000, storeId: "firefox-default" },
    { name: "PHPSESSID", value: "9f8e7d6c5b4a", domain: "loja.exemplo.com.br", path: "/", secure: true, httpOnly: false, sameSite: "lax", session: true, storeId: "firefox-default" },
    { name: "_fbp", value: "fb.2.1790000000.42", domain: ".exemplo.com.br", path: "/", secure: true, httpOnly: false, sameSite: "lax", expirationDate: 1805000000, storeId: "firefox-default" },
    { name: "IDE", value: "AHWqTUm-xyz", domain: ".doubleclick.net", path: "/", secure: true, httpOnly: true, sameSite: "no_restriction", expirationDate: 1810000000, storeId: "firefox-default", partitionKey: { topLevelSite: "https://exemplo.com.br" } }
  ];
  const html = `<html><head><title>Loja</title><meta name="generator" content="WordPress 6.9"><script src="https://www.googletagmanager.com/gtm.js"></script></head><body><!-- TODO remover usuario de teste --><a href="mailto:contato@exemplo.com.br">x</a><a href="https://instagram.com/lojaexemplo">i</a><a href="https://blog.exemplo.com.br/a">b</a> (11) 91234-5678 12.345.678/0001-90 <form action="http://outro.com/login" method="post"><input type="password"><input type="hidden" name="csrf"></form><img src=x onerror="window.PWNED=1"></body></html>`;
  const state = { native: [], tabs: [{ id: 7, url: "https://loja.exemplo.com.br/produtos?utm_source=x", title: "Loja Exemplo", incognito: false }] };
  root.browser = {
    webRequest: wr, state,
    runtime: { id: "monitor@searchmaster", getURL: (p) => SELF + p, onMessage, connectNative: () => port,
      sendMessage: async (m, sender) => { for (const r of onMessage.fire(m, sender || { id: "monitor@searchmaster", url: SELF + "panel.html" })) if (r !== undefined) return r; return undefined; },
      sendNativeMessage: async (_app, text) => { const m = JSON.parse(text); state.native.push(m); return JSON.stringify({ result: (root.fakeNative || (() => null))(m) }); } },
    tabs: { query: async () => state.tabs, onRemoved: event(), sendMessage: async (_id, m) => (m.type === "page" ? { url: state.tabs[0].url, title: "Loja", html } : m.type === "storage" ? { origin: "https://loja.exemplo.com.br", local: [{ key: "carrinho", size: 40, value: '{"itens":2}' }, { key: "auth_token", size: 60, value: "eyJhbGciOi" }], session: [], databases: [{ name: "firebase", version: 1 }], caches: ["v1"], workers: [{ scope: "/", script: "https://loja.exemplo.com.br/sw.js" }], usage: [2300000, 1e9] } : true) },
    cookies: { getAll: async ({ storeId }) => (storeId === "firefox-default" ? cookies.slice() : []), remove: async (d) => { const i = cookies.findIndex((c) => c.name === d.name); if (i >= 0) cookies.splice(i, 1); } }
  };
  let id = 0;
  root.fakeRequest = (o) => {
    const d = { requestId: String(o.requestId || ++id), tabId: 7, timeStamp: Date.now(), method: "GET", type: "script", documentUrl: state.tabs[0].url, incognito: false, urlClassification: { firstParty: [], thirdParty: o.flags || [] }, ...o };
    wr.onBeforeRequest.fire(d);
    if (o.fail) { wr.onErrorOccurred.fire({ ...d, error: o.fail }); return; }
    wr.onSendHeaders.fire({ ...d, requestHeaders: [{ name: "User-Agent", value: "Firefox" }, { name: "Cookie", value: "PHPSESSID=9f8e7d6c5b4a; _ga=GA1" }] });
    const res = { ...d, statusCode: o.status || 200, responseHeaders: o.headers || [{ name: "Content-Type", value: "text/javascript" }], ip: "203.0.113.9" };
    wr.onHeadersReceived.fire(res); wr.onResponseStarted.fire(res);
    if (o.redirectUrl) { wr.onBeforeRedirect.fire(res); return; }
    wr.onCompleted.fire({ ...res, responseSize: o.size || 1200, requestSize: 400, timeStamp: d.timeStamp + 85 });
  };
  root.fakePort = port;
})(globalThis);
