#!/usr/bin/env bash
# Full test on a running emulator: sends real texts with "adb emu sms send", checks in the phone's message
# store which ones Hush removed, drives every screen (screenshots + UI dumps in tests/ui/out) and fails if a
# step does not work, texts overlap, or the app crashed.
set -uo pipefail
API="${1:-0}"
cd "$(dirname "$0")"
OUT="$PWD/out"; rm -rf "$OUT"; mkdir -p "$OUT"
PKG=io.github.samaliyan.hush
APK=../../app/build/outputs/apk/release/app-release.apk
FAILS=0
log() { echo "[ui] $*" | tee -a "$OUT/report.txt"; }
fail() { log "FAIL: $*"; FAILS=$((FAILS+1)); }

dump() {
  timeout 30 adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; timeout 15 adb exec-out cat /sdcard/ui.xml > "$OUT/.ui.xml"
  if grep -q "t responding" "$OUT/.ui.xml" 2>/dev/null; then
    local w; w=$(python3 find_node.py "$OUT/.ui.xml" "Wait")
    [ -n "$w" ] && { echo "[ui] (closed a system 'not responding' dialog)" >> "$OUT/report.txt"; adb shell input tap $w; sleep 2; }
    timeout 30 adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; timeout 15 adb exec-out cat /sdcard/ui.xml > "$OUT/.ui.xml"
  fi
}
shot() {
  sleep "${2:-1.2}"
  adb exec-out screencap -p > "$OUT/$1.png"
  dump; cp "$OUT/.ui.xml" "$OUT/$1.xml"
  python3 check_layout.py "$OUT/$1.xml" "$PKG" >> "$OUT/report.txt" || fail "layout problem on $1"
  log "shot $1"
}
nfind() { dump; python3 find_node.py "$OUT/.ui.xml" "$1" "${2:-}"; }
tap() {
  local p; p=$(nfind "$1" "${2:-}")
  if [ -z "$p" ]; then fail "cannot find '$1'"; return 1; fi
  adb shell input tap $p; sleep 1; return 0
}
expect() { [ -n "$(nfind "$1" "${2:-}")" ] && log "ok: sees '$1'" || fail "expected '$1' on screen"; }
wait_for() {
  local t="${3:-15}"
  for i in $(seq 1 "$t"); do [ -n "$(nfind "$1" "${2:-}")" ] && { log "ok: sees '$1'"; return 0; }; sleep 1; done
  fail "expected '$1' within ${t}s"; return 1
}
back() { adb shell input keyevent KEYCODE_BACK; sleep 1; }
open_app() { adb shell am start -f 0x14000000 -n "$PKG/.MainActivity" > /dev/null; sleep 2.5; }
scroll_to() {
  for i in $(seq 1 12); do
    [ -n "$(nfind "$1" "${2:-}")" ] && return 0
    adb shell input swipe 540 1300 540 600 400; sleep 0.6
  done
  fail "could not scroll to '$1'"; return 1
}
scroll_top() { for i in 1 2 3 4; do adb shell input swipe 540 700 540 1800 200; done; sleep 0.5; }

# --- the phone's message store, read with full rights through adb
inbox() { adb shell content query --uri content://sms/inbox --projection address:body 2>/dev/null; }
send() { adb emu sms send "$1" "$2" > /dev/null; log "sent from $1: $2"; }
# in_inbox TEXT SECONDS → waits until the text is stored by the messaging app
in_inbox() {
  for i in $(seq 1 "${2:-20}"); do inbox | grep -qF -- "$1" && return 0; sleep 1; done; return 1
}
# gone TEXT SECONDS → waits until the text is no longer in the store
gone() {
  for i in $(seq 1 "${2:-20}"); do inbox | grep -qF -- "$1" || return 0; sleep 1; done; return 1
}
expect_removed() { gone "$1" "${2:-20}" && log "ok: removed '$1'" || fail "'$1' was not removed"; }
# expect_kept TEXT [SECONDS] → the text arrives (within SECONDS, default 15) and is still there 3 s later
expect_kept() {
  in_inbox "$1" "${2:-15}" || { fail "'$1' is missing (should be kept)"; return; }
  sleep 3
  inbox | grep -qF -- "$1" && log "ok: kept '$1'" || fail "'$1' was removed (should be kept)"
}

if [ "$API" -ne 35 ]; then
  set -e
  adb install -r "$APK"
  adb shell pm grant "$PKG" android.permission.READ_SMS
  adb shell pm grant "$PKG" android.permission.RECEIVE_SMS
  adb shell appops set "$PKG" WRITE_SMS allow
  open_app
  shot api29_home
  expect "Hush"
  scroll_to "Quarantine"
  tap "Quarantine"
  wait_for "Search, filter and select" "" 10
  shot api29_queue
  back
  scroll_top
  scroll_to "Dry run"
  tap "Dry run"
  expect "Start dry run"
  shot api29_dry_run
  back
  scroll_top
  scroll_to "Advanced controls"
  tap "Advanced controls"
  expect "Rule builder"
  tap "Rule builder"
  expect "Create rule"
  back
  tap "Removal delay"
  expect "Manual confirmation"
  back
  tap "Backup manager"
  expect "Search and filter"
  back
  tap "Health check"
  scroll_to "Check database"
  expect "Check database"
  tap "Check database"
  back
  scroll_to "Trends"
  tap "Trends"
  expect "Current / previous period"
  back
  scroll_to "Privacy and transfer"
  tap "Privacy and transfer"
  expect "App lock"
  scroll_to "Encrypted export"
  expect "Encrypted export"
  back
  scroll_to "Profiles and categories"
  tap "Profiles and categories"
  expect "Balanced"
  expect "Repeat ads only"
  back
  scroll_to "Recovery center"
  tap "Recovery center"
  expect "Check operations"
  back
  scroll_to "Campaigns"
  tap "Campaigns"
  expect "Campaigns"
  back
  scroll_to "Change history"
  tap "Change history"
  expect "Undo message removals"
  log "API $API smoke checks complete"
  exit "$FAILS"
fi
log "API $API"
adb install -r "$APK" || { echo "install failed"; exit 1; }
adb logcat -c
SMSAPP=$(adb shell cmd role get-role-holders android.app.role.SMS | tr -d '\r')
log "default messaging app: ${SMSAPP:-none}"
[ -n "$SMSAPP" ] || fail "the emulator has no default messaging app"
# the messaging app may show notifications (Android 13+ asks for it), so hiding them can be checked
adb shell pm grant "$SMSAPP" android.permission.POST_NOTIFICATIONS 2>/dev/null
# open the messaging app once, so it finishes its own first start
adb shell monkey -p "$SMSAPP" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 4
adb shell input keyevent KEYCODE_HOME

# 1. An advertising text that is on the phone before Hush is set up
send 20005555 "Old sale before setup"
# a fresh emulator's messaging app can be slow on its very first text: wait, and send once more if needed
if ! in_inbox "Old sale before setup" 40; then send 20005555 "Old sale before setup"; fi
in_inbox "Old sale before setup" 40 && log "ok: stored by the messaging app" || fail "the messaging app did not store the text"

# 2. First start: setup needed
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 3
shot 01_first_start
expect "Setup needed"
expect "Hush"
adb shell pm grant $PKG android.permission.RECEIVE_SMS
adb shell pm grant $PKG android.permission.READ_SMS
open_app
shot 02_sms_allowed
expect "Setup needed"            # removing is still missing
expect_kept "Old sale before setup"

# 3. Permission to remove: the screen notices the command by itself
tap "Permission to remove"
shot 03_setup_page
expect "Not given yet"
scroll_to "Send to computer"
shot 03b_setup_page_bottom 0.5
scroll_top
adb shell appops set $PKG WRITE_SMS allow
wait_for "Done" "" 10
shot 04_setup_done
back
shot 05_main_active
expect "Active"
# a text that was there before Hush could remove anything is left to the user
expect_kept "Old sale before setup"

# 4. Clean up old texts: shows it first, keeps the ticks when the phone is turned, asks, then removes
scroll_to "Clean up old texts"
tap "Clean up old texts"
wait_for "1 advertising text found" "" 20
shot 06_clean_up
ticked() { dump; grep -o '<node[^>]*class="android.widget.CheckBox"[^>]*>' "$OUT/.ui.xml" | grep -o ' checked="[a-z]*"' | head -1; }
tap "Select none"
[ "$(ticked)" = ' checked="false"' ] || fail "Select none did not untick"
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1; sleep 3
shot 06b_clean_up_turned
adb shell settings put system user_rotation 0; sleep 3
[ "$(ticked)" = ' checked="false"' ] && log "ok: the choice survives turning the phone" || fail "turning the phone ticked the text again"
tap "Select all"
tap "Remove 1 text"
shot 06c_clean_up_ask
expect "Remove 1 text?"
tap "Remove" "(?i)^remove$"
expect_removed "Old sale before setup" 15
wait_for "" "^Clean up: removed 1 text" 10
back

# 5. Texts arriving now
send 30001234 "Big sale today only"
send 10004455 "Your verification code is 48213"
send +989121234567 "Hi see you at 5"
send +989351112222 "حراج ویژه یلدا لغو11"
send 5000123 "Bank: bardasht: 1,000,000 Mande: 5,000,000"
expect_removed "Big sale today only" 25
expect_kept "Your verification code is 48213"
expect_kept "Hi see you at 5"
expect_kept "Bank: bardasht"
if inbox | grep -qF "یلدا لغو11"; then
  expect_removed "یلدا لغو11" 15
else
  # either removed already, or the emulator could not send a Persian text: tell them apart in the Removed list
  log "(Persian text not in the store; checked in Removed texts below)"
fi

# 5a. Service texts from the same lines stay, also with an unsubscribe code (it is required in them too)
send 30001234 "Your appointment is confirmed for Monday 10:30"
send 30001234 "Your login code is 55821 لغو11"
send 10004455 "نوبت شما نزد دکتر احمدی فردا ساعت 10 است لغو11"
expect_kept "Your appointment is confirmed"
expect_kept "login code is 55821"
expect_kept "نوبت شما نزد دکتر"

send 10001234 "سفارش شما با تخفیف و ارسال رایگان ثبت شد"
send 10001234 "وقت ویزیت: فردا ساعت ۱۰ لغو11"
expect_kept "سفارش شما با تخفیف و ارسال رایگان"
expect_kept "وقت ویزیت: فردا"

# 5b. A text delivered hours after it was sent (bulk lines do this), and a long multi-part Persian text
adb emu sms pdu "$(python3 make_pdu.py 30004444 "Delayed panel sale" 3)" > /dev/null; log "sent a text dated 3 hours ago"
expect_removed "Delayed panel sale" 30
send +989351112233 "تخفیف ویژه بلک فرایدی برای همه محصولات فروشگاه تا پایان هفته با ارسال رایگان به سراسر کشور لغو۱۱"
expect_removed "تخفیف ویژه بلک فرایدی" 30

# 5c. Activity screen explains what happened
open_app
scroll_to "Activity"
tap "Activity" "^Activity$"
shot 07b_activity
expect "Advertising from +989351112233"
expect "Found by: arrival of the text"
scroll_to "Kept a text from +989121234567"
scroll_to "Advertising from 30001234"
scroll_to "Clean up: removed 1 text"
dump; grep -qF "48213" "$OUT/.ui.xml" && fail "Activity shows a login code"
if [ -n "$(nfind "" "^Not removed yet")" ]; then fail "Activity shows a 'Not removed yet' entry"; fi
back

# 6. Removed texts: listed, and one is restored
open_app
scroll_to "Removed texts"
tap "Removed texts"
shot 08_removed
expect "Big sale today only"
expect "Old sale before setup"
[ -n "$(nfind "" "لغو11")" ] && log "ok: Persian advertising text removed and listed" || fail "Persian advertising text not in Removed texts"
rows() { inbox | grep -c "^Row: "; }
N1=$(rows)
tap "Restore"
shot 09_restore_dialog
expect "Restore this text?"
tap "Restore" "(?i)^restore$"
sleep 3
shot 10_after_restore
N2=$(rows)
[ "$N2" -eq $((N1 + 1)) ] && log "ok: restored text is back in the store ($N1 → $N2)" || fail "restored text is not in the store ($N1 → $N2)"
# a restored text is not removed again by the next pass
send +989121234567 "Second hello"
expect_kept "Second hello"
N3=$(rows)
[ "$N3" -eq $((N2 + 1)) ] && log "ok: restored text stays" || fail "restored text was removed again ($N2 → $N3)"
# the whole clean-up is put back with one button
tap "Restore all"
shot 10b_restore_all
tap "Restore" "(?i)^restore$"
in_inbox "Old sale before setup" 15 && log "ok: the clean-up was restored" || fail "the clean-up was not restored"
back

# 7. Rules: add a block word through the screen, and try a text
scroll_to "Rules"
tap "Rules"
shot 11_rules
tap "Add a number or name"
adb shell input text "BadSender"
adb shell input keyevent KEYCODE_ENTER; sleep 1
tap "Add a word"
adb shell input text "lottery"
adb shell input keyevent KEYCODE_ENTER; sleep 1
shot 12_rules_added
expect "lottery"
expect "BadSender"
scroll_to "Sender (number or name)"
tap "Sender (number or name)"
adb shell input text "30001234"
adb shell input keyevent KEYCODE_BACK; sleep 0.8      # closes the keyboard
tap "Text"
adb shell input text "sale"
adb shell input keyevent KEYCODE_BACK; sleep 0.5      # closes the keyboard
shot 13_rules_try
expect "Removed  ·  Advertising from a bulk line"
back
send +989121112233 "You won the lottery today"
expect_removed "You won the lottery today" 25

# 8. Notification access: the notification of a removed text is taken away
adb shell cmd notification allow_listener "$PKG/$PKG.NotifListener"
sleep 2
open_app
shot 14_main_all_done
# Force a posted notification before removal. Otherwise Google Messages can skip posting
# altogether if Hush deletes the row while the messaging app is still reading it.
adb shell appops set $PKG WRITE_SMS ignore
send 30007777 "Flash offer number two"
send +989121234567 "Real message check"
expect_kept "Flash offer number two"
adb shell dumpsys notification --noredact > "$OUT/before_removal.txt"
grep -qF "Flash offer number two" "$OUT/before_removal.txt" || fail "missing test notification before cleanup"
adb shell input keyevent HOME
adb shell appops set $PKG WRITE_SMS allow
open_app
expect_removed "Flash offer number two" 25
sleep 4
adb shell dumpsys notification --noredact > "$OUT/notifications.txt"
if adb logcat -d | grep -q "BugleNotifications: Notification posted"; then
  log "ok: the messaging app shows notifications"
  grep -qF "Flash offer number two" "$OUT/notifications.txt" && fail "notification of a removed text is still shown" || log "ok: notification of the removed text is gone"
  adb logcat -d -s Hush:I | grep -q "notification cancelled" && log "ok: Hush took the notification away itself" || fail "Hush did not cancel any notification"
  grep -qF "Real message check" "$OUT/notifications.txt" && log "ok: the real text's notification stays" || fail "the real text's notification is missing"
else
  log "(the messaging app shows no notifications on this emulator: notification removal not checked)"
fi

# 9. Settings: sound only for real texts (dialog), pause, dark mode
open_app
scroll_to "Sound only for real texts"
tap "Sound only for real texts"
shot 15_sound_dialog
expect "Open its settings" "(?i)^open its settings$"
tap "Later" "(?i)^later$"
send +989121234567 "Real message with Hush sound"
expect_kept "Real message with Hush sound"
scroll_to "Remove advertising texts"
tap "Remove advertising texts"
scroll_top
shot 16_paused
expect "Paused"
send 30008888 "Sale while paused"
expect_kept "Sale while paused" 20
scroll_to "Remove advertising texts"
tap "Remove advertising texts"
sleep 2
send +989121234567 "After the pause"
expect_kept "After the pause"
expect_kept "Sale while paused"         # what came during the pause is left to "Clean up"
scroll_top
adb shell cmd uimode night yes; sleep 2
open_app
shot 17_dark_main
adb shell cmd uimode night no

# 10. Restart of the app process: the store watcher works again after the app is updated
adb install -r "$APK" > /dev/null
sleep 3
send 30009999 "Sale after update"
expect_removed "Sale after update" 25

# 11. Without the permission to remove: the text stays, and Hush says that it stopped
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG WRITE_SMS ignore
send 30006666 "Sale without permission"
expect_kept "Sale without permission"
sleep 2
adb shell dumpsys notification --noredact > "$OUT/notifications2.txt"
grep -qF "Hush is not removing texts" "$OUT/notifications2.txt" && log "ok: Hush says that it stopped" || fail "no notification that Hush stopped"
grep -qF "Sale without permission" "$OUT/notifications2.txt" && log "ok: the text that stays keeps its notification" || log "(notification of the text not seen)"
adb shell appops set $PKG WRITE_SMS allow

# 11a. Version 1.8: explore changes without sending the sample or deleting old copies.
open_app; scroll_top
scroll_to "Detection lab"
tap "Detection lab"
N_BEFORE=$(rows)
tap "Sender (number or name)"
adb shell input text "30001234"; back
tap "Text"
adb shell input text "sale"; back
shot 18a_lab
expect "Removed  ·  Advertising from a bulk line"
expect "level comparison" "Gentle.*Kept"
tap "Clear sample"
expect "Text"
[ "$(rows)" = "$N_BEFORE" ] || fail "preview changed inbox"
back
scroll_top
scroll_to "Activity"
tap "Activity"
tap "Filter activity"
tap "Warnings and errors"
expect "Warnings and errors"
shot 18b_filtered
back
scroll_top
scroll_to "Pause temporarily"
tap "Pause temporarily"
tap "1 hour"
scroll_top
expect "Paused"
send 30002222 "Sale during timer"
expect_kept "Sale during timer"
scroll_to "Pause temporarily"
tap "Pause temporarily"
tap "Resume now" "(?i)^resume now$"
expect_kept "Sale during timer"
scroll_to "Detection sensitivity"
tap "Detection sensitivity"
tap "Gentle" "^Gentle"
expect "Gentle"
send 30003333 "Gentle sale sample"
expect_kept "Gentle sale sample"
tap "Detection sensitivity"
tap "Balanced" "^Balanced"
expect "Balanced"
scroll_to "Keep removed texts"
tap "Keep removed texts"
tap "14 days"
expect "14 days"
tap "Keep removed texts"
tap "7 days"
expect "Apply" "(?i)^apply$"
tap "Cancel" "(?i)^cancel$"
expect "14 days"
scroll_to "SIM protection"
tap "SIM protection"
wait_for "Unknown SIM" "" 10
shot 18c_sim
tap "Cancel" "(?i)^cancel$"

# 11b. A low-confidence offer stays until explicitly reviewed.
send 40005555 "Sample sale https://example.com/42"
expect_kept "Sample sale"
adb shell input keyevent HOME
open_app; scroll_top
scroll_to "Quarantine"
tap "Quarantine"
wait_for "Sample sale" "Sample sale" 10
shot 18d_review
tap "Keep this text"
expect_kept "Sample sale"
back
send 40006666 "Another sale https://example.com/52"
expect_kept "Another sale"
adb shell input keyevent HOME
open_app; scroll_top
scroll_to "Quarantine"
tap "Quarantine"
wait_for "Another sale" "Another sale" 10
tap "Remove this text"
tap "Remove" "(?i)^remove$"
expect_removed "Another sale" 15
expect_kept "Sample sale"
back
scroll_top
scroll_to "Personalize detection"
tap "Personalize detection"
shot 18e_personal
tap "Score thresholds"
expect "Use default scores"
tap "Cancel" "(?i)^cancel$"
scroll_to "Offline learning"
tap "Offline learning"
tap "Offline learning"
back
scroll_top
scroll_to "Statistics"
tap "Statistics"
expect "reviewed removal count" "Removed after review · [1-9]"
tap "Report period"
tap "30 days"
expect "30 days"
shot 18f_stats
back

# 11c. Dry-run decisions cannot remove real rows or replay them on exit.
open_app; scroll_top
scroll_to "Dry run"
tap "Dry run"
tap "Start dry run"
tap "24 hours"
send 30006789 "Dry run sale"
expect_kept "Dry run sale"
back
adb shell input keyevent HOME
open_app; scroll_top
scroll_to "Dry run"
tap "Dry run"
tap "Refresh"
wait_for "Dry run sale" "Dry run sale" 10
shot 18g_trial
tap "End dry run"
tap "Apply" "(?i)^apply$"
back
send 30006789 "New sale after trial"
expect_removed "New sale after trial" 25
expect_kept "Dry run sale"
send 30006789 "Your verification code is 48213. Sale today"
expect_kept "Your verification code is 48213. Sale today"
send 30006789 "بسته شما با تخفیف ارسال شد لغو11"
expect_kept "بسته شما با تخفیف ارسال شد"
scroll_top
scroll_to "Personalize detection"
tap "Personalize detection"
scroll_to "Manage learning"
tap "Manage learning"
shot 18h_learning
expect "Manage learning"
back; back
scroll_top
scroll_to "Quarantine"
tap "Quarantine"
wait_for "Search, filter and select" "" 10
tap "Search, filter and select"
expect "Highest score first"
back; back

# Mixed transactions must stay even when they end in an ad.
send 10001234 "کد دریافت کالا ۵۸۶۲ تخفیف ویژه لغو11"
expect_kept "کد دریافت کالا"
send 10001234 "Your code is AB12CD sale today unsubscribe"
expect_kept "Your code is AB12CD"
# 12. Persian screens, right to left
open_app; scroll_top
scroll_to "Language"
tap "Language"
shot 18_language
tap "فارسی"
sleep 2; scroll_top
shot 19_fa_main
expect "راه‌اندازی"
tap "اجازهٔ حذف"
shot 20_fa_setup
for i in 1 2 3 4; do adb shell input swipe 540 1800 540 500 300; done
shot 20b_fa_setup_bottom
back
send +989351112244 "حراج زمستانه لغو11"
sleep 6
scroll_to "پیامک‌های حذف‌شده"
tap "پیامک‌های حذف‌شده"
shot 21_fa_removed
back
scroll_to "قواعد"
tap "قواعد"
shot 22_fa_rules
back
scroll_to "فعالیت"
tap "فعالیت"
shot 23_fa_activity
back

# --- crashes
adb logcat -d > "$OUT/logcat.txt"
if grep -E "FATAL EXCEPTION|AndroidRuntime: Process: $PKG" "$OUT/logcat.txt" | grep -q .; then
  grep -A 30 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -80 | tee -a "$OUT/report.txt"
  fail "the app crashed"
fi
inbox > "$OUT/inbox_at_end.txt"
log "done: $FAILS failure(s)"
[ "$FAILS" -eq 0 ]
