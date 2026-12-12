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

# Centro do primeiro nó da árvore de acessibilidade cujo text/desc bate com o argumento.
center_of() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys, xml.etree.ElementTree as ET
want = sys.argv[1]
root = ET.fromstring(sys.stdin.read())
for n in root.iter("node"):
    if want in (n.get("text"), n.get("content-desc")) or (want == "@edit" and n.get("class", "").endswith("EditText")):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
else:
    sys.exit("nó não encontrado: " + want)
' "$1"
}

tap() { read -r x y < <(center_of "$1"); adb shell input tap "$x" "$y"; }

adb shell settings put global window_animation_scale 0
adb shell cmd uimode night no
adb install -r "$APK"
adb shell am start -W -n "$PKG/$ACTIVITY"
sleep 25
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

tap "⋮"
sleep 3
shot 04-configuracoes

adb shell input keyevent KEYCODE_BACK
adb shell cmd uimode night yes
sleep 8
shot 05-tema-escuro
adb shell cmd uimode night no
