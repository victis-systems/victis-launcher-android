package systems.victis.launcher.core

/**
 * The order of the apps on the home screen. Each function gives back a new list and leaves the one it was
 * given alone; a key that isn't in the list changes nothing.
 *
 * Pure Kotlin, no Android, so it can be tested on a computer.
 */
object HomeApps {
    fun add(list: List<String>, key: String): List<String> = if (key in list) list else list + key

    fun remove(list: List<String>, key: String): List<String> = list - key

    fun canMoveUp(list: List<String>, key: String): Boolean = list.indexOf(key) > 0

    fun canMoveDown(list: List<String>, key: String): Boolean = list.indexOf(key).let { it >= 0 && it < list.size - 1 }

    /** Worth offering only when Move up wouldn't already put it at the top. */
    fun canMoveToTop(list: List<String>, key: String): Boolean = list.indexOf(key) > 1

    fun moveUp(list: List<String>, key: String): List<String> = if (canMoveUp(list, key)) shift(list, key, -1) else list

    fun moveDown(list: List<String>, key: String): List<String> = if (canMoveDown(list, key)) shift(list, key, 1) else list

    fun moveToTop(list: List<String>, key: String): List<String> =
        if (list.indexOf(key) > 0) listOf(key) + (list - key) else list

    private fun shift(list: List<String>, key: String, by: Int): List<String> {
        val i = list.indexOf(key)
        return list.toMutableList().apply { removeAt(i); add(i + by, key) }
    }
}
