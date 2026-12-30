/* Loja de extensões no Android: catálogo da Mozilla (o motor Gecko só aceita pacotes assinados por ela). */
"use strict";
window.SMStore = {
  view({ h, btn, icon, link, tag, busy, toast, go, native, empty, n, T, results }) {
    const text = (v) => { if (!v) return ""; if (typeof v === "string") return v; const lang = v["pt-BR"] || v["en-US"]; return lang || Object.values(v).find((x) => typeof x === "string" && x.length > 3) || ""; };
    const field = h("input", { type: "search", placeholder: "Nome da extensão ou link da Chrome Web Store", "aria-label": "Procurar extensão" });
    /* Link da loja do Chrome traz o nome no caminho: /detail/ublock-origin/<id>. */
    const query = (value) => { const m = /chrom(?:e|ewebstore)\.google\.com\/(?:webstore\/)?detail\/([^/?#]+)/i.exec(value); return m ? { q: decodeURIComponent(m[1]).replace(/-/g, " "), chrome: true } : { q: value.trim(), chrome: false }; };
    const row = (a) => {
      const file = (a.current_version || {}).file || {};
      return h("div", { class: "row" }, icon(a.icon_url), h("div", { class: "grow" }, h("strong", {}, text(a.name)), h("div", { class: "small muted" }, text(a.summary).slice(0, 180)),
        h("div", {}, (a.promoted && JSON.stringify(a.promoted).includes("recommended")) ? tag("Revisada pela Mozilla", "ok") : null, tag(`${n(a.average_daily_users)} usuários`), a.ratings && a.ratings.average ? tag(`Nota ${String(a.ratings.average.toFixed(1)).replace(".", ",")}`) : null), link(a.url, "Ver na loja")),
        btn("Instalar", (e) => busy(e.currentTarget, async () => { await native("ext.install", { url: file.url }); toast(text(a.name) + " instalada"); go("extensoes"); }), "main"));
    };
    const load = async (params, note) => {
      results.replaceChildren(h("p", { class: "muted" }, "Buscando…"));
      try {
        const r = await T.json("https://addons.mozilla.org/api/v5/addons/search/?app=android&type=extension&lang=pt-BR&page_size=20&" + params);
        const list = ((r && r.results) || []).filter((a) => ((a.current_version || {}).file || {}).url);
        results.replaceChildren(note ? h("p", { class: "small muted" }, note) : "", list.length ? h("div", { class: "card list" }, list.map(row)) : empty("Nada encontrado para Android com este nome."));
      } catch (e) { results.replaceChildren(h("p", { class: "warn" }, "A loja não respondeu: " + e.message)); }
    };
    const search = () => { const { q, chrome } = query(field.value); if (!q) { load("promoted=recommended&sort=users"); return; } load("q=" + encodeURIComponent(q), chrome ? `Equivalentes a "${q}" no catálogo da Mozilla. Confira o autor antes de instalar.` : ""); };
    field.addEventListener("keydown", (e) => { if (e.key === "Enter") search(); });
    setTimeout(() => load("promoted=recommended&sort=users"), 0);
    return [h("p", { class: "small muted" }, "No Android o navegador usa o motor do Firefox, que não roda extensões da loja do Google. Cole o link da Chrome Web Store e o painel procura a mesma extensão no catálogo da Mozilla."), field, h("div", { class: "actions" }, btn("Procurar", search, "main"))];
  }
};
