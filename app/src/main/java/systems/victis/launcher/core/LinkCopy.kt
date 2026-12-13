package systems.victis.launcher.core

import java.time.ZoneId
import java.util.Locale

/**
 * The copy Victis Launcher keeps for other Victis apps on the same phone (the Victis link kit, _kits/link).
 *
 * Derek, 2026-12-13: "start the Victis Launcher sensor link so Analyze can read the Launcher's sensor readings,
 * the same way it reads Fit, Nutrition and Budget (same-phone, offline, with a switch to turn sharing off)".
 *
 * It holds what the phone's sensors measured and nothing else: steps, floors, rest, bed mode nights and
 * heart-rate strap workouts. The home screen apps, the settings, the raw screen on/off log and the strap's
 * address are never in it.
 *
 * The file is the same shape every Victis app writes:
 *
 *     { "kind": "victis-link", "version": 1, "app": "victis-launcher", "name": "Victis Launcher", "savedAt": ms,
 *       "keys": { "vl_steps": [ ... ] }, "changed": { "vl_steps": ms } }
 *
 * Pure Kotlin, no Android, so it can be tested on a computer.
 */
object LinkCopy {
    const val APP = "victis-launcher"
    const val NAME = "Victis Launcher"
    const val STEPS = "vl_steps"
    const val FLOORS = "vl_floors"
    const val RESTS = "vl_rests"
    const val NIGHTS = "vl_nights"
    const val WORKOUTS = "vl_workouts"

    data class Rest(val startMs: Long, val endMs: Long, val edited: Boolean)
    data class Workout(val startMs: Long, val minutes: Int, val average: Int, val max: Int)

    private fun dec(v: Double): String = String.format(Locale.US, "%.2f", v)

    /** One line per day with steps: the count, about how far that is, and minutes of brisk walking. */
    fun steps(ledger: StepLedger, strideCm: Int): String {
        val days = (ledger.days.keys + ledger.activeMinutes.keys).toSortedSet()
        return days.mapNotNull { day ->
            val steps = ledger.days[day] ?: 0
            val brisk = ledger.activeMinutes[day] ?: 0
            if (steps <= 0 && brisk <= 0) null
            else """{"date":"$day","steps":$steps,"km":${dec(steps * strideCm / 100_000.0)},"briskMinutes":$brisk}"""
        }.joinToString(",", "[", "]")
    }

    fun floors(floors: Map<String, Int>): String =
        floors.toSortedMap().filter { it.value > 0 }.map { """{"date":"${it.key}","floors":${it.value}}""" }
            .joinToString(",", "[", "]")

    /** Rests, dated by the day they ended (the morning someone got up). */
    fun rests(rests: List<Rest>, zone: ZoneId): String =
        rests.filter { it.endMs > it.startMs }.sortedBy { it.startMs }.joinToString(",", "[", "]") {
            """{"date":"${Days.key(it.endMs, zone)}","start":${it.startMs},"end":${it.endMs},""" +
                """"hours":${dec((it.endMs - it.startMs) / 3_600_000.0)},"edited":${it.edited}}"""
        }

    /** Bed mode nights: how many minutes were still, light and restless. Dated by the day the night ended. */
    fun nights(nights: List<Pair<Long, String>>, zone: ZoneId): String =
        nights.filter { it.second.isNotEmpty() }.sortedBy { it.first }.joinToString(",", "[", "]") { (start, minutes) ->
            val s = MotionNight.restore(start, minutes).summary()
            """{"date":"${Days.key(start + s.totalMinutes * 60_000L, zone)}","start":$start,"minutes":${s.totalMinutes},""" +
                """"still":${s.stillMinutes},"light":${s.lightMinutes},"restless":${s.restlessMinutes},""" +
                """"settledAfter":${s.settledAfter},"restlessSpells":${s.restlessSpells}}"""
        }

    fun workouts(workouts: List<Workout>, zone: ZoneId): String =
        workouts.sortedBy { it.startMs }.joinToString(",", "[", "]") {
            """{"date":"${Days.key(it.startMs, zone)}","start":${it.startMs},"minutes":${it.minutes},""" +
                """"averageBpm":${it.average},"maxBpm":${it.max}}"""
        }

    /** Only the keys with something in them, as the kit asks. */
    fun filled(keys: Map<String, String>): Map<String, String> = keys.filter { it.value != "[]" && it.value.isNotBlank() }

    private fun fingerprint(json: String): String = "${json.length}:${json.hashCode()}"

    /**
     * When each key last changed. [seen] is what [stamp] answered last time (key -> "fingerprint time"); a key
     * whose content is the same keeps its time, and a new or changed one gets [nowMs].
     */
    fun stamp(keys: Map<String, String>, seen: Map<String, String>, nowMs: Long): Map<String, String> =
        keys.mapValues { (key, json) ->
            val fp = fingerprint(json)
            val old = seen[key]
            val p = old?.split(' ')
            if (p != null && p.size == 2 && p[0] == fp && p[1].toLongOrNull() != null) old else "$fp $nowMs"
        }

    fun changed(stamps: Map<String, String>): Map<String, Long> =
        stamps.mapNotNull { (k, v) -> v.substringAfter(' ', "").toLongOrNull()?.let { k to it } }.toMap()

    /** The whole file. [keys] maps a key to its JSON, already built by the functions above. */
    fun build(savedAt: Long, keys: Map<String, String>, changed: Map<String, Long>): String = buildString {
        append("""{"kind":"victis-link","version":1,"app":"$APP","name":"$NAME","savedAt":""").append(savedAt)
        append(""","keys":{""")
        append(keys.toSortedMap().entries.joinToString(",") { "\"${it.key}\":${it.value}" })
        append("""},"changed":{""")
        append(changed.filterKeys { it in keys }.toSortedMap().entries.joinToString(",") { "\"${it.key}\":${it.value}" })
        append("}}")
    }
}
