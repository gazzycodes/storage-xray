#!/usr/bin/env bash
# The real move, on an emulator: build 9 from its release with two months of history and a filled safe
# bin, the old app's last update over it, the hand-over, the new URUJ Labs app bringing it in, a binned
# file put back, the old app removed through Android's own prompt, and the clean-up after.
# Expects apks/build9.apk, apks/legacy.apk and apks/new.apk. Prints PASS or FAIL for every check.
set -u
OLD=com.uruj.storagexray
NEW=com.urujlabs.storagexray
ACT=com.uruj.storagexray.MainActivity
UI="python3 tools/e2e/ui.py"
W=/tmp/move; rm -rf $W; mkdir -p $W
adb wait-for-device
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
FAILS=0
ok() { echo "PASS: $*"; }
bad() { echo "FAIL: $*"; FAILS=$((FAILS + 1)); }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }
shot() {
  [ "$API" = "35" ] || return 0
  adb exec-out screencap -p > "$W/$1.png" || return 0
  python3 -c "from PIL import Image; i=Image.open('$W/$1.png'); i.resize((i.width*2//5, i.height*2//5)).save('$W/$1-s.png')" 2>/dev/null || cp "$W/$1.png" "$W/$1-s.png"
  echo "SHOT-BEGIN move-$1.png"; base64 -w 0 "$W/$1-s.png"; echo; echo "SHOT-END"
}
grant() {
  for c in "appops set $1 MANAGE_EXTERNAL_STORAGE allow" "appops set $1 GET_USAGE_STATS allow" "pm grant $1 android.permission.POST_NOTIFICATIONS" \
           "pm grant $1 android.permission.READ_EXTERNAL_STORAGE" "pm grant $1 android.permission.WRITE_EXTERNAL_STORAGE"; do
    adb shell $c >/dev/null 2>&1
  done
}
launch() { adb shell am start -W -n "$1/$ACT" ${2:+--es route $2} >/dev/null; }
prefs() { # pkg xml-file: write the settings file before the app first runs
  adb shell "run-as $1 mkdir -p shared_prefs"
  adb exec-in "run-as $1 sh -c 'cat > shared_prefs/xray.xml'" < "$2"
}
pull_db() { # pkg out-file: stop the app and copy its database, with the write-ahead log if there is one
  adb shell am force-stop "$1"; sleep 1
  rm -f "$2" "$2-wal" "$2-shm"
  local have; have=$(adb shell "run-as $1 ls databases" | tr -d '\r')
  for s in "" -wal -shm; do
    if echo "$have" | grep -qx "xray.db$s"; then adb exec-out "run-as $1 cat databases/xray.db$s" > "$2$s"; fi
  done
}
T="/sdcard/Download/Storage X-ray/storage-xray-transfer.sxr"

echo "== 1. Build 9 from its release, with history and a filled safe bin (Android $API)"
out=$(adb install -r apks/build9.apk 2>&1); echo "$out" | tail -1
grant $OLD
cat > $W/old.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="onboarded" value="true" />
    <string name="theme">GEEK</string>
    <int name="bin_keep_days" value="14" />
    <boolean name="weekly_digest" value="false" />
    <set name="lessons_read"><string>cache</string><string>refill</string></set>
</map>
XML
prefs $OLD $W/old.xml
launch $OLD
$UI wait "Storage X-ray" 30 >/dev/null
sleep 40   # its first scan and snapshot
pull_db $OLD $W/old.db
NOW=$(($(date +%s) * 1000))
python3 tools/e2e/seed_old.py $W/old.db $NOW > $W/binfiles.txt
adb shell "mkdir -p /sdcard/.StorageXrayBin /sdcard/Download/XrayMove"
while IFS=$'\t' read -r size path; do
  [ -n "$path" ] || continue
  adb shell "head -c $size /dev/urandom > \"$path\"" < /dev/null
done < $W/binfiles.txt
adb exec-in "run-as $OLD sh -c 'cat > databases/xray.db'" < $W/old.db
adb shell "run-as $OLD rm -f databases/xray.db-wal databases/xray.db-shm"
python3 tools/e2e/counts.py $W/old.db > $W/before.json
echo "before: $(cat $W/before.json | head -c 400)"
check "build 9 holds the seeded history" "python3 -c \"import json;d=json.load(open('$W/before.json'));exit(0 if d['snapshots']>=140 and d['_active_bin']==4 else 1)\""

echo "== 2. The old app's last update installs over build 9"
out=$(adb install -r apks/legacy.apk 2>&1); echo "$out" | tail -1
check "last update installs over build 9 (same signing key)" "echo \"\$out\" | grep -q Success"

echo "== 3. Hand-over in the old app"
launch $OLD
$UI wait "Start the move" 60 && shot 1-old-card
$UI tap "Start the move" 10
$UI wait "Save my data for the new app" 20 && shot 2-old-move
$UI tap "Save my data for the new app" 10
check "old app saved its data" "$UI wait 'Open the release page' 90"
shot 3-old-saved
$UI tap "Done" 10
check "old app shows it has moved" "$UI wait 'Your data has moved' 20"
shot 4-old-moved
check "transfer file is in Download" "adb shell ls \"'$T'\" >/dev/null 2>&1"
adb pull "$T" $W/move.sxr >/dev/null
( cd $W && rm -rf sxr && mkdir sxr && cd sxr && unzip -q ../move.sxr )
python3 tools/e2e/counts.py $W/sxr/xray.db > $W/file.json
python3 - "$W" <<'PY'
import json, sys
w = sys.argv[1]
b, f, m = (json.load(open(f"{w}/{n}")) for n in ("before.json", "file.json", "sxr/manifest.json"))
fails = 0
def chk(name, cond):
    global fails
    print(("PASS: " if cond else "FAIL: ") + name)
    fails += 0 if cond else 1
T = ["snapshots", "app_sizes", "folder_sizes", "apps", "events", "bin", "budgets", "rules", "photo_prints", "powerlog"]
chk("file lists the same counts it holds", all(m["counts"][t] == f[t] for t in T))
chk("file has every row build 9 had", all(f[t] >= b[t] for t in T))
chk("file has the same safe bin rows, paths and expiry dates", f["_bin_rows"] == b["_bin_rows"])
chk("file has the same rules and budgets", set(b["_rule_names"]) <= set(f["_rule_names"]) and f["_budgets"] == b["_budgets"])
open(f"{w}/check1", "w").write(str(fails))
PY
FAILS=$((FAILS + $(cat $W/check1)))
jobs=$(adb shell dumpsys jobscheduler 2>/dev/null | grep -c "$OLD/androidx.work" || true)
check "old app has no background work scheduled" "[ \"$jobs\" = 0 ]"

echo "== 4. The new URUJ Labs app brings it in"
out=$(adb install -r apks/new.apk 2>&1); echo "$out" | tail -1
grant $NEW
cat > $W/new.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="onboarded" value="true" />
</map>
XML
prefs $NEW $W/new.xml
launch $NEW
check "new app offers to bring the old data over" "$UI wait 'Bring it over' 90"
shot 5-new-card
$UI tap "Bring it over" 10
$UI wait "From the old app" 20 && shot 6-new-move
$UI tap "Bring it over" 10
$UI tap "Bring it in" 15
check "new app says everything came over" "$UI wait 'Everything came over' 120"
shot 7-new-done
pull_db $NEW $W/new.db
python3 tools/e2e/counts.py $W/new.db > $W/after.json
echo "after: $(cat $W/after.json | head -c 400)"
adb exec-out "run-as $NEW cat shared_prefs/xray.xml" > $W/new-prefs.xml
python3 - "$W" <<'PY'
import json, sys, re
w = sys.argv[1]
f, a = (json.load(open(f"{w}/{n}")) for n in ("file.json", "after.json"))
p = open(f"{w}/new-prefs.xml").read()
fails = 0
def chk(name, cond):
    global fails
    print(("PASS: " if cond else "FAIL: ") + name)
    fails += 0 if cond else 1
T = ["snapshots", "app_sizes", "folder_sizes", "apps", "events", "bin", "budgets", "rules", "photo_prints", "powerlog"]
for t in T: chk(f"new app has every {t} row ({a[t]} vs {f[t]} in the file)", a[t] >= f[t])
chk("safe bin rows, paths and expiry dates match exactly", a["_bin_rows"] == f["_bin_rows"])
chk("rules match (no duplicates of the preset rules)", a["_rule_names"] == f["_rule_names"])
chk("budgets match", a["_budgets"] == f["_budgets"])
chk("powerlog matches", a["powerlog"] == f["powerlog"])
chk("theme carried (Geek)", '<string name="theme">GEEK</string>' in p)
chk("safe bin days carried (14)", re.search(r'name="bin_keep_days" value="14"', p) is not None)
chk("weekly digest setting carried (off)", re.search(r'name="weekly_digest" value="false"', p) is not None)
chk("the move is recorded so it never runs twice", "imported_transfer_id" in p)
chk("Shizuku mode starts off in the new app", re.search(r'name="shizuku_mode" value="true"', p) is None)
open(f"{w}/check2", "w").write(str(fails))
PY
FAILS=$((FAILS + $(cat $W/check2)))

echo "== 5. Put a binned file back, in the new app"
launch $NEW bin
$UI wait "holiday.mp4" 30 && $UI tap "holiday.mp4" 5
$UI tap "Put back 1" 10
sleep 4
shot 8-new-bin
size=$(adb shell "stat -c %s /sdcard/Download/XrayMove/holiday.mp4 2>/dev/null" | tr -d '\r')
check "binned file is back in its folder, whole ($size bytes)" "[ \"$size\" = 300000 ]"

echo "== 6. Remove the old app through Android's prompt"
adb shell am force-stop $NEW
launch $NEW
if $UI wait "Remove the old app" 60; then
  shot 9-new-remove-card
  $UI tap "Remove the old app" 5
  sleep 2; shot 10-uninstall-prompt
  $UI tap "OK" 15 || $UI tap "Uninstall" 5 || true
  sleep 5
else
  bad "new app offers to remove the old app"
fi
gone=$(adb shell pm list packages $OLD | tr -d '\r')
if [ -n "$gone" ]; then echo "The prompt didn't go through here; removing with adb instead"; bad "old app removed through Android's prompt"; adb uninstall $OLD; else ok "old app removed through Android's prompt"; fi
for p in "9002__old-scan.pdf" "9003__WhatsApp Video 2026.mp4" "9004__screenshot_1.png"; do
  check "binned file survives removing the old app: $p" "adb shell ls \"'/sdcard/.StorageXrayBin/$p'\" >/dev/null 2>&1"
done

echo "== 7. After the move"
adb shell am force-stop $NEW
launch $NEW
sleep 8
check "the move's transfer file is removed once the old app is gone" "! adb shell ls \"'$T'\" >/dev/null 2>&1"
check "no more move cards" "$UI gone 'Remove the old app' 10"
shot 11-new-home
pull_db $NEW $W/final.db
python3 tools/e2e/counts.py $W/final.db > $W/final.json
check "nothing lost after removing the old app" "python3 -c \"import json;a=json.load(open('$W/after.json'));b=json.load(open('$W/final.json'));exit(0 if all(b[t]>=a[t] for t in ['snapshots','app_sizes','folder_sizes','rules','budgets','powerlog']) and b['_active_bin']==a['_active_bin']-1 else 1)\""

echo "== Result on Android $API: $FAILS failed"
adb logcat -d > move-logcat.txt || true
exit $FAILS
