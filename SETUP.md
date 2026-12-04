# Setting up Victis Launcher on a phone

Keep this file current whenever a setting, permission or screen changes.

These steps are for a real phone, once the app is built and tested on the emulator. They work on GrapheneOS and on stock Android 10 or newer.

## 1. Install

- **From F-Droid (once it's listed):** open F-Droid, search for Victis Launcher, tap Install.
- **Before that, from an APK:** copy `app-debug.apk` (or a signed release APK) to the phone, open it in Files, and allow "Install unknown apps" for Files when asked.

## 2. Make it your home screen

- Press Home. Android asks which home app to use: pick Victis Launcher and tap Always.
- Or open Victis Launcher and tap **Make it my home screen** on the card at the top.
- Or Settings > Apps > Default apps > Home app > Victis Launcher.

## 3. Count steps

- Tap **Count my steps** on the home screen card, then Allow for Physical activity.
- To change it later: Settings > Apps > Victis Launcher > Permissions > Physical activity.

## 4. GrapheneOS only: Sensors

GrapheneOS can turn off the motion sensors for each app. Bed mode needs them.

- Settings > Apps > Victis Launcher > Permissions > Sensors > Allow.

If bed mode says "Bed mode couldn't start", this is why.

## 5. Notifications

- When you first tap Going to sleep, allow notifications. Bed mode, all-day counting and move reminders each show one.

## 6. Optional: all-day counting and move reminders

- Open Today (tap the Today card), scroll to Settings, turn on **Count steps all day**, then **Move reminders** if you want them.

## 7. Optional: Usage access for rest after a restart

- Today > Rest > **Give Usage access**, find Victis Launcher, turn it on.
- Without it, rest still works from the app's own record, which starts again if the phone restarts in the night.

## 8. Battery

The launcher stays running as the home screen, so it usually needs nothing here. If all-day counting stops after a while:

- Settings > Apps > Victis Launcher > Battery > Unrestricted.

## 9. Moving to a new phone

- Old phone: Today > Your data > **Save a backup**, pick a place such as a memory card or a computer.
- New phone: install, then Today > Your data > **Load a backup**.
