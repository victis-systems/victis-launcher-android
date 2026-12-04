package systems.victis.launcher

import java.io.InputStream
import java.io.OutputStream

/**
 * A backup is a plain text file the person saves where they like (a memory
 * card, a computer). It holds every setting and all history, and nothing else.
 */
object Backup {
    private const val HEADER = "victis-launcher-backup 1"

    fun write(store: Store, out: OutputStream) {
        val sb = StringBuilder(HEADER).append('\n')
        for ((key, value) in store.prefs.all.toSortedMap()) {
            val type = when (value) {
                is Int -> "i"; is Long -> "l"; is Boolean -> "b"; is String -> "s"; else -> continue
            }
            // Escape so multi-line values (the step history) fit on one line.
            val text = value.toString().replace("\\", "\\\\").replace("\n", "\\n")
            sb.append(type).append('\t').append(key).append('\t').append(text).append('\n')
        }
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    /** Replaces everything with the backup. Returns false (and changes nothing) if the file isn't one. */
    fun read(store: Store, input: InputStream): Boolean {
        val lines = input.readBytes().toString(Charsets.UTF_8).lines()
        if (lines.firstOrNull()?.trim() != HEADER) return false
        val edit = store.prefs.edit().clear()
        for (line in lines.drop(1)) {
            val p = line.split('\t', limit = 3)
            if (p.size < 3) continue
            val v = unescape(p[2])
            try {
                when (p[0]) {
                    "i" -> edit.putInt(p[1], v.toInt())
                    "l" -> edit.putLong(p[1], v.toLong())
                    "b" -> edit.putBoolean(p[1], v.toBoolean())
                    "s" -> edit.putString(p[1], v)
                }
            } catch (_: NumberFormatException) {}
        }
        edit.apply()
        return true
    }

    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                sb.append(if (s[i + 1] == 'n') '\n' else s[i + 1]); i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }
}
