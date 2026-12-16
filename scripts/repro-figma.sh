#!/usr/bin/env bash
# Reproduz "Entrar com Google" no figma.com e guarda telas, árvore de UI e logcat.
# Uso: scripts/repro-figma.sh <apk-debug> <diretório-saída>
set -uo pipefail
APK=${1:-app/build/outputs/apk/debug/app-debug.apk}
OUT=${2:-repro}
PKG=io.github.gzimbra.searchmaster.debug
ACTIVITY=io.github.gzimbra.searchmaster.MainActivity
mkdir -p "$OUT"

center_of() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys, xml.etree.ElementTree as ET
wants = sys.argv[1:]
root = ET.fromstring(sys.stdin.read())
for n in root.iter("node"):
    vals = ((n.get("text") or "") + " " + (n.get("content-desc") or "")).lower()
    if any(w.lower() in vals for w in wants):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2); sys.exit(0)
sys.exit(1)
' "$@"
}
dump() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/$1.xml" 2>/dev/null
  adb exec-out screencap -p > "$OUT/$1.png"; echo "== $1 (pid: $(adb shell pidof $PKG))"
  grep -o 'text="[^"]*" [^>]*bounds="[^"]*"' "$OUT/$1.xml" | grep -v 'text=""' | sed -E 's/ resource-id.*bounds=/ @ /' | head -40
  python3 -c 'import sys;from PIL import Image;im=Image.open(sys.argv[1]).convert("RGB");im.thumbnail((360,800));im.save("/tmp/s.jpg",quality=50)' "$OUT/$1.png" && echo "IMG $1 $(base64 -w0 /tmp/s.jpg)"
}

adb shell settings put global window_animation_scale 0
adb install -r "$APK"
adb logcat -c
adb shell am start -W -n "$PKG/$ACTIVITY"
sleep 15
adb shell am start -W -a android.intent.action.VIEW -d "https://www.figma.com/login" -n "$PKG/$ACTIVITY"
sleep 40
if xy=$(center_of "Wait"); then adb shell input tap $xy; sleep 3; fi
dump 01-figma-login
if xy=$(center_of "Continue with Google" "Continuar com o Google" "Google") || xy=$(echo "540 1250"); then
  echo "tocando em $xy"; adb shell input tap $xy
else
  echo "botão do Google não achado"
fi
for i in 1 2 3 4 5 6; do sleep 10; dump "0$((i+1))-apos-toque-${i}0s"; done
adb logcat -d > "$OUT/logcat-full.txt"
grep -nE "FATAL|AndroidRuntime|Exception|GeckoSession|GeckoView|Gecko.*crash|DEBUG   :|tombstone" "$OUT/logcat-full.txt" | tail -400 > "$OUT/logcat-crash.txt"
cat "$OUT/logcat-crash.txt" | grep -A40 -m3 "FATAL" || true
exit 0
