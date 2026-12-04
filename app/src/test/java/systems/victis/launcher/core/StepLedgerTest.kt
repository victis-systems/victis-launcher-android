package systems.victis.launcher.core

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class StepLedgerTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private fun at(day: Int, h: Int, m: Int = 0) =
        ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private val boot = at(1, 6)

    @Test fun firstReadingOnlySetsBaseline() {
        val l = StepLedger()
        assertEquals(0, l.add(5000, at(4, 8), boot, zone))
        assertEquals(0, l.steps("2026-12-04"))
    }

    @Test fun addsDifferenceSameDay() {
        val l = StepLedger()
        l.add(5000, at(4, 8), boot, zone)
        assertEquals(1200, l.add(6200, at(4, 12), boot, zone))
        l.add(7000, at(4, 18), boot, zone)
        assertEquals(2000, l.steps("2026-12-04"))
    }

    @Test fun splitsAcrossMidnightByTime() {
        val l = StepLedger()
        l.add(0, at(4, 22), boot, zone)
        l.add(400, at(5, 2), boot, zone) // 2h before midnight, 2h after
        assertEquals(200, l.steps("2026-12-04"))
        assertEquals(200, l.steps("2026-12-05"))
    }

    @Test fun rebootCountsNewCounterFromZero() {
        val l = StepLedger()
        l.add(9000, at(4, 8), boot, zone)
        val newBoot = at(4, 9)
        assertEquals(300, l.add(300, at(4, 10), newBoot, zone))
        assertEquals(300, l.steps("2026-12-04"))
    }

    @Test fun counterGoingDownIsAReboot() {
        val l = StepLedger()
        l.add(9000, at(4, 8), boot, zone)
        assertEquals(50, l.add(50, at(4, 9), boot, zone))
    }

    @Test fun rejectsImpossibleJump() {
        val l = StepLedger()
        l.add(100, at(4, 8), boot, zone)
        assertEquals(0, l.add(100 + 90_000, at(4, 9), boot, zone))
        assertEquals(0, l.steps("2026-12-04"))
        // Baseline moved, so the next normal reading counts.
        assertEquals(500, l.add(100 + 90_500, at(4, 10), boot, zone))
    }

    @Test fun clockGoingBackResetsBaseline() {
        val l = StepLedger()
        l.add(100, at(4, 10), boot, zone)
        assertEquals(0, l.add(400, at(4, 9), boot, zone))
        assertEquals(100, l.add(500, at(4, 11), boot, zone))
    }

    @Test fun activeMinutesFromCloseBriskReadings() {
        val l = StepLedger()
        l.add(0, at(4, 8), boot, zone)
        l.add(1000, at(4, 8, 10), boot, zone) // 100 a minute for 10 minutes
        l.add(1100, at(4, 8, 20), boot, zone) // 10 a minute, not active
        l.add(5000, at(4, 12), boot, zone)    // too far apart to judge
        assertEquals(10, l.activeMinutes["2026-12-04"])
    }

    @Test fun lastMovedOnlyForRealWalking() {
        val l = StepLedger()
        l.add(0, at(4, 8), boot, zone)
        l.add(5, at(4, 9), boot, zone)
        assertEquals(0, l.lastMovedMs)
        l.add(200, at(4, 10), boot, zone)
        assertEquals(at(4, 10), l.lastMovedMs)
    }

    @Test fun saveAndLoadRoundTrip() {
        val l = StepLedger()
        l.add(0, at(4, 8), boot, zone)
        l.add(1000, at(4, 8, 10), boot, zone)
        val back = StepLedger.load(l.save())
        assertEquals(l.save(), back.save())
        assertEquals(1000, back.steps("2026-12-04"))
    }

    @Test fun loadSkipsDamagedLines() {
        val back = StepLedger.load("v1\nd 2026-12-01 oops\nd 2026-12-02 42\nlast=1,2\n")
        assertEquals(42, back.steps("2026-12-02"))
        assertEquals(-1, back.lastCounter)
    }
}
