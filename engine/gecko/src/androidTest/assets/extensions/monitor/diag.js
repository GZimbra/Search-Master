/* Só no APK de teste: exercita o painel no Gecko real e devolve o resultado pelo título da página. */
"use strict";
(async () => {
  const call = (t, a) => SMBridge.call(t, a);
  const native = (command, args) => call("native", { command, args });
  const step = async (name, work) => { try { const r = await work(); if (!r) throw new Error("vazio"); return r; } catch (e) { throw new Error(name + ": " + e.message); } };
  try {
    if (location.hash === "#ext") {
      const found = await step("busca", () => SMTools.json("https://addons.mozilla.org/api/v5/addons/addon/ublock-origin/?app=android"));
      await step("instalar", () => native("ext.install", { url: found.current_version.file.url }));
      const list = await step("lista", () => native("ext.list"));
      const ubo = await step("instalada", () => list.find((e) => e.id === "uBlock0@raymondhill.net" && e.enabled));
      await step("permissões", () => ubo.permissions.length);
      await step("remover", () => native("ext.action", { id: ubo.id, action: "remove" }));
    } else {
      const tab = await step("aba", async () => (await call("tabs")).find((t) => t.url.startsWith("https://example.com")));
      const requests = await step("tráfego", async () => (await call("requests", { tab: tab.id })).list);
      await step("página 200", () => requests.find((r) => r.type === "main_frame" && r.status === 200));
      const detail = await step("detalhe", () => call("request", { tab: tab.id, id: requests[0].id }));
      await step("cabeçalhos", () => detail.reqHeaders.length && detail.resHeaders.length);
      const context = await step("contexto", () => call("context", { tab: tab.id }));
      await step("certificado", () => context.tls && context.tls.version.startsWith("TLS") && context.tls.issuer);
      await step("cookies", async () => Array.isArray(await call("cookies")));
      await step("armazenamento", async () => (await call("storage", { tab: tab.id })).origin === "https://example.com");
      await step("conteúdo", async () => (await call("page", { tab: tab.id })).html.includes("Example Domain"));
      await step("tema", async () => (await native("info")).theme);
      await step("proteções", async () => (await native("protections.get")).length === 7);
      await step("mudar proteção", () => native("protections.set", { id: "gpc", value: true }));
      await step("dados", async () => (await native("data.summary")).length >= 2);
      await step("embutida", async () => (await native("ext.list")).some((e) => e.builtin));
      await step("respostas", async () => (await call("options", { responses: true })).responses && !(await call("options", { responses: false })).responses);
    }
    document.title = "ok";
  } catch (e) { document.title = "FALHA " + e.message; }
})();
