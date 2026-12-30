/* Loja de extensões no Windows: a própria Chrome Web Store. */
"use strict";
window.SMStore = {
  view({ h, btn, link, busy, toast, go, native, results }) {
    const STORE = "https://chromewebstore.google.com/";
    const POPULAR = [
      ["uBlock Origin Lite", "ddkjiahejlhfcafbddmgiahcphecmpfh", "Bloqueia anúncios e rastreadores."],
      ["Privacy Badger", "pkehgijcmpdhfbdbbnkijodmdjhbjlgp", "Aprende quais empresas seguem você e as bloqueia."],
      ["ClearURLs", "lckanjgmijmafbedllaakclkaicjfmnk", "Tira códigos de rastreamento dos links."],
      ["Bitwarden", "nngceckbapebfimnlniiiahkandclblb", "Cofre de senhas."],
      ["Wappalyzer", "gppongmhjkpfnbhagpmjfkannfbllamg", "Mostra as tecnologias de cada site. Útil em OSINT."],
      ["Shodan", "jjalcfnidlmpjhdfepjhjbhnhkbgleap", "Portas e serviços do servidor da página. Útil em OSINT."],
      ["SingleFile", "mpiodijhokgodhhofbcjdecpffjipkle", "Salva a página inteira num arquivo, para guardar evidência."]
    ];
    const install = (value) => async (e) => busy(e.currentTarget, async () => { const name = await native("ext.install", { url: value }); if (name) { toast(name + " instalada"); go("extensoes"); } });
    const field = h("input", { type: "search", placeholder: "Nome da extensão ou link da Chrome Web Store", "aria-label": "Procurar extensão" });
    const isLink = () => /^https:\/\/|^[a-p]{32}$/.test(field.value.trim());
    const main = btn("Procurar na loja", async (e) => {
      const text = field.value.trim();
      if (isLink()) { await install(text)(e); return; }
      window.open(text ? STORE + "search/" + encodeURIComponent(text) : STORE, "_blank", "noopener");
    }, "main");
    field.addEventListener("input", () => { main.textContent = isLink() ? "Instalar" : "Procurar na loja"; });
    field.addEventListener("keydown", (e) => { if (e.key === "Enter") main.click(); });
    results.replaceChildren(h("h3", {}, "Sugestões"), h("div", { class: "card list" }, POPULAR.map(([name, id, text]) => h("div", { class: "row" },
      h("div", { class: "grow" }, h("strong", {}, name), h("div", { class: "small muted" }, text), link(STORE + "detail/" + id, "Ver na loja")), btn("Instalar", install(id), "main")))));
    return [h("p", { class: "small muted" }, "Abra uma extensão na Chrome Web Store e clique em \"Adicionar ao Ágora\", ao lado do endereço. O botão da própria loja só funciona no Chrome. Extensões que dependem do ícone na barra do Chrome abrem numa aba."), field, h("div", { class: "actions" }, main)];
  }
};
