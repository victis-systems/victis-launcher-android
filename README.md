# Victis Launcher

A free Android home screen with Victis built in: it counts your steps, works out your rest, and has a bed mode, all from the phone's own sensors. No separate apps, no watch, no account. The internet permission is optional and is only ever used to send a bug report you write. Nothing else in the app goes online, and your data stays on your phone.

Made for F-Droid.

## What it does

- **Home screen:** clock, date, your chosen apps, an All apps list with search (swipe up), long-press menu (put on home screen, move up, app info, uninstall). Work profile apps included.
- **Steps:** reads the phone's hardware step counter when you come back to the home screen and when the screen turns on or off. Daily goal, distance, last 7 days. Handles restarts and midnight.
- **All-day counting (optional):** a small foreground service lets the sensor batch steps every 5 minutes, which adds brisk walking minutes and move reminders.
- **Rest:** the longest screen-off stretch of 3 hours or more in the last day. Brief wakes under 3 minutes are joined. A stretch with more than 150 steps an hour is the phone in a pocket, not rest. Not tied to night. The person can fix the times.
- **Bed mode:** the accelerometer at 5 readings a second, batched each minute; each minute is still, light or restless. Shows when you settled and restless spells. It doesn't claim sleep stages.
- **Backups:** a plain text file saved and loaded through the system file picker.
- **Report a bug:** a button at the bottom of the Today screen (Your data) opens the Victis Report a bug screen (`systems.victis.reportbug.BugReport`). Report a bug sends your words, the app version and the Android version to the Victis bug intake (bugs.victis.systems), only when you tap Send. With no connection the report waits and sends itself later.

## Permissions and why

| Permission | Why |
| --- | --- |
| `ACTIVITY_RECOGNITION` (Physical activity) | Read the step counter. Asked for, never required. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_HEALTH` | All-day counting and bed mode run as visible health services. |
| `HIGH_SAMPLING_RATE_SENSORS` | Granted at install. Lets bed mode run as a health service even if steps are off. It still reads only 5 times a second. |
| `POST_NOTIFICATIONS` | The notifications those services must show, and move reminders. |
| `RECEIVE_BOOT_COMPLETED` | Take a step reading after a restart and resume bed mode. |
| `PACKAGE_USAGE_STATS` (Usage access) | Optional. Lets the rest estimate see screen on/off from before a restart. Off unless you turn it on in Settings. |
| `REQUEST_DELETE_PACKAGES` | The Uninstall item in the long-press menu. |
| `INTERNET` | Optional. Only ever used to send a bug report you write (Report a bug). |
| `ACCESS_NETWORK_STATE` | Report a bug: lets Android send a waiting report once there is a connection. |

`INTERNET` only for Report a bug; nothing else goes online. No Google libraries or services. No AndroidX. No trackers.

## Building

```
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # step, rest, bed mode and reminder logic
```

Kotlin, framework APIs only, minSdk 29, targetSdk 35.

## Testing on an emulator

Emulators have no step counter, so the debug build has a test hook (only `adb` can reach it, and release builds don't have it). With an emulator running:

```
./scripts/emulator-test.sh app/build/outputs/apk/debug/app-debug.apk
```

It installs the app, makes it the home screen, feeds in steps and screen events, and checks the home and Today screens, the drawer, pinning an app, bed mode with the emulator's virtual motion sensor, the real screen going off and on, Usage access, all-day counting and its notification, a move reminder, a backup saved and loaded back, that it asks only for the expected permissions (the internet permission only for Report a bug), and that nothing crashed. With `REBOOT=1` it also restarts the emulator to check that bed mode and all-day counting come back. Run the emulator in silent mode (`emulator -avd <name> -no-window -no-audio -no-boot-anim`). Screenshots go to `emulator-test-output/`.

Setting up a real phone: see [SETUP.md](SETUP.md).
