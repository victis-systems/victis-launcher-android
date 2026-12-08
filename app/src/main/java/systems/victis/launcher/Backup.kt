package systems.victis.launcher

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import systems.victis.launcher.core.StepLedger

/**
 * A backup is a plain text file the person saves where they like (a memory
 * card, a computer). It holds every setting and all history, and nothing else.
 */
object Backup {
    private const val HEADER = "victis-launcher-backup 1"
    /** A real backup is well under 200 KB. Anything far bigger isn't one, and reading it could run the phone out of memory. */
    const val MAX_BYTES = 1_000_000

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

    /** Everything as a backup file's text (the copy Recently deleted keeps before a backup is loaded over it). */
    fun text(store: Store): String = ByteArrayOutputStream().also { write(store, it) }.toString(Charsets.UTF_8.name())

    /** Replaces everything with the backup. Returns false (and changes nothing) if the file isn't one. */
    fun read(store: Store, input: InputStream): Boolean {
        val bytes = readLimited(input) ?: return false
        val values = parse(bytes) ?: return false
        val edit = store.prefs.edit().clear()
        for ((key, v) in values) {
            when (v) {
                is Int -> edit.putInt(key, v)
                is Long -> edit.putLong(key, v)
                is Boolean -> edit.putBoolean(key, v)
                is String -> edit.putString(key, v)
            }
        }
        edit.apply()
        return true
    }

    /** The whole file, or null if it's bigger than [MAX_BYTES]. */
    fun readLimited(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > MAX_BYTES) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * The values a backup file holds, ready to load, or null if it isn't a whole backup.
     * No Android in here, so it can be tested on a computer.
     */
    fun parse(bytes: ByteArray): Map<String, Any>? {
        if (bytes.size > MAX_BYTES) return null
        val text = bytes.toString(Charsets.UTF_8).removePrefix("﻿")
        // Every line the app writes ends with a newline, so a file that doesn't was cut short
        // (a copy that stopped part way). Loading it would replace everything with half the data.
        if (!text.endsWith("\n")) return null
        val lines = text.lines()
        if (lines.firstOrNull()?.trim() != HEADER) return null
        val out = LinkedHashMap<String, Any>()
        for (line in lines.drop(1)) {
            val p = line.split('\t', limit = 3)
            if (p.size < 3 || p[0].length != 1 || p[1].isEmpty()) continue
            val type = p[0][0]
            // A known setting with the wrong type would crash the app when it reads it back. Leave it out.
            val expected = Store.TYPES[p[1]]
            if (expected != null && expected != type) continue
            val v = unescape(p[2])
            val value: Any = when (type) {
                'i' -> v.toIntOrNull() ?: continue
                'l' -> v.toLongOrNull() ?: continue
                'b' -> when {
                    v.equals("true", ignoreCase = true) -> true
                    v.equals("false", ignoreCase = true) -> false
                    else -> continue
                }
                's' -> v
                else -> continue
            }
            out[p[1]] = value
        }
        // The last step counter reading belongs to the phone the backup came from. Compared with this
        // phone's counter it would invent or lose steps, so the next reading starts fresh.
        (out[Store.LEDGER] as? String)?.let { out[Store.LEDGER] = withoutBaseline(it) }
        return out
    }

    /** The step history with its last counter reading forgotten. */
    fun withoutBaseline(ledger: String): String = StepLedger.load(ledger).apply { clearBaseline() }.save()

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
