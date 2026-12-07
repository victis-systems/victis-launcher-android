# Setting up Victis Launcher on a phone

Keep this file current whenever a setting, permission or screen changes.

Everything is built and tested on the emulator before a phone is needed. These are the few steps for the day the phone arrives. They work on GrapheneOS and on stock Android 10 or newer.

## On arrival (about five minutes)

1. **Install.** From F-Droid once it's listed (search Victis Launcher, tap Install). Before that, copy the APK to the phone, open it in Files and allow "Install unknown apps" for Files.
2. **Make it your home screen.** Press Home, pick Victis Launcher, tap Always. Or tap **Make it my home screen** on the card at the top.
3. **Count steps.** Tap **Count my steps** on the home screen card, then Allow for Physical activity.
4. **GrapheneOS only: Sensors.** Settings > Apps > Victis Launcher > Permissions > Sensors > Allow. Bed mode needs it.
5. **Notifications.** Allow them when you first tap Going to sleep.
6. **Walk a few steps** and check the home screen count goes up. The emulator has no step counter, so that's the one check left for the phone.

Everything else (floors, the smart alarm, bed mode starting on its own, heart-rate straps, the buzzing) is tested on the emulator with its virtual sensors, or with readings fed in where the emulator has no such sensor.

## If you want them

- **All-day counting and move reminders:** Today > Settings > **Count steps all day**, then **Move reminders**.
- **Rest that survives a restart in the night:** Today > Rest > **Give Usage access**, turn on Victis Launcher.
- **If all-day counting stops after a while:** Settings > Apps > Victis Launcher > Battery > Unrestricted.
- **Floors climbed:** comes with **Count steps all day**, if the phone has a barometer (Pixels do). Walk up a flight of stairs to see it count; a lift doesn't count.
- **Smart alarm:** Today > Bed mode > **Smart alarm**, then **Wake me by** and how many minutes early it may wake you. It works when you tap Going to sleep. On GrapheneOS, if it doesn't show over the lock screen: Settings > Apps > Victis Launcher > **Full screen notifications** > Allow.
- **Bed mode on its own:** Today > Bed mode > **Start bed mode on its own**, then pick the hours. Charge the phone face down at night.
- **Heart-rate strap:** put the strap on, then Today > Heart rate > **Connect a heart-rate strap**, Allow for Nearby devices, tap your strap. On Android 10 or 11, pair it first in the phone's Bluetooth settings. Then **Start a workout**.
- **Other Victis apps:** home screen > **Victis apps**. Tap **Get** on the ones you want; the download opens in your browser. Tap the downloaded file and, if asked, allow your browser to install apps. Nothing is installed unless you pick it.
- **Moving from another phone:** old phone Today > Your data > **Save a backup**; new phone Today > Your data > **Load a backup**.
