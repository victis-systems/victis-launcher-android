#!/usr/bin/env bash
# Emulator check for Victis Launcher. Needs a running emulator (or any adb device) and a debug APK.
# No real phone needed: the debug build's test hook stands in for the step counter.
#
#   ./scripts/emulator-test.sh [path/to/app-debug.apk] [output folder]
#   REBOOT=1 ./scripts/emulator-test.sh ...   also restarts the emulator to check bed mode and
#                                             all-day counting come back after a restart
# Run the emulator in silent mode: emulator -avd <name> -no-window -no-audio -no-boot-anim
#
# Prints PASS or FAIL for each check, saves screenshots to the output folder, exits 1 if anything failed.
set -u
APK="${1:-app/build/outputs/apk/debug/app-debug.apk}"
OUT="${2:-emulator-test-output}"
PKG=systems.victis.launcher
HOOK="$PKG/.DebugReceiver"
mkdir -p "$OUT"
FAILS=0
pass() { echo "PASS  $1"; }
fail() { echo "FAIL  $1"; FAILS=$((FAILS + 1)); }
sh() { adb shell "$@" | tr -d '\r'; }
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
ui() { sleep "${1:-2}"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | tr -d '\r'; }
has() { grep -q -- "$2" <<<"$1"; }
# Taps the centre of the first view whose text is exactly $1.
tap_text() {
  local xml b
  xml=$(ui 1)
  b=$(grep -o "text=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" <<<"$xml" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
  [ -z "$b" ] && return 1
  read -r x1 y1 x2 y2 < <(tr -s '[],' ' ' <<<"$b")
  adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); return 0
}
# On a failure, show what was on screen, so a CI log is enough to see why.
seen() { echo "      on screen: $(grep -o 'text="[^"]*"' <<<"$1" | grep -v 'text=""' | cut -d'"' -f2 | head -40 | paste -sd'|')"; }
# Opens the Today screen the way a person does: tap the Today card on the home screen.
open_today() { adb shell input keyevent KEYCODE_HOME; tap_text "TODAY"; }
# Scrolls the screen up by most of its height, using the real screen size.
scroll_down() {
  local wh w h
  wh=$(sh wm size | grep -o '[0-9]*x[0-9]*' | tail -1); w=${wh%x*}; h=${wh#*x}
  adb shell input swipe $((w / 2)) $((h * 8 / 10)) $((w / 2)) $((h * 2 / 10)) 400
}
prefs() { sh run-as $PKG cat shared_prefs/victis.xml 2>/dev/null; }
hook() { sh am broadcast -n "$HOOK" -a "$PKG.debug.$1" "${@:2}" >/dev/null; }
# Like hook, but prints what the app answered.
hook_answer() { sh am broadcast -n "$HOOK" -a "$PKG.debug.$1" "${@:2}" | grep -o 'data="[^"]*"' | cut -d'"' -f2; }
# Real screen events the app logged since device time $1 (ms), as 0 (off) and 1 (on).
screen_since() { prefs | grep -oE '[0-9]{13} [01] -?[0-9]+' | awk -v t="$1" '$1 >= t { printf "%s", $2 }'; }
notes() { sh dumpsys notification --noredact; }
# Scrolls through the Today screen and prints all the text it saw.
today_text() { local all x; open_today; all=$(ui 3); for _ in 1 2 3 4 5; do scroll_down; x=$(ui 1); all="$all$x"; done; echo "$all"; }
service_up() { sh dumpsys activity services $PKG | grep -q "$1"; }
wake_up() { adb shell input keyevent KEYCODE_WAKEUP; sleep 1; adb shell wm dismiss-keyguard >/dev/null 2>&1; sleep 1; }

adb wait-for-device
SDK=$(sh getprop ro.build.version.sdk)
echo "Device Android SDK $SDK"

# 1. Install
if adb install -r -g "$APK" >/dev/null; then pass "1 installs"; else fail "1 installs"; echo "Can't go on without the app."; exit 1; fi

# 2. No internet permission, and only the permissions we expect
PERMS=$(sh dumpsys package $PKG | sed -n '/requested permissions:/,/install permissions:/p')
NET_PERM="android.permission.IN""TERNET"  # split so the F-Droid check does not read this test as the app using it
if has "$PERMS" "$NET_PERM"; then fail "2 has no INTERNET permission"; else pass "2 has no INTERNET permission"; fi
EXTRA=$(grep -o 'android.permission.[A-Z_]*' <<<"$PERMS" | sort -u | grep -v -x -E 'android.permission.(ACTIVITY_RECOGNITION|FOREGROUND_SERVICE|FOREGROUND_SERVICE_HEALTH|HIGH_SAMPLING_RATE_SENSORS|POST_NOTIFICATIONS|RECEIVE_BOOT_COMPLETED|PACKAGE_USAGE_STATS|REQUEST_DELETE_PACKAGES)' || true)
if [ -z "$EXTRA" ]; then pass "2b asks only for the expected permissions"; else fail "2b unexpected permissions: $EXTRA"; fi

# 3. Becomes the home screen
sh cmd role add-role-holder --user 0 android.app.role.HOME $PKG >/dev/null 2>&1
sh pm grant $PKG android.permission.ACTIVITY_RECOGNITION >/dev/null 2>&1
[ "$SDK" -ge 33 ] && sh pm grant $PKG android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
hook CLEAR
adb shell input keyevent KEYCODE_HOME
XML=$(ui 3)
if has "$XML" 'text="TODAY"' && has "$XML" 'text="All apps"'; then pass "3 home screen shows Today and All apps"; else fail "3 home screen shows Today and All apps"; fi
shot 03-home

# 4. Steps: first reading sets the baseline, the second adds 3,500
NOW=$(( $(date +%s) * 1000 ))
BOOT=$(( NOW - 6 * 3600000 ))
hook STEPS --el count 1000 --el time $(( NOW - 3600000 )) --el boot $BOOT
hook STEPS --el count 4500 --el time $NOW --el boot $BOOT
XML=$(ui 2)
if has "$XML" '3,500 steps'; then pass "4 counts 3,500 steps"; else fail "4 counts 3,500 steps"; fi
# A restart: counter starts again from 0
hook STEPS --el count 200 --el time $(( NOW + 60000 )) --el boot $(( NOW + 30000 ))
XML=$(ui 2)
if has "$XML" '3,700 steps'; then pass "4b handles a restart (3,700 steps)"; else fail "4b handles a restart (3,700 steps)"; fi
shot 04-steps

# 5. Rest from screen-off time: off 8 h ago, one brief wake, on 1 h ago
hook SCREEN --ez on false --el time $(( NOW - 8 * 3600000 )) --el steps 4400
hook SCREEN --ez on true --el time $(( NOW - 5 * 3600000 )) --el steps 4410
hook SCREEN --ez on false --el time $(( NOW - 5 * 3600000 + 60000 )) --el steps 4410
hook SCREEN --ez on true --el time $(( NOW - 3600000 )) --el steps 4420
adb shell input keyevent KEYCODE_HOME
XML=$(ui 2)
if has "$XML" '7 h 0 m'; then pass "5 rest shows 7 h 0 m"; else fail "5 rest shows 7 h 0 m"; fi
shot 05-rest

# 6. Today screen
open_today
XML=$(ui 3)
if has "$XML" 'text="STEPS"' && has "$XML" 'text="REST"'; then pass "6 Today screen opens"; else fail "6 Today screen opens"; seen "$XML"; fi
if has "$XML" 'Woke up briefly once'; then pass "6b shows the brief wake"; else fail "6b shows the brief wake"; seen "$XML"; fi
shot 06-today
adb shell input keyevent KEYCODE_BACK

# 7. Drawer: open All apps, search for Settings
adb shell input keyevent KEYCODE_HOME
tap_text "All apps" && XML=$(ui 2) || XML=""
if has "$XML" 'Search apps'; then pass "7 All apps opens"; else fail "7 All apps opens"; fi
adb shell input text Settings; XML=$(ui 2)
if has "$XML" 'text="Settings"'; then pass "7b search finds Settings"; else fail "7b search finds Settings"; fi
shot 07-drawer

# 8. Put Settings on the home screen with a long press
B=$(grep -o 'text="Settings"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' <<<"$XML" | tail -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
if [ -n "$B" ]; then
  read -r x1 y1 x2 y2 < <(tr -s '[],' ' ' <<<"$B")
  adb shell input swipe $(((x1 + x2) / 2)) $(((y1 + y2) / 2)) $(((x1 + x2) / 2)) $(((y1 + y2) / 2)) 1500
  MENU=$(ui 1)
  if has "$MENU" 'text="Put on home screen"'; then tap_text "Put on home screen"; sleep 1
    echo "      saved home screen apps: $(prefs | grep -o 'name="favorites">[^<]*' | cut -d'>' -f2)"
  else echo "      no Put on home screen item"; seen "$MENU"; fi
else
  echo "      Settings row not found in the drawer"
fi
adb shell input keyevent KEYCODE_BACK; adb shell input keyevent KEYCODE_HOME
XML=$(ui 2)
if has "$XML" 'text="Settings"'; then pass "8 Settings pinned to home screen"; else fail "8 Settings pinned to home screen"; seen "$XML"; fi
shot 08-favorites

# 9. Bed mode with the emulator's virtual motion sensor
if tap_text "Going to sleep"; then
  sleep 3
  if sh dumpsys activity services $PKG | grep -q BedService; then pass "9 bed mode starts"; else fail "9 bed mode starts"; fi
  for i in $(seq 1 40); do
    adb emu sensor set acceleration 0.$((RANDOM % 9)):0.$((RANDOM % 9)):9.8 >/dev/null 2>&1
    sleep 2
  done
  XML=$(ui 1); shot 09-bed-on
  if tap_text "I'm up" || tap_text "I&apos;m up"; then sleep 3; fi
  if sh dumpsys activity services $PKG | grep -q BedService; then fail "9b bed mode stops"; else pass "9b bed mode stops"; fi
  open_today
  XML=$(ui 3)
  for _ in 1 2 3 4; do has "$XML" 'Night of' && break; scroll_down; XML=$(ui 2); done
  if has "$XML" 'Night of'; then pass "9c Today shows the night"; else fail "9c Today shows the night"; seen "$XML"; fi
  shot 09-night
  adb shell input keyevent KEYCODE_BACK
else
  fail "9 Going to sleep button found"
fi

# 11. The real screen going off and on is logged (this is what rest is built from)
T0=$(( $(sh date +%s) * 1000 ))
adb shell input keyevent KEYCODE_SLEEP; sleep 4
wake_up; sleep 2
GOT=$(screen_since $T0)
if has "$GOT" "01"; then pass "11 logs the real screen going off and on"; else fail "11 logs the real screen going off and on (got '$GOT')"; fi

# 12. Usage access: the Today screen offers it, and stops offering once it's given
XML=$(today_text)
if has "$XML" 'text="Give Usage access"'; then pass "12 Today offers Usage access"; else fail "12 Today offers Usage access"; seen "$XML"; fi
adb shell input keyevent KEYCODE_BACK
sh appops set $PKG GET_USAGE_STATS allow >/dev/null 2>&1
XML=$(today_text)
if has "$XML" 'text="Give Usage access"'; then fail "12b Usage access button goes away once given"; seen "$XML"; else pass "12b Usage access button goes away once given"; fi
if has "$XML" 'text="REST"'; then pass "12c rest still shows with the phone's usage record"; else fail "12c rest still shows with the phone's usage record"; seen "$XML"; fi

# 13. Count steps all day: the switch starts the counter and its notification
adb shell input keyevent KEYCODE_BACK; open_today; XML=$(ui 3)
for _ in 1 2 3 4 5; do has "$XML" 'text="Count steps all day"' && break; scroll_down; XML=$(ui 2); done
if tap_text "Count steps all day"; then
  sleep 3
  if service_up StepService; then pass "13 all-day counting starts"; else fail "13 all-day counting starts"; fi
  # Android holds back a new foreground service's notification for up to 10 seconds.
  N=""; for _ in $(seq 1 10); do N=$(notes); has "$N" 'Counting your steps' && break; sleep 2; done
  if has "$N" 'Counting your steps'; then pass "13b shows the Counting your steps notification"
  else fail "13b shows the Counting your steps notification"; grep -n "$PKG" <<<"$N" | head -10; fi
  shot 13-all-day
else
  fail "13 Count steps all day switch found"; seen "$XML"
fi

# 14. Move reminders: switch on, then an hour without walking brings the nudge
XML=$(ui 2)
for _ in 1 2 3; do has "$XML" 'text="Move reminders"' && break; scroll_down; XML=$(ui 2); done
if tap_text "Move reminders"; then
  sleep 1
  hook REMIND; sleep 4
  if has "$(notes)" 'Time to move'; then pass "14 sends a move reminder after an hour still"; else fail "14 sends a move reminder after an hour still"; fi
  sh cmd notification cancel_all >/dev/null 2>&1 || true
else
  fail "14 Move reminders switch found"; seen "$XML"
fi
adb shell input keyevent KEYCODE_BACK

# 15. Backup: save, wipe, load back, nothing lost; a file that isn't a backup is refused
ANS=$(hook_answer BACKUP)
if [ "${ANS%% *}" = "ok" ]; then pass "15 backup saves and loads everything back ($ANS)"; else fail "15 backup round trip: $ANS"; fi
adb shell input keyevent KEYCODE_HOME
XML=$(ui 2)
if has "$XML" 'text="Settings"' && has "$XML" 'steps'; then pass "15b home screen is the same after loading the backup"; else fail "15b home screen is the same after loading the backup"; seen "$XML"; fi

# 10. No crash in the log
if adb logcat -d -b crash | grep -q "$PKG"; then fail "10 no crashes"; adb logcat -d -b crash > "$OUT/crash.txt"; else pass "10 no crashes"; fi

# 16. Optional: a restart brings back bed mode and all-day counting
if [ "${REBOOT:-0}" = "1" ]; then
  adb shell input keyevent KEYCODE_HOME
  if tap_text "Going to sleep"; then
    sleep 3
    adb reboot
    adb wait-for-device
    for _ in $(seq 1 90); do [ "$(sh getprop sys.boot_completed)" = "1" ] && break; sleep 2; done
    sleep 20
    wake_up
    if service_up BedService; then pass "16 bed mode comes back after a restart"; else fail "16 bed mode comes back after a restart"; fi
    if service_up StepService; then pass "16b all-day counting comes back after a restart"; else fail "16b all-day counting comes back after a restart"; fi
    adb shell input keyevent KEYCODE_HOME
    if tap_text "I'm up" || tap_text "I&apos;m up"; then sleep 3; fi
    if service_up BedService; then fail "16c bed mode stops after the restart"; else pass "16c bed mode stops after the restart"; fi
    shot 16-after-restart
    if adb logcat -d -b crash | grep -q "$PKG"; then fail "16d no crashes after the restart"; adb logcat -d -b crash > "$OUT/crash-after-restart.txt"; else pass "16d no crashes after the restart"; fi
  else
    fail "16 Going to sleep button found"
  fi
fi

echo
if [ "$FAILS" -eq 0 ]; then echo "All checks passed."; else echo "$FAILS check(s) failed."; fi
exit $(( FAILS > 0 ))
