import test from "node:test";
import assert from "node:assert/strict";
import { createRequire } from "node:module";
const require = createRequire(import.meta.url);
const dir = "../engine/gecko/src/main/assets/extensions/monitor/";
require(dir + "shared/trackers.js");
const C = require(dir + "shared/core.js");
require("./fake-browser.js");
require(dir + "background.js");
const call = async (type, args, sender) => { const r = await browser.runtime.sendMessage({ type, ...args }, sender); if (r === undefined) return undefined; if (r.error) throw new Error(r.error); return r.value; };

test("domínio registrável", () => {
  assert.equal(C.baseDomain("www.loja.exemplo.com.br"), "exemplo.com.br");
  assert.equal(C.baseDomain("a.b.example.com"), "example.com");
  assert.equal(C.baseDomain("192.168.0.1"), "192.168.0.1");
  assert.equal(C.baseDomain("fulano.github.io"), "fulano.github.io");
  assert.equal(C.baseDomain("t.co"), "t.co");
});
test("classificação", () => {
  const page = "https://loja.exemplo.com.br/";
  assert.equal(C.classify("https://stats.g.doubleclick.net/x", page).company, "Google");
  assert.equal(C.classify("https://stats.g.doubleclick.net/x", page).tracker, true);
  assert.equal(C.classify("https://fonts.gstatic.com/x", page).tracker, false);
  assert.equal(C.classify("https://facebook.com/x", "https://www.facebook.com/").tracker, false);
  assert.equal(C.classify("https://novo.xyz/x", page, ["tracking_analytics"]).category, "analytics");
  assert.equal(C.classify("https://notdoubleclick.net/x", page).tracker, false);
});
test("mascaramento", () => {
  assert.doesNotMatch(C.maskText("usuario=ana&senha=hunter2222"), /hunter2222/);
  assert.doesNotMatch(C.maskText('{"password":"hunter2222","n":1}'), /hunter2222/);
  assert.match(C.maskText('{"nome":"ana"}'), /ana/);
});
test("links", () => {
  const d = C.dissectUrl("http://user@xn--gogle-0nd.com/a?utm_source=z&id=5&u=https://x.com");
  assert.equal(new URL(d.clean).searchParams.has("utm_source"), false);
  assert.equal(new URL(d.clean).searchParams.get("id"), "5");
  assert.equal(d.nested.length, 1);
  assert.equal(d.warnings.length, 3);
});
test("cabeçalhos", () => {
  assert.equal(C.auditHeaders([], "http://a.com").grade, "F");
  const good = [["Strict-Transport-Security", "max-age=31536000"], ["Content-Security-Policy", "default-src 'self'; frame-ancestors 'none'"], ["X-Content-Type-Options", "nosniff"], ["Referrer-Policy", "no-referrer"], ["Permissions-Policy", "camera=()"]].map(([name, value]) => ({ name, value }));
  assert.equal(C.auditHeaders(good, "https://a.com").grade, "A");
  const weak = C.auditHeaders([{ name: "content-security-policy", value: "script-src 'self' 'unsafe-inline'" }], "https://a.com").checks.find((c) => c.id === "csp");
  assert.equal(weak.ok, false);
});
test("cookies e exportação", () => {
  const c = C.explainCookie({ name: "PHPSESSID", domain: "a.com", secure: true, httpOnly: false, sameSite: "lax", expires: 0 }, Date.now());
  assert.equal(c.kind, "login");
  assert.equal(c.issues.length, 1);
  assert.match(C.toCsv([["=1+1"]]), /"'=1\+1"/);
  const har = C.toHar([{ time: 0, method: "GET", url: "https://a.com/?q=1", reqHeaders: [{ name: "Cookie", value: "segredo" }], resHeaders: [] }], "1");
  assert.doesNotMatch(JSON.stringify(har), /segredo/);
});
test("coletor: registra, bloqueia, reinicia por página", async () => {
  fakeRequest({ type: "main_frame", url: "https://loja.exemplo.com.br/produtos?utm_source=x", documentUrl: undefined });
  fakeRequest({ url: "https://www.google-analytics.com/g/collect", method: "POST", requestBody: { formData: { senha: ["abc"] } } });
  fakeRequest({ url: "https://connect.facebook.net/x.js", fail: "NS_ERROR_TRACKING_URI" });
  fakePort.onMessage.fire({ type: "blocked", uri: "https://static.criteo.net/a.js", page: "https://loja.exemplo.com.br/produtos?utm_source=x", category: "tracking_ad" });
  let r = await call("requests", { tab: 7, since: 0 });
  assert.equal(r.list.length, 4);
  assert.equal(r.list.filter((x) => x.blocked).length, 2);
  assert.equal(r.list.filter((x) => x.tracker).length, 3);
  assert.equal((await call("requests", { tab: 7, since: r.seq })).list.length, 0);
  const full = await call("request", { tab: 7, id: r.list[1].id });
  assert.equal(full.body, "senha=abc");
  assert.equal((await call("tabs"))[0].trackers, 3);
  await new Promise((ok) => setTimeout(ok, 5));
  assert.equal((await call("context", { tab: 7 })).tls.version, "TLSv1.3");
  const epoch = r.epoch;
  fakeRequest({ type: "main_frame", url: "https://loja.exemplo.com.br/outra" });
  r = await call("requests", { tab: 7, since: 0 });
  assert.equal(r.list.length, 1);
  assert.notEqual(r.epoch, epoch);
});
test("redirecionamento da página não apaga o registro", async () => {
  fakeRequest({ requestId: "r1", type: "main_frame", url: "https://exemplo.com.br/", redirectUrl: "https://loja.exemplo.com.br/" });
  fakeRequest({ requestId: "r1", type: "main_frame", url: "https://loja.exemplo.com.br/" });
  assert.equal((await call("requests", { tab: 7, since: 0 })).list.length, 2);
});
test("página web não executa comandos do painel", async () => {
  const web = { id: "monitor@searchmaster", url: "https://mau.com/", tab: { id: 7 } };
  assert.equal(await call("cookies", {}, web), undefined);
  assert.equal(await call("native", { command: "data.clear" }, web), undefined);
  await call("probe", { list: [{ api: "canvas", count: 3, by: "x" }, { api: "__proto__" }, null] }, web);
  assert.deepEqual((await call("context", { tab: 7 })).apis.map((a) => a.api), ["canvas"]);
});
test("consultas externas só para serviços permitidos", async () => {
  await assert.rejects(call("fetch", { url: "https://mau.com/roubar" }), /não permitida/);
  await assert.rejects(call("fetch", { url: "http://crt.sh/" }), /não permitida/);
});
