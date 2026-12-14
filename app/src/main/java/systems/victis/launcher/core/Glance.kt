package systems.victis.launcher.core

import java.time.LocalDate

/**
 * The quick look on the home screen card, worked out from the steps already counted: how many steps are left
 * to today's goal, and how many days in a row the goal was reached.
 *
 * Pure Kotlin, no Android, so it can be tested on a computer.
 */
object Glance {
    /** A run longer than this isn't looked for (the step history keeps about this many days). */
    const val MAX_RUN = 400

    /** Steps still to walk today to reach [goal]. 0 once it's reached. */
    fun stepsLeft(steps: Long, goal: Int): Long = (goal - steps).coerceAtLeast(0)

    fun reached(steps: Long, goal: Int): Boolean = goal > 0 && steps >= goal

    /**
     * Days in a row that reached [goal], counting back from [today]. A today that hasn't reached the goal yet
     * doesn't end the run: the run then counts back from yesterday, and today joins it once the goal is reached.
     */
    fun daysInARow(days: Map<String, Long>, goal: Int, today: LocalDate): Int {
        if (goal <= 0) return 0
        var day = if (reached(days[today.toString()] ?: 0, goal)) today else today.minusDays(1)
        var run = 0
        while (run < MAX_RUN && reached(days[day.toString()] ?: 0, goal)) {
            run++
            day = day.minusDays(1)
        }
        return run
    }
}
