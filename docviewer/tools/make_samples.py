import sys, io, zipfile
from docx import Document
from docx.shared import Pt, RGBColor, Inches
from pptx import Presentation
from pptx.util import Inches as PI, Pt as PPt
from pptx.dml.color import RGBColor as PRGB
from PIL import Image
out = sys.argv[1]
img = io.BytesIO(); Image.new("RGB", (320, 180), (255, 45, 85)).save(img, "PNG"); img.seek(0)

d = Document()
d.add_heading("Relatório de Operação", 0)
d.add_heading("1. Resumo", level=1)
p = d.add_paragraph("Texto normal com ")
r = p.add_run("negrito"); r.bold = True
p.add_run(", ")
r = p.add_run("itálico"); r.italic = True
p.add_run(" e ")
r = p.add_run("vermelho 14pt"); r.font.color.rgb = RGBColor(0xC0, 0, 0); r.font.size = Pt(14)
d.add_paragraph("Primeiro item", style="List Bullet")
d.add_paragraph("Segundo item", style="List Bullet")
d.add_paragraph("Sub item", style="List Bullet 2")
d.add_paragraph("Passo um", style="List Number")
d.add_paragraph("Passo dois", style="List Number")
d.add_heading("2. Tabela", level=1)
t = d.add_table(rows=3, cols=3); t.style = "Table Grid"
for i, row in enumerate(t.rows):
    for j, c in enumerate(row.cells): c.text = f"L{i+1}C{j+1}"
d.add_heading("3. Imagem", level=2)
d.add_picture(img, width=Inches(3))
d.add_paragraph("Fim do documento.")
d.save(f"{out}/relatorio.docx")

img.seek(0)
pr = Presentation()
s = pr.slides.add_slide(pr.slide_layouts[0])
s.shapes.title.text = "Search Master"
s.placeholders[1].text = "Apresentação de teste"
s = pr.slides.add_slide(pr.slide_layouts[1])
s.shapes.title.text = "Tópicos"
tf = s.placeholders[1].text_frame
tf.text = "Primeiro ponto"
for txt, lvl in [("Detalhe A", 1), ("Segundo ponto", 0), ("Terceiro ponto", 0)]:
    para = tf.add_paragraph(); para.text = txt; para.level = lvl
s.notes_slide.notes_text_frame.text = "Falar sobre os tópicos."
s = pr.slides.add_slide(pr.slide_layouts[5])
s.shapes.title.text = "Formas, imagem e tabela"
sh = s.shapes.add_shape(1, PI(0.5), PI(1.6), PI(3), PI(1.2))
sh.text = "Caixa azul"; sh.fill.solid(); sh.fill.fore_color.rgb = PRGB(0x1f, 0x4e, 0x79)
s.shapes.add_picture(img, PI(4), PI(1.6), PI(3), PI(1.7))
tb = s.shapes.add_table(3, 3, PI(0.5), PI(4), PI(9), PI(2)).table
for i in range(3):
    for j in range(3): tb.cell(i, j).text = f"R{i}C{j}"
tx = s.shapes.add_textbox(PI(7.2), PI(1.6), PI(2.5), PI(1))
tx.text_frame.text = "Texto livre 24pt"; tx.text_frame.paragraphs[0].runs[0].font.size = PPt(24)
pr.save(f"{out}/apresentacao.pptx")

open(f"{out}/LEIA-ME.md", "w").write("""# Título do Markdown

Parágrafo com **negrito**, *itálico*, `código` e [link](https://example.com).

<script>alert('xss')</script>
<img src=x onerror="alert(1)">

## Lista

- [x] tarefa feita
- [ ] tarefa pendente
  - aninhado

1. um
2. dois

| Coluna | Valor |
|---|---:|
| A | 1 |
| B | 2 |

> Citação

```python
print("olá")
```

---
Fim.
""")

# ODT mínimo
content = """<?xml version="1.0" encoding="UTF-8"?>
<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0" xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" office:version="1.3">
<office:automatic-styles><style:style style:name="T1" style:family="text"><style:text-properties fo:font-weight="bold" fo:color="#c00000"/></style:style></office:automatic-styles>
<office:body><office:text>
<text:h text:outline-level="1">Documento ODT</text:h>
<text:p>Parágrafo com <text:span text:style-name="T1">negrito vermelho</text:span>.</text:p>
<text:list><text:list-item><text:p>item 1</text:p></text:list-item><text:list-item><text:p>item 2</text:p></text:list-item></text:list>
<table:table><table:table-row><table:table-cell><text:p>a</text:p></table:table-cell><table:table-cell><text:p>b</text:p></table:table-cell></table:table-row></table:table>
</office:text></office:body></office:document-content>"""
with zipfile.ZipFile(f"{out}/texto.odt", "w") as z:
    z.writestr(zipfile.ZipInfo("mimetype"), "application/vnd.oasis.opendocument.text")
    z.writestr("content.xml", content, compress_type=zipfile.ZIP_DEFLATED)
open(f"{out}/antigo.doc", "wb").write(bytes([0xd0,0xcf,0x11,0xe0,0xa1,0xb1,0x1a,0xe1]) + b"\0"*512)
