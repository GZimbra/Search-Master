/* Abre o painel no Chromium com o coletor real e tráfego sintético: confere erros, XSS e transbordo.
 * node panel-tests/shoot.mjs <saida> */
import { createRequire } from "node:module";
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
const require = createRequire(import.meta.url);
const { chromium } = require("playwright");
const root = path.resolve("engine/gecko/src/main/assets/extensions/monitor");
const out = process.argv[2] || "/tmp/painel";
fs.mkdirSync(out, { recursive: true });
const mime = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css" };
const csp = JSON.parse(fs.readFileSync(root + "/manifest.json")).content_security_policy;
const server = http.createServer((q, s) => {
  const p = path.join(root, new URL(q.url, "http://x").pathname);
  if (!p.startsWith(root) || !fs.existsSync(p)) { s.writeHead(404).end(); return; }
  s.writeHead(200, { "Content-Type": mime[path.extname(p)] || "text/plain", "Content-Security-Policy": csp }).end(fs.readFileSync(p));
}).listen(0);
const base = `http://127.0.0.1:${server.address().port}/`;
const setup = () => {
  const P = (id, label, text, value, options) => ({ id, label, text, value, options });
  globalThis.fakeNative = (m) => ({
    info: { app: "Ágora", theme: { accent: "#ff1e2d", background: "#000000" } },
    "data.summary": [{ id: "history", label: "Histórico", text: "Páginas que você abriu fora do modo privado.", count: 1432, clearable: true }, { id: "logins", label: "Senhas salvas", text: "Cifradas com uma chave que não sai do aparelho.", count: 12 }],
    "ext.list": [{ id: "u", name: "uBlock Origin", version: "1.72.0", description: "Bloqueador eficiente.", creator: "Raymond Hill", enabled: true, permissions: ["Ler e alterar dados em todos os sites", "Bloquear conteúdo em qualquer página"], popup: true, options: true, canPrivate: true, canUpdate: true }, { id: "monitor", name: "Painel de segurança do Ágora", version: "1.0.0", builtin: true, enabled: true, permissions: ["Ler cookies"] }],
    "protections.get": [P("tracking", "Bloqueio de rastreadores", "Impede que empresas conhecidas carreguem nas páginas.", "strict", [{ value: "strict", label: "Rigoroso", text: "Bloqueia mais. Alguns sites podem falhar." }, { value: "standard", label: "Padrão", text: "Equilíbrio." }]), P("https", "Só HTTPS", "Recusa páginas sem criptografia.", false), P("gpc", "Pedir para não vender meus dados", "Envia o sinal Global Privacy Control.", true)]
  })[m.command] ?? true;
};
const feed = () => {
  const R = globalThis.fakeRequest;
  R({ type: "main_frame", url: "https://loja.exemplo.com.br/produtos?utm_source=x", documentUrl: undefined, size: 48000, headers: [{ name: "Content-Type", value: "text/html" }, { name: "Server", value: "nginx/1.27" }, { name: "Strict-Transport-Security", value: "max-age=31536000" }, { name: "X-Powered-By", value: "PHP/8.4" }] });
  R({ url: "https://loja.exemplo.com.br/wp-content/app.js", size: 210000 });
  R({ type: "image", url: "https://cdn.jsdelivr.net/npm/x/logo-com-um-nome-de-arquivo-muito-comprido-para-testar-a-quebra.png", size: 33000 });
  R({ url: "https://www.googletagmanager.com/gtm.js?id=GTM-1", size: 90000 });
  R({ type: "xmlhttprequest", url: "https://www.google-analytics.com/g/collect?v=2&tid=G-1&cid=555.1&sid=179&dl=https%3A%2F%2Floja", method: "POST", status: 204, requestBody: { formData: { email: ["ana@exemplo.com"], senha: ["hunter2222"] } } });
  R({ url: "https://connect.facebook.net/pt_BR/fbevents.js", fail: "NS_ERROR_TRACKING_URI" });
  R({ url: "https://static.hotjar.com/c/hotjar-1.js", size: 8000 });
  R({ type: "xmlhttprequest", url: "https://api.exemplo.com.br/v1/<img src=x onerror=window.PWNED=1>", status: 500 });
  for (let i = 0; i < 40; i++) R({ type: "image", url: `https://loja.exemplo.com.br/fotos/${i}.webp`, size: 9000 + i });
  browser.runtime.onMessage.fire({ type: "probe", list: [{ api: "canvas", count: 4, by: "https://static.hotjar.com/c/hotjar-1.js" }, { api: "webgl", count: 2, by: "" }, { api: "plugins", count: 1, by: "" }] }, { id: "x", url: "https://loja.exemplo.com.br", tab: { id: 7 } });
};
const browser = await chromium.launch();
let bad = 0;
for (const [name, viewport] of [["cel", { width: 390, height: 844 }], ["desk", { width: 1280, height: 860 }]]) {
  const page = await (await browser.newContext({ viewport, deviceScaleFactor: 1 })).newPage();
  page.on("pageerror", (e) => { bad++; console.log("ERRO", e.message); });
  page.on("console", (m) => { if (m.type() === "error" && !/net::|Failed to load/.test(m.text())) { bad++; console.log("CONSOLE", m.text()); } });
  await page.addInitScript({ path: "panel-tests/fake-browser.js" });
  await page.addInitScript(setup);
  await page.route("**/bridge.js", async (r) => r.fulfill({ contentType: "text/javascript", body: fs.readFileSync(root + "/background.js", "utf8") + "\n;(" + feed + ")();\n" + fs.readFileSync(root + "/bridge.js", "utf8") }));
  await page.goto(base + "panel.html#u=" + encodeURIComponent("https://loja.exemplo.com.br/produtos?utm_source=x"));
  await page.waitForTimeout(500);
  for (const id of ["resumo", "trafego", "rastreadores", "cookies", "guardado", "execucao", "extensoes", "protecoes", "raiox", "osint", "ferramentas"]) {
    await page.click(`#nav [data-id=${id}]`);
    await page.waitForTimeout(350);
    const wide = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
    const text = await page.innerText("main");
    if (wide > 0 || /Não foi possível|undefined|NaN|\[object/.test(text)) { bad++; console.log("PROBLEMA", name, id, wide, text.match(/.{0,40}(Não foi possível|undefined|NaN|\[object).{0,60}/)); }
    await page.screenshot({ path: `${out}/${name}-${id}.png` });
  }
  await page.click("#nav [data-id=trafego]");
  await page.click("text=www.google-analytics.com");
  await page.waitForTimeout(200);
  if (/hunter2222/.test(await page.innerText("dialog"))) { bad++; console.log("SENHA VISÍVEL"); }
  await page.screenshot({ path: `${out}/${name}-pedido.png` });
  await page.click("dialog >> text=Mostrar senhas e tokens");
  if (!/hunter2222/.test(await page.innerText("dialog"))) { bad++; console.log("REVELAR NÃO FUNCIONA"); }
  if (await page.evaluate(() => window.PWNED)) { bad++; console.log("XSS"); }
}
/* Sonda numa página comum: detecta e não altera resultado. */
{
  const page = await browser.newPage();
  await page.addInitScript(() => { window.got = []; window.addEventListener("sm-probe", (e) => window.got.push(...JSON.parse(e.detail))); });
  await page.addInitScript({ path: root + "/shared/probe.js" });
  await page.goto(base + "shared/panel.css");
  const r = await page.evaluate(async () => {
    const c = document.createElement("canvas"); const url = c.toDataURL(); navigator.plugins; const pc = new RTCPeerConnection(); const ok = pc instanceof RTCPeerConnection; pc.close();
    await new Promise((f) => setTimeout(f, 900));
    return { url: url.startsWith("data:image/png"), ok, native: /native code/.test(HTMLCanvasElement.prototype.toDataURL.toString()), apis: window.got.map((x) => x.api).sort().join() };
  });
  console.log("sonda", JSON.stringify(r));
  if (!r.url || !r.ok || !r.native || r.apis !== "canvas,plugins,webrtc") bad++;
}
await browser.close(); server.close();
console.log(bad ? `${bad} problema(s)` : "tudo certo"); process.exit(bad ? 1 : 0);
