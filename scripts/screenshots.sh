#!/usr/bin/env bash
# Captura telas reais do app num emulador/aparelho conectado via adb.
# Uso: scripts/screenshots.sh <apk-debug> <diretório-saída>
set -euo pipefail

APK=${1:-app/build/outputs/apk/debug/app-debug.apk}
OUT=${2:-screenshots}
PKG=io.github.gzimbra.searchmaster.debug
ACTIVITY=io.github.gzimbra.searchmaster.MainActivity
mkdir -p "$OUT"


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

# O emulador do CI às vezes mostra "X isn't responding" de apps do sistema (launcher) por cima do
# nosso app. Escolhe "Wait" e segue; o diálogo esconde a árvore de acessibilidade do app.
dismiss_anr() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  if adb shell cat /sdcard/ui.xml | grep -q "isn't responding"; then
    read -r x y < <(center_of "Wait")
    adb shell input tap "$x" "$y"
    echo "diálogo de ANR do sistema dispensado"
    sleep 2
  fi
}

shot() { dismiss_anr; adb exec-out screencap -p > "$OUT/$1.png"; echo "capturado $1"; }

# Guarda a posição de um nó para o vídeo do fim: com animação ligada a tela nunca fica ociosa e o
# uiautomator trava.
declare -A AT
mark() { AT[$1]=$(center_of "$2"); }
tap_at() { adb shell input tap ${AT[$1]}; }

tap() { dismiss_anr; read -r x y < <(center_of "$1"); adb shell input tap "$x" "$y"; }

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
# Sugestões de busca enquanto digita (Google + histórico).
adb shell input text "receita%sde"
sleep 4
shot 02a-sugestoes
for _ in $(seq 1 20); do adb shell input keyevent KEYCODE_DEL; done
adb shell input text "pt.wikipedia.org"
sleep 3
shot 02-digitando-endereco
adb shell input keyevent KEYCODE_ENTER
sleep 30
shot 03-wikipedia
mark menu "Menu"
mark abas "^Abas:"

# Painel de segurança: abre pelo cadeado e mostra o tráfego real da página.
tap "Conexão segura"
sleep 8
shot 09-painel-resumo
for section in Tráfego Cookies Extensões Proteções; do
  # As seções são conteúdo web: se a árvore de acessibilidade do Gecko não as expuser, segue sem a foto.
  if (tap "$section"); then sleep 5; shot "09-painel-$section"; fi
done
adb shell input keyevent KEYCODE_BACK
sleep 2

tap "Menu"
sleep 2
shot 04-menu
mark menu-nova "Nova aba"
tap "Nova aba"
sleep 4
tap "^Abas:"
sleep 3
shot 05-abas
mark card "^Wikip"
mark grade-nova "Nova aba"

tap "Voltar ao navegador"
sleep 2
tap "Menu"
sleep 2
mark config "Configurações"
tap "Configurações"
sleep 3
shot 06-configuracoes

# Fundo personalizado: o seletor de fotos do sistema não é automatizável de forma estável,
# então a imagem é gravada direto no armazenamento interno do app (build debug permite run-as).
adb shell input keyevent KEYCODE_BACK
python3 "$(dirname "$0")/sample_wallpaper.py" /tmp/wallpaper.png
adb push /tmp/wallpaper.png /data/local/tmp/wallpaper.png
adb shell chmod 644 /data/local/tmp/wallpaper.png
adb shell run-as "$PKG" mkdir -p files/wallpaper
adb shell "run-as $PKG sh -c 'cat /data/local/tmp/wallpaper.png > files/wallpaper/home.jpg'"
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/$ACTIVITY"
sleep 15
shot 07-fundo-personalizado

tap "Menu"
sleep 2
tap "Configurações"
sleep 3
shot 08-configuracoes-fundo

# Vídeo das transições de aba. Escala 4 = câmera lenta: o emulador do CI desenha por software e
# perderia quadros na velocidade real. O app lê a escala ao iniciar, por isso o force-stop.
adb shell settings put global animator_duration_scale 4
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/$ACTIVITY" -a android.intent.action.VIEW -d https://pt.wikipedia.org
sleep 30
adb shell screenrecord --time-limit 60 --bit-rate 12000000 /sdcard/abas.mp4 &
RECORD=$!
sleep 2
tap_at menu
sleep 3
tap_at menu-nova    # entra por cima da Wikipédia
sleep 5
tap_at abas         # página inicial encolhe até o card
sleep 5
tap_at card         # outra aba cresce até a tela
sleep 5
tap_at abas
sleep 5
tap_at grade-nova   # cresce a partir do botão
sleep 5
tap_at menu
sleep 3
tap_at config
sleep 5
adb shell input keyevent KEYCODE_BACK
wait "$RECORD" || true
adb shell settings put global animator_duration_scale 1
adb pull /sdcard/abas.mp4 "$OUT/09-transicoes.mp4"
