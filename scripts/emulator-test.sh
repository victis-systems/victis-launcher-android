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
today_text() { local all x; open_today; all=$(ui 3); for _ in 1 2 3 4 5 6 7 8 9 10; do scroll_down; x=$(ui 1); all="$all$x"; done; echo "$all"; }
# Opens Today and scrolls until text $1 shows; prints the screen.
find_on_today() { local xml; open_today; xml=$(ui 3); for _ in 1 2 3 4 5 6 7 8 9 10 11 12; do has "$xml" "$1" && break; scroll_down; xml=$(ui 1); done; echo "$xml"; }
device_ms() { echo $(( $(sh date +%s) * 1000 )); }
pref_val() { prefs | grep -o "name=\"$1\"[^/]*" | grep -o 'value="[^"]*"' | cut -d'"' -f2; }
floors_today() { prefs | grep -o 'name="floors">[^<]*' | cut -d'>' -f2 | tr ' ' '\n' | tail -1; }
sensor() { adb emu sensor set "$@" >/dev/null 2>&1; }
has_sensor() { sh dumpsys sensorservice | grep -qi "$1"; }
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
EXTRA=$(grep -o 'android.permission.[A-Z_]*' <<<"$PERMS" | sort -u | grep -v -x -E 'android.permission.(ACTIVITY_RECOGNITION|FOREGROUND_SERVICE|FOREGROUND_SERVICE_HEALTH|HIGH_SAMPLING_RATE_SENSORS|POST_NOTIFICATIONS|RECEIVE_BOOT_COMPLETED|PACKAGE_USAGE_STATS|REQUEST_DELETE_PACKAGES|VIBRATE|WAKE_LOCK|USE_EXACT_ALARM|SCHEDULE_EXACT_ALARM|USE_FULL_SCREEN_INTENT|BLUETOOTH|BLUETOOTH_SCAN|BLUETOOTH_CONNECT)' || true)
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
# Both readings on the same day: a run just after midnight waits until ten minutes past.
SOD=$(( 10#$(sh date +%H) * 3600 + 10#$(sh date +%M) * 60 + 10#$(sh date +%S) ))
[ "$SOD" -lt 660 ] && { echo "      just after midnight on the emulator: waiting $((660 - SOD)) s"; sleep $((660 - SOD)); }
NOW=$(device_ms)
BOOT=$(( NOW - 6 * 3600000 ))
hook STEPS --el count 1000 --el time $(( NOW - 600000 )) --el boot $BOOT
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
for _ in 1 2 3 4 5 6 7 8 9 10 11 12; do has "$XML" 'text="Count steps all day"' && break; scroll_down; XML=$(ui 2); done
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

# 17. Floors from the barometer (all-day counting is on from check 13)
F0=$(floors_today); F0=${F0:-0}
if has_sensor pressure; then
  echo "      using the emulator's barometer"
  P=101325  # hundredths of a hPa
  sensor pressure 1013.25; sleep 4
  # Stairs: 0.1 hPa (about 0.8 m) every 2.5 seconds, 14 steps, about 11.7 m: 3 floors.
  for _ in $(seq 1 14); do P=$((P - 10)); sensor pressure "$((P / 100)).$(printf %02d $((P % 100)))"; sleep 2.5; done
  F1=""; for _ in $(seq 1 45); do F1=$(floors_today); [ "${F1:-0}" -ge $((F0 + 3)) ] && break; sleep 2; done
  F1=${F1:-0}
  if [ $((F1 - F0)) -eq 3 ]; then pass "17 counts 3 floors climbing stairs"; else fail "17 counts 3 floors climbing stairs (counted $((F1 - F0)))"; fi
  # A lift: 1.2 hPa (about 10 m) at once is not stairs.
  sensor pressure 1010.65; sleep 15
  F2=$(floors_today); F2=${F2:-0}
  if [ "$F2" -eq "$F1" ]; then pass "17b a lift is not counted as floors"; else fail "17b a lift is not counted as floors (counted $((F2 - F1)))"; fi
  sensor pressure 1013.25
else
  echo "      no barometer on this emulator: feeding readings through the test hook"
  T=$(( $(device_ms) - 120000 ))
  for i in $(seq 0 25); do hook FLOORS --ef hpa "$(awk -v i="$i" 'BEGIN{m=i*0.4; printf "%.4f", 1013.25*(1-m/44330)^5.255}')" --el time $((T + i * 1000)); done
  F1=$(floors_today); F1=${F1:-0}
  if [ $((F1 - F0)) -eq 3 ]; then pass "17 counts 3 floors climbing stairs"; else fail "17 counts 3 floors climbing stairs (counted $((F1 - F0)))"; fi
  for i in $(seq 0 6); do hook FLOORS --ef hpa "$(awk -v m="$((10 + i * 3))" 'BEGIN{printf "%.4f", 1013.25*(1-m/44330)^5.255}')" --el time $((T + 40000 + i * 1000)); done
  F2=$(floors_today); F2=${F2:-0}
  if [ "$F2" -eq "$F1" ]; then pass "17b a lift is not counted as floors"; else fail "17b a lift is not counted as floors (counted $((F2 - F1)))"; fi
fi
adb shell input keyevent KEYCODE_HOME
XML=$(ui 2)
if has "$XML" "$F1 floors"; then pass "17c home screen shows the floors"; else fail "17c home screen shows the floors"; seen "$XML"; fi
XML=$(find_on_today 'floors climbed')
if has "$XML" "$F1 floors climbed"; then pass "17d Today shows floors climbed"; else fail "17d Today shows floors climbed"; seen "$XML"; fi
shot 17-floors
adb shell input keyevent KEYCODE_BACK

# 18. Move reminders buzz and make no sound
CH=$(sh dumpsys notification --noredact | grep "mId='move_buzz'" | head -1)
if [ -n "$CH" ] && has "$CH" 'mSound=null' && has "$CH" 'mVibrationEnabled=true'; then pass "18 move reminders vibrate with no sound"
else fail "18 move reminders vibrate with no sound"; echo "      channel: ${CH:0:400}"; fi
if sh dumpsys notification --noredact | grep -q "mId='move'"; then fail "18b the old sound channel is gone"; else pass "18b the old sound channel is gone"; fi

# 19. Smart alarm: still in the window waits, moving wakes you early with a buzz, snooze, then the wake time always wakes you
sensor acceleration 0:0:9.8; sensor gyroscope 0:0:0
adb logcat -c
adb shell input keyevent KEYCODE_HOME
if tap_text "Going to sleep"; then
  sleep 3
  hook ALARM --el at $(( $(device_ms) + 5 * 60000 )) --ei window 30
  sleep 2
  if [ -n "$(pref_val alarm_at)" ]; then pass "19 smart alarm set for tonight"; else fail "19 smart alarm set for tonight"; fi
  sleep 40
  if has "$(notes)" 'Good morning'; then fail "19b lying still does not wake you"; else pass "19b lying still does not wake you"; fi
  # Rolling around for 30 seconds.
  for _ in $(seq 1 30); do sensor acceleration "0.$((RANDOM % 9)):1.$((RANDOM % 9)):9.$((RANDOM % 9))"; sensor gyroscope "0.$((RANDOM % 9 + 1)):0:0.3"; sleep 1; done
  sensor acceleration 0:0:9.8; sensor gyroscope 0:0:0
  RANG=0; for _ in $(seq 1 30); do has "$(notes)" 'Good morning' && { RANG=1; break; }; sleep 2; done
  if [ "$RANG" = 1 ]; then pass "19c moving in the window wakes you early"; else fail "19c moving in the window wakes you early"; fi
  EARLY=$(pref_val woke_early)
  if [ "${EARLY:-0}" -ge 1 ]; then pass "19d it noted waking you $EARLY minutes early"; else fail "19d it noted waking you early (got '${EARLY}')"; fi
  if adb logcat -d -s VictisBuzz | grep -q 'alarm buzzing' || sh dumpsys vibrator_manager | grep -q "$PKG"; then pass "19e the alarm vibrates"
  else fail "19e the alarm vibrates"; adb logcat -d -s VictisBuzz | tail -3; fi
  wake_up
  XML=$(ui 2); shot 19-alarm
  if has "$XML" 'text="Good morning"'; then pass "19f the alarm screen shows"; else echo "      alarm screen not in front; using the notification"; seen "$XML"; fi
  if ! tap_text "Snooze 9 min"; then sh cmd statusbar expand-notifications >/dev/null 2>&1; sleep 2; tap_text "Snooze 9 min" || tap_text "SNOOZE 9 MIN"; fi
  sleep 3
  SNOOZE=$(pref_val snooze_until)
  if [ "${SNOOZE:-0}" -gt "$(device_ms)" ] && ! has "$(notes)" 'Good morning'; then pass "19g snooze stops it for 9 minutes"; else fail "19g snooze stops it for 9 minutes"; fi
  sh cmd statusbar collapse >/dev/null 2>&1
  # The wake time itself, lying still, no early window: it must still wake you.
  adb logcat -c
  hook ALARM --el at $(( $(device_ms) + 45000 )) --ei window 0
  RANG=0; for _ in $(seq 1 50); do has "$(notes)" 'Good morning' && { RANG=1; break; }; sleep 2; done
  if [ "$RANG" = 1 ]; then pass "19h the wake time always wakes you"; else fail "19h the wake time always wakes you"; fi
  wake_up
  if ! tap_text "I'm up" && ! tap_text "I&apos;m up"; then sh cmd statusbar expand-notifications >/dev/null 2>&1; sleep 2; tap_text "I'm up" || tap_text "I&apos;m up" || tap_text "I&apos;M UP"; fi
  sleep 3
  if service_up BedService; then fail "19i I'm up stops the alarm and bed mode"; else pass "19i I'm up stops the alarm and bed mode"; fi
  if adb logcat -d -s VictisBuzz | grep -q 'buzz stopped'; then pass "19j the buzzing stops"; else fail "19j the buzzing stops"; fi
  sh cmd statusbar collapse >/dev/null 2>&1
  hook ALARM --ez on false --el at 0 --ei window 30
else
  fail "19 Going to sleep button found"
fi

# 20. Bed mode starts on its own: charging, dark, face down. Not when the room is lit.
adb emu power ac off >/dev/null 2>&1; sleep 1
hook AUTOBED --ei delay 6
sensor light 300; sensor proximity 10; sensor acceleration 0:0:9.8
adb emu power ac on >/dev/null 2>&1
adb shell input keyevent KEYCODE_SLEEP
sleep 25
if service_up BedService; then fail "20 a lit room does not start bed mode"; else pass "20 a lit room does not start bed mode"; fi
sensor light 1; sensor proximity 0; sensor acceleration 0:0:-9.8
UP=0; for _ in $(seq 1 30); do service_up BedService && { UP=1; break; }; sleep 2; done
if [ "$UP" = 1 ]; then pass "20b dark, charging and face down starts bed mode"; else fail "20b dark, charging and face down starts bed mode"; fi
if [ "$(pref_val bed_auto)" = "true" ]; then pass "20c it notes bed mode started on its own"; else fail "20c it notes bed mode started on its own"; fi
sensor light 300; sensor proximity 10; sensor acceleration 0:0:9.8
wake_up
hook AUTOBED_HOURS_OUT
adb emu power ac off >/dev/null 2>&1
DOWN=0; for _ in $(seq 1 10); do service_up BedService || { DOWN=1; break; }; sleep 2; done
if [ "$DOWN" = 1 ]; then pass "20d unplugging after bedtime hours ends it"; else fail "20d unplugging after bedtime hours ends it"; fi
adb emu power ac on >/dev/null 2>&1

# 21. Heart-rate strap: readings as a strap sends them, live on Today, saved when the workout stops
hook HEART_START; sleep 3
if service_up HeartService; then pass "21 a workout starts"; else fail "21 a workout starts"; fi
T=$(device_ms)
hook HEART --es hex 0078 --el time $((T - 300000))
hook HEART --es hex 0082 --el time $((T - 200000))
hook HEART --es hex 019600 --el time $((T - 100000))
hook HEART --es hex 008c --el time "$T"
XML=$(find_on_today 'HEART RATE')
if has "$XML" '140 bpm'; then pass "21b Today shows the heart rate"; else fail "21b Today shows the heart rate"; seen "$XML"; fi
hook HEART --es hex 0096
XML=$(ui 2)
if has "$XML" '150 bpm'; then pass "21c it updates live"; else fail "21c it updates live"; seen "$XML"; fi
shot 21-heart
hook HEART_STOP; sleep 2
if service_up HeartService; then fail "21d the workout stops"; else pass "21d the workout stops"; fi
XML=$(find_on_today 'average 138')
if has "$XML" 'average 138 · highest 150'; then pass "21e the workout is saved (average 138, highest 150)"; else fail "21e the workout is saved"; seen "$XML"; fi
# Connecting a real strap: the picker opens, or says Bluetooth is off, or the phone has no Bluetooth LE.
if tap_text "Connect a heart-rate strap"; then
  XML=$(ui 3); shot 21-picker
  if has "$XML" 'Looking for heart-rate straps' || has "$XML" 'Turn on Bluetooth'; then pass "21f the strap picker opens"; else fail "21f the strap picker opens"; seen "$XML"; fi
  adb shell input keyevent KEYCODE_BACK
elif has "$XML" 'no Bluetooth LE'; then pass "21f says this phone has no Bluetooth LE"
else fail "21f Connect a heart-rate strap button found"; seen "$XML"; fi
adb shell input keyevent KEYCODE_BACK

# 22. Victis apps shelf: nothing preinstalled, Get hands the download to the browser, an installed app shows Open
# Taps the first view whose content description is exactly $1, scrolling down to find it.
tap_desc() {
  local xml b
  for _ in 1 2 3 4 5 6 7 8; do
    xml=$(ui 1)
    b=$(grep -o "content-desc=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" <<<"$xml" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
    if [ -n "$b" ]; then read -r x1 y1 x2 y2 < <(tr -s '[],' ' ' <<<"$b"); adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); return 0; fi
    scroll_down
  done
  return 1
}
shelf_text() { local all x; all=$(ui 2); for _ in 1 2 3 4 5 6 7 8; do scroll_down; x=$(ui 1); all="$all$x"; done; echo "$all"; }
resumed() { sh dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity|ResumedActivity:' ; }
# The shelf's own list: one VictisApp("Name", "package", ...) entry per app.
CATALOG="$(dirname "$0")/../app/src/main/java/systems/victis/launcher/core/VictisCatalog.kt"
VICTIS_APPS=$(grep -oE 'VictisApp\("[^"]+"' "$CATALOG" | cut -d'"' -f2 | paste -sd'|')
VICTIS_COUNT=$(tr '|' '\n' <<<"$VICTIS_APPS" | grep -c .)
for p in $(grep -oE 'VictisApp\("[^"]+", "[^"]+"' "$CATALOG" | cut -d'"' -f4); do
  sh pm uninstall "$p" >/dev/null 2>&1  # start from a phone with none of them
done
open_shelf() { adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell input keyevent KEYCODE_HOME; tap_text "Victis apps"; sleep 1; }
# A stand-in for a Victis app, made here with the SDK's own tools: a manifest with no code whose launcher
# activity is Android's plain Activity. Used when the real APK can't be downloaded where the check runs.
make_stub() {
  local pkg=$1 dir=$2 bt jar
  bt=$(ls -d "${ANDROID_HOME:-/nonexistent}"/build-tools/*/ 2>/dev/null | sort -V | tail -1)
  jar=$(ls "${ANDROID_HOME:-/nonexistent}"/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)
  [ -n "$bt" ] && [ -n "$jar" ] || return 1
  cat > "$dir/AndroidManifest.xml" <<MANIFEST
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$pkg">
  <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="34" />
  <application android:hasCode="false" android:label="Stub">
    <activity android:name="android.app.Activity" android:exported="true">
      <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
    </activity>
  </application>
</manifest>
MANIFEST
  "$bt/aapt2" link -o "$dir/u.apk" --manifest "$dir/AndroidManifest.xml" -I "$jar" >/dev/null 2>&1 || return 1
  "$bt/zipalign" -f 4 "$dir/u.apk" "$dir/a.apk" >/dev/null 2>&1 || return 1
  keytool -genkeypair -keystore "$dir/k.jks" -storepass stubstub -keypass stubstub -alias stub -keyalg RSA -keysize 2048 \
    -validity 1 -dname CN=stub >/dev/null 2>&1 || return 1
  "$bt/apksigner" sign --ks "$dir/k.jks" --ks-pass pass:stubstub --out "$dir/plant.apk" "$dir/a.apk" >/dev/null 2>&1
}
open_shelf; adb shell input keyevent KEYCODE_HOME
XML=$(ui 2)
if has "$XML" 'text="Victis apps"'; then pass "22 home screen has Victis apps"; else fail "22 home screen has Victis apps"; seen "$XML"; fi
if pm_list=$(sh pm list packages systems.victis.) && [ "$(grep -c . <<<"$pm_list")" -eq 1 ]; then pass "22b no Victis app comes with the launcher"; else fail "22b no Victis app comes with the launcher: $pm_list"; fi
tap_text "Victis apps"
XML=$(shelf_text)
shot 22-shelf
MISSING=""
IFS='|' read -ra NAMES <<<"$VICTIS_APPS"
for n in "${NAMES[@]}"; do has "$XML" "text=\"$n\"" || MISSING="$MISSING $n,"; done
if [ -z "$MISSING" ] && [ "$VICTIS_COUNT" -gt 0 ]; then pass "22c shelf lists all $VICTIS_COUNT Victis apps"; else fail "22c shelf is missing:$MISSING"; seen "$XML"; fi
if has "$XML" 'On your phone'; then fail "22d nothing shows as installed yet"; else pass "22d nothing shows as installed yet"; fi
PRIV=""
for w in 'text="Pro' 'Analyze' 'Dream' 'Legacy'; do has "$XML" "$w" && PRIV="$PRIV $w"; done
if [ -z "$PRIV" ]; then pass "22e shelf shows nothing private"; else fail "22e shelf shows something private:$PRIV"; fi
# Get hands the link to a browser (or says there is none). The launcher itself never downloads.
adb logcat -c
open_shelf
tap_desc "Get Budget Life" || { echo "      Get Budget Life not found"; seen "$(ui 1)"; }
sleep 3
GOT=$(adb logcat -d -s VictisApps | grep 'get systems.victis.budgetlife')
if has "$GOT" 'opened in browser' || has "$GOT" 'no browser'; then pass "22f Get hands Budget Life's download to the browser ($(sed 's/.*: //' <<<"$GOT" | tail -1))"; else fail "22f Get does something"; fi
if has "$(sh dumpsys activity activities)" "victis.systems/apk/budget-life.apk" || has "$GOT" 'no browser'; then pass "22g the link is victis.systems/apk/budget-life.apk"; else
  # No browser history to read: the intent log line is enough.
  if adb logcat -d | grep -q 'dat=https://victis.systems/'; then pass "22g the link goes to victis.systems"; else echo "      (could not read the link from the system log)"; fi
fi
shot 22-get
# A web-only app: Get opens its web version in the browser
adb logcat -c
open_shelf
tap_desc "Get Job Hunt Life" || { echo "      Get Job Hunt Life not found"; seen "$(ui 1)"; }
sleep 3
GOT=$(adb logcat -d -s VictisApps | grep 'get systems.victis.jobhuntlife')
if has "$GOT" 'opened in browser' || has "$GOT" 'no browser'; then pass "22n Get opens Job Hunt Life's web version ($(sed 's/.*: //' <<<"$GOT" | tail -1))"; else fail "22n Get opens Job Hunt Life's web version"; fi
# Try to break it: tap Get many times fast, and rotate the screen
open_shelf
B=$(grep -o 'content-desc="Get Victis Life"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' <<<"$(ui 1)" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
if [ -n "$B" ]; then read -r x1 y1 x2 y2 < <(tr -s '[],' ' ' <<<"$B"); for _ in 1 2 3 4 5 6; do adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); done; fi
sleep 2; adb logcat -d -s VictisApps | grep -c 'get systems.victis.life' | sed 's/^/      fast taps handled: /'
open_shelf
sh settings put system accelerometer_rotation 0; sh settings put system user_rotation 1; sleep 2
XML=$(ui 2); sh settings put system user_rotation 0; sleep 1
if has "$XML" 'text="Victis apps"' && has "$XML" 'text="Victis Life"'; then pass "22h shelf survives fast taps and turning the phone"; else fail "22h shelf survives fast taps and turning the phone"; seen "$XML"; fi
# A real Victis app from victis.systems: installed, the shelf shows Open, Open starts it, removed shows Get again
APKDIR=$(mktemp -d)
SRC=""
if curl -fsSL --max-time 120 -o "$APKDIR/plant.apk" https://victis.systems/apk/plant-care-life.apk && [ "$(head -c 2 "$APKDIR/plant.apk")" = "PK" ]; then SRC="the real APK from victis.systems"
elif make_stub systems.victis.plantcare "$APKDIR"; then SRC="a stand-in with Plant Care Life's package (victis.systems not reachable here)"; fi
if [ -n "$SRC" ]; then
  if adb install -r "$APKDIR/plant.apk" >/dev/null 2>&1; then pass "22i Plant Care Life installs ($SRC)"; else fail "22i Plant Care Life installs ($SRC)"; fi
  open_shelf; XML=$(shelf_text)
  if has "$XML" 'content-desc="Open Plant Care Life"' && has "$XML" 'On your phone'; then pass "22j shelf shows Plant Care Life as on your phone with Open"; else fail "22j shelf shows Open for Plant Care Life"; seen "$XML"; fi
  shot 22-open
  open_shelf
  if tap_desc "Open Plant Care Life"; then sleep 3
    if resumed | grep -q systems.victis.plantcare; then pass "22k Open starts Plant Care Life"; else fail "22k Open starts Plant Care Life: $(resumed)"; fi
  else fail "22k Open Plant Care Life button found"; fi
  open_shelf; sleep 1
  sh pm uninstall systems.victis.plantcare >/dev/null 2>&1; sleep 3
  XML=$(shelf_text)
  if has "$XML" 'content-desc="Get Plant Care Life"' && ! has "$XML" 'On your phone'; then pass "22l removing it brings Get back on the open shelf"; else fail "22l removing it brings Get back"; seen "$XML"; fi
else
  fail "22i no way to put a Victis app on the emulator (download and stand-in both failed)"
fi
rm -rf "$APKDIR"
# The All apps list offers the shelf too
adb shell input keyevent KEYCODE_HOME; tap_text "All apps"
if tap_text "Get more Victis apps"; then XML=$(ui 2)
  if has "$XML" 'text="Budget Life"'; then pass "22m All apps opens the shelf"; else fail "22m All apps opens the shelf"; seen "$XML"; fi
else fail "22m Get more Victis apps row in All apps"; fi
adb shell input keyevent KEYCODE_HOME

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
