package systems.victis.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

/** The apps on the phone that can be opened, including a work profile's. */
object Apps {

    data class App(
        val label: String,
        val component: ComponentName,
        val user: UserHandle,
        val inWorkProfile: Boolean,
    ) {
        /** Saved form: "package/activity/userSerial". */
        fun key(context: Context): String {
            val serial = context.getSystemService(UserManager::class.java)?.getSerialNumberForUser(user) ?: 0
            return "${component.packageName}/${component.className}/$serial"
        }
    }

    fun load(context: Context): List<App> {
        val la = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        val um = context.getSystemService(UserManager::class.java) ?: return emptyList()
        val me = Process.myUserHandle()
        val out = mutableListOf<App>()
        for (user in la.profiles) {
            // A locked work profile can't list its apps.
            if (!um.isUserUnlocked(user)) continue
            for (info in la.getActivityList(null, user)) {
                if (info.componentName.packageName == context.packageName) continue
                out += App(info.label.toString(), info.componentName, user, user != me)
            }
        }
        return out.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    fun icon(context: Context, app: App): Drawable? {
        val la = context.getSystemService(LauncherApps::class.java) ?: return null
        return try {
            la.getActivityList(app.component.packageName, app.user)
                .firstOrNull { it.componentName == app.component }?.getBadgedIcon(0)
        } catch (_: SecurityException) { null }
    }

    fun open(context: Context, app: App) {
        val la = context.getSystemService(LauncherApps::class.java) ?: return
        try {
            la.startMainActivity(app.component, app.user, null, null)
        } catch (_: RuntimeException) {
            // The app was removed or disabled a moment ago.
        }
    }

    fun openInfo(context: Context, app: App) {
        val la = context.getSystemService(LauncherApps::class.java) ?: return
        try { la.startAppDetailsActivity(app.component, app.user, null, null) } catch (_: RuntimeException) {}
    }

    fun byKey(context: Context, all: List<App>, key: String): App? = all.firstOrNull { it.key(context) == key }
}
