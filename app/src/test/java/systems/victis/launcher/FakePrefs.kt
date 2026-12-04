package systems.victis.launcher

import android.content.SharedPreferences

/**
 * SharedPreferences in memory, for tests on a computer. Like the real one, reading a value as the
 * wrong type throws ClassCastException.
 */
class FakePrefs : SharedPreferences {
    val map = HashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(key: String?, defValue: String?): String? = if (map.containsKey(key)) map[key] as String? else defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        if (map.containsKey(key)) map[key] as MutableSet<String>? else defValues
    override fun getInt(key: String?, defValue: Int): Int = if (map.containsKey(key)) map[key] as Int else defValue
    override fun getLong(key: String?, defValue: Long): Long = if (map.containsKey(key)) map[key] as Long else defValue
    override fun getFloat(key: String?, defValue: Float): Float = if (map.containsKey(key)) map[key] as Float else defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = if (map.containsKey(key)) map[key] as Boolean else defValue
    override fun contains(key: String?): Boolean = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private val removed = HashSet<String>()
        private var wipe = false
        private fun put(key: String?, value: Any?): SharedPreferences.Editor { changes[key ?: ""] = value; return this }
        override fun putString(key: String?, value: String?) = put(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values)
        override fun putInt(key: String?, value: Int) = put(key, value)
        override fun putLong(key: String?, value: Long) = put(key, value)
        override fun putFloat(key: String?, value: Float) = put(key, value)
        override fun putBoolean(key: String?, value: Boolean) = put(key, value)
        override fun remove(key: String?): SharedPreferences.Editor { removed += key ?: ""; return this }
        override fun clear(): SharedPreferences.Editor { wipe = true; return this }
        override fun commit(): Boolean {
            if (wipe) map.clear()
            removed.forEach { map.remove(it) }
            map.putAll(changes)
            return true
        }
        override fun apply() { commit() }
    }
}
