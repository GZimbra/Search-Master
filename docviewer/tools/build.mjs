// Monta docviewer.html: CSS + marked + viewer.js inline, CSP com hash do script.
import { readFileSync, writeFileSync } from "node:fs";
import { createHash } from "node:crypto";
const [src, vendor, out] = process.argv.slice(2);
const css = readFileSync(`${src}/viewer.css`, "utf8");
const marked = readFileSync(`${vendor}/marked.umd.js`, "utf8").replace(/\n\/\/# sourceMappingURL=.*$/m, "");
const js = readFileSync(`${src}/viewer.js`, "utf8");
// "<!--" e "<script" dentro de string/regex mudam o estado do parser HTML: viram \x3C (mesmo caractere em JS).
const script = `\n${marked}\n${js}\n`.replace(/<(!--|\/?script)/gi, "\\x3C$1");
if (/<(\/?script|!--)/i.test(script) || /<\/style/i.test(css)) throw new Error("fechamento de tag dentro do inline");
const hash = createHash("sha256").update(script, "utf8").digest("base64");
const csp = [
  "default-src 'none'",
  `script-src 'sha256-${hash}'`,
  "style-src 'unsafe-inline'",
  "img-src data: blob: https: http:",
  "media-src data: blob:",
  "base-uri 'none'",
  "form-action 'none'",
].join("; ");
const html = `<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="${csp}">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="generator" content="Search Master docviewer">
<title>Documento</title>
<style>
${css}</style>
</head>
<body>
<header id="sm-bar"></header>
<main id="sm-main"></main>
<script type="application/json" id="sm-doc">__SM_DOC__</script>
<script>${script}</script>
</body>
</html>
`;
writeFileSync(out, html);
console.log(out, html.length, "bytes, sha256", hash);
