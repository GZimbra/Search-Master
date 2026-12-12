#!/usr/bin/env bash
# Captura telas reais do app num emulador/aparelho conectado via adb.
# Uso: scripts/screenshots.sh <apk-debug> <diretório-saída>
set -euo pipefail

APK=${1:-app/build/outputs/apk/debug/app-debug.apk}
OUT=${2:-screenshots}
PKG=io.github.gzimbra.searchmaster.debug
ACTIVITY=io.github.gzimbra.searchmaster.MainActivity
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "capturado $1"; }

# Centro do nó da árvore de acessibilidade cujo text/desc bate com o argumento
# ("^prefixo" casa por prefixo; "@edit" pega o primeiro campo de texto).
center_of() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys, xml.etree.ElementTree as ET
want = sys.argv[1]
root = ET.fromstring(sys.stdin.read())
hits = []
for n in root.iter("node"):
    vals = (n.get("text") or "", n.get("content-desc") or "")
    hit = any(v.startswith(want[1:]) for v in vals) if want.startswith("^") else want in vals
    if hit or (want == "@edit" and n.get("class", "").endswith("EditText")):
        hits.append(n)
if not hits:
    sys.exit("nó não encontrado: " + want)
# Campo de texto: o primeiro é a barra de endereço. Rótulos: o último, porque a doca vem depois
# do conteúdo da página na árvore e uma página pode ter um botão com o mesmo nome.
node = hits[0] if want == "@edit" else hits[-1]
x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
print((x1 + x2) // 2, (y1 + y2) // 2)
' "$1"
}

tap() { read -r x y < <(center_of "$1"); adb shell input tap "$x" "$y"; }

adb shell settings put global window_animation_scale 0
adb install -r "$APK"
adb shell am start -W -n "$PKG/$ACTIVITY"
sleep 20
shot 01-pagina-inicial

tap @edit
sleep 1
adb shell input keyevent KEYCODE_MOVE_END
adb shell input keyevent --longpress KEYCODE_DEL
for _ in $(seq 1 40); do adb shell input keyevent KEYCODE_DEL; done
adb shell input text "pt.wikipedia.org"
sleep 1
shot 02-digitando-endereco
adb shell input keyevent KEYCODE_ENTER
sleep 30
shot 03-wikipedia

tap "Menu"
sleep 2
shot 04-menu
tap "Nova aba"
sleep 4
tap "^Abas:"
sleep 3
shot 05-abas

tap "Voltar ao navegador"
sleep 2
tap "Menu"
sleep 2
tap "Configurações"
sleep 3
shot 06-configuracoes
