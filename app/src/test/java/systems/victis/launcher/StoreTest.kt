package systems.victis.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class StoreTest {
    private val now = 1_800_000_000_000L
    private val h = 3_600_000L

    private fun store(vararg values: Pair<String, Any>): Store {
        val prefs = FakePrefs()
        values.forEach { (k, v) -> prefs.map[k] = v }
        return Store(prefs)
    }

    @Test fun valuesOfTheWrongTypeFallBackInsteadOfCrashing() {
        val s = store(
            "goal" to "lots", "stride" to 1.5f, "all_day" to "yes", "move_reminders" to 1,
            "remind_from" to 9L, "last_reminder" to "x", "bed_start" to 5, "asked_steps" to "no",
            "steps.ledger" to 42, "screen.log" to true, "rests" to 7, "nights" to 7L, "favorites" to 3,
        )
        assertEquals(7000, s.stepGoal)
        assertEquals(75, s.strideCm)
        assertFalse(s.countAllDay)
        assertFalse(s.moveReminders)
        assertEquals(9, s.remindFromHour)
        assertEquals(0L, s.lastReminderMs)
        assertEquals(0L, s.bedStartMs)
        assertFalse(s.askedSteps)
        assertEquals(0, s.ledger().days.size)
        assertEquals(0, s.screenLog().size)
        assertEquals(0, s.rests().size)
        assertEquals(0, s.nights().size)
        assertEquals(0, s.favorites().size)
    }

    @Test fun numbersOutOfRangeAreKeptInRange() {
        // A goal of 0 made the progress bar divide by zero; hours outside 0-23 can't match any hour.
        val s = store("goal" to 0, "stride" to -40, "remind_from" to 99, "remind_to" to -3)
        assertEquals(500, s.stepGoal)
        assertEquals(30, s.strideCm)
        assertEquals(23, s.remindFromHour)
        assertEquals(0, s.remindToHour)
    }

    @Test fun aRestThatEndsBeforeItStartsIsIgnored() {
        val s = store("rests" to "${now - 2 * h} ${now - 8 * h} 0\n${now - 9 * h} ${now - h} 0")
        assertEquals(1, s.rests().size)
        assertEquals(now - h, s.newestRest(now)!!.endMs)
    }

    @Test fun aRestSavedWhileTheClockWasAheadDoesNotHideNewerOnes() {
        val s = store("rests" to "${now + 30 * 24 * h} ${now + 30 * 24 * h + 7 * h} 0\n${now - 9 * h} ${now - h} 0")
        assertEquals(now - h, s.newestRest(now)!!.endMs)
    }

    @Test fun noRestInTheLastDay() {
        val s = store("rests" to "${now - 40 * h} ${now - 33 * h} 1")
        assertNull(s.newestRest(now))
    }

    @Test fun floorsAddUpByDay() {
        val s = store()
        s.addFloors("2026-12-04", 2)
        s.addFloors("2026-12-05", 3)
        s.addFloors("2026-12-05", 1)
        s.addFloors("2026-12-05", 0)
        assertEquals(mapOf("2026-12-04" to 2, "2026-12-05" to 4), s.floors())
    }

    @Test fun workoutsKeepTheNewest() {
        val s = store()
        for (i in 1..40) s.addWorkout("${now + i} $i 120 160")
        val w = s.workouts()
        assertEquals(Store.KEEP_WORKOUTS, w.size)
        assertEquals(Store.Workout(now + 40, 40, 120, 160), w.last())
    }

    @Test fun newSettingsHaveSafeDefaults() {
        val s = store("wake_hour" to "seven", "alarm_window" to 500, "auto_from" to 99, "hr_device" to 5, "floors" to 3, "workouts" to "junk")
        assertEquals(7, s.wakeHour)
        assertEquals(60, s.alarmWindowMin)
        assertEquals(23, s.autoFromHour)
        assertEquals("", s.heartDevice)
        assertFalse(s.smartAlarm)
        assertFalse(s.autoBed)
        assertEquals(emptyMap<String, Int>(), s.floors())
        assertEquals(emptyList<Store.Workout>(), s.workouts())
    }
}
