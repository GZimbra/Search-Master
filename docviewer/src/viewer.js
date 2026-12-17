/*
 * Search Master — visualizador local de documentos (.docx, .pptx, .odt, .md).
 * Tudo roda na página: o arquivo vem embutido em base64 em #sm-doc e nada sai do aparelho.
 * O mesmo arquivo é usado no Android (GeckoView) e no Windows (WebView2).
 */
(function () {
  "use strict";

  const EMU_PER_PX = 9525;
  const EMU_PER_PT = 12700;
  const MAX_PART = 256 * 1024 * 1024;

  // ---------- DOM ----------
  function h(tag, props, ...kids) {
    const el = document.createElement(tag);
    if (props) {
      for (const [k, v] of Object.entries(props)) {
        if (v == null || v === false) continue;
        if (k === "style") Object.assign(el.style, v);
        else if (k === "class") el.className = v;
        else if (k === "text") el.textContent = v;
        else el.setAttribute(k, v === true ? "" : v);
      }
    }
    for (const kid of kids.flat()) if (kid != null) el.append(kid);
    return el;
  }

  function message(title, detail) {
    return h("div", { class: "sm-msg" }, h("b", { text: title }), detail ? h("span", { text: detail }) : null);
  }

  // ---------- Bytes, ZIP ----------
  function fromBase64(b64) {
    const bin = atob(b64);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }

  const utf8 = new TextDecoder("utf-8");

  function decodeText(bytes) {
    if (bytes[0] === 0xff && bytes[1] === 0xfe) return new TextDecoder("utf-16le").decode(bytes);
    if (bytes[0] === 0xfe && bytes[1] === 0xff) return new TextDecoder("utf-16be").decode(bytes);
    try {
      return new TextDecoder("utf-8", { fatal: true }).decode(bytes).replace(/^\uFEFF/, "");
    } catch (_) {
      return new TextDecoder("windows-1252").decode(bytes);
    }
  }

  function isZip(b) { return b.length > 4 && b[0] === 0x50 && b[1] === 0x4b && b[2] === 0x03 && b[3] === 0x04; }
  function isOle(b) { return b.length > 8 && b[0] === 0xd0 && b[1] === 0xcf && b[2] === 0x11 && b[3] === 0xe0; }

  function openZip(bytes) {
    const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    let eocd = -1;
    for (let i = bytes.length - 22; i >= Math.max(0, bytes.length - 65557); i--) {
      if (dv.getUint32(i, true) === 0x06054b50) { eocd = i; break; }
    }
    if (eocd < 0) throw new Error("arquivo ZIP corrompido");
    const count = dv.getUint16(eocd + 10, true);
    let p = dv.getUint32(eocd + 16, true);
    const entries = new Map();
    const lower = new Map();
    for (let n = 0; n < count && p + 46 <= bytes.length; n++) {
      if (dv.getUint32(p, true) !== 0x02014b50) break;
      const e = {
        method: dv.getUint16(p + 10, true),
        csize: dv.getUint32(p + 20, true),
        usize: dv.getUint32(p + 24, true),
        local: dv.getUint32(p + 42, true)
      };
      const nlen = dv.getUint16(p + 28, true);
      const name = utf8.decode(bytes.subarray(p + 46, p + 46 + nlen));
      entries.set(name, e);
      lower.set(name.toLowerCase(), name);
      p += 46 + nlen + dv.getUint16(p + 30, true) + dv.getUint16(p + 32, true);
    }
    const find = (name) => {
      name = name.replace(/^\/+/, "");
      return entries.get(name) || entries.get(lower.get(name.toLowerCase()));
    };
    const cache = new Map();
    async function read(name) {
      const e = find(name);
      if (!e || e.usize > MAX_PART) return null;
      const nlen = dv.getUint16(e.local + 26, true);
      const elen = dv.getUint16(e.local + 28, true);
      const start = e.local + 30 + nlen + elen;
      const raw = bytes.subarray(start, start + e.csize);
      if (e.method === 0) return raw;
      if (e.method !== 8) return null;
      const stream = new Blob([raw]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
      return new Uint8Array(await new Response(stream).arrayBuffer());
    }
    async function text(name) {
      const b = await read(name);
      return b ? utf8.decode(b) : null;
    }
    async function xml(name) {
      if (!cache.has(name)) {
        cache.set(name, text(name).then((t) => {
          if (t == null) return null;
          const d = new DOMParser().parseFromString(t, "application/xml");
          return d.getElementsByTagName("parsererror").length ? null : d;
        }));
      }
      return cache.get(name);
    }
    const blobs = new Map();
    async function imageUrl(name) {
      if (!name) return null;
      if (!blobs.has(name)) {
        blobs.set(name, read(name).then((b) => {
          const type = imageType(name, b);
          return b && type ? URL.createObjectURL(new Blob([b], { type })) : null;
        }));
      }
      return blobs.get(name);
    }
    return { has: (n) => !!find(n), read, text, xml, imageUrl };
  }

  function imageType(name, b) {
    const ext = (name.split(".").pop() || "").toLowerCase();
    const known = { png: "image/png", jpg: "image/jpeg", jpeg: "image/jpeg", jpe: "image/jpeg", gif: "image/gif",
      bmp: "image/bmp", webp: "image/webp", svg: "image/svg+xml", ico: "image/x-icon", avif: "image/avif" };
    if (known[ext]) return known[ext];
    if (!b) return null;
    if (b[0] === 0x89 && b[1] === 0x50) return "image/png";
    if (b[0] === 0xff && b[1] === 0xd8) return "image/jpeg";
    if (b[0] === 0x47 && b[1] === 0x49) return "image/gif";
    return null; // EMF/WMF/TIFF: o navegador não desenha.
  }

  // ---------- XML ----------
  const kids = (el, name) => el ? [...el.children].filter((c) => !name || c.localName === name) : [];
  const kid = (el, name) => el ? [...el.children].find((c) => c.localName === name) || null : null;
  const path = (el, ...names) => names.reduce((e, n) => kid(e, n), el);
  const all = (el, name) => el ? [...el.getElementsByTagNameNS("*", name)] : [];
  function at(el, name) {
    if (!el) return null;
    for (const a of el.attributes) if (a.localName === name) return a.value;
    return null;
  }
  /** Atributo r:id/r:embed (namespace de relationships); sldId também tem um "id" sem namespace. */
  function rid(el, name = "id") {
    if (!el) return null;
    for (const a of el.attributes) if (a.localName === name && /relationships/.test(a.namespaceURI || "")) return a.value;
    return null;
  }
  const num = (v, d = 0) => { const n = parseFloat(v); return Number.isFinite(n) ? n : d; };
  function flag(el) {
    if (!el) return null;
    const v = at(el, "val");
    return v == null || !/^(0|false|off|none)$/i.test(v);
  }

  function dirOf(p) { const i = p.lastIndexOf("/"); return i < 0 ? "" : p.slice(0, i + 1); }
  function resolvePath(base, target) {
    if (target.startsWith("/")) return target.slice(1);
    const parts = (dirOf(base) + target).split("/");
    const out = [];
    for (const s of parts) {
      if (s === "..") out.pop();
      else if (s !== "." && s !== "") out.push(s);
    }
    return out.join("/");
  }

  async function readRels(zip, part) {
    const map = new Map();
    const d = await zip.xml(dirOf(part) + "_rels/" + part.slice(dirOf(part).length) + ".rels");
    if (!d) return map;
    for (const r of all(d, "Relationship")) {
      const external = at(r, "TargetMode") === "External";
      const target = at(r, "Target") || "";
      map.set(at(r, "Id"), { type: at(r, "Type") || "", external, target: external ? target : resolvePath(part, target) });
    }
    return map;
  }
  const relOfType = (rels, suffix) => [...rels.values()].find((r) => r.type.endsWith(suffix));

  function safeHref(url) {
    return /^(https?:|mailto:|tel:)/i.test(url || "") ? url : null;
  }

  // ---------- Cores (DrawingML) ----------
  function hexToRgb(hex) {
    const n = parseInt(hex, 16);
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  }
  function rgbToHsl([r, g, b]) {
    r /= 255; g /= 255; b /= 255;
    const max = Math.max(r, g, b), min = Math.min(r, g, b);
    let hh = 0, s = 0;
    const l = (max + min) / 2;
    if (max !== min) {
      const d = max - min;
      s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
      hh = max === r ? (g - b) / d + (g < b ? 6 : 0) : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
      hh /= 6;
    }
    return [hh, s, l];
  }
  function hslToRgb([hh, s, l]) {
    if (s === 0) return [l * 255, l * 255, l * 255];
    const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
    const p = 2 * l - q;
    const f = (t) => {
      if (t < 0) t += 1;
      if (t > 1) t -= 1;
      if (t < 1 / 6) return p + (q - p) * 6 * t;
      if (t < 1 / 2) return q;
      if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6;
      return p;
    };
    return [f(hh + 1 / 3) * 255, f(hh) * 255, f(hh - 1 / 3) * 255];
  }
  const PRESET = { black: "000000", white: "FFFFFF", red: "FF0000", green: "008000", blue: "0000FF", yellow: "FFFF00",
    gray: "808080", grey: "808080", orange: "FFA500", darkBlue: "00008B", darkRed: "8B0000", lightGray: "D3D3D3" };

  /** Elemento com srgbClr/schemeClr/sysClr/prstClr dentro → CSS. */
  function dmlColor(parent, theme, phClr) {
    const c = parent && [...parent.children].find((e) => /^(srgbClr|schemeClr|sysClr|prstClr|scrgbClr|hslClr)$/.test(e.localName));
    if (!c) return null;
    let hex = null;
    switch (c.localName) {
      case "srgbClr": hex = at(c, "val"); break;
      case "sysClr": hex = at(c, "lastClr") || (at(c, "val") === "window" ? "FFFFFF" : "000000"); break;
      case "prstClr": hex = PRESET[at(c, "val")] || "000000"; break;
      case "schemeClr": {
        const v = at(c, "val");
        if (v === "phClr" && phClr) { hex = phClr; break; }
        hex = theme ? theme.color(v) : null;
        break;
      }
      case "scrgbClr": {
        const p = (k) => Math.round(Math.min(1, num(at(c, k)) / 100000) * 255);
        hex = [p("r"), p("g"), p("b")].map((x) => x.toString(16).padStart(2, "0")).join("");
        break;
      }
      default: hex = null;
    }
    if (!hex) return null;
    let rgb = hexToRgb(hex);
    let alpha = 1;
    for (const m of c.children) {
      const v = num(at(m, "val")) / 100000;
      if (m.localName === "alpha") alpha = v;
      else if (m.localName === "lumMod" || m.localName === "lumOff") {
        const hsl = rgbToHsl(rgb);
        hsl[2] = m.localName === "lumMod" ? hsl[2] * v : hsl[2] + v;
        hsl[2] = Math.max(0, Math.min(1, hsl[2]));
        rgb = hslToRgb(hsl);
      } else if (m.localName === "tint") rgb = rgb.map((x) => x + (255 - x) * (1 - v));
      else if (m.localName === "shade") rgb = rgb.map((x) => x * v);
    }
    const [r, g, b] = rgb.map((x) => Math.round(Math.max(0, Math.min(255, x))));
    return alpha < 1 ? `rgba(${r},${g},${b},${alpha.toFixed(3)})` : `rgb(${r},${g},${b})`;
  }

  function hexOf(parent, theme) {
    const css = dmlColor(parent, theme);
    const m = css && css.match(/\d+/g);
    return m ? m.slice(0, 3).map((x) => (+x).toString(16).padStart(2, "0")).join("") : null;
  }

  async function loadTheme(zip, themePath, clrMapEl) {
    const d = themePath ? await zip.xml(themePath) : null;
    const scheme = new Map();
    const sch = d && all(d, "clrScheme")[0];
    for (const c of kids(sch)) {
      const x = c.firstElementChild;
      if (x) scheme.set(c.localName, x.localName === "sysClr" ? at(x, "lastClr") : at(x, "val"));
    }
    const map = { bg1: "lt1", tx1: "dk1", bg2: "lt2", tx2: "dk2" };
    if (clrMapEl) for (const a of clrMapEl.attributes) map[a.localName] = a.value;
    const fontScheme = d && all(d, "fontScheme")[0];
    const font = (k) => at(path(fontScheme, k, "latin"), "typeface");
    return {
      color: (v) => scheme.get(map[v] || v) || scheme.get(v) || null,
      major: font("majorFont"),
      minor: font("minorFont"),
      withMap(el) {
        const t = Object.create(this);
        const m = { ...map };
        if (el) for (const a of el.attributes) m[a.localName] = a.value;
        t.color = (v) => scheme.get(m[v] || v) || scheme.get(v) || null;
        return t;
      }
    };
  }

  function fontFamily(face, theme) {
    if (face === "+mj-lt") face = theme && theme.major;
    else if (face === "+mn-lt") face = theme && theme.minor;
    const fallback = "Calibri, Carlito, 'Segoe UI', Roboto, Arial, sans-serif";
    if (!face || face.startsWith("+")) return null;
    return /^calibri$/i.test(face) ? fallback : `"${face.replace(/"/g, "")}", ${fallback}`;
  }

  // =====================================================================
  // DOCX
  // =====================================================================
  async function renderDocx(zip, root) {
    const docPath = "word/document.xml";
    const doc = await zip.xml(docPath);
    if (!doc) throw new Error("word/document.xml ausente");
    const rels = await readRels(zip, docPath);
    const stylesDoc = await zip.xml("word/styles.xml");
    const numberingDoc = await zip.xml("word/numbering.xml");

    const styles = new Map();
    for (const s of all(stylesDoc, "style")) {
      styles.set(at(s, "styleId"), {
        type: at(s, "type"),
        name: (at(kid(s, "name"), "val") || "").toLowerCase(),
        basedOn: at(kid(s, "basedOn"), "val"),
        pPr: kid(s, "pPr"),
        rPr: kid(s, "rPr")
      });
    }
    const styleChain = (id) => {
      const out = [];
      const seen = new Set();
      while (id && styles.has(id) && !seen.has(id)) {
        seen.add(id);
        const s = styles.get(id);
        out.push(s);
        id = s.basedOn;
      }
      return out;
    };
    const defRPr = path(stylesDoc && all(stylesDoc, "docDefaults")[0], "rPrDefault", "rPr");
    const defaultParaId = (() => {
      for (const s of all(stylesDoc, "style")) if (at(s, "type") === "paragraph" && /^(1|true)$/.test(at(s, "default") || "")) return at(s, "styleId");
      return null;
    })();

    // Numeração: numId → abstractNum → nível → formato.
    const abstract = new Map();
    for (const a of all(numberingDoc, "abstractNum")) {
      const lv = new Map();
      for (const l of kids(a, "lvl")) lv.set(at(l, "ilvl"), { fmt: at(kid(l, "numFmt"), "val") || "bullet", start: num(at(kid(l, "start"), "val"), 1) });
      abstract.set(at(a, "abstractNumId"), lv);
    }
    const nums = new Map();
    for (const n of kids(numberingDoc && numberingDoc.documentElement, "num")) nums.set(at(n, "numId"), abstract.get(at(kid(n, "abstractNumId"), "val")));
    const listFmt = (numId, ilvl) => (nums.get(numId) && nums.get(numId).get(String(ilvl))) || { fmt: "bullet", start: 1 };
    const LIST_STYLE = { decimal: "decimal", decimalZero: "decimal-leading-zero", lowerLetter: "lower-alpha", upperLetter: "upper-alpha",
      lowerRoman: "lower-roman", upperRoman: "upper-roman", bullet: "disc", none: "none" };

    const body = all(doc, "body")[0];
    const sect = kid(body, "sectPr");
    const pgW = num(at(kid(sect, "pgSz"), "w"), 12240) / 15;
    const marL = num(at(kid(sect, "pgMar"), "left"), 1440) / 15;
    const marT = num(at(kid(sect, "pgMar"), "top"), 1440) / 15;

    const baseSize = num(at(kid(defRPr, "sz"), "val"), 22) / 2;
    const page = h("article", {
      class: "sm-page sm-doc",
      style: {
        maxWidth: `${Math.round(pgW)}px`,
        padding: `min(${Math.round(marT)}px, 7vw) min(${Math.round(marL)}px, 6vw)`,
        fontSize: `${baseSize}pt`
      }
    });
    const defFont = at(kid(defRPr, "rFonts"), "ascii");
    if (defFont) page.style.fontFamily = `"${defFont}", Calibri, Carlito, "Segoe UI", Roboto, Arial, sans-serif`;
    root.append(page);
    await renderBlocks(kids(body), page);

    async function renderBlocks(nodes, container) {
      let stack = []; // [{level, el}]
      for (const n of nodes) {
        if (n.localName === "p") {
          const info = paraInfo(n);
          if (info.list) {
            const { level, fmt } = info.list;
            const tag = fmt.fmt === "bullet" ? "ul" : "ol";
            while (stack.length && stack[stack.length - 1].level > level) stack.pop();
            let top = stack[stack.length - 1];
            if (!top || top.level < level || top.el.localName !== tag) {
              if (top && top.level === level) stack.pop();
              const parentTop = stack[stack.length - 1];
              const list = h(tag, { style: { listStyleType: LIST_STYLE[fmt.fmt] || "disc" } });
              if (tag === "ol" && fmt.start !== 1) list.start = fmt.start;
              const host = parentTop ? (parentTop.el.lastElementChild || parentTop.el) : container;
              host.append(list);
              top = { level, el: list };
              stack.push(top);
            }
            const li = h("li");
            li.append(await renderPara(n, info, "p"));
            top.el.append(li);
            continue;
          }
          stack = [];
          container.append(await renderPara(n, info));
        } else if (n.localName === "tbl") {
          stack = [];
          container.append(await renderTable(n));
        } else if (n.localName === "sdt") {
          await renderBlocks(kids(kid(n, "sdtContent")), container);
        } else if (n.localName === "customXml" || n.localName === "smartTag") {
          await renderBlocks(kids(n), container);
        }
      }
    }

    function paraInfo(p) {
      const pPr = kid(p, "pPr");
      const styleId = at(kid(pPr, "pStyle"), "val") || defaultParaId;
      const chain = styleChain(styleId);
      let heading = 0, kind = null;
      for (const s of chain) {
        const m = s.name.match(/^heading (\d)$/);
        if (m) { heading = Math.min(6, +m[1]); break; }
        if (s.name === "title") { kind = "title"; break; }
        if (s.name === "subtitle") { kind = "subtitle"; break; }
        const ol = at(kid(s.pPr, "outlineLvl"), "val");
        if (ol != null && +ol < 6) { heading = +ol + 1; break; }
      }
      let numPr = kid(pPr, "numPr");
      if (!numPr) for (const s of chain) { numPr = kid(s.pPr, "numPr"); if (numPr) break; }
      let list = null;
      const numId = at(kid(numPr, "numId"), "val");
      if (numPr && numId && numId !== "0") {
        const level = num(at(kid(numPr, "ilvl"), "val"), 0);
        list = { level, fmt: listFmt(numId, level) };
      }
      const pPrs = [pPr, ...chain.map((s) => s.pPr)].filter(Boolean);
      const rPrs = [...chain.map((s) => s.rPr)].filter(Boolean);
      return { pPr, pPrs, rPrs, heading, kind, list };
    }

    async function renderPara(p, info, forceTag) {
      const tag = forceTag || (info.kind ? "p" : info.heading ? "h" + info.heading : "p");
      const el = h(tag, { class: info.kind || null });
      const jc = info.pPrs.map((x) => at(kid(x, "jc"), "val")).find(Boolean);
      if (jc) el.style.textAlign = { both: "justify", distribute: "justify", center: "center", right: "right", end: "right", left: "left", start: "left" }[jc] || "";
      const ind = info.pPrs.map((x) => kid(x, "ind")).find(Boolean);
      if (ind && !info.list) {
        const left = num(at(ind, "left") ?? at(ind, "start"), 0) / 15;
        const first = num(at(ind, "firstLine"), 0) / 15 - num(at(ind, "hanging"), 0) / 15;
        if (left > 0) el.style.marginLeft = `min(${Math.round(left)}px, 20vw)`;
        if (first) el.style.textIndent = `${Math.round(first)}px`;
      }
      const shd = info.pPrs.map((x) => at(kid(x, "shd"), "fill")).find((v) => v && v !== "auto");
      if (shd) el.style.background = "#" + shd;
      await renderInline(kids(p), el, info.rPrs);
      if (!el.childNodes.length) el.append("\u00a0");
      return el;
    }

    async function renderInline(nodes, el, styleRPrs) {
      for (const n of nodes) {
        switch (n.localName) {
          case "r": await renderRun(n, el, styleRPrs); break;
          case "hyperlink": {
            const rel = rels.get(rid(n));
            const href = safeHref(rel && rel.external ? rel.target : null);
            const a = href ? h("a", { href }) : h("span");
            await renderInline(kids(n), a, styleRPrs);
            el.append(a);
            break;
          }
          case "ins": case "smartTag": case "customXml": case "fldSimple": case "bdo": case "dir":
            await renderInline(kids(n), el, styleRPrs);
            break;
          case "sdt": await renderInline(kids(kid(n, "sdtContent")), el, styleRPrs); break;
          case "oMathPara": case "oMath": el.append(h("i", { text: n.textContent })); break;
          default: break;
        }
      }
    }

    function runStyle(rPrs) {
      const pick = (name) => { for (const r of rPrs) { const e = kid(r, name); if (e) return e; } return null; };
      const st = {};
      const b = pick("b"), i = pick("i"), u = pick("u"), s = pick("strike") || pick("dstrike");
      if (b && flag(b)) st.fontWeight = "700";
      if (i && flag(i)) st.fontStyle = "italic";
      const deco = [];
      if (u && at(u, "val") !== "none") deco.push("underline");
      if (s && flag(s)) deco.push("line-through");
      if (deco.length) st.textDecoration = deco.join(" ");
      const color = at(pick("color"), "val");
      if (color && color !== "auto" && /^[0-9a-f]{6}$/i.test(color)) st.color = "#" + color;
      const sz = at(pick("sz"), "val");
      if (sz) st.fontSize = `${num(sz) / 2}pt`;
      const hl = at(pick("highlight"), "val");
      if (hl && hl !== "none") st.background = { yellow: "#ffff00", green: "#00ff00", cyan: "#00ffff", magenta: "#ff00ff", blue: "#0000ff", red: "#ff0000",
        darkBlue: "#00008b", darkCyan: "#008b8b", darkGreen: "#006400", darkMagenta: "#8b008b", darkRed: "#8b0000", darkYellow: "#808000",
        darkGray: "#a9a9a9", lightGray: "#d3d3d3", black: "#000", white: "#fff" }[hl] || "";
      const shd = at(pick("shd"), "fill");
      if (!st.background && shd && /^[0-9a-f]{6}$/i.test(shd)) st.background = "#" + shd;
      const va = at(pick("vertAlign"), "val");
      if (va === "superscript") { st.verticalAlign = "super"; st.fontSize = "0.75em"; }
      if (va === "subscript") { st.verticalAlign = "sub"; st.fontSize = "0.75em"; }
      const caps = pick("caps");
      if (caps && flag(caps)) st.textTransform = "uppercase";
      const small = pick("smallCaps");
      if (small && flag(small)) st.fontVariant = "small-caps";
      const font = at(pick("rFonts"), "ascii");
      if (font) st.fontFamily = `"${font}", Calibri, Carlito, "Segoe UI", Roboto, Arial, sans-serif`;
      const vanish = pick("vanish");
      if (vanish && flag(vanish)) st.display = "none";
      return st;
    }

    async function renderRun(r, el, styleRPrs) {
      const rPr = kid(r, "rPr");
      const rStyle = at(kid(rPr, "rStyle"), "val");
      const chain = [rPr, ...styleChain(rStyle).map((s) => s.rPr), ...styleRPrs].filter(Boolean);
      const span = h("span", { style: runStyle(chain) });
      for (const c of kids(r)) {
        switch (c.localName) {
          case "t": case "delText": if (c.localName === "t") span.append(c.textContent); break;
          case "tab": case "ptab": span.append("\t"); break;
          case "br":
            if (at(c, "type") === "page") span.append(h("hr", { class: "pagebreak" }));
            else span.append(h("br"));
            break;
          case "cr": span.append(h("br")); break;
          case "noBreakHyphen": span.append("\u2011"); break;
          case "softHyphen": span.append("\u00ad"); break;
          case "sym": {
            const code = parseInt(at(c, "char") || "", 16);
            if (code) span.append(String.fromCodePoint(code >= 0xf000 ? code - 0xf000 : code));
            break;
          }
          case "drawing": await renderDrawing(c, span); break;
          case "pict": case "object": {
            const id = rid(all(c, "imagedata")[0]);
            const rel = id && rels.get(id);
            if (rel && !rel.external) span.append(await image(rel.target, null));
            for (const tb of all(c, "txbxContent")) {
              const box = h("div", { class: "textbox" });
              await renderBlocks(kids(tb), box);
              span.append(box);
            }
            break;
          }
          case "AlternateContent": {
            const choice = kid(c, "Choice");
            const fallback = kid(c, "Fallback");
            const pick = choice && all(choice, "drawing").length ? choice : fallback || choice;
            for (const k of kids(pick)) if (k.localName === "drawing") await renderDrawing(k, span);
            break;
          }
          default: break;
        }
      }
      if (span.childNodes.length) el.append(span);
    }

    async function image(target, widthPx) {
      const url = await zip.imageUrl(target);
      if (!url) return h("span", { class: "missing", text: `imagem (${target.split(".").pop()})` });
      const img = h("img", { src: url, alt: "" });
      if (widthPx) img.style.width = `${Math.round(widthPx)}px`;
      return img;
    }

    async function renderDrawing(d, el) {
      const ext = all(d, "extent")[0];
      const w = ext ? num(at(ext, "cx")) / EMU_PER_PX : null;
      for (const blip of all(d, "blip")) {
        const rel = rels.get(rid(blip, "embed") || rid(blip, "link"));
        if (rel && !rel.external) el.append(await image(rel.target, w));
      }
      for (const tb of all(d, "txbxContent")) {
        const box = h("div", { class: "textbox" });
        await renderBlocks(kids(tb), box);
        el.append(box);
      }
    }

    async function renderTable(tbl) {
      const table = h("table");
      const grid = kids(kid(tbl, "tblGrid"), "gridCol").map((g) => num(at(g, "w")) / 15);
      if (grid.length) {
        const cg = h("colgroup");
        for (const w of grid) cg.append(h("col", { style: { width: `${Math.round(w)}px` } }));
        table.append(cg);
      }
      const borders = path(tbl, "tblPr", "tblBorders");
      const noBorders = borders && kids(borders).every((b) => /^(nil|none)$/.test(at(b, "val") || ""));
      const above = new Map(); // coluna → td aberto por vMerge restart
      for (const tr of kids(tbl, "tr")) {
        const row = h("tr");
        let col = 0;
        for (const tc of kids(tr, "tc")) {
          const tcPr = kid(tc, "tcPr");
          const span = num(at(kid(tcPr, "gridSpan"), "val"), 1);
          const vm = kid(tcPr, "vMerge");
          if (vm && at(vm, "val") !== "restart" && above.has(col)) {
            above.get(col).rowSpan += 1;
            col += span;
            continue;
          }
          const td = h("td");
          if (span > 1) td.colSpan = span;
          if (noBorders) td.style.border = "0";
          const fill = at(kid(tcPr, "shd"), "fill");
          if (fill && /^[0-9a-f]{6}$/i.test(fill)) td.style.background = "#" + fill;
          if (vm) above.set(col, td); else above.delete(col);
          await renderBlocks(kids(tc), td);
          row.append(td);
          col += span;
        }
        table.append(row);
      }
      return h("div", { class: "tablewrap" }, table);
    }
  }

  // =====================================================================
  // ODT (OpenDocument texto)
  // =====================================================================
  async function renderOdt(zip, root) {
    const doc = await zip.xml("content.xml");
    if (!doc) throw new Error("content.xml ausente");
    const stylesDoc = await zip.xml("styles.xml");
    const textProps = new Map();
    for (const d of [stylesDoc, doc]) {
      for (const s of all(d, "style")) {
        if (s.namespaceURI && !s.namespaceURI.includes("style")) continue;
        textProps.set(at(s, "name"), { tp: kid(s, "text-properties"), pp: kid(s, "paragraph-properties"), parent: at(s, "parent-style-name") });
      }
    }
    const styleOf = (name) => {
      const st = {};
      const seen = new Set();
      const chain = [];
      while (name && textProps.has(name) && !seen.has(name)) { seen.add(name); chain.unshift(textProps.get(name)); name = textProps.get(name).parent; }
      for (const s of chain) {
        const tp = s.tp, pp = s.pp;
        if (tp) {
          const fw = at(tp, "font-weight"); if (fw) st.fontWeight = fw === "bold" ? "700" : fw;
          const fs = at(tp, "font-style"); if (fs) st.fontStyle = fs;
          const c = at(tp, "color"); if (c) st.color = c;
          const sz = at(tp, "font-size"); if (sz && !sz.endsWith("%")) st.fontSize = sz;
          const u = at(tp, "text-underline-style"); if (u && u !== "none") st.textDecoration = "underline";
          const lt = at(tp, "text-line-through-style"); if (lt && lt !== "none") st.textDecoration = ((st.textDecoration || "") + " line-through").trim();
          const bg = at(tp, "background-color"); if (bg && bg !== "transparent") st.background = bg;
          const fn = at(tp, "font-name"); if (fn) st.fontFamily = `"${fn}", "Liberation Serif", Georgia, serif`;
        }
        if (pp) {
          const ta = at(pp, "text-align"); if (ta) st.textAlign = { start: "left", end: "right" }[ta] || ta;
        }
      }
      return st;
    };
    const page = h("article", { class: "sm-page sm-doc", style: { maxWidth: "816px", padding: "min(96px, 7vw) min(96px, 6vw)", fontSize: "12pt" } });
    root.append(page);
    const officeText = all(doc, "text").find((e) => e.parentElement && e.parentElement.localName === "body");
    await blocks(kids(officeText), page);

    async function blocks(nodes, container) {
      for (const n of nodes) {
        switch (n.localName) {
          case "h": {
            const lvl = Math.min(6, num(at(n, "outline-level"), 1));
            const el = h("h" + lvl, { style: styleOf(at(n, "style-name")) });
            await inline(n, el);
            container.append(el);
            break;
          }
          case "p": {
            const el = h("p", { style: styleOf(at(n, "style-name")) });
            await inline(n, el);
            if (!el.childNodes.length) el.append("\u00a0");
            container.append(el);
            break;
          }
          case "list": {
            const ul = h("ul");
            for (const item of kids(n)) {
              if (item.localName !== "list-item" && item.localName !== "list-header") continue;
              const li = h("li");
              await blocks(kids(item), li);
              ul.append(li);
            }
            container.append(ul);
            break;
          }
          case "table": {
            const table = h("table");
            const rows = all(n, "table-row");
            for (const tr of rows) {
              const row = h("tr");
              for (const tc of kids(tr)) {
                if (tc.localName !== "table-cell") continue;
                const td = h("td");
                const span = num(at(tc, "number-columns-spanned"), 1);
                if (span > 1) td.colSpan = span;
                await blocks(kids(tc), td);
                row.append(td);
              }
              table.append(row);
            }
            container.append(h("div", { class: "tablewrap" }, table));
            break;
          }
          case "section": case "index-body": case "table-of-content": case "alphabetical-index":
            await blocks(kids(n), container);
            break;
          default: break;
        }
      }
    }

    async function inline(node, el) {
      for (const c of node.childNodes) {
        if (c.nodeType === 3) { el.append(c.nodeValue); continue; }
        if (c.nodeType !== 1) continue;
        switch (c.localName) {
          case "span": {
            const s = h("span", { style: styleOf(at(c, "style-name")) });
            await inline(c, s);
            el.append(s);
            break;
          }
          case "a": {
            const href = safeHref(at(c, "href"));
            const a = href ? h("a", { href }) : h("span");
            await inline(c, a);
            el.append(a);
            break;
          }
          case "s": el.append(" ".repeat(Math.max(1, num(at(c, "c"), 1)))); break;
          case "tab": el.append("\t"); break;
          case "line-break": el.append(h("br")); break;
          case "soft-page-break": break;
          case "note": break;
          case "frame": {
            for (const img of all(c, "image")) {
              const href = at(img, "href");
              const url = href && !/^[a-z]+:/i.test(href) ? await zip.imageUrl(href.replace(/^\.\//, "")) : null;
              if (url) {
                const w = at(c, "width");
                el.append(h("img", { src: url, alt: "", style: w ? { width: w } : null }));
                break;
              }
            }
            for (const tb of all(c, "text-box")) {
              const box = h("div", { class: "textbox" });
              await blocks(kids(tb), box);
              el.append(box);
            }
            break;
          }
          default: await inline(c, el);
        }
      }
    }
  }

  // =====================================================================
  // PPTX
  // =====================================================================
  async function renderPptx(zip, root) {
    const presPath = "ppt/presentation.xml";
    const pres = await zip.xml(presPath);
    if (!pres) throw new Error("ppt/presentation.xml ausente");
    const presRels = await readRels(zip, presPath);
    const sz = path(pres.documentElement, "sldSz");
    const W = num(at(sz, "cx"), 12192000), H = num(at(sz, "cy"), 6858000);
    const slideWpt = W / EMU_PER_PT;
    const cq = (emu) => `${((emu / W) * 100).toFixed(4)}cqw`;
    const ptq = (pt) => `${((pt / slideWpt) * 100).toFixed(4)}cqw`;
    const defaultText = path(pres.documentElement, "defaultTextStyle");

    const deck = h("div", { class: "sm-deck" });
    root.append(deck);
    const ids = kids(path(pres.documentElement, "sldIdLst"), "sldId");
    if (!ids.length) { root.append(message("Apresentação sem slides")); return; }

    const masterCache = new Map();
    async function layer(partPath) {
      if (!masterCache.has(partPath)) {
        masterCache.set(partPath, (async () => {
          const xml = await zip.xml(partPath);
          return { path: partPath, xml, rels: await readRels(zip, partPath) };
        })());
      }
      return masterCache.get(partPath);
    }

    let index = 0;
    for (const sid of ids) {
      index++;
      const rel = presRels.get(rid(sid));
      if (!rel) continue;
      const slide = await layer(rel.target);
      if (!slide.xml) continue;
      const layoutRel = relOfType(slide.rels, "/slideLayout");
      const layout = layoutRel ? await layer(layoutRel.target) : null;
      const masterRel = layout && relOfType(layout.rels, "/slideMaster");
      const master = masterRel ? await layer(masterRel.target) : null;
      const themeRel = master && relOfType(master.rels, "/theme");
      const baseTheme = await loadTheme(zip, themeRel && themeRel.target, master && path(master.xml.documentElement, "clrMap"));
      const ovr = path(slide.xml.documentElement, "clrMapOvr", "overrideClrMapping");
      const theme = ovr ? baseTheme.withMap(ovr) : baseTheme;
      const ctx = { slide, layout, master, theme, W, H, cq, ptq, defaultText };

      const hidden = at(slide.xml.documentElement, "show") === "0";
      const el = h("section", { class: "sm-slide" + (hidden ? " hidden" : ""), style: { aspectRatio: `${W} / ${H}` } });
      el.style.background = await background(ctx) || "#fff";

      const showMaster = (x) => !x || at(x.xml.documentElement, "showMasterSp") !== "0";
      if (master && showMaster(slide) && showMaster(layout)) await renderTree(path(master.xml.documentElement, "cSld", "spTree"), master, ctx, el, true);
      if (layout && showMaster(slide)) await renderTree(path(layout.xml.documentElement, "cSld", "spTree"), layout, ctx, el, true);
      await renderTree(path(slide.xml.documentElement, "cSld", "spTree"), slide, ctx, el, false);

      const box = h("div", { class: "sm-slidebox" },
        h("div", { class: "label", text: `Slide ${index} de ${ids.length}${hidden ? " · oculto" : ""}` }), el);
      const notesRel = relOfType(slide.rels, "/notesSlide");
      if (notesRel) {
        const notes = await zip.xml(notesRel.target);
        const body = notes && all(notes, "sp").find((sp) => at(all(sp, "ph")[0], "type") === "body");
        const paras = body ? all(body, "p").map((p) => all(p, "t").map((t) => t.textContent).join("")).filter((t) => t.trim()) : [];
        if (paras.length) box.append(h("details", null, h("summary", { text: "Anotações" }), paras.map((t) => h("p", { text: t }))));
      }
      deck.append(box);
    }

    async function background(ctx) {
      for (const part of [ctx.slide, ctx.layout, ctx.master]) {
        if (!part || !part.xml) continue;
        const bg = path(part.xml.documentElement, "cSld", "bg");
        if (!bg) continue;
        const bgPr = kid(bg, "bgPr");
        if (bgPr) {
          const fill = await fillCss(bgPr, part, ctx);
          if (fill) return fill;
        }
        const ref = kid(bg, "bgRef");
        if (ref) return dmlColor(ref, ctx.theme);
      }
      return null;
    }

    async function fillCss(spPr, part, ctx, phClr) {
      if (!spPr) return undefined;
      if (kid(spPr, "noFill")) return "transparent";
      const solid = kid(spPr, "solidFill");
      if (solid) return dmlColor(solid, ctx.theme, phClr);
      const grad = kid(spPr, "gradFill");
      if (grad) {
        const stops = kids(kid(grad, "gsLst"), "gs").map((gs) => `${dmlColor(gs, ctx.theme, phClr) || "#fff"} ${num(at(gs, "pos")) / 1000}%`);
        const ang = num(at(kid(grad, "lin"), "ang"), 0) / 60000;
        if (stops.length) return `linear-gradient(${ang + 90}deg, ${stops.join(", ")})`;
      }
      const blip = path(spPr, "blipFill", "blip");
      if (blip) {
        const rel = part.rels.get(rid(blip, "embed"));
        const url = rel && !rel.external ? await zip.imageUrl(rel.target) : null;
        if (url) return `center / cover no-repeat url("${url}")`;
      }
      return undefined;
    }

    function xfrmOf(spPr) {
      const x = kid(spPr, "xfrm");
      if (!x) return null;
      const off = kid(x, "off"), ext = kid(x, "ext");
      if (!off || !ext) return null;
      return {
        x: num(at(off, "x")), y: num(at(off, "y")), w: num(at(ext, "cx")), h: num(at(ext, "cy")),
        rot: num(at(x, "rot")) / 60000, flipH: at(x, "flipH") === "1", flipV: at(x, "flipV") === "1",
        chOff: kid(x, "chOff"), chExt: kid(x, "chExt")
      };
    }

    function phOf(node) {
      const nv = [...node.children].find((c) => /^nv/.test(c.localName));
      const ph = path(nv, "nvPr", "ph");
      return ph ? { type: at(ph, "type") || "body", idx: at(ph, "idx") } : null;
    }

    function findPh(part, ph) {
      if (!part || !part.xml) return null;
      const shapes = all(path(part.xml.documentElement, "cSld", "spTree"), "sp");
      const withPh = shapes.map((s) => [s, phOf(s)]).filter(([, p]) => p);
      const typeMatch = (a, b) => a === b || (a === "ctrTitle" && b === "title") || (a === "title" && b === "ctrTitle") ||
        (/^(body|obj|subTitle)$/.test(a) && b === "body");
      return (ph.idx != null && withPh.find(([, p]) => p.idx === ph.idx && (p.type === ph.type || ph.type === "body" || p.type === "body"))) ||
        (ph.idx != null && withPh.find(([, p]) => p.idx === ph.idx)) ||
        withPh.find(([, p]) => typeMatch(ph.type, p.type)) || withPh.find(([, p]) => p.type === ph.type) || [null];
    }

    async function renderTree(tree, part, ctx, el, isTemplate, tx) {
      if (!tree) return;
      tx = tx || ((r) => r);
      for (const node of kids(tree)) {
        try {
          await renderNode(node, part, ctx, el, isTemplate, tx);
        } catch (e) {
          console.warn("forma ignorada", e);
        }
      }
    }

    async function renderNode(node, part, ctx, el, isTemplate, tx) {
      switch (node.localName) {
        case "sp": {
          const ph = phOf(node);
          if (isTemplate && ph) return; // placeholder vazio do modelo não aparece no slide
          await renderShape(node, part, ctx, el, tx, ph);
          return;
        }
        case "pic": await renderPic(node, part, ctx, el, tx); return;
        case "cxnSp": await renderLine(node, ctx, el, tx); return;
        case "grpSp": {
          const g = xfrmOf(kid(node, "grpSpPr"));
          let inner = tx;
          if (g && g.chOff && g.chExt) {
            const cx = num(at(g.chOff, "x")), cy = num(at(g.chOff, "y"));
            const sx = num(at(g.chExt, "cx")) ? g.w / num(at(g.chExt, "cx")) : 1;
            const sy = num(at(g.chExt, "cy")) ? g.h / num(at(g.chExt, "cy")) : 1;
            inner = (r) => tx({ ...r, x: g.x + (r.x - cx) * sx, y: g.y + (r.y - cy) * sy, w: r.w * sx, h: r.h * sy });
          }
          await renderTree(node, part, ctx, el, isTemplate, inner);
          return;
        }
        case "graphicFrame": await renderFrame(node, part, ctx, el, tx); return;
        case "AlternateContent": {
          const fb = kid(node, "Fallback") || kid(node, "Choice");
          if (fb) await renderTree(fb, part, ctx, el, isTemplate, tx);
          return;
        }
        default: return;
      }
    }

    function place(div, r, ctx) {
      Object.assign(div.style, { left: ctx.cq(r.x), top: ctx.cq(r.y), width: ctx.cq(r.w), height: ctx.cq(r.h) });
      if (r.rot) div.style.transform = `rotate(${r.rot}deg)`;
    }

    async function renderShape(sp, part, ctx, el, tx, ph) {
      const spPr = kid(sp, "spPr");
      let r = xfrmOf(spPr);
      // Herança: layout → master, pelo placeholder.
      const inherited = [];
      if (ph) {
        const [lsp] = part === ctx.slide ? findPh(ctx.layout, ph) : [null];
        const [msp] = findPh(ctx.master, ph);
        if (lsp) inherited.push(lsp);
        if (msp) inherited.push(msp);
        if (!r) for (const s of inherited) { r = xfrmOf(kid(s, "spPr")); if (r) break; }
      }
      if (!r) return;
      r = tx(r);
      const div = h("div", { class: "sp" });
      place(div, r, ctx);

      const style = kid(sp, "style");
      const fillRefColor = style ? dmlColor(kid(style, "fillRef"), ctx.theme) : null;
      let fill = await fillCss(spPr, part, ctx);
      if (fill === undefined) for (const s of inherited) { fill = await fillCss(kid(s, "spPr"), part, ctx); if (fill !== undefined) break; }
      if (fill === undefined && fillRefColor && num(at(kid(style, "fillRef"), "idx")) > 0) fill = fillRefColor;
      if (fill && fill !== "transparent") div.style.background = fill;

      const ln = kid(spPr, "ln");
      let lnColor = null;
      if (ln && !kid(ln, "noFill")) lnColor = dmlColor(kid(ln, "solidFill"), ctx.theme);
      if (!ln && style && num(at(kid(style, "lnRef"), "idx")) > 0) lnColor = dmlColor(kid(style, "lnRef"), ctx.theme);
      if (lnColor) {
        const wpt = Math.max(0.5, num(at(ln, "w"), 12700) / EMU_PER_PT);
        div.style.border = `${ctx.ptq(wpt)} solid ${lnColor}`;
        div.style.boxSizing = "border-box";
      }
      const prst = at(path(spPr, "prstGeom"), "prst");
      if (prst === "ellipse") div.style.borderRadius = "50%";
      else if (prst === "roundRect") div.style.borderRadius = ctx.cq(Math.min(r.w, r.h) * 0.16667);
      else if (prst === "triangle") div.style.clipPath = "polygon(50% 0, 100% 100%, 0 100%)";
      else if (prst === "rtTriangle") div.style.clipPath = "polygon(0 0, 100% 100%, 0 100%)";
      else if (prst === "diamond") div.style.clipPath = "polygon(50% 0, 100% 50%, 50% 100%, 0 50%)";
      else if (prst === "chevron" || prst === "homePlate") div.style.clipPath = "polygon(0 0, 85% 0, 100% 50%, 85% 100%, 0 100%" + (prst === "chevron" ? ", 15% 50%)" : ")");
      else if (prst === "rightArrow") div.style.clipPath = "polygon(0 25%, 70% 25%, 70% 0, 100% 50%, 70% 100%, 70% 75%, 0 75%)";
      else if (prst === "leftArrow") div.style.clipPath = "polygon(100% 25%, 30% 25%, 30% 0, 0 50%, 30% 100%, 30% 75%, 100% 75%)";

      const txBody = kid(sp, "txBody");
      if (txBody) {
        const fontRefColor = style ? dmlColor(kid(style, "fontRef"), ctx.theme) : null;
        renderText(txBody, div, part, ctx, ph, inherited, fontRefColor);
      }
      el.append(div);
    }

    function levelSources(ph, inherited, ctx, txBody) {
      // Do mais específico ao mais geral.
      const out = [];
      const lst = (body) => body && kid(body, "lstStyle");
      out.push(lst(txBody));
      for (const s of inherited) out.push(lst(kid(s, "txBody")));
      const tStyles = ctx.master && path(ctx.master.xml.documentElement, "txStyles");
      if (ph && /^(title|ctrTitle)$/.test(ph.type)) out.push(kid(tStyles, "titleStyle"));
      else if (ph && /^(body|obj|subTitle)$/.test(ph.type)) out.push(kid(tStyles, "bodyStyle"));
      else out.push(kid(tStyles, "otherStyle"));
      out.push(ctx.defaultText);
      return out.filter(Boolean);
    }

    function renderText(txBody, div, part, ctx, ph, inherited, fontRefColor) {
      const bodyPrs = [kid(txBody, "bodyPr"), ...inherited.map((s) => path(s, "txBody", "bodyPr"))].filter(Boolean);
      const bp = (name) => { for (const b of bodyPrs) { const v = at(b, name); if (v != null) return v; } return null; };
      const anchor = bp("anchor") || (ph && /^(title|ctrTitle)$/.test(ph.type) ? "ctr" : "t");
      div.style.justifyContent = { t: "flex-start", ctr: "center", b: "flex-end" }[anchor] || "flex-start";
      const ins = (k, d) => ctx.cq(num(bp(k), d));
      div.style.padding = `${ins("tIns", 45720)} ${ins("rIns", 91440)} ${ins("bIns", 45720)} ${ins("lIns", 91440)}`;
      const vert = bp("vert");
      if (vert === "vert" || vert === "eaVert") div.style.writingMode = "vertical-rl";
      if (vert === "vert270") { div.style.writingMode = "vertical-rl"; div.style.transform = (div.style.transform || "") + " rotate(180deg)"; }
      const autofit = bodyPrs.map((b) => kid(b, "normAutofit")).find(Boolean);
      const scale = autofit ? num(at(autofit, "fontScale"), 100000) / 100000 : 1;
      const lnReduce = autofit ? num(at(autofit, "lnSpcReduction"), 0) / 100000 : 0;

      const sources = levelSources(ph, inherited, ctx, txBody);
      const lvlProps = (lvl) => sources.map((s) => kid(s, `lvl${lvl + 1}pPr`)).filter(Boolean);
      const isTitle = ph && /^(title|ctrTitle)$/.test(ph.type);

      const tx = h("div", { class: "tx" });
      const counters = [];
      for (const p of kids(txBody, "p")) {
        const pPr = kid(p, "pPr");
        const lvl = num(at(pPr, "lvl"), 0);
        const chain = [pPr, ...lvlProps(lvl)].filter(Boolean);
        const pick = (name) => { for (const c of chain) { const e = kid(c, name); if (e) return e; } return null; };
        const pat = (name) => { for (const c of chain) { const v = at(c, name); if (v != null) return v; } return null; };
        const defRPrs = chain.map((c) => kid(c, "defRPr")).filter(Boolean);

        const pel = h("p");
        const algn = pat("algn");
        if (algn) pel.style.textAlign = { l: "left", ctr: "center", r: "right", just: "justify", dist: "justify" }[algn] || "left";
        const marL = num(pat("marL"), 0), indent = num(pat("indent"), 0);
        if (marL) pel.style.paddingLeft = ctx.cq(marL);
        if (indent) pel.style.textIndent = ctx.cq(indent);
        const lnSpc = pick("lnSpc");
        const pct = path(lnSpc, "spcPct");
        if (pct) pel.style.lineHeight = String(Math.max(0.6, (num(at(pct, "val"), 100000) / 100000 - lnReduce) * 1.2));
        const spcBef = path(pick("spcBef"), "spcPts");
        if (spcBef) pel.style.marginTop = ctx.ptq(num(at(spcBef, "val")) / 100 * scale);
        const spcAft = path(pick("spcAft"), "spcPts");
        if (spcAft) pel.style.marginBottom = ctx.ptq(num(at(spcAft, "val")) / 100 * scale);

        const runStyle = (rPr) => {
          const rs = [rPr, ...defRPrs].filter(Boolean);
          const ra = (name) => { for (const x of rs) { const v = at(x, name); if (v != null) return v; } return null; };
          const rk = (name) => { for (const x of rs) { const e = kid(x, name); if (e) return e; } return null; };
          const st = {};
          const szv = num(ra("sz"), isTitle ? 4400 : 1800) / 100;
          st.fontSize = ctx.ptq(szv * scale);
          if (ra("b") === "1" || ra("b") === "true") st.fontWeight = "700";
          if (ra("i") === "1" || ra("i") === "true") st.fontStyle = "italic";
          const deco = [];
          const u = ra("u"); if (u && u !== "none") deco.push("underline");
          const strike = ra("strike"); if (strike && strike !== "noStrike") deco.push("line-through");
          if (deco.length) st.textDecoration = deco.join(" ");
          // Ordem: cor do próprio run → fontRef do estilo da forma → padrões herdados (lstStyle/master).
          const own = rPr ? dmlColor(kid(rPr, "solidFill"), ctx.theme) : null;
          const color = own || fontRefColor || dmlColor(rk("solidFill"), ctx.theme);
          st.color = color || (ctx.theme.color("tx1") ? "#" + ctx.theme.color("tx1") : "#000");
          const face = at(rk("latin"), "typeface") || (isTitle ? "+mj-lt" : "+mn-lt");
          const ff = fontFamily(face, ctx.theme);
          if (ff) st.fontFamily = ff;
          const base = num(ra("baseline"), 0);
          if (base) { st.verticalAlign = base > 0 ? "super" : "sub"; st.fontSize = ctx.ptq(szv * scale * 0.7); }
          const cap = ra("cap"); if (cap === "all") st.textTransform = "uppercase"; else if (cap === "small") st.fontVariant = "small-caps";
          return st;
        };

        const runs = kids(p).filter((c) => /^(r|br|fld)$/.test(c.localName));
        const hasText = runs.some((c) => c.localName !== "br" && (kid(c, "t") || {}).textContent);
        // Marcador.
        if (hasText && !kid(pPr, "buNone")) {
          const buChar = pick("buChar"), buNum = pick("buAutoNum"), buNone = pick("buNone");
          const firstNone = chain.findIndex((c) => kid(c, "buNone"));
          const firstBu = chain.findIndex((c) => kid(c, "buChar") || kid(c, "buAutoNum"));
          if ((buChar || buNum) && !(buNone && firstNone >= 0 && firstNone < firstBu)) {
            const first = runs.find((c) => c.localName === "r");
            const st = runStyle(first && kid(first, "rPr"));
            const buClr = dmlColor(pick("buClr"), ctx.theme);
            if (buClr) st.color = buClr;
            const buFont = at(pick("buFont"), "typeface");
            if (buFont && !/wingdings|symbol/i.test(buFont)) st.fontFamily = `"${buFont}", ${st.fontFamily || "sans-serif"}`;
            let text = "•";
            if (buChar) {
              const ch = at(buChar, "char") || "•";
              text = /wingdings|symbol/i.test(buFont || "") ? ({ "§": "▪", "Ø": "➢", "ü": "✓", "q": "❑", "n": "■", "l": "●", "Ÿ": "•", "v": "❖", "Ü": "➔" }[ch] || "•") : ch;
            } else {
              counters[lvl] = (counters[lvl] || num(at(buNum, "startAt"), 1) - 1) + 1;
              const n = counters[lvl];
              const type = at(buNum, "type") || "arabicPeriod";
              const alpha = (k, upper) => { let s = ""; while (k > 0) { k--; s = String.fromCharCode(97 + (k % 26)) + s; k = Math.floor(k / 26); } return upper ? s.toUpperCase() : s; };
              const roman = (k) => { const m = [[1000,"m"],[900,"cm"],[500,"d"],[400,"cd"],[100,"c"],[90,"xc"],[50,"l"],[40,"xl"],[10,"x"],[9,"ix"],[5,"v"],[4,"iv"],[1,"i"]]; let s = ""; for (const [v, r] of m) while (k >= v) { s += r; k -= v; } return s; };
              const core = type.startsWith("alphaLc") ? alpha(n) : type.startsWith("alphaUc") ? alpha(n, true) :
                type.startsWith("romanLc") ? roman(n) : type.startsWith("romanUc") ? roman(n).toUpperCase() : String(n);
              text = type.endsWith("ParenBoth") ? `(${core})` : type.endsWith("ParenR") ? `${core})` : type.endsWith("Period") ? `${core}.` : core;
            }
            const bu = h("span", { class: "bu", style: st, text });
            if (indent < 0) { bu.style.width = ctx.cq(-indent); bu.style.textIndent = "0"; }
            else bu.style.marginRight = "0.4em";
            pel.append(bu);
          }
        } else counters.length = lvl;

        for (const c of runs) {
          if (c.localName === "br") { pel.append(h("br")); continue; }
          const t = kid(c, "t");
          if (!t) continue;
          const rPr = kid(c, "rPr");
          const span = h("span", { style: runStyle(rPr), text: t.textContent });
          const link = kid(rPr, "hlinkClick");
          const rel = link && part.rels.get(rid(link));
          const href = rel && rel.external ? safeHref(rel.target) : null;
          if (href) pel.append(h("a", { href, style: { color: "inherit" } }, span));
          else pel.append(span);
        }
        if (!hasText) {
          const end = kid(p, "endParaRPr");
          pel.append(h("span", { style: runStyle(end), text: "\u00a0" }));
        }
        tx.append(pel);
      }
      div.append(tx);
    }

    async function renderPic(pic, part, ctx, el, tx) {
      let r = xfrmOf(kid(pic, "spPr"));
      const ph = phOf(pic);
      if (!r && ph) {
        const [lsp] = findPh(ctx.layout, ph);
        const [msp] = findPh(ctx.master, ph);
        r = xfrmOf(kid(lsp, "spPr")) || xfrmOf(kid(msp, "spPr"));
      }
      if (!r) return;
      r = tx(r);
      const blip = path(pic, "blipFill", "blip");
      const rel = blip && part.rels.get(rid(blip, "embed"));
      const url = rel && !rel.external ? await zip.imageUrl(rel.target) : null;
      if (!url) {
        const box = h("div", { class: "missing", text: rel ? `imagem .${rel.target.split(".").pop()}` : "mídia" });
        place(box, r, ctx);
        el.append(box);
        return;
      }
      const img = h("img", { class: "pic", src: url, alt: "" });
      place(img, r, ctx);
      const flips = [];
      if (r.rot) flips.push(`rotate(${r.rot}deg)`);
      if (r.flipH) flips.push("scaleX(-1)");
      if (r.flipV) flips.push("scaleY(-1)");
      if (flips.length) img.style.transform = flips.join(" ");
      const src = path(pic, "blipFill", "srcRect");
      if (src) {
        const l = num(at(src, "l")) / 1000, t = num(at(src, "t")) / 1000, rr = num(at(src, "r")) / 1000, b = num(at(src, "b")) / 1000;
        if (l || t || rr || b) {
          // Recorte: a imagem cresce e a caixa corta o excesso.
          const wrap = h("div", { class: "sp", style: { overflow: "hidden" } });
          place(wrap, r, ctx);
          const sw = 100 / Math.max(1, 100 - l - rr), sh = 100 / Math.max(1, 100 - t - b);
          Object.assign(img.style, { left: `${-l * sw}%`, top: `${-t * sh}%`, width: `${sw * 100}%`, height: `${sh * 100}%`, transform: "" });
          wrap.append(img);
          el.append(wrap);
          return;
        }
      }
      el.append(img);
    }

    async function renderLine(cxn, ctx, el, tx) {
      const spPr = kid(cxn, "spPr");
      let r = xfrmOf(spPr);
      if (!r) return;
      r = tx(r);
      const ln = kid(spPr, "ln");
      const style = kid(cxn, "style");
      const color = (ln && dmlColor(kid(ln, "solidFill"), ctx.theme)) || (style && dmlColor(kid(style, "lnRef"), ctx.theme)) || "#000";
      if (ln && kid(ln, "noFill")) return;
      const wpt = Math.max(0.75, num(at(ln, "w"), 12700) / EMU_PER_PT);
      const NS = "http://www.w3.org/2000/svg";
      const svg = document.createElementNS(NS, "svg");
      svg.setAttribute("class", "ln");
      svg.setAttribute("viewBox", `0 0 ${Math.max(1, r.w)} ${Math.max(1, r.h)}`);
      svg.setAttribute("preserveAspectRatio", "none");
      place(svg, { ...r, w: Math.max(r.w, 1), h: Math.max(r.h, 1) }, ctx);
      const line = document.createElementNS(NS, "line");
      line.setAttribute("x1", r.flipH ? r.w : 0);
      line.setAttribute("y1", r.flipV ? r.h : 0);
      line.setAttribute("x2", r.flipH ? 0 : r.w);
      line.setAttribute("y2", r.flipV ? 0 : r.h);
      line.setAttribute("stroke", color);
      line.setAttribute("stroke-width", wpt * EMU_PER_PT);
      line.setAttribute("vector-effect", "non-scaling-stroke");
      line.style.strokeWidth = ctx.ptq(wpt);
      svg.append(line);
      el.append(svg);
    }

    async function renderFrame(frame, part, ctx, el, tx) {
      const x = kid(frame, "xfrm");
      if (!x) return;
      const r = tx({ x: num(at(kid(x, "off"), "x")), y: num(at(kid(x, "off"), "y")), w: num(at(kid(x, "ext"), "cx")), h: num(at(kid(x, "ext"), "cy")) });
      const data = path(frame, "graphic", "graphicData");
      const tbl = kid(data, "tbl");
      if (!tbl) {
        const uri = at(data, "uri") || "";
        const kind = uri.includes("chart") ? "gráfico" : uri.includes("diagram") ? "diagrama SmartArt" : "objeto incorporado";
        const fb = all(frame, "Fallback")[0];
        const pic = fb && all(fb, "pic")[0];
        if (pic) { await renderPic(pic, part, ctx, el, () => r); return; }
        const box = h("div", { class: "missing", text: kind });
        place(box, r, ctx);
        el.append(box);
        return;
      }
      const wrap = h("div", { class: "sp" });
      place(wrap, r, ctx);
      const table = h("table");
      const cols = kids(kid(tbl, "tblGrid"), "gridCol").map((g) => num(at(g, "w")));
      const cg = h("colgroup");
      for (const w of cols) cg.append(h("col", { style: { width: ctx.cq(w) } }));
      table.append(cg);
      const firstRow = at(kid(tbl, "tblPr"), "firstRow") === "1";
      let ri = 0;
      for (const tr of kids(tbl, "tr")) {
        const row = h("tr", { style: { height: ctx.cq(num(at(tr, "h"))) } });
        for (const tc of kids(tr, "tc")) {
          if (at(tc, "hMerge") === "1" || at(tc, "vMerge") === "1") continue;
          const td = h("td");
          const gs = num(at(tc, "gridSpan"), 1); if (gs > 1) td.colSpan = gs;
          const rs = num(at(tc, "rowSpan"), 1); if (rs > 1) td.rowSpan = rs;
          const tcPr = kid(tc, "tcPr");
          const fill = await fillCss(tcPr, part, ctx);
          td.style.background = fill && fill !== "transparent" ? fill : (ri === 0 && firstRow ? `#${ctx.theme.color("accent1") || "4472C4"}` : (ri % 2 ? "rgba(0,0,0,.04)" : "rgba(0,0,0,.08)"));
          td.style.border = `${ctx.ptq(1)} solid #fff`;
          const body = kid(tc, "txBody");
          if (body) {
            const cell = h("div", { class: "sp", style: { position: "static", height: "100%" } });
            renderText(body, cell, part, ctx, null, [], ri === 0 && firstRow ? "#fff" : null);
            td.append(cell);
          }
          row.append(td);
        }
        table.append(row);
        ri++;
      }
      wrap.append(table);
      el.append(wrap);
    }
  }

  // =====================================================================
  // Markdown
  // =====================================================================
  function escapeHtml(s) {
    return s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  // HTML embutido no .md (comum em README: <div align>, <img>, <details>) passa por lista branca.
  // A CSP já impede script; isto tira o resto (iframe, form, estilos, handlers on*).
  const MD_TAGS = new Set(("a abbr b bdi bdo blockquote br caption center cite code col colgroup dd del details dfn div dl dt em figcaption " +
    "figure h1 h2 h3 h4 h5 h6 hr i img input ins kbd li mark ol p picture pre q rp rt ruby s samp small source span strike strong sub " +
    "summary sup table tbody td tfoot th thead tr tt u ul var").split(" "));
  const MD_ATTRS = new Set(["href", "src", "srcset", "alt", "title", "width", "height", "align", "colspan", "rowspan", "open", "type",
    "checked", "disabled", "start", "id", "name", "media", "lang", "dir", "valign"]);
  function sanitize(node) {
    for (const el of [...node.querySelectorAll("*")]) {
      const tag = el.localName;
      if (!MD_TAGS.has(tag)) {
        if (/^(script|style|iframe|object|embed|frame|frameset|noscript|template|svg|math|link|meta|base|form|textarea|select|button)$/.test(tag)) el.remove();
        else el.replaceWith(...el.childNodes);
        continue;
      }
      for (const a of [...el.attributes]) {
        const n = a.name.toLowerCase();
        if (!MD_ATTRS.has(n)) { el.removeAttribute(a.name); continue; }
        if ((n === "href" || n === "src") && !/^(https?:|mailto:|#|data:image\/(png|jpe?g|gif|webp);)/i.test(a.value.trim())) el.removeAttribute(a.name);
        if (n === "srcset" && /javascript:/i.test(a.value)) el.removeAttribute(a.name);
      }
      if (tag === "input" && el.getAttribute("type") !== "checkbox") el.remove();
      else if (tag === "input") el.disabled = true;
    }
  }

  function renderMarkdown(text, root, bar) {
    const md = new marked.Marked({ gfm: true, breaks: false });
    const rendered = h("article", { class: "sm-page sm-md" });
    const tpl = document.createElement("template");
    tpl.innerHTML = md.parse(text);
    sanitize(tpl.content);
    rendered.append(tpl.content);
    const used = new Map();
    for (const hd of rendered.querySelectorAll("h1,h2,h3,h4,h5,h6")) {
      let id = hd.textContent.trim().toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/[^\w\- ]+/g, "").replace(/\s/g, "-");
      const n = used.get(id) || 0;
      used.set(id, n + 1);
      if (n) id += "-" + n;
      hd.id = id;
    }
    for (const img of rendered.querySelectorAll("img")) img.loading = "lazy";
    const raw = h("pre", { class: "sm-raw", text });

    const seg = h("div", { class: "seg", role: "group", "aria-label": "Modo de exibição" });
    const bRendered = h("button", { type: "button", text: "Visualização" });
    const bRaw = h("button", { type: "button", text: "Texto cru" });
    seg.append(bRendered, bRaw);
    bar.append(seg);
    const show = (mode) => {
      const isRaw = mode === "raw";
      rendered.hidden = isRaw;
      raw.hidden = !isRaw;
      bRendered.setAttribute("aria-pressed", String(!isRaw));
      bRaw.setAttribute("aria-pressed", String(isRaw));
      try { sessionStorage.setItem("sm-md-mode", mode); } catch (_) { /* file:// sem storage */ }
    };
    bRendered.addEventListener("click", () => show("rendered"));
    bRaw.addEventListener("click", () => show("raw"));
    root.append(rendered, raw);
    let initial = "rendered";
    try { initial = sessionStorage.getItem("sm-md-mode") || initial; } catch (_) { /* idem */ }
    show(initial);
  }

  // =====================================================================
  // Entrada
  // =====================================================================
  const LABEL = { docx: "Word", pptx: "PowerPoint", odt: "OpenDocument", md: "Markdown", txt: "Texto" };

  async function detect(name, bytes) {
    const ext = (name.match(/\.([a-z0-9]+)$/i) || [])[1]?.toLowerCase() || "";
    if (isZip(bytes)) {
      const zip = openZip(bytes);
      const mime = (await zip.text("mimetype") || "").trim();
      if (mime === "application/vnd.oasis.opendocument.text") return { kind: "odt", zip };
      if (mime.startsWith("application/vnd.oasis.opendocument.")) return { kind: "unsupported", why: "Só documentos de texto OpenDocument (.odt) são suportados." };
      const types = (await zip.text("[Content_Types].xml")) || "";
      if (zip.has("ppt/presentation.xml") || /presentationml/.test(types)) return { kind: "pptx", zip };
      if (zip.has("word/document.xml") || /wordprocessingml/.test(types)) return { kind: "docx", zip };
      if (/spreadsheetml/.test(types)) return { kind: "unsupported", why: "Planilhas ainda não são suportadas." };
      return { kind: "unsupported", why: "Arquivo ZIP sem documento reconhecível." };
    }
    if (isOle(bytes)) {
      return { kind: "unsupported", why: "Formato antigo do Office 97-2003 (.doc/.ppt). Salve como .docx ou .pptx para abrir aqui." };
    }
    if (/^(md|markdown|mdown|mkd|mkdn|mdwn|mdx|rmd)$/.test(ext)) return { kind: "md" };
    return { kind: "md" };
  }

  async function main() {
    const bar = document.getElementById("sm-bar");
    const main = document.getElementById("sm-main");
    let payload;
    try {
      payload = JSON.parse(document.getElementById("sm-doc").textContent);
    } catch (_) {
      main.append(message("Documento ausente", "Esta página precisa ser aberta pelo Search Master."));
      return;
    }
    const name = payload.name || "documento";
    document.title = name;
    bar.append(h("span", { class: "name", text: name, title: name }));
    const kindEl = h("span", { class: "kind" });
    bar.append(kindEl);
    try {
      const bytes = fromBase64(payload.data || "");
      if (!bytes.length) { main.append(message("Arquivo vazio")); return; }
      const det = await detect(name, bytes);
      kindEl.textContent = LABEL[det.kind] || "Documento";
      switch (det.kind) {
        case "docx": await renderDocx(det.zip, main); break;
        case "pptx": await renderPptx(det.zip, main); break;
        case "odt": await renderOdt(det.zip, main); break;
        case "md": renderMarkdown(decodeText(bytes), main, bar); break;
        default:
          kindEl.textContent = "Não suportado";
          main.append(message("Não é possível exibir este arquivo", det.why));
      }
    } catch (e) {
      console.error(e);
      main.append(message("Não foi possível abrir o arquivo", String(e && e.message || e)));
    }
    document.documentElement.dataset.ready = "1";
  }

  main();
})();
