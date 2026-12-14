package systems.victis.launcher.core

import java.text.Normalizer
import java.util.Locale

/**
 * Finds apps by name the way people type: the start of the name, the start of any word in it, the first
 * letters of its words ("vl" finds Victis Launcher), or any part of it. Capitals, accents and spaces don't
 * have to match ("cafe" finds Café, "whatsapp" finds Whats App).
 *
 * Pure Kotlin, no Android, so it can be tested on a computer.
 */
object AppSearch {
    const val NO_MATCH = 0
    private const val ANYWHERE_JOINED = 1
    private const val ANYWHERE = 2
    private const val INITIALS = 3
    private const val WORD_START = 4
    private const val NAME_START = 5

    /** Small letters, no accents. */
    fun fold(s: String): String {
        val split = Normalizer.normalize(s, Normalizer.Form.NFD)
        val sb = StringBuilder(split.length)
        for (c in split) if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sb.append(c)
        return sb.toString().lowercase(Locale.ROOT)
    }

    /** The words of a name: runs of letters and digits. */
    fun words(folded: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (c in folded) {
            if (Character.isLetterOrDigit(c)) sb.append(c)
            else if (sb.isNotEmpty()) { out += sb.toString(); sb.setLength(0) }
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    /** How well [label] answers [query]: [NO_MATCH], or higher for a better match. */
    fun score(label: String, query: String): Int {
        val q = fold(query).trim()
        if (q.isEmpty()) return NAME_START
        val name = fold(label).trim()
        if (name.startsWith(q)) return NAME_START
        val nameWords = words(name)
        val queryWords = words(q)
        if (queryWords.isEmpty()) return if (name.contains(q)) ANYWHERE else NO_MATCH
        // Every word typed starts some word of the name: "goo ma" finds Google Maps, "maps" finds it too.
        if (queryWords.all { typed -> nameWords.any { it.startsWith(typed) } }) return WORD_START
        val joinedQuery = queryWords.joinToString("")
        if (joinedQuery.length >= 2 && nameWords.size >= 2 &&
            nameWords.joinToString("") { it.take(1) }.startsWith(joinedQuery)) return INITIALS
        if (name.contains(q)) return ANYWHERE
        if (nameWords.joinToString("").contains(joinedQuery)) return ANYWHERE_JOINED
        return NO_MATCH
    }

    /** The items that match, best first. Items that match equally well keep the order they came in. */
    fun <T> rank(items: List<T>, query: String, label: (T) -> String): List<T> {
        if (query.isBlank()) return items
        return items.map { it to score(label(it), query) }
            .filter { it.second > NO_MATCH }
            .sortedByDescending { it.second } // a stable sort: ties stay in A to Z order
            .map { it.first }
    }
}
