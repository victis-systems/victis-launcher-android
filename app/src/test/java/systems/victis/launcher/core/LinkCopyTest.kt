package systems.victis.launcher.core

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCopyTest {
    private val utc = ZoneId.of("UTC")
    private val day = 1_797_120_000_000L // 2026-12-13 00:00 UTC

    @Test fun stepsPerDayWithDistanceAndBriskMinutes() {
        val ledger = StepLedger()
        ledger.days["2026-12-12"] = 8000
        ledger.days["2026-12-13"] = 1200
        ledger.days["2026-12-11"] = 0
        ledger.activeMinutes["2026-12-12"] = 25
        assertEquals(
            """[{"date":"2026-12-12","steps":8000,"km":6.00,"briskMinutes":25},{"date":"2026-12-13","steps":1200,"km":0.90,"briskMinutes":0}]""",
            LinkCopy.steps(ledger, 75),
        )
        assertEquals("[]", LinkCopy.steps(StepLedger(), 75))
    }

    @Test fun floorsLeaveOutEmptyDays() {
        assertEquals("""[{"date":"2026-12-12","floors":4}]""", LinkCopy.floors(mapOf("2026-12-13" to 0, "2026-12-12" to 4)))
    }

    @Test fun restIsDatedByTheMorningItEnded() {
        val start = day - 2 * 3_600_000L          // 22:00 on the 12th
        val end = day + 5 * 3_600_000L + 1_800_000L // 05:30 on the 13th
        assertEquals(
            """[{"date":"2026-12-13","start":$start,"end":$end,"hours":7.50,"edited":true}]""",
            LinkCopy.rests(listOf(LinkCopy.Rest(start, end, true), LinkCopy.Rest(end, end, false)), utc),
        )
    }

    @Test fun nightCountsStillLightAndRestlessMinutes() {
        val minutes = "2".repeat(3) + "0".repeat(20) + "1".repeat(2) + "2" + "0".repeat(4)
        val start = day - 10 * 60_000L
        assertEquals(
            """[{"date":"2026-12-13","start":$start,"minutes":30,"still":24,"light":2,"restless":4,"settledAfter":3,"restlessSpells":1}]""",
            LinkCopy.nights(listOf(start to minutes, 5L to ""), utc),
        )
    }

    @Test fun strapWorkouts() {
        assertEquals(
            """[{"date":"2026-12-13","start":$day,"minutes":42,"averageBpm":131,"maxBpm":168}]""",
            LinkCopy.workouts(listOf(LinkCopy.Workout(day, 42, 131, 168)), utc),
        )
    }

    @Test fun aKeyKeepsItsTimeUntilItsContentChanges() {
        val first = LinkCopy.stamp(mapOf("vl_steps" to "[1]", "vl_floors" to "[2]"), emptyMap(), 100)
        assertEquals(mapOf("vl_steps" to 100L, "vl_floors" to 100L), LinkCopy.changed(first))
        val second = LinkCopy.stamp(mapOf("vl_steps" to "[1,2]", "vl_floors" to "[2]"), first, 200)
        assertEquals(mapOf("vl_steps" to 200L, "vl_floors" to 100L), LinkCopy.changed(second))
        // Nothing changed: the same answer, so the file isn't written again.
        assertEquals(second, LinkCopy.stamp(mapOf("vl_steps" to "[1,2]", "vl_floors" to "[2]"), second, 300))
        // A damaged time is treated as new.
        assertEquals(400L, LinkCopy.changed(LinkCopy.stamp(mapOf("vl_steps" to "[1]"), mapOf("vl_steps" to "junk"), 400))["vl_steps"])
    }

    @Test fun theFileIsTheShapeEveryVictisAppWrites() {
        val keys = LinkCopy.filled(mapOf("vl_steps" to """[{"date":"2026-12-13","steps":5}]""", "vl_floors" to "[]"))
        val text = LinkCopy.build(1234, keys, mapOf("vl_steps" to 1000L, "vl_floors" to 900L))
        assertEquals(
            """{"kind":"victis-link","version":1,"app":"victis-launcher","name":"Victis Launcher","savedAt":1234,""" +
                """"keys":{"vl_steps":[{"date":"2026-12-13","steps":5}]},"changed":{"vl_steps":1000}}""",
            text,
        )
        assertFalse(text.contains("vl_floors"))
    }

    @Test fun onlySensorReadingsAreEverNamed() {
        // The copy has no place for the home screen apps, settings, the screen log or the strap's address.
        val all = listOf(LinkCopy.STEPS, LinkCopy.FLOORS, LinkCopy.RESTS, LinkCopy.NIGHTS, LinkCopy.WORKOUTS)
        assertTrue(all.all { it.startsWith("vl_") })
        assertEquals(5, all.toSet().size)
    }
}
