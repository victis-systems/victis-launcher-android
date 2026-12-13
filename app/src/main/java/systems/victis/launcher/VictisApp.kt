package systems.victis.launcher

import android.app.Application

/** Starts with the phone (the home screen app always runs) and watches the screen. */
class VictisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notes.channels(this)
        ScreenWatcher.register(this)
        val store = Store(this)
        if (store.countAllDay) StepService.start(this)
        // Victis link: keeps the copy other Victis apps on this phone may read up to date (off = no copy).
        LinkShare.start(this)
    }
}
