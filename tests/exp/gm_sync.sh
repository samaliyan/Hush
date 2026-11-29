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

# Long run: delete three texts, then look after 5, 10 and 20 minutes, after a new text in the same
# conversation, after a new text in another conversation, and after a restart of the phone.
for n in 1 2 3; do send 3000555$n "Long run sale $n"; done; sleep 20
gm_shows "Long run sale 1" && log "shown before delete"
for n in 1 2 3; do ID=$(inbox | grep -F "Long run sale $n" | sed -n 's/.*_id=\([0-9]*\),.*/\1/p' | head -1); adb shell content delete --uri "content://sms/$ID"; done
log "deleted 3 rows"; adb shell input keyevent KEYCODE_HOME
check() { if gm_shows "Long run sale $1"; then log "$2: sale $1 still shown"; else log "$2: sale $1 GONE"; fi; adb shell input keyevent KEYCODE_HOME; }
sleep 300; check 1 "after 5 min"
sleep 300; check 1 "after 10 min"
send 30005551 "New text same conversation"; sleep 15; check 1 "after a new text in the same conversation"
send +989121234567 "Hello other conversation"; sleep 15; check 2 "after a new text elsewhere"
sleep 420; check 3 "after 20 min"
adb reboot; adb wait-for-device; for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 25
log "phone restarted"
check 3 "after a restart"
adb shell dumpsys package "$GM" | grep -m1 versionName | tee -a "$OUT/report.txt"
log done
