# Checks on the phone over adb. From the project root, in Git Bash:  . tools/phone.sh
# Taps and screenshots only if our browser is on screen (system windows show personal files). Screenshots and recordings go to .cache/phone (not in git).
export MSYS_NO_PATHCONV=1
# A separate trial app without user data (gradlew assembleDebug -Pprobe): PKG=com.daemonic.myBrowser.probe . tools/phone.sh; after the checks, unprobe.
# -g and export: otherwise a name set before "." is forgotten as soon as the file has been read, and taps go to the user's app.
declare -g PKG=${PKG:-com.daemonic.myBrowser}; export PKG
MAIN=com.lokal.browser.MainActivity
P=.cache/phone; mkdir -p $P
# SDK: local.properties (Android Studio writes it), otherwise ANDROID_HOME.
SDK=$(sed -n 's/^sdk\.dir=//p' local.properties 2>/dev/null | tr -d '\r' | sed 's/\\\(.\)/\1/g' | tr '\\' '/'); SDK=${SDK:-${ANDROID_HOME//\\//}}
ADB="$SDK/platform-tools/adb"
# The phone is seen twice; USB drops out for a second, so Wi-Fi first (its name has a colon).
devs(){ "$ADB" devices | tr -d '\r' | awk '$2=="device"{print $1}'; }
[ -n "$ANDROID_SERIAL" ] || export ANDROID_SERIAL=$( { devs | grep :; devs; } | head -1)
[ -n "$ANDROID_SERIAL" ] || echo "NO PHONE" >&2
adb(){ "$ADB" "$@"; }
ours(){ [ -n "$PKG" ] && adb shell dumpsys window | grep mCurrentFocus | grep -qF "$PKG/" || { echo "NOT OUR WINDOW: tap cancelled" >&2; return 1; }; }
inp(){ ours && adb shell input "$@"; }
tap(){ inp tap $1 $2; sleep ${3:-0.8}; }                # tap x y [pause]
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
}                                                          # sheet result a b c: screenshots as one picture
rec(){ local n=$1 t=$2; shift 2; adb shell "screenrecord --time-limit $t --size 540x1170 /sdcard/Download/mb.mp4" & sleep 0.7; eval "$@"; wait $!
 adb pull /sdcard/Download/mb.mp4 $P/$n.mp4 >/dev/null 2>&1; adb shell rm /sdcard/Download/mb.mp4
 ffmpeg -y -v error -i $P/$n.mp4 -vf "select='gt(scene,0.001)',scale=190:-1,tile=10x3" -fps_mode vfr -frames:v 1 $P/$n.png; }   # rec name seconds 'commands': animation frames
install(){ local a="v*" u=; [ $PKG = com.daemonic.myBrowser ] || { a=probe; u="--user 0"; }; adb install -r $u "$(ls -t app/build/outputs/apk/debug/MyBrowser_$a.apk | head -1)" 2>&1 | tail -1; adb logcat -b crash -c; start; }
unprobe(){ adb uninstall com.daemonic.myBrowser.probe; }
crashes(){ adb logcat -b crash -d | tail -${1:-5}; }
data(){ adb shell run-as $PKG cat files/data/profiles/default/$1; echo; }
# User data: save_data before the checks, restore_data at the end.
save_data(){ stop; adb shell "run-as $PKG sh -c 'test -d files/check-backup && echo A COPY ALREADY EXISTS: restore_data first || { cp -r files/data files/check-backup && echo copy made; }'"; }
restore_data(){ stop; adb shell "run-as $PKG sh -c 'test -s files/check-backup/profiles.json && rm -rf files/data && mv files/check-backup files/data && echo data restored'"; }
# By labels: page address: open a page; ui: what is on screen (x y label); press "Label" [pause]: tap. Does not see page contents.
page(){ adb shell am start -n $PKG/$MAIN -a android.intent.action.VIEW -d "'$1'" >/dev/null; sleep ${2:-3}; }
ui(){ ours && adb shell uiautomator dump /sdcard/Download/mbui.xml >/dev/null && adb shell cat /sdcard/Download/mbui.xml | python -c "
import sys,re
s=sys.stdin.buffer.read().decode('utf-8','replace')
for m in re.finditer(r'<node [^>]*>',s):
    n=m.group(0); t=re.search(r' text=\"([^\"]*)\"',n).group(1); d=re.search(r'content-desc=\"([^\"]*)\"',n).group(1); b=re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n).groups()
    if t or d: sys.stdout.buffer.write(('%d %d %s\n'%((int(b[0])+int(b[2]))//2,(int(b[1])+int(b[3]))//2,(t or d)[:90])).encode())
"; adb shell rm -f /sdcard/Download/mbui.xml; }
at(){ local all=$(ui); { grep -m1 -xE "[0-9]+ [0-9]+ $1" <<<"$all" || grep -m1 -F "$1" <<<"$all"; } | awk '{print $1,$2}'; }   # the exact label first
press(){ local p=$(at "$1"); [ -n "$p" ] && tap $p ${2:-1} || echo "NOT FOUND: $1"; }
