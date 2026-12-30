/* Coleta no Gecko. Tudo fica em memória: fechar a aba ou o app apaga. Nada é enviado para fora. */
"use strict";
(() => {
  const MAX_PER_TAB = 1500;
  const MAX_BODY = 64 * 1024;
  const MAX_RESPONSE = 256 * 1024;
  const ALL = { urls: ["<all_urls>"] };
  const SELF = browser.runtime.getURL("");
  const KEEP_AFTER_CLOSE_MS = 0;

  /** tabId -> { id, url, title, private, list, byId, apis, tls, blocked } */
  const tabs = new Map();
  const certHosts = new Map();
  let seq = 0;
  let captureResponses = false;

  const newTab = (id) => ({ id, url: "", title: "", private: false, list: [], byId: new Map(), apis: new Map(), tls: null, dropped: 0, epoch: 1 });
  const tabOf = (id) => { let t = tabs.get(id); if (!t) tabs.set(id, (t = newTab(id))); return t; };
  const touch = (r) => { r.rev = ++seq; };
  const isOwn = (d) => d.tabId < 0 || (d.documentUrl || d.originUrl || "").startsWith(SELF);

  function bodyText(requestBody) {
    if (!requestBody) return "";
    if (requestBody.formData) {
      return Object.entries(requestBody.formData).map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v.join(","))}`).join("&").slice(0, MAX_BODY);
    }
    if (!requestBody.raw) return requestBody.error ? "[corpo não legível]" : "";
    let left = MAX_BODY, out = "";
    for (const part of requestBody.raw) {
      if (part.file) { out += `[arquivo: ${part.file}]`; continue; }
      if (!part.bytes || left <= 0) continue;
      const chunk = new Uint8Array(part.bytes, 0, Math.min(left, part.bytes.byteLength));
      left -= chunk.length;
      out += new TextDecoder("utf-8").decode(chunk);
    }
    // Conteúdo binário não ajuda ninguém na tela.
    return /[\x00-\x08\x0e-\x1f]/.test(out.slice(0, 2000)) ? "[dados binários]" : out;
  }

  const bodySize = (b) => {
    if (!b) return 0;
    if (b.raw) return b.raw.reduce((s, p) => s + (p.bytes ? p.bytes.byteLength : 0), 0);
    return bodyText(b).length;
  };

  browser.webRequest.onBeforeRequest.addListener((d) => {
    if (isOwn(d)) return;
    const tab = tabOf(d.tabId);
    tab.private = !!d.incognito;
    const redirected = tab.byId.get(d.requestId);
    if (d.type === "main_frame" && !redirected) {
      // Página nova na aba: começa um registro novo, como a aba Rede do Firefox.
      tab.list = [];
      tab.byId.clear();
      tab.apis.clear();
      tab.tls = null;
      tab.dropped = 0;
      tab.epoch = ++seq;
    }
    if (d.type === "main_frame") tab.url = d.url;
    const page = d.type === "main_frame" ? d.url : tab.url || d.documentUrl || d.originUrl || "";
    const flags = d.urlClassification ? [...d.urlClassification.firstParty, ...d.urlClassification.thirdParty] : [];
    const r = {
      id: `${d.requestId}.${++seq}`, time: d.timeStamp, method: d.method, url: d.url, type: d.type,
      from: d.originUrl || "", status: 0, blocked: false, error: "", sent: bodySize(d.requestBody), received: 0,
      body: bodyText(d.requestBody), reqHeaders: [], resHeaders: [], ip: "", cached: false, duration: 0, mime: "", response: "",
      ...SMCore.classify(d.url, page, flags)
    };
    touch(r);
    tab.byId.set(d.requestId, r);
    tab.list.push(r);
    if (tab.list.length > MAX_PER_TAB) { tab.list.shift(); tab.dropped++; }
  }, ALL, ["requestBody"]);

  const find = (d) => { const t = tabs.get(d.tabId); return t && t.byId.get(d.requestId); };

  browser.webRequest.onSendHeaders.addListener((d) => {
    const r = find(d);
    if (r) { r.reqHeaders = d.requestHeaders || []; touch(r); }
  }, ALL, ["requestHeaders"]);

  const applyResponse = (r, d) => {
    r.status = d.statusCode;
    r.resHeaders = d.responseHeaders || r.resHeaders;
    const type = r.resHeaders.find((h) => h.name.toLowerCase() === "content-type");
    r.mime = type ? String(type.value || "").split(";")[0] : "";
    touch(r);
  };

  // Bloqueante só porque getSecurityInfo exige; o certificado é lido uma vez por servidor.
  browser.webRequest.onHeadersReceived.addListener((d) => {
    const r = find(d);
    if (!r) return undefined;
    applyResponse(r, d);
    const known = certHosts.get(r.host);
    if (known) {
      if (d.type === "main_frame") tabOf(d.tabId).tls = known;
      return undefined;
    }
    if (!d.url.startsWith("https:")) return undefined;
    return browser.webRequest.getSecurityInfo(d.requestId, { certificateChain: false }).then((info) => {
      const cert = (info.certificates || [])[0] || {};
      const tls = {
        host: r.host, state: info.state, version: info.protocolVersion || "", cipher: info.cipherSuite || "", group: info.keaGroupName || "",
        subject: cert.subject || "", issuer: cert.issuer || "", from: cert.validity ? cert.validity.start : 0, to: cert.validity ? cert.validity.end : 0,
        sha256: cert.fingerprint ? cert.fingerprint.sha256 : "", hsts: !!info.hsts, ct: info.certificateTransparencyStatus || "", ech: !!info.usedEch
      };
      if (certHosts.size > 500) certHosts.clear();
      certHosts.set(r.host, tls);
      if (d.type === "main_frame") tabOf(d.tabId).tls = tls;
      return {};
    }).catch(() => ({}));
  }, { urls: ["https://*/*"], types: ["main_frame", "sub_frame", "script", "xmlhttprequest"] }, ["blocking", "responseHeaders"]);

  browser.webRequest.onResponseStarted.addListener((d) => {
    const r = find(d);
    if (r) { applyResponse(r, d); r.ip = d.ip || ""; r.cached = !!d.fromCache; }
  }, ALL, ["responseHeaders"]);

  browser.webRequest.onBeforeRedirect.addListener((d) => {
    const r = find(d);
    if (r) { applyResponse(r, d); r.redirect = d.redirectUrl; r.ip = d.ip || ""; r.duration = d.timeStamp - r.time; }
  }, ALL, ["responseHeaders"]);

  browser.webRequest.onCompleted.addListener((d) => {
    const r = find(d);
    if (!r) return;
    r.received = d.responseSize || 0;
    r.sent = Math.max(r.sent, d.requestSize || 0);
    r.duration = d.timeStamp - r.time;
    r.done = true;
    touch(r);
    tabs.get(d.tabId).byId.delete(d.requestId);
  }, ALL);

  const BLOCK_ERRORS = /TRACKING|FINGERPRINTING|CRYPTOMINING|SOCIALTRACKING|EMAILTRACKING|MALWARE|PHISHING|UNWANTED|HARMFUL|BLOCKED|CONTENT_BLOCKED/;
  browser.webRequest.onErrorOccurred.addListener((d) => {
    const r = find(d);
    if (!r) return;
    r.error = d.error || "erro";
    r.blocked = BLOCK_ERRORS.test(r.error);
    r.duration = d.timeStamp - r.time;
    r.done = true;
    touch(r);
    tabs.get(d.tabId).byId.delete(d.requestId);
  }, ALL);

  /* Corpo das respostas: desligado por padrão, custa memória e um passo a mais por requisição. */
  const TEXT = /^(text\/|application\/(json|javascript|xml|x-www-form|ld\+json|graphql))/;
  const filterBody = (d) => {
    const r = find(d);
    if (!r || !["xmlhttprequest", "main_frame", "sub_frame"].includes(d.type)) return;
    const filter = browser.webRequest.filterResponseData(d.requestId);
    const decoder = new TextDecoder("utf-8");
    let left = MAX_RESPONSE;
    filter.ondata = (event) => {
      filter.write(event.data);
      if (left <= 0) return;
      const chunk = new Uint8Array(event.data, 0, Math.min(left, event.data.byteLength));
      left -= chunk.length;
      r.response += decoder.decode(chunk, { stream: true });
    };
    filter.onstop = () => { filter.close(); if (!TEXT.test(r.mime)) r.response = ""; touch(r); };
    filter.onerror = () => { r.response = ""; };
  };
  function setCaptureResponses(on) {
    captureResponses = !!on;
    browser.webRequest.onBeforeRequest.removeListener(filterBody);
    if (on) browser.webRequest.onBeforeRequest.addListener(filterBody, ALL, ["blocking"]);
    else for (const t of tabs.values()) for (const r of t.list) r.response = "";
  }

  browser.tabs.onRemoved.addListener((id) => { setTimeout(() => tabs.delete(id), KEEP_AFTER_CLOSE_MS); });

  /* O motor bloqueia parte dos rastreadores antes da rede; esses só chegam pelo aviso nativo. */
  function onEngineBlock(m) {
    const tab = [...tabs.values()].reverse().find((t) => t.url && t.url.split("#")[0] === String(m.page).split("#")[0]);
    if (!tab) return;
    const same = tab.list.find((r) => r.url === m.uri);
    if (same) {
      if (!same.blocked && !same.status) { same.blocked = true; touch(same); }
      return;
    }
    const r = {
      id: `b.${++seq}`, time: Date.now(), method: "GET", url: String(m.uri), type: "other", from: "", status: 0, blocked: true, done: true,
      error: "Bloqueado pela proteção do navegador", sent: 0, received: 0, body: "", reqHeaders: [], resHeaders: [], ip: "", cached: false,
      duration: 0, mime: "", response: "", ...SMCore.classify(String(m.uri), tab.url, [m.category || "tracking"])
    };
    touch(r);
    tab.list.push(r);
  }
  try {
    const port = browser.runtime.connectNative("browser");
    port.onMessage.addListener((m) => { if (m && m.type === "blocked") onEngineBlock(m); });
  } catch (_) { /* sem app hospedeiro (teste em Firefox comum) */ }

  function onProbe(message, sender) {
    if (!sender.tab) return;
    const tab = tabOf(sender.tab.id);
    for (const item of message.list) {
      if (!item || !Object.prototype.hasOwnProperty.call(SMCore.APIS, item.api)) continue;
      const old = tab.apis.get(item.api) || { api: item.api, count: 0, by: "" };
      old.count += Math.min(Number(item.count) || 1, 100000);
      old.by = old.by || String(item.by || "").slice(0, 300);
      tab.apis.set(item.api, old);
    }
  }

  const summary = (t) => {
    const s = { requests: t.list.length + t.dropped, blocked: 0, trackers: 0, third: 0, sent: 0, received: 0 };
    for (const r of t.list) {
      if (r.blocked) s.blocked++;
      if (r.tracker) s.trackers++;
      if (r.third) s.third++;
      s.sent += r.sent;
      s.received += r.received;
    }
    return s;
  };

  async function listTabs() {
    const live = await browser.tabs.query({}).catch(() => []);
    for (const l of live) {
      if (!/^https?:/.test(l.url || "")) continue;
      const t = tabOf(l.id);
      t.url = l.url;
      t.title = l.title || "";
      t.private = !!l.incognito;
    }
    return [...tabs.values()].filter((t) => /^https?:/.test(t.url)).map((t) => ({ id: t.id, url: t.url, title: t.title, private: t.private, ...summary(t) }));
  }

  const brief = (r) => ({
    id: r.id, rev: r.rev, time: r.time, method: r.method, url: r.url, type: r.type, status: r.status, blocked: r.blocked, error: r.error,
    sent: r.sent, received: r.received, host: r.host, site: r.site, third: r.third, company: r.company, category: r.category, tracker: r.tracker,
    cached: r.cached, duration: r.duration, done: !!r.done, mime: r.mime, ip: r.ip
  });

  const cookieUrl = (c) => `http${c.secure ? "s" : ""}://${c.domain.replace(/^\./, "")}${c.path}`;
  const cookieView = (c) => ({
    name: c.name, value: c.value, domain: c.domain, path: c.path, secure: c.secure, httpOnly: c.httpOnly, sameSite: c.sameSite,
    expires: c.session ? 0 : c.expirationDate, store: c.storeId, partition: c.partitionKey ? c.partitionKey.topLevelSite || "" : "", fpd: c.firstPartyDomain || ""
  });
  async function allCookies() {
    const out = [];
    for (const storeId of ["firefox-default", "firefox-private"]) {
      const list = await browser.cookies.getAll({ storeId, partitionKey: {}, firstPartyDomain: null }).catch(() => []);
      out.push(...list);
    }
    return out;
  }
  const removeCookie = (c) => browser.cookies.remove({
    url: cookieUrl(c), name: c.name, storeId: c.storeId, firstPartyDomain: c.firstPartyDomain || "",
    ...(c.partitionKey ? { partitionKey: c.partitionKey } : {})
  });

  /* Consultas do OSINT: só estes serviços, ou arquivos públicos padronizados do próprio site. */
  const FETCH_HOSTS = new Set(["rdap.org", "crt.sh", "cloudflare-dns.com", "archive.org", "web.archive.org", "internetdb.shodan.io", "ipwho.is", "api.pwnedpasswords.com", "addons.mozilla.org"]);
  const FETCH_PATHS = new Set(["/robots.txt", "/.well-known/security.txt", "/sitemap.xml"]);
  async function fetchText({ url, accept }) {
    const u = new URL(url);
    if (u.protocol !== "https:" || !(FETCH_HOSTS.has(u.hostname) || FETCH_PATHS.has(u.pathname))) throw new Error("consulta não permitida");
    const abort = new AbortController();
    const timer = setTimeout(() => abort.abort(), 25000);
    try {
      const res = await fetch(u.href, { credentials: "omit", referrerPolicy: "no-referrer", signal: abort.signal, headers: accept ? { Accept: accept } : {} });
      return { status: res.status, url: res.url, text: (await res.text()).slice(0, 4000000) };
    } finally { clearTimeout(timer); }
  }

  const handlers = {
    tabs: listTabs,
    requests: ({ tab, since }) => {
      const t = tabs.get(tab);
      return t ? { seq, epoch: t.epoch, dropped: t.dropped, list: t.list.filter((r) => r.rev > (since || 0)).map(brief) } : { seq, epoch: 0, dropped: 0, list: [] };
    },
    request: ({ tab, id }) => { const t = tabs.get(tab); return (t && t.list.find((r) => r.id === id)) || null; },
    export: ({ tab }) => { const t = tabs.get(tab); return t ? t.list : []; },
    context: ({ tab }) => {
      const t = tabs.get(tab);
      if (!t) return { apis: [], tls: null, headers: [], url: "" };
      const main = [...t.list].reverse().find((r) => r.type === "main_frame" && r.status && !r.redirect);
      return { url: t.url, apis: [...t.apis.values()], tls: t.tls, headers: main ? main.resHeaders : [], ip: main ? main.ip : "", mainUrl: main ? main.url : t.url };
    },
    clear: ({ tab }) => { const t = tabs.get(tab); if (t) { t.list = []; t.byId.clear(); t.apis.clear(); t.dropped = 0; t.epoch = ++seq; } return true; },
    options: ({ responses }) => { if (responses !== undefined) setCaptureResponses(responses); return { responses: captureResponses }; },
    cookies: async () => (await allCookies()).map(cookieView),
    "cookie-remove": async ({ domain, name, store, path }) => {
      const list = (await allCookies()).filter((c) => (!name || (c.name === name && c.path === path && c.storeId === store && c.domain === domain)) && (domain ? c.domain === domain || SMCore.baseDomain(c.domain) === domain : false));
      await Promise.all(list.map((c) => removeCookie(c).catch(() => null)));
      return list.length;
    },
    storage: ({ tab }) => browser.tabs.sendMessage(tab, { type: "storage" }, { frameId: 0 }),
    "clear-storage": ({ tab }) => browser.tabs.sendMessage(tab, { type: "clear-storage" }, { frameId: 0 }),
    page: ({ tab }) => browser.tabs.sendMessage(tab, { type: "page" }, { frameId: 0 }),
    fetch: fetchText,
    native: ({ command, args }) => browser.runtime.sendNativeMessage("browser", JSON.stringify({ command, args: args || {} })).then((text) => {
      const answer = JSON.parse(text);
      if (answer.error) throw new Error(answer.error);
      return answer.result;
    })
  };

  browser.runtime.onMessage.addListener((message, sender) => {
    if (!message) return undefined;
    // Página web só consegue mandar "probe". Comandos vêm apenas do painel.
    if (message.type === "probe") { onProbe(message, sender); return undefined; }
    if (sender.id !== browser.runtime.id || !String(sender.url || "").startsWith(SELF)) return undefined;
    const handler = Object.prototype.hasOwnProperty.call(handlers, message.type) ? handlers[message.type] : null;
    if (!handler) return Promise.reject(new Error("comando desconhecido"));
    return Promise.resolve().then(() => handler(message)).then((value) => ({ value }), (e) => ({ error: String((e && e.message) || e) }));
  });
})();
