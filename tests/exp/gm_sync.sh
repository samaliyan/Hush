#!/usr/bin/env bash
# Experiment: when a text is deleted from the phone's message store AFTER Google Messages has shown it,
# how long until Google Messages stops showing it, and what makes it notice sooner?
set -uo pipefail
cd "$(dirname "$0")"
OUT="$PWD/out"; rm -rf "$OUT"; mkdir -p "$OUT"
log() { echo "[exp $(date +%T)] $*" | tee -a "$OUT/report.txt"; }
GM=$(adb shell cmd role get-role-holders android.app.role.SMS | tr -d '\r'); log "sms app: $GM"
adb shell pm grant "$GM" android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell monkey -p "$GM" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6
# get past the app's first-start screens
for i in $(seq 1 15); do
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > "$OUT/first_$i.xml"
  P=""
  for t in "Use Messages without an account" "No thanks" "Not now" "Skip" "Got it" "Allow" "OK" "Continue"; do
    P=$(python3 ../ui/find_node.py "$OUT/first_$i.xml" "$t"); [ -n "$P" ] && { log "first start: tapped '$t'"; break; }
  done
  if [ -z "$P" ]; then
    grep -q "Start chat" "$OUT/first_$i.xml" && { log "first start: conversation list reached"; break; }
    sleep 3; continue
  fi
  adb shell input tap $P; sleep 3
done
adb exec-out screencap -p > "$OUT/after_first_start.png"
inbox() { adb shell content query --uri content://sms/inbox --projection _id:thread_id:address:body 2>/dev/null; }
gm_shows() {   # $1 = text; opens the conversation list and looks for it
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$(adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$GM" | tail -1 | tr -d '\r')" >/dev/null 2>&1
  sleep 2
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > "$OUT/.u.xml"
  grep -qF "$1" "$OUT/.u.xml"
}
watch() {   # $1 text, $2 label, $3 seconds
  for i in $(seq 0 15 "$3"); do
    if gm_shows "$1"; then log "$2: still shown after ${i}s"; else log "$2: GONE after ${i}s"; return 0; fi
    adb shell input keyevent KEYCODE_HOME; sleep 13
  done; return 1
}
tid_of() { inbox | grep -F "$1" | sed -n 's/.*thread_id=\([0-9]*\).*/\1/p' | head -1; }
send() { adb emu sms send "$1" "$2" >/dev/null; for i in $(seq 1 40); do inbox | grep -qF "$2" && return 0; sleep 1; done; log "NOT STORED: $2"; }

# A: plain row delete, after the app has shown the text
send 30001111 "Alpha sale text"; sleep 20
gm_shows "Alpha sale text" && log "A: shown before delete" || log "A: NOT shown before delete (dump problem?)"
cp "$OUT/.u.xml" "$OUT/A_before.xml"
ID=$(inbox | grep -F "Alpha sale text" | sed -n 's/.*_id=\([0-9]*\),.*/\1/p' | head -1)
adb shell content delete --uri "content://sms/$ID"; log "A: deleted row $ID"
watch "Alpha sale text" "A row delete" 180 || {
  adb shell am force-stop "$GM"; log "A: force-stopped the app"
  watch "Alpha sale text" "A after force-stop" 60
}

# B: delete the whole conversation (thread) instead
send 30002222 "Bravo sale text"; sleep 20
gm_shows "Bravo sale text" && log "B: shown before delete"
T=$(tid_of "Bravo sale text"); adb shell content delete --uri "content://sms/conversations/$T"; log "B: deleted thread $T"
watch "Bravo sale text" "B thread delete" 120

# C: row delete, then delete the (now empty) thread from mms-sms
send 30003333 "Charlie sale text"; sleep 20
gm_shows "Charlie sale text" && log "C: shown before delete"
T=$(tid_of "Charlie sale text"); ID=$(inbox | grep -F "Charlie sale text" | sed -n 's/.*_id=\([0-9]*\),.*/\1/p' | head -1)
adb shell content delete --uri "content://sms/$ID"
adb shell content delete --uri "content://mms-sms/conversations/$T"; log "C: deleted row $ID and thread $T"
watch "Charlie sale text" "C row+thread delete" 120

# D: row delete within 1 s of arrival (what Hush does when it is quick)
adb emu sms send 30004444 "Delta sale text" >/dev/null
for i in $(seq 1 30); do ID=$(inbox | grep -F "Delta sale text" | sed -n 's/.*_id=\([0-9]*\),.*/\1/p' | head -1); [ -n "$ID" ] && break; sleep 0.3; done
adb shell content delete --uri "content://sms/$ID"; log "D: deleted row $ID right after it was stored"
sleep 10; watch "Delta sale text" "D quick delete" 60
adb shell dumpsys package "$GM" | grep -m1 versionName | tee -a "$OUT/report.txt"
log done
