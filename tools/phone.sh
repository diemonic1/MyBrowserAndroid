# Проверка на телефоне по adb. Из корня проекта, в Git Bash:  . tools/phone.sh
# Нажатия и снимки — только если на экране наш браузер (в системных окнах видны личные файлы). Снимки и записи — в .cache/phone (в git не попадают).
export MSYS_NO_PATHCONV=1
# Отдельное пробное приложение без данных пользователя (gradlew assembleDebug -Pprobe): PKG=com.lokal.browser.probe . tools/phone.sh; после проверок — unprobe.
# -g и export: иначе имя, заданное перед «.», забывается, как только файл прочитан, и нажатия уходят в приложение пользователя.
declare -g PKG=${PKG:-com.lokal.browser}; export PKG
MAIN=com.lokal.browser.MainActivity
P=.cache/phone; mkdir -p $P
# SDK: local.properties (его пишет Android Studio), иначе ANDROID_HOME.
SDK=$(sed -n 's/^sdk\.dir=//p' local.properties 2>/dev/null | tr -d '\r' | sed 's/\\\(.\)/\1/g' | tr '\\' '/'); SDK=${SDK:-${ANDROID_HOME//\\//}}
ADB="$SDK/platform-tools/adb"
# Телефон виден дважды; USB отваливается на секунду, поэтому сначала Wi-Fi (в имени есть двоеточие).
devs(){ "$ADB" devices | tr -d '\r' | awk '$2=="device"{print $1}'; }
[ -n "$ANDROID_SERIAL" ] || export ANDROID_SERIAL=$( { devs | grep :; devs; } | head -1)
[ -n "$ANDROID_SERIAL" ] || echo "ТЕЛЕФОНА НЕТ" >&2
adb(){ "$ADB" "$@"; }
ours(){ [ -n "$PKG" ] && adb shell dumpsys window | grep mCurrentFocus | grep -qF "$PKG/" || { echo "НЕ НАШЕ ОКНО: нажатие отменено" >&2; return 1; }; }
inp(){ ours && adb shell input "$@"; }
tap(){ inp tap $1 $2; sleep ${3:-0.8}; }                # tap x y [пауза]
hold(){ inp swipe $1 $2 $1 $2 700; sleep 0.8; }
back(){ inp keyevent 4; sleep 0.8; }
start(){ adb shell am start -n $PKG/$MAIN >/dev/null; sleep ${1:-2}; }
stop(){ adb shell am force-stop $PKG; }
shot(){ rm -f $P/$1.png; ours || return 1; adb shell screencap -p /sdcard/Download/mbprobe.png; adb pull /sdcard/Download/mbprobe.png $P/$1.png >/dev/null 2>&1; adb shell rm /sdcard/Download/mbprobe.png; }
sheet(){ local o=$1; shift; python - $P $o "$@" <<'P'
import sys
from PIL import Image
d,o,n=sys.argv[1],sys.argv[2],sys.argv[3:]
im=[Image.open(f'{d}/{i}.png').convert('RGB').resize((400,867)) for i in n]
w=Image.new('RGB',(400*min(5,len(n)),867*((len(n)+4)//5)))
for i,x in enumerate(im): w.paste(x,(400*(i%5),867*(i//5)))
w.save(f'{d}/{o}.png')
P
}                                                          # sheet итог a b c — снимки одной картинкой
rec(){ local n=$1 t=$2; shift 2; adb shell "screenrecord --time-limit $t --size 540x1170 /sdcard/Download/mb.mp4" & sleep 0.7; eval "$@"; wait $!
 adb pull /sdcard/Download/mb.mp4 $P/$n.mp4 >/dev/null 2>&1; adb shell rm /sdcard/Download/mb.mp4
 ffmpeg -y -v error -i $P/$n.mp4 -vf "select='gt(scene,0.001)',scale=190:-1,tile=10x3" -fps_mode vfr -frames:v 1 $P/$n.png; }   # rec имя секунды 'команды' — кадры анимации
install(){ local a="v*" u=; [ $PKG = com.lokal.browser ] || { a=probe; u="--user 0"; }; adb install -r $u "$(ls -t app/build/outputs/apk/debug/MyBrowser_$a.apk | head -1)" 2>&1 | tail -1; adb logcat -b crash -c; start; }
unprobe(){ adb uninstall com.lokal.browser.probe; }
crashes(){ adb logcat -b crash -d | tail -${1:-5}; }
data(){ adb shell run-as $PKG cat files/data/profiles/default/$1; echo; }
# Данные пользователя: перед проверками save_data, в конце restore_data.
save_data(){ stop; adb shell "run-as $PKG sh -c 'test -d files/check-backup && echo УЖЕ ЕСТЬ КОПИЯ: сначала restore_data || { cp -r files/data files/check-backup && echo копия сделана; }'"; }
restore_data(){ stop; adb shell "run-as $PKG sh -c 'test -s files/check-backup/profiles.json && rm -rf files/data && mv files/check-backup files/data && echo данные возвращены'"; }
# По надписям: page адрес — открыть страницу; ui — что на экране (x y надпись); press "Надпись" [пауза] — нажать. Содержимого страниц не видит.
page(){ adb shell am start -n $PKG/$MAIN -a android.intent.action.VIEW -d "'$1'" >/dev/null; sleep ${2:-3}; }
ui(){ ours && adb shell uiautomator dump /sdcard/Download/mbui.xml >/dev/null && adb shell cat /sdcard/Download/mbui.xml | python -c "
import sys,re
s=sys.stdin.buffer.read().decode('utf-8','replace')
for m in re.finditer(r'<node [^>]*>',s):
    n=m.group(0); t=re.search(r' text=\"([^\"]*)\"',n).group(1); d=re.search(r'content-desc=\"([^\"]*)\"',n).group(1); b=re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n).groups()
    if t or d: sys.stdout.buffer.write(('%d %d %s\n'%((int(b[0])+int(b[2]))//2,(int(b[1])+int(b[3]))//2,(t or d)[:90])).encode())
"; adb shell rm -f /sdcard/Download/mbui.xml; }
at(){ local all=$(ui); { grep -m1 -xE "[0-9]+ [0-9]+ $1" <<<"$all" || grep -m1 -F "$1" <<<"$all"; } | awk '{print $1,$2}'; }   # сначала точная надпись
press(){ local p=$(at "$1"); [ -n "$p" ] && tap $p ${2:-1} || echo "НЕТ: $1"; }
