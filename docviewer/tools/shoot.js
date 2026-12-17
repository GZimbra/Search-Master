const { chromium } = require("playwright");
const fs = require("fs");
const [tpl, outDir, ...files] = process.argv.slice(2);
const template = fs.readFileSync(tpl, "utf8");
(async () => {
  const browser = await chromium.launch();
  for (const [vw, tag] of [[412, "mobile"], [1280, "desktop"]]) {
    const page = await browser.newPage({ viewport: { width: vw, height: 900 }, deviceScaleFactor: 1 });
    const errors = [];
    page.on("console", (m) => { if (["error", "warning"].includes(m.type())) errors.push(m.text()); });
    page.on("pageerror", (e) => errors.push("PAGEERROR " + e.message));
    page.on("dialog", (d) => { errors.push("DIALOG " + d.message()); d.dismiss(); });
    for (const f of files) {
      const name = f.split("/").pop();
      const payload = JSON.stringify({ name, data: fs.readFileSync(f).toString("base64") }).replace(/</g, "\\u003c");
      const html = template.replace("__SM_DOC__", () => payload);
      const file = `${outDir}/${name}.html`;
      fs.writeFileSync(file, html);
      await page.goto("file://" + file);
      await page.waitForSelector("html[data-ready]", { timeout: 10000 }).catch(() => errors.push("timeout"));
      await page.screenshot({ path: `${outDir}/${tag}-${name}.png`, fullPage: true });
      if (name.endsWith(".md") && tag === "mobile") {
        await page.click("text=Texto cru");
        await page.screenshot({ path: `${outDir}/${tag}-${name}-cru.png`, fullPage: true });
        await page.click("text=Visualização");
      }
    }
    console.log(tag, errors.length ? errors : "sem erros");
  }
  await browser.close();
})();
