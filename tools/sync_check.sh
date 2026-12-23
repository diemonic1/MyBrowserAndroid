# Проверка синхронизации на телефоне без настоящего облака (docs/agents/SYNC.md). Из корня, после testDebugUnitTest:  . tools/sync_check.sh
# s3_up — хранилище и второе «устройство» на этом компьютере; peer команда — что делает второе устройство (SyncPeer.kt); s3 _ls|_log|_mode?… ; s3_down.
. tools/phone.sh
S=.cache/s3; mkdir -p $S
# Выдуманные ключи, новые для каждой проверки. Ничего общего с настоящими.
s3_conf(){ python -c "
import secrets
print('endpoint=http://127.0.0.1:9100\nregion=test-1\nbucket=check\nfolder=mybrowser-test\nkey=fake'+secrets.token_hex(4)+'\nsecret='+secrets.token_hex(12)+'\npassword=probe'+secrets.token_hex(4))" > $S/conf; }
conf(){ sed -n "s/^$1=//p" $S/conf | tr -d '\r'; }
s3_up(){ [ -s $S/conf ] || s3_conf
 python tools/fake_s3.py $S/conf 9100 > $S/s3.log 2>&1 &
 peer_up; adb reverse tcp:9100 tcp:9100; }
peer_up(){ local k=app/build/tmp/kotlin-classes m=.cache/gradle/caches/modules-2/files-2.1
 local cp="$k/debugUnitTest;$k/debug;$(ls $m/org.jetbrains.kotlin/kotlin-stdlib/2.1.21/*/*21.jar);$(ls $m/org.json/json/*/*/*[0-9].jar | head -1)"
 "$UNITY/OpenJDK/bin/java.exe" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Djava.io.tmpdir=.cache/tmp -Duser.home=.cache/home -cp "$cp" com.lokal.browser.sync.SyncPeer $S/conf $1 > $S/peer.log 2>&1 &
 for i in $(seq 20); do grep -q ready $S/peer.log && break; sleep 0.5; done; cat $S/peer.log; }
peer(){ exec 3<>/dev/tcp/127.0.0.1/9101; echo "$*" >&3; cat <&3; exec 3>&-; }
s3(){ curl -s "http://127.0.0.1:9100/$1"; }
s3_down(){ peer exit; s3 _exit; adb reverse --remove tcp:9100; rm -f $S/conf; }
# put файл путь — положить файл из .cache/s3 в данные приложения (после save_data и stop).
put () 
{ 
    adb shell "run-as $PKG sh -c 'cat > files/data/$2'" < $S/$1
}
# type_in текст — в поле с курсором вместо того, что там было; потом «Далее».
type_in(){ inp keycombination 113 29; inp keyevent 67; [ -z "$1" ] || inp text "$1"; inp keyevent 61; sleep 0.4; }
# На экране «Синхронизация» (отключена): заполнить поля выдуманными данными.
fill(){ tap 540 479 1; for k in endpoint region '' bucket folder key secret; do type_in "$([ -n "$k" ] && conf $k)"; done; type_in Probe; type_in "${1:-$(conf password)}"; }
down(){ inp swipe 540 1900 540 500 200; sleep 0.8; }
up(){ inp swipe 540 500 540 1900 200; sleep 0.8; }
