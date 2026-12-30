/* Regras puras do painel (sem DOM nem API de navegador): domínios, classificação, cookies, cabeçalhos,
 * mascaramento e exportação. Usado pelo Android e pelo Windows; testado em Node (tests/). */
(function (root) {
  "use strict";
  const T = root.SMTrackers;

  /* Sufixos públicos de dois rótulos mais comuns. Não é a PSL completa: serve para agrupar na tela. */
  const SECOND_LEVEL = new Set(["com", "net", "org", "gov", "edu", "co", "ac", "gob", "or", "ne", "jus", "leg", "mil", "blog", "ind", "eco", "art", "adv", "med", "inf", "tv", "app", "dev"]);
  const SHARED_HOSTS = ["github.io", "gitlab.io", "pages.dev", "workers.dev", "vercel.app", "netlify.app", "web.app", "firebaseapp.com", "herokuapp.com", "blogspot.com", "azurewebsites.net", "onrender.com"];

  const hostOf = (url) => { try { return new URL(url).hostname.toLowerCase().replace(/\.$/, ""); } catch (_) { return ""; } };
  const isIp = (host) => /^\d{1,3}(\.\d{1,3}){3}$/.test(host) || host.includes(":");

  function baseDomain(host) {
    const h = String(host || "").toLowerCase().replace(/^\.+|\.+$/g, "");
    if (!h || isIp(h) || !h.includes(".")) return h;
    const labels = h.split(".");
    const take = (n) => labels.slice(-n).join(".");
    if (SHARED_HOSTS.includes(take(2)) && labels.length > 2) return take(3);
    const tld = labels[labels.length - 1];
    if (labels.length > 2 && tld.length === 2 && SECOND_LEVEL.has(labels[labels.length - 2])) return take(3);
    return take(2);
  }

  function lookup(host) {
    const labels = String(host || "").toLowerCase().split(".");
    for (let i = 0; i < labels.length - 1; i++) {
      const hit = T.INDEX.get(labels.slice(i).join("."));
      if (hit) return hit;
    }
    return null;
  }

  /* Classes que o Firefox atribui sozinho a cada requisição (listas Disconnect/Mozilla). */
  const GECKO_CLASS = [
    [/cryptomining/, "miner"], [/fingerprinting/, "fingerprint"], [/social/, "social"],
    [/tracking_ad/, "ads"], [/tracking_analytics/, "analytics"], [/emailtracking|tracking/, "ads"]
  ];
  function fromEngine(flags) {
    const text = (flags || []).join(" ");
    for (const [re, category] of GECKO_CLASS) if (re.test(text)) return category;
    return "";
  }

  /** Quem é o destino da requisição em relação à página. */
  function classify(url, pageUrl, engineFlags) {
    const host = hostOf(url);
    const site = baseDomain(host);
    const page = baseDomain(hostOf(pageUrl));
    const third = !!page && !!site && site !== page;
    const known = lookup(host);
    const engine = fromEngine(engineFlags);
    let category = known ? known.category : "";
    if (engine && (!category || category === "cdn")) category = engine;
    // facebook.com aberto pelo próprio facebook.com é o site, não um rastreador.
    const tracker = third && !!category && category !== "cdn" && category !== "consent" && category !== "monitoring";
    return { host, site, third, company: known ? known.company : site, category: third ? category : "", tracker };
  }

  const TYPES = {
    main_frame: "Página", sub_frame: "Página embutida", stylesheet: "Estilo", script: "Script", image: "Imagem",
    imageset: "Imagem", font: "Fonte", object: "Objeto", xmlhttprequest: "Dados (API)", fetch: "Dados (API)", ping: "Aviso (beacon)",
    beacon: "Aviso (beacon)", csp_report: "Relatório", media: "Mídia", websocket: "Conexão ao vivo", web_manifest: "Manifesto",
    speculative: "Pré-conexão", json: "JSON", other: "Outro"
  };

  /* ---- mascaramento: senha e token nunca aparecem inteiros por padrão ---- */
  const SECRET_NAME = /pass(word|wd)?|senha|secret|token|auth|session|sess(id)?$|\bsid\b|api[-_]?key|card|cvv|cvc|otp|pin$|cpf/i;
  const SECRET_HEADER = /^(authorization|proxy-authorization|cookie|set-cookie|x-api-key|x-auth-token|x-csrf-token)$/i;
  const mask = (value) => `•••••• (${String(value).length} caracteres)`;
  const isSecretName = (name) => SECRET_NAME.test(name);
  const isSecretHeader = (name) => SECRET_HEADER.test(name);

  const JSON_SECRET = /("(?:[^"\\]|\\.)*"\s*:\s*)("(?:[^"\\]|\\.)*"|-?\d+)/g;
  function maskText(text) {
    return String(text)
      .replace(JSON_SECRET, (all, key, value) => (isSecretName(key) ? key + JSON.stringify(mask(value.replace(/^"|"$/g, ""))) : all))
      .replace(/(^|&)([^=&\s]{1,60})=([^&\s]*)/g, (all, sep, key, value) => (isSecretName(key) && value ? `${sep}${key}=${mask(value)}` : all));
  }

  /* ---- parâmetros de rastreamento em links ---- */
  const TRACKING_PARAM = /^(utm_\w+|fbclid|gclid|gbraid|wbraid|dclid|msclkid|yclid|ttclid|twclid|igshid|igsh|mc_eid|mc_cid|_hsenc|_hsmi|mkt_tok|vero_id|oly_enc_id|oly_anon_id|s_cid|srsltid|_ga|_gl|epik|li_fat_id|rb_clickid|wickedid|si)$/i;
  function dissectUrl(text) {
    const url = new URL(text.trim());
    const params = [...url.searchParams].map(([name, value]) => ({ name, value, tracking: TRACKING_PARAM.test(name) }));
    const clean = new URL(url.href);
    for (const p of params) if (p.tracking) clean.searchParams.delete(p.name);
    const nested = params.map((p) => p.value).filter((v) => /^https?:\/\//i.test(v));
    const warnings = [];
    if (url.protocol === "http:") warnings.push("Sem criptografia: quem estiver na mesma rede vê o conteúdo.");
    if (url.username || url.password) warnings.push("O link traz usuário ou senha embutidos. Truque comum para esconder o endereço real.");
    if (/(^|\.)xn--/.test(url.hostname)) warnings.push("Domínio com letras de outros alfabetos (punycode). Pode imitar um site conhecido.");
    if (isIp(url.hostname.replace(/[[\]]/g, ""))) warnings.push("Usa um número IP em vez de um nome. Sites legítimos raramente fazem isso.");
    if (url.hostname.split(".").length > 5) warnings.push("Muitos subdomínios. O dono real é só o final do endereço: " + baseDomain(url.hostname));
    if (url.port) warnings.push("Porta fora do padrão: " + url.port);
    return { url: url.href, host: url.hostname, site: baseDomain(url.hostname), path: url.pathname, hash: url.hash, params, clean: clean.href, nested, warnings };
  }

  /* ---- cookies ---- */
  const COOKIE_CATALOG = [
    [/^_ga(_|$)|^_gid$|^_gat|^__utm/, "Google Analytics", "Numera você para contar visitas e páginas vistas.", "analytics"],
    [/^_gcl_|^_gac_|^IDE$|^DSID$|^test_cookie$|^__gads$|^__gpi/, "Google Ads", "Liga cliques em anúncios às compras feitas depois.", "ads"],
    [/^(NID|1P_JAR|AEC|SOCS|CONSENT|OTZ|ANID)$/, "Google", "Preferências e identificação do navegador nos serviços do Google.", "analytics"],
    [/^(__Secure-)?(1PSID|3PSID|SID|HSID|SSID|APISID|SAPISID|1PAPISID|3PAPISID|LSID)/, "Google", "Mantém sua conta Google conectada.", "login"],
    [/^_fb[pc]$|^fr$|^datr$|^sb$/, "Meta (Facebook)", "Reconhece o navegador para anúncios e segurança do Facebook.", "ads"],
    [/^c_user$|^xs$/, "Meta (Facebook)", "Mantém sua conta conectada.", "login"],
    [/^_tt|^ttclid|^tt_/, "TikTok", "Mede anúncios do TikTok.", "ads"],
    [/^_uet(sid|vid)|^MUID$|^_clck$|^_clsk$|^CLID$/, "Microsoft", "Mede anúncios do Bing e uso da página (Clarity).", "analytics"],
    [/^(li_sugr|bcookie|bscookie|lidc|UserMatchHistory|AnalyticsSyncHistory|li_gc)$/, "LinkedIn", "Identifica o navegador para anúncios do LinkedIn.", "ads"],
    [/^_pin_unauth$|^_pinterest/, "Pinterest", "Mede anúncios do Pinterest.", "ads"],
    [/^(guest_id|personalization_id|muc_ads)/, "X (Twitter)", "Identifica visitantes para anúncios.", "ads"],
    [/^_hj/, "Hotjar", "Acompanha a sessão para gravar o uso da página.", "session"],
    [/^(uuid2|anj)$/, "Xandr (Microsoft)", "Identificador de anúncios entre sites.", "ads"],
    [/^(cto_|uid$)/, "Criteo ou similar", "Identificador de anúncios personalizados.", "ads"],
    [/^AMCV|^s_(vi|cc|sq|fid)$|^demdex$/, "Adobe Analytics", "Mede visitas.", "analytics"],
    [/^(hubspotutk|__hs)/, "HubSpot", "Liga suas visitas a uma ficha de contato.", "analytics"],
    [/^mp_|^amplitude|^AMP_|^ajs_|^ph_/, "Análise de produto", "Registra ações dentro do site.", "analytics"],
    [/^(cf_clearance|__cf_bm|_cfuvid|cf_chl)/, "Cloudflare", "Prova que você não é um robô.", "security"],
    [/^(datadome|_px|_abck|bm_sz|ak_bmsc|incap_ses|visid_incap|reese84)/, "Proteção contra robôs", "Diferencia pessoas de robôs. Também identifica o aparelho.", "security"],
    [/^(OptanonConsent|OptanonAlertBoxClosed|CookieConsent|euconsent|didomi|cookieyes|cookielawinfo)/i, "Aviso de cookies", "Guarda o que você aceitou ou recusou.", "pref"],
    [/csrf|xsrf/i, "O próprio site", "Impede que outro site envie formulários em seu nome.", "security"],
    [/^(PHPSESSID|JSESSIONID|ASP\.NET_SessionId|connect\.sid|sessionid|laravel_session|_session_id|ci_session)$/i, "O próprio site", "Lembra quem você é enquanto navega (login, carrinho).", "login"],
    [/lang|locale|theme|currency|timezone|country/i, "O próprio site", "Guarda uma preferência, como idioma ou tema.", "pref"],
    [/sess|auth|token|login|logged/i, "O próprio site", "Parece manter seu login. Apagar desconecta você.", "login"]
  ];
  const COOKIE_KIND = {
    ads: "Publicidade", analytics: "Medição", session: "Gravação de sessão", login: "Login", security: "Segurança", pref: "Preferência", unknown: "Não identificado"
  };
  function explainCookie(cookie, now) {
    let owner = "", text = "Finalidade não identificada pelo nome.", kind = "unknown";
    for (const [re, who, what, k] of COOKIE_CATALOG) if (re.test(cookie.name)) { owner = who; text = what; kind = k; break; }
    if (kind === "unknown") {
      const known = lookup(String(cookie.domain).replace(/^\./, ""));
      if (known && known.category !== "cdn") {
        owner = known.company;
        text = T.CATEGORIES[known.category].text;
        kind = known.category === "ads" || known.category === "social" || known.category === "data" ? "ads" : known.category === "session" ? "session" : "analytics";
      }
    }
    const issues = [];
    if (!cookie.secure) issues.push("Sem Secure: pode viajar sem criptografia.");
    if (!cookie.httpOnly && kind === "login") issues.push("Sem HttpOnly: um script malicioso na página conseguiria copiar.");
    if ((cookie.sameSite === "no_restriction" || cookie.sameSite === "none") && kind !== "ads") issues.push("SameSite=None: é enviado também quando outro site chama este.");
    const days = cookie.expires ? Math.round((cookie.expires * 1000 - now) / 86400000) : 0;
    if (days > 400) issues.push("Validade acima de 400 dias.");
    const life = !cookie.expires ? "Some ao fechar o navegador" : days <= 0 ? "Vence hoje" : days < 60 ? `Vence em ${days} dia${days > 1 ? "s" : ""}` : `Vence em ${Math.round(days / 30)} meses`;
    return { owner, text, kind, kindLabel: COOKIE_KIND[kind], issues, life };
  }

  /* ---- cabeçalhos de segurança ---- */
  function auditHeaders(headers, url) {
    const get = (name) => { const h = (headers || []).find((x) => x.name.toLowerCase() === name); return h ? h.value : ""; };
    const https = /^https:/.test(url);
    const csp = get("content-security-policy");
    const hsts = get("strict-transport-security");
    const age = Number((/max-age="?(\d+)/i.exec(hsts) || [])[1] || 0);
    const scriptSrc = (/(?:^|;)\s*script-src\s+([^;]*)/i.exec(csp) || /(?:^|;)\s*default-src\s+([^;]*)/i.exec(csp) || [])[1] || "";
    const weakCsp = !!csp && (!scriptSrc || (/'unsafe-inline'/.test(scriptSrc) && !/'nonce-|'sha\d|'strict-dynamic'/.test(scriptSrc)) || /(^|\s)\*(\s|$)/.test(scriptSrc));
    const checks = [
      { id: "https", label: "Conexão criptografada (HTTPS)", ok: https, points: 30, value: https ? "Sim" : "Não", text: "Ninguém no caminho consegue ler ou alterar a página." },
      { id: "hsts", label: "HSTS", ok: age >= 15552000, half: age > 0, points: 15, value: hsts, text: "Obriga o navegador a sempre usar HTTPS neste site." },
      { id: "csp", label: "Content-Security-Policy", ok: !!csp && !weakCsp, half: weakCsp, points: 25, value: csp, text: weakCsp ? "Existe, mas permite scripts soltos na página ou de qualquer origem." : "Limita de onde scripts podem vir. Principal defesa contra código injetado (XSS)." },
      { id: "frame", label: "Proteção contra moldura", ok: /frame-ancestors/i.test(csp) || /^(deny|sameorigin)/i.test(get("x-frame-options")), points: 10, value: get("x-frame-options") || (/frame-ancestors[^;]*/i.exec(csp) || [""])[0], text: "Impede outro site de embutir este para enganar seus cliques (clickjacking)." },
      { id: "nosniff", label: "X-Content-Type-Options", ok: /nosniff/i.test(get("x-content-type-options")), points: 8, value: get("x-content-type-options"), text: "Impede que um arquivo comum seja executado como script." },
      { id: "referrer", label: "Referrer-Policy", ok: !!get("referrer-policy") && !/unsafe-url/i.test(get("referrer-policy")), points: 7, value: get("referrer-policy"), text: "Controla quanto do endereço atual é contado aos outros sites." },
      { id: "permissions", label: "Permissions-Policy", ok: !!get("permissions-policy"), points: 5, value: get("permissions-policy"), text: "Limita câmera, microfone e localização para conteúdo embutido." }
    ];
    const total = checks.reduce((s, c) => s + c.points, 0);
    const got = checks.reduce((s, c) => s + (c.ok ? c.points : c.half ? c.points / 2 : 0), 0);
    const score = Math.round((got / total) * 100);
    const grade = !https ? "F" : score >= 90 ? "A" : score >= 75 ? "B" : score >= 60 ? "C" : score >= 45 ? "D" : "E";
    const leaks = ["server", "x-powered-by", "x-aspnet-version", "x-generator", "via"].map((n) => [n, get(n)]).filter(([, v]) => v).map(([name, value]) => ({ name, value }));
    return { checks, score, grade, leaks };
  }

  /* ---- tecnologias ---- */
  const TECH = [
    ["WordPress", /wp-(content|includes)\//], ["WooCommerce", /woocommerce/i], ["Shopify", /cdn\.shopify\.com/], ["VTEX", /vtex(assets|commercestable|img)?\./i],
    ["Wix", /static\.wixstatic\.com|parastorage\.com/], ["Squarespace", /squarespace\.com/], ["Webflow", /webflow\./], ["Drupal", /\/sites\/(default|all)\//], ["Joomla", /\/media\/jui\//],
    ["Magento", /\/static\/version\d+\/frontend\//], ["Next.js", /\/_next\/static\//], ["Nuxt", /\/_nuxt\//], ["Gatsby", /\/page-data\//], ["Angular", /ng-version=/], ["React", /data-reactroot|react(-dom)?(\.production)?(\.min)?\.js/],
    ["Vue", /vue(\.runtime)?(\.global)?(\.prod)?(\.min)?\.js|data-v-[0-9a-f]{8}/], ["Svelte", /svelte-[a-z0-9]{6}/], ["jQuery", /jquery[-.\d]*(\.min|\.slim)*\.js/i], ["Bootstrap", /bootstrap(\.bundle)?(\.min)?\.(css|js)/i],
    ["Tailwind CSS", /tailwind/i], ["Laravel", /laravel/i], ["ASP.NET", /__VIEWSTATE|\.aspx/], ["Blazor", /_framework\/blazor/], ["Cloudflare", /\/cdn-cgi\//], ["reCAPTCHA", /recaptcha/i], ["Google Tag Manager", /googletagmanager\.com\/gtm/]
  ];
  const TECH_HEADER = [["server", /cloudflare/i, "Cloudflare"], ["server", /nginx/i, "nginx"], ["server", /apache/i, "Apache"], ["server", /iis/i, "Microsoft IIS"], ["server", /litespeed/i, "LiteSpeed"], ["server", /vercel/i, "Vercel"], ["server", /gws|esf/i, "Google Front End"], ["x-powered-by", /php/i, "PHP"], ["x-powered-by", /express/i, "Express (Node.js)"], ["x-powered-by", /asp\.net/i, "ASP.NET"], ["x-powered-by", /next/i, "Next.js"], ["via", /cloudfront/i, "Amazon CloudFront"], ["x-served-by", /cache-/i, "Fastly"], ["x-amz-cf-id", /./, "Amazon CloudFront"], ["x-akamai-transformed", /./, "Akamai"]];
  function detectTech(html, urls, headers) {
    const found = new Set();
    const text = html + "\n" + urls.join("\n");
    for (const [name, re] of TECH) if (re.test(text)) found.add(name);
    for (const [header, re, name] of TECH_HEADER) if ((headers || []).some((h) => h.name.toLowerCase() === header && re.test(h.value))) found.add(name);
    const gen = /<meta[^>]+name=["']generator["'][^>]+content=["']([^"']{1,80})/i.exec(html);
    if (gen) found.add(gen[1]);
    return [...found];
  }

  /* ---- o que a página expõe (OSINT): recebe um Document inerte do DOMParser ---- */
  const SOCIAL = [["Instagram", /(^|\.)instagram\.com$/], ["Facebook", /(^|\.)(facebook\.com|fb\.com)$/], ["LinkedIn", /(^|\.)linkedin\.com$/], ["X (Twitter)", /(^|\.)(twitter\.com|x\.com)$/], ["YouTube", /(^|\.)youtube\.com$/], ["TikTok", /(^|\.)tiktok\.com$/], ["GitHub", /(^|\.)github\.com$/], ["Telegram", /(^|\.)(t\.me|telegram\.me)$/], ["WhatsApp", /(^|\.)(wa\.me|api\.whatsapp\.com)$/], ["Discord", /(^|\.)(discord\.gg|discord\.com)$/], ["Pinterest", /(^|\.)pinterest\.com$/], ["Reddit", /(^|\.)reddit\.com$/], ["Threads", /(^|\.)threads\.(net|com)$/], ["Bluesky", /(^|\.)bsky\.app$/]];
  function extractIntel(doc, pageUrl) {
    const uniq = (list, max) => [...new Set(list.filter(Boolean))].slice(0, max);
    const abs = (href) => { try { return new URL(href, pageUrl).href; } catch (_) { return ""; } };
    const attrs = (sel, name) => [...doc.querySelectorAll(sel)].map((e) => e.getAttribute(name) || "");
    const page = baseDomain(hostOf(pageUrl));
    const links = uniq(attrs("a[href]", "href").map(abs).filter((u) => /^https?:/.test(u)), 3000);
    const clone = doc.body ? doc.body.cloneNode(true) : null;
    if (clone) for (const e of clone.querySelectorAll("script,style,noscript")) e.remove();
    const text = clone ? clone.textContent : "";
    const emails = uniq([...attrs('a[href^="mailto:" i]', "href").map((m) => { try { return decodeURIComponent(m.slice(7).split("?")[0]).toLowerCase(); } catch (_) { return ""; } }), ...(text.match(/[a-z0-9._%+-]{1,64}@[a-z0-9.-]{1,190}\.[a-z]{2,24}\b/gi) || []).map((e) => e.toLowerCase())].filter((e) => !/\.(png|jpe?g|gif|webp|svg|css|js)$/.test(e)), 100);
    const phones = uniq([...attrs('a[href^="tel:" i]', "href").map((t) => t.slice(4).trim()), ...(text.match(/(?:\+55\s?)?\(?\b[1-9]{2}\)?[\s-]?9?\d{4}[-\s]\d{4}\b/g) || []).map((t) => t.trim())], 60);
    const cnpj = uniq(text.match(/\b\d{2}\.\d{3}\.\d{3}\/\d{4}-\d{2}\b/g) || [], 20);
    const social = [];
    for (const link of links) {
      const host = hostOf(link);
      const net = SOCIAL.find(([, re]) => re.test(host));
      if (net && !/\/(sharer|share|intent|dialog)\b/.test(link) && new URL(link).pathname.length > 1) social.push({ net: net[0], url: link });
    }
    const comments = [];
    const walker = doc.createTreeWalker(doc, 128);
    while (walker.nextNode() && comments.length < 60) { const c = walker.currentNode.data.trim(); if (c.length > 3 && !/^\[if|^\/?ko\b|^\$/.test(c)) comments.push(c.slice(0, 400)); }
    return {
      emails, phones, cnpj, social: social.slice(0, 60), comments,
      metas: [...doc.querySelectorAll("meta[name],meta[property]")].map((m) => ({ name: m.getAttribute("name") || m.getAttribute("property"), value: (m.getAttribute("content") || "").slice(0, 400) })).filter((m) => m.value).slice(0, 80),
      forms: [...doc.querySelectorAll("form")].slice(0, 40).map((f) => {
        const action = abs(f.getAttribute("action") || pageUrl);
        return { action, method: (f.getAttribute("method") || "get").toUpperCase(), password: !!f.querySelector('input[type="password" i]'), hidden: [...f.querySelectorAll('input[type="hidden" i]')].map((i) => i.getAttribute("name")).filter(Boolean).slice(0, 30), insecure: /^http:/.test(action), external: baseDomain(hostOf(action)) !== page };
      }),
      internal: links.filter((u) => baseDomain(hostOf(u)) === page).slice(0, 500),
      external: uniq(links.map(hostOf).filter((h) => baseDomain(h) !== page), 200),
      subdomains: uniq(links.map(hostOf).filter((h) => baseDomain(h) === page), 100),
      scripts: uniq(attrs("script[src]", "src").map(abs), 200),
      noIntegrity: [...doc.querySelectorAll("script[src]")].filter((s) => !s.hasAttribute("integrity") && baseDomain(hostOf(abs(s.getAttribute("src")))) !== page).length,
      frames: uniq(attrs("iframe[src]", "src").map(abs), 60)
    };
  }

  /* ---- exportação ---- */
  function toHar(list, version) {
    const pairs = (hs) => (hs || []).map((h) => ({ name: h.name, value: isSecretHeader(h.name) ? "[removido]" : h.value }));
    return {
      log: {
        version: "1.2", creator: { name: "Ágora", version }, pages: [],
        entries: list.map((r) => ({
          startedDateTime: new Date(r.time).toISOString(), time: r.duration || 0,
          request: { method: r.method, url: r.url, httpVersion: "", cookies: [], headers: pairs(r.reqHeaders), queryString: (() => { try { return [...new URL(r.url).searchParams].map(([name, value]) => ({ name, value })); } catch (_) { return []; } })(), headersSize: -1, bodySize: r.sent || 0, ...(r.body ? { postData: { mimeType: "", text: maskText(r.body) } } : {}) },
          response: { status: r.status || 0, statusText: "", httpVersion: "", cookies: [], headers: pairs(r.resHeaders), content: { size: r.received || 0, mimeType: r.mime || "" }, redirectURL: "", headersSize: -1, bodySize: r.received || 0 },
          cache: {}, timings: { send: 0, wait: r.duration || 0, receive: 0 }, serverIPAddress: r.ip || "", _blocked: !!r.blocked, _tracker: r.tracker ? r.company : ""
        }))
      }
    };
  }
  function toCsv(rows) {
    // Prefixo ' evita que planilha execute célula começada por = + - @.
    const cell = (v) => { let s = String(v ?? ""); if (/^[=+\-@\t\r]/.test(s)) s = "'" + s; return `"${s.replace(/"/g, '""')}"`; };
    return "\ufeff" + rows.map((r) => r.map(cell).join(";")).join("\r\n");
  }

  const APIS = {
    canvas: ["Impressão digital por imagem", "Desenha algo invisível e lê o resultado, que varia de aparelho para aparelho.", 3],
    webgl: ["Modelo da placa de vídeo", "Pergunta qual é o chip gráfico do aparelho.", 3],
    audio: ["Impressão digital por áudio", "Processa um som inaudível para reconhecer o aparelho.", 3],
    webrtc: ["Conexão direta (WebRTC)", "Usada em chamadas de vídeo. Também pode revelar endereços da rede.", 2],
    plugins: ["Lista de plugins", "Pergunta quais plugins o navegador tem.", 1],
    hardware: ["Dados do processador e memória", "Pergunta a quantidade de núcleos ou memória.", 1],
    battery: ["Nível da bateria", "Lê a carga da bateria.", 2],
    beacon: ["Envio em segundo plano", "Manda dados para um servidor, inclusive quando você sai da página.", 1],
    geolocation: ["Localização", "Pediu sua posição. O navegador só entrega se você permitir.", 3],
    devices: ["Lista de câmeras e microfones", "Conta quantos dispositivos de áudio e vídeo existem.", 2],
    camera: ["Câmera ou microfone", "Pediu acesso à câmera ou ao microfone.", 3],
    screen: ["Captura de tela", "Pediu para gravar a tela.", 3],
    clipboard: ["Área de transferência", "Tentou ler o que você copiou.", 3],
    notification: ["Notificações", "Pediu permissão para enviar notificações.", 1],
    serviceworker: ["Service worker", "Instalou um script que continua disponível em segundo plano para este site.", 1],
    wasm: ["WebAssembly", "Executa código compilado. Comum em jogos e editores; também usado em mineração.", 1],
    payment: ["Pagamento", "Abriu a tela de pagamento do navegador.", 1],
    credentials: ["Credenciais", "Pediu uma senha salva ou chave de acesso.", 1]
  };

  const bytes = (n) => (n >= 1048576 ? (n / 1048576).toFixed(1).replace(".", ",") + " MB" : n >= 1024 ? Math.round(n / 1024) + " KB" : (n || 0) + " B");

  root.SMCore = { hostOf, baseDomain, lookup, classify, isIp, TYPES, mask, maskText, isSecretName, isSecretHeader, dissectUrl, explainCookie, COOKIE_KIND, auditHeaders, detectTech, extractIntel, toHar, toCsv, APIS, bytes, CATEGORIES: T.CATEGORIES };
})(typeof globalThis !== "undefined" ? globalThis : this);
if (typeof module !== "undefined") module.exports = globalThis.SMCore;
