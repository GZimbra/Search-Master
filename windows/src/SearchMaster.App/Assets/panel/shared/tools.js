/* Consultas abertas (OSINT) e utilitários locais. */
(function (root) {
  "use strict";
  const C = root.SMCore;
  const get = (url, accept) => root.SMBridge.call("fetch", { url, accept });
  const json = async (url, accept) => {
    const r = await get(url, accept);
    if (r.status === 404) return null;
    if (r.status === 429) throw new Error("O serviço limitou as consultas. Tente de novo em alguns minutos.");
    if (r.status >= 400) throw new Error("O serviço respondeu com erro " + r.status);
    try { return JSON.parse(r.text); } catch (_) { throw new Error("O serviço devolveu uma resposta que não é JSON"); }
  };
  const enc = encodeURIComponent;
  const vcard = (entity, field) => { const list = (entity.vcardArray || [])[1] || []; const item = list.find((v) => v[0] === field); return item ? String([].concat(item[3]).join(" ")).trim() : ""; };

  async function whois(domain) {
    const d = await json("https://rdap.org/domain/" + enc(domain), "application/rdap+json");
    if (!d) return null;
    const when = (action) => { const e = (d.events || []).find((x) => x.eventAction === action); return e ? e.eventDate : ""; };
    const people = [];
    const walk = (list) => { for (const e of list || []) { people.push({ roles: (e.roles || []).join(", "), name: vcard(e, "org") || vcard(e, "fn") || e.handle || "", email: vcard(e, "email") }); walk(e.entities); } };
    walk(d.entities);
    return { name: d.ldhName || domain, created: when("registration"), changed: when("last changed"), expires: when("expiration"), status: d.status || [], ns: (d.nameservers || []).map((n) => n.ldhName), dnssec: !!(d.secureDNS && d.secureDNS.delegationSigned), people };
  }

  const RECORDS = ["A", "AAAA", "CNAME", "MX", "NS", "TXT", "CAA", "SOA"];
  async function dns(host) {
    const ask = (name, type) => json(`https://cloudflare-dns.com/dns-query?name=${enc(name)}&type=${type}`, "application/dns-json");
    const all = await Promise.all(RECORDS.map(async (type) => ({ type, values: (((await ask(host, type)) || {}).Answer || []).map((a) => a.data) })));
    const dmarc = (((await ask("_dmarc." + C.baseDomain(host), "TXT")) || {}).Answer || []).map((a) => a.data);
    const txt = all.find((r) => r.type === "TXT").values.join(" ");
    return { records: all.filter((r) => r.values.length), spf: /v=spf1/.test(txt), dmarc: dmarc.find((v) => /v=DMARC1/i.test(v)) || "" };
  }

  async function subdomains(domain) {
    const list = (await json(`https://crt.sh/?q=${enc("%." + domain)}&output=json`)) || [];
    const names = new Map();
    for (const c of list) for (const n of String(c.name_value || "").split("\n")) {
      const name = n.toLowerCase().replace(/^\*\./, "");
      if (!name.endsWith(domain) || name.includes("@")) continue;
      if (!names.has(name) || names.get(name) < c.not_before) names.set(name, c.not_before);
    }
    return [...names].map(([name, seen]) => ({ name, seen })).sort((a, b) => a.name.localeCompare(b.name));
  }

  async function ipInfo(ip) {
    const [geo, exposed] = await Promise.all([json("https://ipwho.is/" + enc(ip)).catch(() => null), json("https://internetdb.shodan.io/" + enc(ip)).catch(() => null)]);
    return { ip, geo: geo && geo.success !== false ? { country: geo.country, city: geo.city, org: (geo.connection || {}).org || (geo.connection || {}).isp, asn: (geo.connection || {}).asn } : null, exposed: exposed ? { ports: exposed.ports || [], names: exposed.hostnames || [], vulns: exposed.vulns || [], tags: exposed.tags || [] } : null };
  }

  const archive = (host) => json(`https://web.archive.org/cdx/search/cdx?url=${enc(host)}&output=json&fl=timestamp,original,statuscode&collapse=timestamp:6&limit=-40`).then((rows) => (rows || []).slice(1).reverse().map(([t, url, status]) => ({ date: `${t.slice(6, 8)}/${t.slice(4, 6)}/${t.slice(0, 4)}`, status, url: `https://web.archive.org/web/${t}/${url}` })));
  const publicFiles = (host) => Promise.all(["/robots.txt", "/.well-known/security.txt", "/sitemap.xml"].map(async (path) => {
    try { const r = await get(`https://${host}${path}`); return { path, found: r.status === 200 && !/^\s*<(!doctype html|html)/i.test(r.text), status: r.status, text: r.text.slice(0, 20000) }; }
    catch (e) { return { path, found: false, status: 0, text: "", error: e.message }; }
  }));

  /* Só os 5 primeiros caracteres do hash saem do aparelho (k-anonimato). */
  async function passwordLeaks(password) {
    const hash = await digest("SHA-1", password);
    const up = hash.toUpperCase();
    const r = await get("https://api.pwnedpasswords.com/range/" + up.slice(0, 5));
    if (r.status !== 200) throw new Error("O serviço respondeu com erro " + r.status);
    const line = r.text.split(/\r?\n/).find((l) => l.startsWith(up.slice(5) + ":"));
    return line ? Number(line.split(":")[1]) : 0;
  }

  async function digest(algorithm, text) {
    const buf = await crypto.subtle.digest(algorithm, new TextEncoder().encode(text));
    return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
  }

  const fromB64 = (s) => new TextDecoder("utf-8", { fatal: true }).decode(Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/").replace(/\s/g, "")), (c) => c.charCodeAt(0)));
  const toB64 = (s) => { let out = ""; for (const b of new TextEncoder().encode(s)) out += String.fromCharCode(b); return btoa(out); };
  function jwt(text) {
    const parts = text.trim().split(".");
    if (parts.length !== 3) throw new Error("Um JWT tem três partes separadas por ponto.");
    const [head, body] = parts.slice(0, 2).map((p) => JSON.parse(fromB64(p)));
    const notes = [];
    if (/^none$/i.test(head.alg || "")) notes.push("Algoritmo \"none\": o token não tem assinatura.");
    if (body.exp) notes.push((body.exp * 1000 < Date.now() ? "Venceu em " : "Vale até ") + new Date(body.exp * 1000).toLocaleString("pt-BR"));
    else notes.push("Sem data de validade.");
    notes.push("A assinatura não foi conferida.");
    return JSON.stringify(head, null, 2) + "\n\n" + JSON.stringify(body, null, 2) + "\n\n" + notes.join("\n");
  }
  const DECODERS = {
    "Base64 para texto": fromB64, "Texto para Base64": toB64,
    "URL para texto": (s) => decodeURIComponent(s.replace(/\+/g, " ")), "Texto para URL": enc,
    "Hexadecimal para texto": (s) => { const h = s.replace(/(0x|[\s:,])/gi, ""); if (!/^([0-9a-f]{2})+$/i.test(h)) throw new Error("Hexadecimal inválido."); return new TextDecoder().decode(Uint8Array.from(h.match(/../g), (x) => parseInt(x, 16))); },
    "Texto para hexadecimal": (s) => [...new TextEncoder().encode(s)].map((b) => b.toString(16).padStart(2, "0")).join(" "),
    "Abrir JWT": jwt, "Organizar JSON": (s) => JSON.stringify(JSON.parse(s), null, 2),
    "Data Unix": (s) => { const n = Number(s.trim()); if (!n) throw new Error("Digite um número."); return new Date(n > 1e11 ? n : n * 1000).toLocaleString("pt-BR"); }
  };

  /* Serviços externos: abrem em aba nova, o domínio vai na URL. */
  const pivots = (host, domain, url) => [
    ["VirusTotal", "Reputação em dezenas de antivírus", `https://www.virustotal.com/gui/domain/${enc(host)}`],
    ["urlscan.io", "Capturas e conexões vistas por outros", `https://urlscan.io/search/#domain:${enc(host)}`],
    ["Shodan", "Servidores e serviços expostos", `https://www.shodan.io/search?query=${enc("hostname:" + domain)}`],
    ["Censys", "Certificados e hosts", `https://search.censys.io/search?resource=hosts&q=${enc(domain)}`],
    ["SSL Labs", "Teste completo do certificado", `https://www.ssllabs.com/ssltest/analyze.html?d=${enc(host)}&hideResults=on`],
    ["SecurityTrails", "Histórico de DNS", `https://securitytrails.com/domain/${enc(domain)}/dns`],
    ["BuiltWith", "Tecnologias do site", `https://builtwith.com/${enc(domain)}`],
    ["Wayback Machine", "Versões antigas da página", `https://web.archive.org/web/*/${url}`],
    ["Google: documentos", "PDF, planilhas e textos publicados", `https://www.google.com/search?q=${enc(`site:${domain} (filetype:pdf OR filetype:xlsx OR filetype:docx)`)}`],
    ["Google: citações", "Quem fala deste domínio", `https://www.google.com/search?q=${enc(`"${domain}" -site:${domain}`)}`],
    ["GitHub", "Código que cita o domínio", `https://github.com/search?type=code&q=${enc(`"${domain}"`)}`]
  ];

  root.SMTools = { whois, dns, subdomains, ipInfo, archive, publicFiles, passwordLeaks, digest, DECODERS, pivots, json };
})(window);
