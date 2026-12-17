# docviewer

Visualizador local de documentos usado pelo navegador: **.docx**, **.pptx/.ppsx**, **.odt** e **Markdown**
(com alternância entre *Visualização* e *Texto cru*). É uma página HTML única; o app embute o arquivo em
base64 no marcador `__SM_DOC__` e abre a página numa aba. A renderização é JavaScript local: nada sai do aparelho.

- `src/viewer.js`, `src/viewer.css`: renderizadores (ZIP via `DecompressionStream`, OOXML/ODF via `DOMParser`).
- `vendor/marked.umd.js`: [marked](https://github.com/markedjs/marked) (MIT), Markdown com GFM.
- A CSP da página só libera o script inline pelo hash; HTML embutido no Markdown passa por lista branca.
- `.doc`/`.ppt` (Office 97-2003) mostram aviso para salvar como .docx/.pptx.

Gerar a página depois de mudar o código (o mesmo arquivo vai para Android e Windows):

```sh
# branch android
node docviewer/tools/build.mjs docviewer/src docviewer/vendor app/src/main/assets/docviewer/docviewer.html
# branch windows (embutido em SearchMaster.Core)
node docviewer/tools/build.mjs docviewer/src docviewer/vendor docviewer/docviewer.html
```

Teste visual com Playwright (Chromium): `python3 docviewer/tools/make_samples.py /tmp/amostras` e
`node docviewer/tools/shoot.js <docviewer.html gerado> /tmp/shots /tmp/amostras/*`.
