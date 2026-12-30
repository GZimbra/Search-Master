/* Tela do painel. Todo dado vindo de site entra por textContent: nada aqui usa innerHTML. */
"use strict";
(() => {
  const C = SMCore, T = SMTools, B = SMBridge;
  const call = (type, args) => B.call(type, args);
  const native = (command, args) => B.call("native", { command, args });
  const $ = (id) => document.getElementById(id);
  const main = $("main"), sheet = $("sheet");

  function h(tag, props, ...kids) {
    const el = document.createElement(tag);
    for (const [k, v] of Object.entries(props || {})) {
      if (v === undefined || v === null || v === false) continue;
      if (k.startsWith("on")) el.addEventListener(k.slice(2), v);
      else if (k === "class") el.className = v;
      else if (k === "value" || k === "checked" || k === "disabled") el[k] = v;
      else el.setAttribute(k, v === true ? "" : v);
    }
    el.append(...kids.flat(3).filter((x) => x !== null && x !== undefined && x !== false && x !== "").map((x) => (x instanceof Node ? x : String(x))));
    return el;
  }
  const clean = (kids) => h("div", {}, ...kids).childNodes;
  const render = (...kids) => main.replaceChildren(...clean(kids));
  const n = (v) => Number(v || 0).toLocaleString("pt-BR");
  const plural = (v, one, many) => `${n(v)} ${v === 1 ? one : many}`;
  const date = (v) => (v ? new Date(v).toLocaleDateString("pt-BR") : "não informado");
  const tag = (text, kind) => h("span", { class: "tag " + (kind || "") }, text);
  const dl = (pairs) => h("dl", {}, pairs.filter(([, v]) => v !== "" && v !== null && v !== undefined).map(([k, v]) => [h("dt", {}, k), h("dd", {}, v)]));
  const link = (url, text) => (/^https?:\/\//i.test(url) ? h("a", { href: url, target: "_blank", rel: "noopener noreferrer" }, text || url) : h("span", {}, text || url));
  const btn = (text, onclick, kind) => h("button", { type: "button", class: "btn " + (kind || ""), onclick }, text);
  const empty = (text) => h("p", { class: "empty" }, text);
  const card = (...kids) => h("section", { class: "card" }, ...kids);
  const toast = (text) => { const t = $("toast"); t.textContent = text; t.classList.add("on"); clearTimeout(toast.t); toast.t = setTimeout(() => t.classList.remove("on"), 3200); };
  const copy = async (text) => { try { await navigator.clipboard.writeText(text); toast("Copiado"); } catch (_) { toast("O sistema não deixou copiar"); } };
  const save = (name, mime, text) => native("save", { name, mime, text }).then(() => toast(`${name} salvo em Downloads`), (e) => toast("Não foi possível salvar: " + e.message));
  const busy = async (button, work) => { button.disabled = true; try { return await work(); } catch (e) { toast(e.message); return undefined; } finally { button.disabled = false; } };

  /* Confirmação dentro da página: diálogo nativo do JavaScript não existe em todo motor. */
  const openSheet = (title, ...kids) => {
    sheet.replaceChildren(h("div", { class: "head" }, h("strong", { class: "grow" }, title), btn("Fechar", () => sheet.close())), h("div", { class: "body" }, ...kids));
    if (!sheet.open) sheet.showModal();
    sheet.scrollTop = 0;
  };
  sheet.addEventListener("click", (e) => { if (e.target === sheet) sheet.close(); });
  const ask = (title, text, action, work) => {
    const go = btn(action, async () => { await busy(go, work); sheet.close(); }, "main");
    openSheet(title, h("p", {}, text), h("div", { class: "actions" }, go, btn("Cancelar", () => sheet.close())));
  };

  const S = { tab: null, tabs: [], section: "resumo", tech: false, epoch: -1, seq: 0, rows: new Map(), dropped: 0, filter: "todos", text: "", paused: false, timer: 0, run: 0 };
  try { S.tech = localStorage.getItem("tech") === "1"; } catch (_) { /* sem armazenamento */ }
  const tab = () => S.tabs.find((t) => t.id === S.tab);
  /* No Windows a coleta só roda com o painel aberto: a página que já estava aberta não tem histórico. */
  const NEEDS_START = ["resumo", "rastreadores", "execucao", "raiox"];
  const reloadCard = () => card(h("p", {}, `O painel só registra enquanto está aberto, para não deixar os sites lentos. Recarregue ${siteOf()} para analisar a página desde o início.`),
    h("p", { class: "small muted" }, "O que estiver digitado e não enviado na página se perde."),
    h("div", { class: "actions" }, btn("Recarregar o site", (e) => busy(e.currentTarget, () => call("reload", { tab: S.tab })), "main")));
  const siteOf = () => { const t = tab(); return t ? C.hostOf(t.url) : ""; };

  async function pull() {
    if (S.tab === null) return false;
    const r = await call("requests", { tab: S.tab, since: S.seq });
    let changed = r.list.length > 0;
    if (r.epoch !== S.epoch) {
      S.rows.clear();
      S.epoch = r.epoch;
      changed = true;
      if (S.seq) { S.seq = 0; return pull(); }
    }
    S.seq = r.seq;
    S.dropped = r.dropped;
    for (const x of r.list) S.rows.set(x.id, x);
    return changed;
  }

  function companies() {
    const map = new Map();
    for (const r of S.rows.values()) {
      if (!r.third) continue;
      const key = r.company + "|" + (r.category || "");
      const c = map.get(key) || { company: r.company, category: r.category, tracker: r.tracker, count: 0, blocked: 0, sent: 0, received: 0, hosts: new Set() };
      c.count++; c.blocked += r.blocked ? 1 : 0; c.sent += r.sent; c.received += r.received; c.tracker = c.tracker || r.tracker; c.hosts.add(r.host);
      map.set(key, c);
    }
    return [...map.values()].sort((a, b) => (b.tracker - a.tracker) || b.count - a.count);
  }

  /* ---------------- resumo ---------------- */
  async function resumo(run) {
    await pull();
    const ctx = await call("context", { tab: S.tab });
    if (run !== S.run) return;
    const rows = [...S.rows.values()];
    const cs = companies(), trackers = cs.filter((c) => c.tracker);
    const blocked = rows.filter((r) => r.blocked).length;
    const live = trackers.filter((c) => c.blocked < c.count);
    const sent = rows.reduce((s, r) => s + r.sent, 0), received = rows.reduce((s, r) => s + r.received, 0);
    const https = /^https:/.test(ctx.url);
    const risky = ctx.apis.filter((a) => C.APIS[a.api][2] >= 3);
    const verdict = !https ? ["bad", "Conexão sem criptografia"] : live.length > 5 || risky.length > 2 ? ["warn", "Este site rastreia bastante"] : live.length ? ["warn", "Este site tem alguns rastreadores"] : trackers.length ? ["ok", "Rastreadores encontrados e bloqueados"] : ["ok", "Nenhum rastreador conhecido encontrado"];
    render(
      h("h2", { class: verdict[0] }, verdict[1]),
      h("p", { class: "muted" }, rows.length
        ? `Para mostrar esta página, ${siteOf()} fez ${plural(rows.length + S.dropped, "pedido", "pedidos")} pela rede. ${cs.length ? `Além dele, ${plural(new Set(cs.map((c) => c.company)).size, "empresa recebeu", "empresas receberam ou tentariam receber")} seu endereço de internet.` : "Nenhuma outra empresa participou."}`
        : "Ainda não há tráfego registrado. Recarregue o site com o painel instalado para ver tudo desde o início."),
      h("div", { class: "facts" },
        fact(rows.length + S.dropped, "pedidos", "trafego"), fact(trackers.length, trackers.length === 1 ? "rastreador" : "rastreadores", "rastreadores"),
        fact(blocked, "bloqueados", "trafego", "bloqueados"), fact(C.bytes(sent), "enviados", "trafego", "enviados"), fact(C.bytes(received), "recebidos", "trafego")),
      h("h3", {}, "Para quem seus dados foram"),
      cs.length ? h("div", { class: "card list" }, cs.slice(0, 8).map(companyRow)) : empty("Só o próprio site."),
      cs.length > 8 && btn(`Ver as ${cs.length} entradas`, () => go("rastreadores")),
      h("h3", {}, "O que a página tentou descobrir"),
      ctx.apis.length ? h("div", { class: "card list" }, ctx.apis.sort((a, b) => C.APIS[b.api][2] - C.APIS[a.api][2]).slice(0, 5).map(apiRow)) : empty("Nenhum recurso sensível foi usado."),
      h("h3", {}, "O que todo site recebe de você"),
      card(h("p", { class: "small muted" }, "Isto vai em qualquer visita, com ou sem rastreador."), dl([
        ["Navegador", navigator.userAgent], ["Idiomas", (navigator.languages || []).join(", ")], ["Fuso horário", Intl.DateTimeFormat().resolvedOptions().timeZone],
        ["Tela", `${screen.width} × ${screen.height}`], ["Endereço IP", "O seu IP público. Uma VPN troca este dado; o modo privado não."]
      ]))
    );
  }
  const fact = (value, label, section, filter) => h("button", { type: "button", onclick: () => { if (filter) S.filter = filter; else if (section === "trafego") S.filter = "todos"; go(section); } }, h("b", {}, typeof value === "number" ? n(value) : value), h("span", {}, label));
  const catLabel = (c) => (c && C.CATEGORIES[c] ? C.CATEGORIES[c].label : "Outra empresa");
  const catKind = (c) => { const r = c && C.CATEGORIES[c] ? C.CATEGORIES[c].risk : 0; return r >= 3 ? "bad" : r === 2 ? "warn" : ""; };
  function companyRow(c) {
    return h("button", { type: "button", class: "row", onclick: () => companySheet(c) },
      h("div", { class: "grow" }, h("strong", {}, c.company), h("div", {}, tag(catLabel(c.category), catKind(c.category)), c.blocked ? tag(c.blocked === c.count ? "Bloqueado" : `${n(c.blocked)} de ${n(c.count)} bloqueados`, "ok") : null)),
      h("div", { class: "end" }, plural(c.count, "pedido", "pedidos"), h("br"), C.bytes(c.sent) + " enviados"));
  }
  function companySheet(c) {
    openSheet(c.company,
      h("p", {}, c.category ? C.CATEGORIES[c.category].text : "Empresa ou serviço chamado pela página. Não está na lista de rastreadores conhecidos."),
      dl([["Tipo", catLabel(c.category)], ["Pedidos", n(c.count)], ["Bloqueados", n(c.blocked)], ["Enviado", C.bytes(c.sent)], ["Recebido", C.bytes(c.received)], ["Servidores", [...c.hosts].join(", ")]]),
      h("div", { class: "actions" }, btn("Ver os pedidos", () => { sheet.close(); S.filter = "todos"; S.text = [...c.hosts][0]; go("trafego"); }, "main")));
  }
  function apiRow(a) {
    const [name, text, risk] = C.APIS[a.api];
    return h("div", { class: "row" }, h("div", { class: "grow" }, h("strong", {}, name), h("div", { class: "small muted" }, text), S.tech && a.by ? h("div", { class: "mono muted" }, "Chamado por " + a.by) : null), h("div", { class: "end" }, tag(risk >= 3 ? "Sensível" : risk === 2 ? "Atenção" : "Comum", risk >= 3 ? "bad" : risk === 2 ? "warn" : ""), h("br"), `${n(a.count)}×`));
  }

  /* ---------------- tráfego ---------------- */
  const FILTERS = [["todos", "Todos", () => true], ["terceiros", "Outras empresas", (r) => r.third], ["rastreadores", "Rastreadores", (r) => r.tracker], ["bloqueados", "Bloqueados", (r) => r.blocked], ["enviados", "Enviaram dados", (r) => r.sent > 0 && !/^(GET|HEAD|OPTIONS)$/.test(r.method)], ["api", "APIs", (r) => /xmlhttprequest|fetch|websocket|json/i.test(r.type)], ["erros", "Erros", (r) => (r.error && !r.blocked) || r.status >= 400]];
  const PAGE = 300;
  let limit = PAGE;
  async function trafego(run) {
    const options = await call("options", {});
    await pull();
    if (run !== S.run) return;
    limit = PAGE;
    const list = h("div", { class: "card list" }), count = h("p", { class: "small muted" }), more = h("div", {});
    const nodes = new Map();
    const draw = () => {
      const pass = FILTERS.find((f) => f[0] === S.filter)[2], q = S.text.trim().toLowerCase();
      const rows = [...S.rows.values()].filter((r) => pass(r) && (!q || r.url.toLowerCase().includes(q) || r.company.toLowerCase().includes(q) || r.type.includes(q) || String(r.status) === q));
      const shown = rows.slice(0, limit);
      const keep = new Set(shown.map((r) => r.id));
      for (const [id, x] of nodes) if (!keep.has(id)) { x.el.remove(); nodes.delete(id); }
      shown.forEach((r, i) => {
        let x = nodes.get(r.id);
        if (!x || x.rev !== r.rev) { const el = trafficRow(r); if (x) x.el.replaceWith(el); x = { el, rev: r.rev }; nodes.set(r.id, x); }
        if (list.children[i] !== x.el) list.insertBefore(x.el, list.children[i] || null);
      });
      list.hidden = !shown.length;
      count.textContent = shown.length ? `${plural(rows.length, "pedido", "pedidos")}, do primeiro ao mais recente${S.dropped ? `. Os ${n(S.dropped)} mais antigos já saíram da memória` : ""}` : "Nenhum pedido com este filtro.";
      more.replaceChildren(rows.length > limit ? btn(`Mostrar mais ${Math.min(PAGE, rows.length - limit)}`, () => { limit += PAGE; draw(); }) : "");
    };
    const chips = h("div", { class: "chips" }, FILTERS.map(([id, label]) => h("button", { type: "button", "aria-pressed": String(S.filter === id), onclick: (e) => { S.filter = id; for (const b of chips.children) b.setAttribute("aria-pressed", String(b === e.currentTarget)); limit = PAGE; draw(); } }, label)));
    const pause = btn(S.paused ? "Continuar" : "Pausar", () => { S.paused = !S.paused; pause.textContent = S.paused ? "Continuar" : "Pausar"; });
    const stamp = () => new Date().toISOString().slice(0, 16).replace(/[:T]/g, "-");
    render(
      h("h2", {}, "Tráfego"), h("p", { class: "muted" }, "Cada linha é um pedido que a página fez pela rede. Toque para ver o que foi e o que voltou."),
      h("input", { type: "search", placeholder: "Filtrar por endereço, empresa ou código", "aria-label": "Filtrar pedidos", value: S.text, oninput: (e) => { S.text = e.target.value; draw(); } }),
      chips,
      h("div", { class: "actions" }, pause, btn("Limpar", async () => { await call("clear", { tab: S.tab }); await pull(); draw(); }),
        btn("Exportar HAR", async () => save(`trafego-${siteOf()}-${stamp()}.har`, "application/json", JSON.stringify(C.toHar(await call("export", { tab: S.tab }), "1.0"), null, 1))),
        btn("Exportar CSV", async () => save(`trafego-${siteOf()}-${stamp()}.csv`, "text/csv", C.toCsv([["hora", "metodo", "url", "tipo", "status", "empresa", "categoria", "terceiro", "bloqueado", "enviado", "recebido", "ip"], ...[...S.rows.values()].map((r) => [new Date(r.time).toISOString(), r.method, r.url, r.type, r.status, r.company, r.category, r.third, r.blocked, r.sent, r.received, r.ip])])))),
      setting("Guardar o conteúdo das respostas", "Mostra também o texto que os servidores devolvem. Usa mais memória e vale para os próximos pedidos.", options.responses, (on) => call("options", { responses: on })),
      tab() && tab().partial && reloadCard(), count, list, more);
    draw();
    return draw;
  }
  function statusTag(r) {
    if (r.blocked) return tag("Bloqueado", "ok");
    if (r.error) return tag("Falhou", "warn");
    if (!r.status) return tag(r.done ? "Sem resposta" : "Em andamento");
    return tag(String(r.status), r.status >= 400 ? "warn" : "");
  }
  function trafficRow(r) {
    let path = r.url;
    try { const u = new URL(r.url); path = u.pathname + u.search; } catch (_) { /* URL incomum */ }
    return h("button", { type: "button", class: "row", onclick: () => requestSheet(r) },
      h("div", { class: "grow" }, h("strong", { class: "one" }, r.host || r.url), S.tech ? h("span", { class: "one mono muted" }, `${r.method} ${path}`) : h("span", { class: "one small muted" }, `${C.TYPES[r.type] || "Outro"}${r.third ? " de " + r.company : " do próprio site"}`),
        h("div", {}, statusTag(r), r.tracker ? tag(catLabel(r.category), catKind(r.category)) : null, !/^(GET|HEAD|OPTIONS)$/.test(r.method) && r.sent ? tag("Enviou dados", "warn") : null)),
      h("div", { class: "end" }, r.cached && !r.received ? "Do cache" : C.bytes(r.received), S.tech && r.duration ? [h("br"), `${Math.round(r.duration)} ms`] : null));
  }
  async function requestSheet(brief) {
    const r = await call("request", { tab: S.tab, id: brief.id });
    if (!r) { toast("Este pedido já saiu da memória"); return; }
    let reveal = false;
    const draw = () => {
      let params = [];
      try { params = [...new URL(r.url).searchParams]; } catch (_) { /* sem parâmetros */ }
      const secret = (name, value) => (reveal || !C.isSecretName(name) ? value : C.mask(value));
      const headers = (list) => h("div", { class: "mono" }, dl(list.map((x) => [x.name, reveal || !C.isSecretHeader(x.name) ? x.value : C.mask(x.value)])));
      const cookieHeader = (r.reqHeaders.find((x) => x.name.toLowerCase() === "cookie") || {}).value || "";
      const who = r.third ? r.company : "o próprio site";
      const story = r.blocked ? `A página tentou falar com ${who} e o navegador impediu. Nada foi enviado.`
        : `A página pediu ${({ script: "um script", image: "uma imagem", stylesheet: "o visual", font: "uma fonte", main_frame: "a página" })[r.type] || "dados"} para ${who}. Foram ${C.bytes(r.sent)} de ida e ${C.bytes(r.received)} de volta${r.cached ? ", lidos do cache do aparelho" : ""}.`;
      openSheet(r.host,
        h("p", {}, story), r.category && h("p", { class: "muted" }, C.CATEGORIES[r.category].text),
        r.url.startsWith("http:") && h("p", { class: "bad" }, "Sem criptografia: qualquer um na mesma rede consegue ler."),
        h("h3", {}, "O que foi enviado"),
        params.length ? dl(params.map(([k, v]) => [k, secret(k, v) || "(vazio)"])) : h("p", { class: "small muted" }, "Nenhum parâmetro no endereço."),
        cookieHeader && dl([["Cookies", cookieHeader.split(";").map((c) => c.split("=")[0].trim()).join(", ")]]),
        r.body && h("pre", {}, pretty(r.body, reveal)),
        r.response && [h("h3", {}, "O que voltou"), h("pre", {}, pretty(r.response, reveal))],
        h("h3", {}, "Detalhes"),
        dl([["Endereço", h("span", { class: "mono" }, reveal ? r.url : maskUrl(r.url))], ["Método", r.method], ["Tipo", C.TYPES[r.type] || r.type], ["Resposta", r.status || r.error || "sem resposta"], ["Formato", r.mime], ["Servidor", r.ip], ["Duração", r.duration ? Math.round(r.duration) + " ms" : ""], ["Pedido por", r.from], ["Redirecionou para", r.redirect]]),
        h("details", { open: S.tech }, h("summary", {}, `Cabeçalhos enviados (${r.reqHeaders.length})`), headers(r.reqHeaders)),
        h("details", { open: S.tech }, h("summary", {}, `Cabeçalhos recebidos (${r.resHeaders.length})`), headers(r.resHeaders)),
        h("div", { class: "actions" }, btn(reveal ? "Esconder senhas e tokens" : "Mostrar senhas e tokens", () => { reveal = !reveal; draw(); }), btn("Copiar endereço", () => copy(r.url)), btn("Copiar como cURL", () => copy(curl(r, reveal)))));
    };
    draw();
  }
  const maskUrl = (url) => { const at = url.indexOf("?"); return at < 0 ? url : url.slice(0, at + 1) + C.maskText(url.slice(at + 1)); };
  /* Mascara pelo nome do campo antes de decodificar: um "&" dentro da senha não a deixa vazar. */
  const pretty = (text, reveal) => {
    try { return JSON.stringify(JSON.parse(text), (k, v) => (!reveal && k && C.isSecretName(k) && v !== null && typeof v !== "object" ? C.mask(v) : v), 2); } catch (_) { /* não é JSON */ }
    if (!/^[\w%.\-[\]]+=/.test(text) || /\s/.test(text)) return reveal ? text : C.maskText(text);
    const dec = (v) => { try { return decodeURIComponent(v.replace(/\+/g, " ")); } catch (_) { return v; } };
    return text.split("&").map((p) => { const at = p.indexOf("="), k = dec(at < 0 ? p : p.slice(0, at)), v = at < 0 ? "" : dec(p.slice(at + 1)); return `${k} = ${!reveal && v && C.isSecretName(k) ? C.mask(v) : v}`; }).join("\n");
  };
  const curl = (r, reveal) => {
    const q = (s) => "'" + String(s).replace(/'/g, "'\\''") + "'";
    return ["curl " + q(r.url), "-X " + r.method, ...r.reqHeaders.filter((x) => !/^(host|content-length|accept-encoding|connection)$/i.test(x.name) && (reveal || !C.isSecretHeader(x.name))).map((x) => "-H " + q(`${x.name}: ${x.value}`)), ...(r.body ? ["--data-raw " + q(reveal ? r.body : C.maskText(r.body))] : [])].join(" \\\n  ");
  };

  /* ---------------- rastreadores ---------------- */
  async function rastreadores(run) {
    await pull();
    if (run !== S.run) return;
    const cs = companies(), groups = new Map();
    for (const c of cs) { const k = c.category || "outros"; if (!groups.has(k)) groups.set(k, []); groups.get(k).push(c); }
    const order = [...groups].sort((a, b) => ((C.CATEGORIES[b[0]] || { risk: -1 }).risk) - ((C.CATEGORIES[a[0]] || { risk: -1 }).risk));
    const known = cs.filter((c) => c.tracker);
    render(
      h("h2", {}, known.length ? `${plural(known.length, "rastreador encontrado", "rastreadores encontrados")}` : "Nenhum rastreador conhecido"),
      h("p", { class: "muted" }, "Empresas que a página chamou, agrupadas pelo que fazem com os seus dados. Um rastreador novo ou próprio do site pode não estar na lista."),
      order.map(([k, list]) => [h("h3", {}, C.CATEGORIES[k] ? C.CATEGORIES[k].label : "Outras empresas e serviços"), h("p", { class: "small muted" }, C.CATEGORIES[k] ? C.CATEGORIES[k].text : "Não estão na lista de rastreadores. Ainda assim recebem seu IP."), h("div", { class: "card list" }, list.map(companyRow))]),
      !cs.length && empty("A página não chamou outras empresas."));
  }

  /* ---------------- cookies ---------------- */
  let cookieScope = "site";
  async function cookies(run) {
    const list = await call("cookies");
    if (run !== S.run) return;
    const now = Date.now(), here = C.baseDomain(siteOf());
    const rows = list.map((c) => ({ ...c, site: C.baseDomain(c.domain), info: C.explainCookie(c, now) }));
    const scoped = rows.filter((c) => cookieScope === "todos" || c.site === here || C.baseDomain(C.hostOf(c.partition)) === here);
    const kinds = {};
    for (const c of scoped) kinds[c.info.kind] = (kinds[c.info.kind] || 0) + 1;
    const groups = new Map();
    for (const c of scoped) { if (!groups.has(c.site)) groups.set(c.site, []); groups.get(c.site).push(c); }
    const scope = (id, label) => h("button", { type: "button", "aria-pressed": String(cookieScope === id), onclick: () => { cookieScope = id; go("cookies"); } }, label);
    render(
      h("h2", {}, plural(scoped.length, "cookie guardado", "cookies guardados")),
      h("p", { class: "muted" }, "Cookie é um bilhete que o site deixa no navegador e recebe de volta a cada visita. Serve para manter seu login e também para reconhecer você."),
      h("div", { class: "chips" }, here ? scope("site", `Deste site`) : null, scope("todos", `Todos (${n(rows.length)})`)),
      scoped.length ? h("p", {}, Object.entries(kinds).sort((a, b) => b[1] - a[1]).map(([k, v]) => tag(`${C.COOKIE_KIND[k]}: ${v}`, k === "ads" || k === "session" ? "bad" : k === "analytics" ? "warn" : ""))) : empty("Nenhum cookie aqui."),
      [...groups].sort((a, b) => b[1].length - a[1].length).map(([site, items]) => h("details", { class: "card", open: groups.size === 1 || site === here },
        h("summary", {}, h("strong", {}, site), ` · ${plural(items.length, "cookie", "cookies")}`),
        h("div", { class: "actions" }, btn("Apagar cookies de " + site, () => ask(`Apagar cookies de ${site}?`, "Você sai da conta neste site e as preferências dele são perdidas.", "Apagar", async () => { await call("cookie-remove", { domain: site }); toast("Cookies apagados"); go("cookies"); }))),
        items.map(cookieRow))),
      scoped.length ? h("div", { class: "actions" }, btn("Exportar lista (sem valores)", () => save("cookies.csv", "text/csv", C.toCsv([["site", "nome", "dono", "finalidade", "validade", "secure", "httponly", "samesite"], ...scoped.map((c) => [c.domain, c.name, c.info.owner, c.info.kindLabel, c.info.life, c.secure, c.httpOnly, c.sameSite])])))) : null);
  }
  const SAME_SITE = { no_restriction: "None (enviado sempre)", none: "None (enviado sempre)", lax: "Lax (só ao navegar)", strict: "Strict (só no próprio site)", unspecified: "Não definido" };
  const cookieRow = (c) => h("button", { type: "button", class: "row", onclick: () => {
    const value = h("span", { class: "mono" }, C.mask(c.value));
    openSheet(c.name, h("p", {}, c.info.text),
      dl([["Quem usa", c.info.owner || "Não identificado"], ["Finalidade", c.info.kindLabel], ["Validade", c.info.life + (c.expires ? ` (${date(c.expires * 1000)})` : "")], ["Domínio", c.domain + c.path], ["Valor", value], ["Secure", c.secure ? "Sim, só por HTTPS" : "Não"], ["HttpOnly", c.httpOnly ? "Sim, scripts não leem" : "Não, scripts da página leem"], ["SameSite", SAME_SITE[c.sameSite] || c.sameSite], ["Isolado em", c.partition || ""], ["Modo", /private/.test(c.store || "") ? "Privado" : ""]]),
      c.info.issues.length ? [h("h3", {}, "Pontos de atenção"), c.info.issues.map((i) => h("p", { class: "warn" }, i))] : null,
      h("div", { class: "actions" }, btn("Mostrar valor", () => { value.textContent = c.value || "(vazio)"; }), btn("Apagar este cookie", async (e) => { await busy(e.currentTarget, () => call("cookie-remove", { domain: c.domain, name: c.name, path: c.path, store: c.store })); sheet.close(); go("cookies"); })));
  } }, h("div", { class: "grow" }, h("strong", { class: "one" }, c.name), h("div", { class: "small muted" }, c.info.text), h("div", {}, tag(c.info.kindLabel, c.info.kind === "ads" || c.info.kind === "session" ? "bad" : c.info.kind === "analytics" ? "warn" : ""), S.tech && c.info.issues.length ? tag(plural(c.info.issues.length, "alerta", "alertas"), "warn") : null)), h("div", { class: "end" }, c.info.life));

  /* ---------------- dados guardados ---------------- */
  async function guardado(run) {
    const [app, site] = await Promise.all([native("data.summary").catch(() => []), S.tab === null ? null : call("storage", { tab: S.tab }).catch(() => null)]);
    if (run !== S.run) return;
    const clear = (d) => btn("Apagar", () => ask(`Apagar ${d.label.toLowerCase()}?`, d.warning || "Não dá para desfazer.", "Apagar", async () => { await native("data.clear", { id: d.id }); toast("Apagado"); go("guardado"); }));
    render(
      h("h2", {}, "O que está registrado no aparelho"),
      h("p", { class: "muted" }, "Tudo aqui fica só neste aparelho. O painel não envia nada."),
      h("h3", {}, "Pelo navegador"),
      h("div", { class: "card list" }, app.map((d) => h("div", { class: "row" }, h("div", { class: "grow" }, h("strong", {}, d.label), h("div", { class: "small muted" }, d.text), d.detail && h("div", { class: "small" }, d.detail)), h("div", { class: "end" }, d.count === undefined || d.count === null ? "" : h("p", {}, n(d.count)), d.clearable && clear(d))))),
      h("h3", {}, siteOf() ? "Por " + siteOf() : "Pelo site"),
      site ? storageView(site) : empty("Abra um site para ver o que ele guardou."));
  }
  function storageView(s) {
    const area = (title, text, list) => h("details", { class: "card" }, h("summary", {}, h("strong", {}, title), ` · ${plural(list.length, "item", "itens")}`), h("p", { class: "small muted" }, text),
      list.map((i) => h("details", {}, h("summary", {}, h("span", { class: "mono" }, i.key), ` (${C.bytes(i.size)})`), h("pre", {}, C.isSecretName(i.key) ? C.mask(i.value) : pretty(i.value)))));
    const names = (title, text, list) => h("details", { class: "card" }, h("summary", {}, h("strong", {}, title), ` · ${n(list.length)}`), h("p", { class: "small muted" }, text), list.map((x) => h("p", { class: "mono" }, x)));
    return [
      s.usage && s.usage.length ? h("p", {}, `Espaço usado: ${C.bytes(s.usage[0])}`) : null,
      area("Armazenamento local", "Fica até você apagar. Funciona como um cookie maior, que o site lê quando você volta.", s.local),
      area("Armazenamento da sessão", "Some quando a aba fecha.", s.session),
      names("Bancos de dados", "Usados por aplicativos web, como e-mail e editores.", s.databases.map((d) => d.name)),
      names("Páginas em cache", "Cópias que o site controla para abrir sem internet.", s.caches),
      names("Service workers", "Scripts que o site deixou instalados.", s.workers.map((w) => w.script || w.scope)),
      h("div", { class: "actions" }, btn("Apagar tudo deste site", () => ask(`Apagar os dados de ${siteOf()}?`, "Apaga cookies, armazenamento, bancos e cache deste site. Você sai da conta nele.", "Apagar", async () => { await native("data.clear", { id: "site", host: C.baseDomain(siteOf()) }); await call("clear-storage", { tab: S.tab }).catch(() => null); toast("Dados do site apagados"); go("guardado"); })))
    ];
  }

  /* ---------------- em execução ---------------- */
  async function execucao(run) {
    await pull();
    const [ctx, exts] = await Promise.all([S.tab === null ? { apis: [] } : call("context", { tab: S.tab }), native("ext.list").catch(() => [])]);
    if (run !== S.run) return;
    const scripts = [...S.rows.values()].filter((r) => r.type === "script" && !r.blocked), byOwner = new Map();
    for (const r of scripts) { const k = r.third ? r.company : "O próprio site"; const o = byOwner.get(k) || { count: 0, size: 0, tracker: false, urls: [] }; o.count++; o.size += r.received; o.tracker = o.tracker || r.tracker; o.urls.push(r.url); byOwner.set(k, o); }
    const plugins = [...(navigator.plugins || [])].map((p) => p.name);
    render(
      h("h2", {}, "O que está rodando agora"),
      h("h3", {}, "Extensões ligadas"),
      h("div", { class: "card list" }, exts.filter((e) => e.enabled).map((e) => h("div", { class: "row" }, h("div", { class: "grow" }, h("strong", {}, e.name), h("div", { class: "small muted" }, e.builtin ? "Parte do navegador" : "Instalada por você")), h("div", { class: "end" }, e.version))), !exts.length && empty("Nenhuma extensão.")),
      h("h3", {}, "Plugins do navegador"),
      card(h("p", { class: "small muted" }, "Plugins antigos, como Flash e Java, não existem mais. O que resta são leitores internos."), h("p", {}, plugins.length ? [...new Set(plugins)].join(", ") : "Nenhum plugin.")),
      h("h3", {}, "Scripts nesta página"),
      byOwner.size ? h("div", { class: "card list" }, [...byOwner].sort((a, b) => b[1].size - a[1].size).map(([k, o]) => h("details", {}, h("summary", {}, h("strong", {}, k), ` · ${plural(o.count, "script", "scripts")}, ${C.bytes(o.size)} `, o.tracker && tag("Rastreador", "bad")), o.urls.map((u) => h("p", { class: "mono muted" }, u))))) : empty("Nenhum script externo registrado."),
      h("h3", {}, "Recursos sensíveis usados pela página"),
      ctx.apis.length ? h("div", { class: "card list" }, ctx.apis.map(apiRow)) : empty("Nenhum até agora."));
  }

  /* ---------------- extensões ---------------- */
  const icon = (url) => (/^(https:|data:image\/)/.test(url || "") ? h("img", { class: "exticon", src: url, alt: "", loading: "lazy" }) : h("span", { class: "exticon" }));
  async function extensoes(run) {
    const list = await native("ext.list");
    if (run !== S.run) return;
    const act = (e, action, text) => btn(text, async (ev) => { const r = await busy(ev.currentTarget, () => native("ext.action", { id: e.id, action })); if (r !== undefined && !/^(open|options)$/.test(action)) go("extensoes"); });
    const item = (e) => h("details", { class: "card" }, h("summary", {}, h("strong", {}, e.name), ` ${e.version} `, e.builtin ? tag("Do navegador") : e.enabled ? tag("Ligada", "ok") : tag("Desligada")),
      h("p", {}, e.description || "Sem descrição."), e.creator && h("p", { class: "small muted" }, "Autor: " + e.creator),
      h("h3", {}, "O que ela pode fazer"), e.permissions.length ? h("ul", {}, e.permissions.map((p) => h("li", {}, p))) : h("p", { class: "muted" }, "Não pede permissões especiais."),
      e.builtin ? h("p", { class: "small muted" }, "É o coletor deste painel.") : h("div", { class: "actions" }, e.enabled && e.popup && act(e, "open", "Abrir"), e.enabled && e.options && act(e, "options", "Opções"), act(e, e.enabled ? "disable" : "enable", e.enabled ? "Desligar" : "Ligar"), e.canPrivate && act(e, e.private ? "private-off" : "private-on", e.private ? "Tirar do modo privado" : "Permitir no modo privado"), e.canUpdate && act(e, "update", "Procurar atualização"), btn("Remover", () => ask(`Remover ${e.name}?`, "A extensão e as configurações dela são apagadas.", "Remover", async () => { await native("ext.action", { id: e.id, action: "remove" }); go("extensoes"); }))));
    const results = h("div", {});
    render(h("h2", {}, "Extensões"), h("p", { class: "muted" }, "Extensões leem e mudam páginas. Instale só o que você usa e confira as permissões."), list.map(item), h("h3", {}, "Adicionar"), SMStore.view({ h, btn, card, icon, link, tag, busy, toast, go, native, empty, n, T, C, results }), results);
  }

  /* ---------------- proteções ---------------- */
  function setting(label, text, value, change) {
    const input = h("input", { type: "checkbox", class: "switch", role: "switch", checked: !!value, "aria-label": label, onchange: async () => { input.disabled = true; try { await change(input.checked); } catch (e) { input.checked = !input.checked; toast(e.message); } input.disabled = false; } });
    return h("div", { class: "row" }, h("div", { class: "grow" }, h("strong", {}, label), h("div", { class: "small muted" }, text)), input);
  }
  async function protecoes(run) {
    const items = await native("protections.get");
    if (run !== S.run) return;
    const change = async (id, value) => { await native("protections.set", { id, value }); toast("Vale a partir da próxima página"); };
    render(h("h2", {}, "Proteções"), h("p", { class: "muted" }, "Se um site quebrar, baixe o bloqueio de rastreadores e recarregue."),
      h("div", { class: "card list" }, items.map((p) => (p.options
        ? (() => { const text = h("div", { class: "small muted" }); const show = (v) => { text.textContent = (p.options.find((o) => o.value === v) || {}).text || ""; }; show(p.value); return h("div", { class: "row" }, h("div", { class: "grow" }, h("strong", {}, p.label), h("div", { class: "small muted" }, p.text), h("select", { "aria-label": p.label, onchange: async (e) => { show(e.target.value); await change(p.id, e.target.value).catch((x) => toast(x.message)); } }, p.options.map((o) => h("option", { value: o.value, selected: o.value === p.value }, o.label))), text)); })()
        : setting(p.label, p.text, p.value, (v) => change(p.id, v))))));
  }

  /* ---------------- raio-x e OSINT ---------------- */
  async function raiox(run) {
    if (S.tab === null) { render(empty("Abra um site para analisar.")); return; }
    await pull();
    const [ctx, page] = await Promise.all([call("context", { tab: S.tab }), call("page", { tab: S.tab }).catch(() => null)]);
    if (run !== S.run) return;
    const audit = C.auditHeaders(ctx.headers, ctx.url), tls = ctx.tls;
    const doc = page ? new DOMParser().parseFromString(page.html, "text/html") : null;
    const intel = doc ? C.extractIntel(doc, page.url) : null;
    const tech = C.detectTech(page ? page.html : "", [...S.rows.values()].map((r) => r.url), ctx.headers);
    const block = (title, list, render) => h("details", { class: "card" }, h("summary", {}, h("strong", {}, title), ` · ${n(list.length)}`), list.length ? list.map(render) : h("p", { class: "muted" }, "Nada encontrado."));
    const text = (v) => h("p", { class: "mono" }, v);
    render(
      h("h2", {}, "Raio-x de " + siteOf()), h("p", { class: "muted" }, "Leitura do que o site já entregou a você. Nenhuma consulta nova é feita aqui."),
      ctx.headers.length ? card(h("div", { class: "row" }, h("div", { class: "grade " + (/[AB]/.test(audit.grade) ? "ok" : /[CD]/.test(audit.grade) ? "warn" : "bad") }, audit.grade), h("div", { class: "grow" }, h("strong", {}, `Configuração de segurança: ${audit.score} de 100`), h("div", { class: "small muted" }, "Mede defesas declaradas pelo servidor. Nota baixa não significa site invadido."))),
        audit.checks.map((c) => h("details", {}, h("summary", {}, tag(c.ok ? "Certo" : c.half ? "Parcial" : "Falta", c.ok ? "ok" : c.half ? "warn" : "bad"), " " + c.label), h("p", { class: "small" }, c.text), c.value && h("p", { class: "mono muted" }, c.value))),
        audit.leaks.length ? h("p", { class: "small warn" }, "O servidor revela: " + audit.leaks.map((l) => `${l.name}: ${l.value}`).join(", ")) : null)
        : card(h("p", {}, "Recarregue o site para ler os cabeçalhos de segurança.")),
      h("h3", {}, "Certificado"),
      tls ? card(dl([["Protocolo", tls.version], ["Criptografia", tls.cipher], ["Troca de chaves", tls.group], ["Emitido para", tls.subject], ["Emitido por", tls.issuer], ["Válido", tls.from || tls.to ? `${date(tls.from)} até ${date(tls.to)}` : ""], ["Transparência", /compliant/.test(tls.ct) && !/not/.test(tls.ct) ? "Registrado em logs públicos" : ""], ["SHA-256", tls.sha256 && h("span", { class: "mono" }, tls.sha256)], ["Servidor", ctx.ip]])) : empty("Sem dados do certificado. Recarregue o site por HTTPS."),
      h("h3", {}, "Tecnologias"), card(tech.length ? tech.map((t) => tag(t)) : "Nenhuma identificada."),
      intel && [h("h3", {}, "O que a página expõe"),
        block("E-mails", intel.emails, text), block("Telefones", intel.phones, text), block("CNPJs", intel.cnpj, text), block("Redes sociais", intel.social, (s) => h("p", {}, s.net + ": ", link(s.url))),
        block("Subdomínios citados", intel.subdomains, text), block("Sites externos citados", intel.external, text), block("Links internos", intel.internal, (u) => h("p", { class: "mono" }, link(u))),
        block("Formulários", intel.forms, (f) => h("div", {}, dl([["Envia para", f.action], ["Método", f.method], ["Pede senha", f.password ? "Sim" : "Não"], ["Campos ocultos", f.hidden.join(", ")]]), f.insecure && h("p", { class: "bad" }, "Envia sem criptografia."), f.external && h("p", { class: "warn" }, "Envia para outro domínio."))),
        block("Metadados", intel.metas, (m) => h("p", { class: "mono" }, `${m.name}: ${m.value}`)), block("Comentários no código", intel.comments, text), block("Páginas embutidas", intel.frames, text),
        intel.noIntegrity ? h("p", { class: "small muted" }, `${plural(intel.noIntegrity, "script de terceiros carrega", "scripts de terceiros carregam")} sem verificação de integridade (SRI).`) : null,
        h("div", { class: "actions" }, btn("Exportar relatório (JSON)", () => save(`raio-x-${siteOf()}.json`, "application/json", JSON.stringify({ site: ctx.url, data: new Date().toISOString(), seguranca: audit, certificado: tls, tecnologias: tech, pagina: intel, empresas: companies().map((c) => ({ ...c, hosts: [...c.hosts] })) }, null, 2))))],
      !page && empty("Esta página não deixou ler o conteúdo."));
  }

  let target = "";
  function osint() {
    const field = h("input", { type: "text", value: target || siteOf(), placeholder: "exemplo.com.br", "aria-label": "Domínio ou IP", autocapitalize: "off", spellcheck: "false" });
    const out = h("div", {});
    const read = () => {
      const raw = field.value.trim().toLowerCase().replace(/^https?:\/\//, "").split(/[/?#]/)[0].replace(/:\d+$/, "");
      if (!/^[a-z0-9.\-:\u00a1-\uffff]+$/.test(raw) || !/[.:]/.test(raw)) throw new Error("Digite um domínio ou IP válido.");
      target = raw;
      return raw;
    };
    const tool = (label, who, work) => h("div", { class: "row" }, h("div", { class: "grow" }, h("strong", {}, label), h("div", { class: "small muted" }, who)), btn("Consultar", (e) => busy(e.currentTarget, async () => {
      const host = read();
      out.replaceChildren(h("h3", {}, label + ": " + host), h("p", { class: "muted" }, "Consultando…"));
      out.scrollIntoView({ block: "nearest" });
      try { out.replaceChildren(h("h3", {}, label + ": " + host), ...clean([await work(host)])); } catch (x) { out.replaceChildren(h("h3", {}, label + ": " + host), h("p", { class: "warn" }, x.message)); }
      out.scrollIntoView({ block: "start", behavior: "smooth" });
    })));
    const need = (host) => { if (C.isIp(host)) throw new Error("Esta consulta precisa de um domínio, não de um IP."); return host; };
    const external = h("div", {});
    const drawPivots = () => { let host; try { host = read(); } catch (_) { return; } external.replaceChildren(h("div", { class: "card list" }, T.pivots(host, C.baseDomain(host), host).map(([name, text, url]) => h("div", { class: "row" }, h("div", { class: "grow" }, link(url, name), h("div", { class: "small muted" }, text)))))); };
    field.addEventListener("input", drawPivots);
    render(
      h("h2", {}, "Investigar domínio ou IP"), h("p", { class: "muted" }, "Fontes públicas. O serviço indicado em cada linha fica sabendo qual domínio você consultou, inclusive se a aba for privada."),
      field,
      h("div", { class: "card list" },
        tool("Dono e datas do domínio", "Registro oficial (RDAP), via rdap.org", async (host) => { const w = await T.whois(C.baseDomain(need(host))); return w ? card(dl([["Domínio", w.name], ["Criado em", date(w.created)], ["Alterado em", date(w.changed)], ["Vence em", date(w.expires)], ["Servidores DNS", w.ns.join(", ")], ["DNSSEC", w.dnssec ? "Ativo" : "Não"], ["Situação", w.status.join(", ")]]), w.created && Date.now() - new Date(w.created) < 90 * 86400000 && h("p", { class: "warn" }, "Domínio com menos de 90 dias. Golpes costumam usar endereços novos."), w.people.map((p) => dl([[p.roles || "contato", p.name], ["E-mail", p.email]]))) : empty("Domínio não encontrado no registro."); }),
        tool("Registros DNS e e-mail", "Cloudflare DNS", async (host) => { const d = await T.dns(need(host)); return card(d.records.length ? dl(d.records.map((r) => [r.type, h("span", { class: "mono" }, r.values.flatMap((v, i) => (i ? [h("br"), v] : [v])))])) : h("p", {}, "Nenhum registro."), h("p", { class: d.spf ? "ok" : "warn" }, d.spf ? "SPF configurado." : "Sem SPF: mais fácil falsificar e-mails deste domínio."), h("p", { class: d.dmarc ? "ok" : "warn" }, d.dmarc ? "DMARC: " + d.dmarc : "Sem DMARC: e-mails falsos podem passar.")); }),
        tool("Subdomínios", "Certificados públicos, crt.sh. Pode demorar", async (host) => { const s = await T.subdomains(C.baseDomain(need(host))); return card(h("p", {}, plural(s.length, "nome encontrado", "nomes encontrados")), s.slice(0, 500).map((x) => h("p", { class: "mono" }, `${x.name} · ${date(x.seen)}`)), s.length > 500 && h("p", { class: "muted" }, "Mostrando os primeiros 500. O arquivo traz todos."), s.length ? btn("Exportar CSV", () => save(`subdominios-${host}.csv`, "text/csv", C.toCsv([["nome", "certificado"], ...s.map((x) => [x.name, x.seen])]))) : null); }),
        tool("Servidor: local, portas e falhas conhecidas", "ipwho.is e Shodan InternetDB", async (host) => {
          let ips = [host];
          if (!C.isIp(host)) { const d = await T.dns(host); ips = ((d.records.find((r) => r.type === "A") || {}).values || []).slice(0, 3); if (!ips.length) return empty("Sem endereço IPv4."); }
          const all = await Promise.all(ips.map(T.ipInfo));
          return all.map((i) => card(h("strong", {}, i.ip), dl([["Local", i.geo ? [i.geo.city, i.geo.country].filter(Boolean).join(", ") : "não informado"], ["Rede", i.geo ? `${i.geo.org || ""} ${i.geo.asn ? "AS" + i.geo.asn : ""}` : ""], ["Portas vistas", i.exposed ? i.exposed.ports.join(", ") : "Shodan não tem dados deste IP"], ["Nomes", i.exposed ? i.exposed.names.join(", ") : ""]]), i.exposed && i.exposed.vulns.length ? h("p", { class: "warn" }, "Possíveis falhas, deduzidas pela versão do programa: " + i.exposed.vulns.slice(0, 30).join(", ")) : null));
        }),
        tool("Versões antigas", "Internet Archive", async (host) => { const a = await T.archive(host); return a.length ? card(a.map((x) => h("p", {}, link(x.url, x.date), h("span", { class: "muted" }, " · " + x.status)))) : empty("Nenhuma cópia encontrada."); }),
        tool("Arquivos públicos do site", "O próprio site: robots.txt, security.txt e sitemap", async (host) => (await T.publicFiles(need(host))).map((f) => h("details", { class: "card" }, h("summary", {}, h("strong", {}, f.path), " ", tag(f.found ? "Existe" : "Não encontrado", f.found ? "ok" : "")), f.found ? h("pre", {}, f.text) : h("p", { class: "muted" }, f.error || `Resposta ${f.status}`))))),
      out, h("h3", {}, "Abrir em outros serviços"), external);
    drawPivots();
  }

  /* ---------------- ferramentas ---------------- */
  function ferramentas() {
    const box = (title, text, field, buttons, multi) => { const out = h("div", {}); return card(h("strong", {}, title), h("p", { class: "small muted" }, text), field, h("div", { class: "actions" }, buttons(out)), out, multi); };
    const url = h("textarea", { placeholder: "https://…", "aria-label": "Link para analisar", spellcheck: "false" });
    const code = h("textarea", { placeholder: "Cole o texto", "aria-label": "Texto para converter", spellcheck: "false" });
    const hash = h("textarea", { placeholder: "Texto", "aria-label": "Texto para calcular hash", spellcheck: "false" });
    const pass = h("input", { type: "password", autocomplete: "off", "aria-label": "Senha para conferir" });
    const show = (out, text) => out.replaceChildren(h("pre", {}, text), btn("Copiar", () => copy(text)));
    const attempt = (out, work) => async () => { try { await work(); } catch (e) { out.replaceChildren(h("p", { class: "warn" }, /atob|decod|JSON|URI/i.test(e.message) && !/três partes/.test(e.message) ? "O texto não está neste formato." : e.message)); } };
    render(
      h("h2", {}, "Ferramentas"),
      box("Analisar um link", "Mostra o destino real, sinais de golpe e tira o rastreamento. Não abre o link.", url, (out) => btn("Analisar", attempt(out, () => {
        let d; try { d = C.dissectUrl(url.value); } catch (_) { throw new Error("Isso não é um link completo. Comece com https://"); }
        out.replaceChildren(d.warnings.map((w) => h("p", { class: "warn" }, w)).reduce((f, e) => (f.append(e), f), document.createDocumentFragment()), dl([["Dono do endereço", d.site], ["Servidor", d.host], ["Caminho", d.path], ...d.params.map((p) => [p.name, h("span", {}, p.value + " ", p.tracking && tag("Rastreamento", "bad"))])]), d.nested.length ? h("p", {}, "Leva a outro link: ", h("span", { class: "mono" }, d.nested.join(" "))) : "", h("p", { class: "small muted" }, "Link limpo"), h("pre", {}, d.clean), btn("Copiar link limpo", () => copy(d.clean)));
      }), "main")),
      box("Sua senha já vazou?", "Consulta o Have I Been Pwned. A senha não sai do aparelho: só vão 5 caracteres do código dela.", pass, (out) => btn("Conferir", attempt(out, async () => { if (!pass.value) throw new Error("Digite a senha."); const c = await T.passwordLeaks(pass.value); pass.value = ""; out.replaceChildren(h("p", { class: c ? "bad" : "ok" }, c ? `Apareceu ${n(c)} vezes em vazamentos. Troque onde usar.` : "Não aparece nos vazamentos conhecidos.")); }), "main")),
      box("Converter e decodificar", "Tudo é feito no aparelho.", code, (out) => Object.entries(T.DECODERS).map(([name, fn]) => btn(name, attempt(out, () => show(out, fn(code.value)))))),
      box("Calcular hash", "MD5 não está disponível: é inseguro e o motor não oferece.", hash, (out) => ["SHA-1", "SHA-256", "SHA-512"].map((a) => btn(a, attempt(out, async () => show(out, await T.digest(a, hash.value)))))));
  }

  /* ---------------- navegação ---------------- */
  const SECTIONS = [["resumo", "Resumo", resumo, true], ["trafego", "Tráfego", trafego, true], ["rastreadores", "Rastreadores", rastreadores, true], ["cookies", "Cookies", cookies], ["guardado", "Dados guardados", guardado], ["execucao", "Em execução", execucao], ["extensoes", "Extensões", extensoes], ["protecoes", "Proteções", protecoes], ["raiox", "Raio-x", raiox], ["osint", "Investigar", osint], ["ferramentas", "Ferramentas", ferramentas]];
  let update = null;
  async function go(id) {
    const fresh = id !== S.section;
    S.section = id;
    const run = ++S.run;
    update = null;
    for (const b of $("nav").children) { if (b.dataset.id === id) { b.setAttribute("aria-current", "page"); if (fresh) b.scrollIntoView({ inline: "center", block: "nearest" }); } else b.removeAttribute("aria-current"); }
    if (fresh) { render(h("p", { class: "empty" }, "Carregando…")); window.scrollTo(0, 0); }
    S.partial = !!(tab() && tab().partial);
    if (S.partial && NEEDS_START.includes(id)) { render(h("h2", {}, SECTIONS.find((s) => s[0] === id)[1]), reloadCard()); return; }
    try { const redraw = await SECTIONS.find((s) => s[0] === id)[2](run); if (run === S.run) update = redraw || null; }
    catch (e) { if (run === S.run) render(h("p", { class: "warn" }, "Não foi possível carregar esta parte: " + e.message), btn("Tentar de novo", () => go(id))); }
  }
  async function refreshTabs(first) {
    S.tabs = await call("tabs").catch(() => []);
    const select = $("tab");
    const wanted = first && location.hash.startsWith("#u=") ? decodeURIComponent(location.hash.slice(3).split("&")[0]) : "";
    if (wanted) { const id = Number((/&t=(\d+)/.exec(location.hash) || [])[1]); const hit = S.tabs.find((t) => t.id === id) || S.tabs.find((t) => t.url === wanted) || S.tabs.find((t) => C.hostOf(t.url) === C.hostOf(wanted)); if (hit) S.tab = hit.id; }
    if (!S.tabs.some((t) => t.id === S.tab)) { S.tab = S.tabs.length ? S.tabs[S.tabs.length - 1].id : null; S.rows.clear(); S.seq = 0; S.epoch = -1; }
    const key = S.tabs.map((t) => t.id + t.url + t.title).join("|");
    if (key !== refreshTabs.key && document.activeElement !== select) {
      refreshTabs.key = key;
      select.replaceChildren(...(S.tabs.length ? S.tabs.map((t) => h("option", { value: String(t.id), selected: t.id === S.tab }, `${C.hostOf(t.url)}${t.private ? " (privada)" : ""}${t.title ? " · " + t.title.slice(0, 60) : ""}`)) : [h("option", {}, "Nenhum site aberto")]));
      select.disabled = !S.tabs.length;
    }
  }
  const heading = () => { document.title = siteOf() ? "Painel: " + siteOf() : "Painel de segurança"; };
  async function tick() {
    clearTimeout(S.timer);
    if (!document.hidden && !S.paused && !sheet.open) {
      try {
        await refreshTabs();
        heading();
        if (S.partial !== !!(tab() && tab().partial) && (NEEDS_START.includes(S.section) || S.section === "trafego")) await go(S.section);
        const live = SECTIONS.find((s) => s[0] === S.section)[3];
        // Só redesenha com novidade: não derruba rolagem nem foco à toa.
        if (live && !(S.partial && NEEDS_START.includes(S.section)) && (await pull())) { if (update) update(); else if (S.section !== "trafego") await SECTIONS.find((s) => s[0] === S.section)[2](S.run); }
      } catch (_) { /* coletor reiniciando: tenta no próximo ciclo */ }
    }
    S.timer = setTimeout(tick, 1200);
  }
  const mode = () => { $("mode").textContent = S.tech ? "Modo: técnico" : "Modo: simples"; $("mode").setAttribute("aria-pressed", String(S.tech)); };
  $("mode").addEventListener("click", () => { S.tech = !S.tech; try { localStorage.setItem("tech", S.tech ? "1" : "0"); } catch (_) { /* sem armazenamento */ } mode(); go(S.section); });
  $("tab").addEventListener("change", (e) => { S.tab = Number(e.target.value); S.rows.clear(); S.seq = 0; S.epoch = -1; S.text = ""; go(S.section); });
  $("nav").append(...SECTIONS.map(([id, label]) => h("button", { type: "button", "data-id": id, onclick: () => { S.text = ""; if (id === "trafego") S.filter = "todos"; go(id); } }, label)));

  function theme(t) {
    if (!t) return;
    const hex = (v) => (/^#[0-9a-f]{6}$/i.test(v || "") ? v : "");
    if (hex(t.accent)) {
      document.documentElement.style.setProperty("--accent", t.accent);
      const [r, g, b] = [1, 3, 5].map((i) => parseInt(t.accent.slice(i, i + 2), 16));
      document.documentElement.style.setProperty("--on-accent", (r * 299 + g * 587 + b * 114) / 1000 > 140 ? "#111" : "#fff");
    }
    if (hex(t.background)) document.documentElement.style.setProperty("--bg", t.background);
  }
  (async () => {
    mode();
    native("info").then((i) => theme(i.theme), () => null);
    await refreshTabs(true);
    heading();
    const wanted = (/&s=(\w+)/.exec(location.hash) || [])[1];
    await go(SECTIONS.some((s) => s[0] === wanted) ? wanted : "resumo");
    tick();
  })();
})();
