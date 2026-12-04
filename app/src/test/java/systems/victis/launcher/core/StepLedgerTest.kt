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

    // ---- Clock changes. The boot time is worked out as "now minus time since boot", so on a real
    // phone changing the clock moves the boot time by the same amount. ----

    @Test fun clockSetForwardIsNotARestart() {
        val l = StepLedger()
        l.add(5000, at(4, 10), boot, zone)
        // 500 steps by 11:00, then the clock is set an hour ahead: it reads 12:00 and boot moves an hour too.
        val hour = 3_600_000L
        assertEquals(500, l.add(5500, at(4, 12), boot + hour, zone))
        assertEquals(500, l.steps("2026-12-04"))
    }

    @Test fun clockSetBackKeepsTheStepsSinceTheLastReading() {
        val l = StepLedger()
        l.add(100, at(4, 10), boot, zone)
        // 300 steps by 11:00, then the clock goes back two hours: it reads 9:00.
        val twoHours = 2 * 3_600_000L
        assertEquals(300, l.add(400, at(4, 9), boot - twoHours, zone))
        assertEquals(300, l.steps("2026-12-04"))
        // And counting carries on normally afterwards.
        assertEquals(50, l.add(450, at(4, 9, 30), boot - twoHours, zone))
        assertEquals(350, l.steps("2026-12-04"))
    }

    @Test fun clockChangeAcrossMidnightPutsStepsOnTheRightDay() {
        val l = StepLedger()
        l.add(5000, at(4, 23), boot, zone)
        // 600 steps in the next hour, then the clock is set back 30 minutes: it reads 23:30 on the 4th.
        val half = 30 * 60_000L
        assertEquals(600, l.add(5600, at(4, 23, 30), boot - half, zone))
        assertEquals(600, l.steps("2026-12-04"))
        assertEquals(0, l.steps("2026-12-05"))
    }

    @Test fun clockSetYearsAheadDoesNotWipeHistory() {
        val l = StepLedger()
        l.add(0, at(1, 8), boot, zone)
        l.add(3000, at(1, 20), boot, zone)
        l.add(3000, at(2, 8), boot, zone)
        l.add(6000, at(2, 20), boot, zone)
        val future = ZonedDateTime.of(2099, 1, 1, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val shift = future - at(2, 21)
        l.add(6100, future, boot + shift, zone)
        assertEquals(3000, l.steps("2026-12-01"))
        assertEquals(3000, l.steps("2026-12-02"))
        // Clock put right again: counting carries on.
        assertEquals(400, l.add(6500, at(2, 22), boot, zone))
        assertEquals(3000, l.steps("2026-12-01"))
    }

    @Test fun keepsOnlyTheNewestDays() {
        val l = StepLedger()
        val start = ZonedDateTime.of(2025, 1, 1, 12, 0, 0, 0, zone)
        val b = start.minusDays(1).toInstant().toEpochMilli()
        var counter = 0L
        l.add(counter, start.toInstant().toEpochMilli(), b, zone)
        for (d in 1..StepLedger.KEEP_DAYS + 10) {
            counter += 100
            l.add(counter, start.plusDays(d.toLong()).toInstant().toEpochMilli(), b, zone)
        }
        assertEquals(StepLedger.KEEP_DAYS, l.days.size)
        assertEquals(0, l.steps("2025-01-02"))
    }

    @Test fun restartAfterTheLastReadingIsStillARestart() {
        val l = StepLedger()
        val shortBoot = at(4, 9, 55)
        l.add(100, at(4, 10), shortBoot, zone)        // up for 5 minutes
        // Restarted at 10:31, walked 6,000 steps by 13:00. Counter above the old one, boot after the last reading.
        assertEquals(6000, l.add(6000, at(4, 13), at(4, 10, 31), zone))
    }

    @Test fun loadSkipsNegativeCountsAndBadDays() {
        val back = StepLedger.load("v1\nd 2026-12-01 -500\nd 2026-13-45 10\nd yesterday 10\na 2026-12-01 -3\nd 2026-12-02 42\n")
        assertEquals(0, back.steps("2026-12-01"))
        assertEquals(42, back.steps("2026-12-02"))
        assertEquals(1, back.days.size)
        assertEquals(0, back.activeMinutes.size)
    }

    @Test fun clearBaselineMakesTheNextReadingStartFresh() {
        val l = StepLedger()
        l.add(2000, at(4, 8), boot, zone)
        l.add(2500, at(4, 9), boot, zone)
        val restored = StepLedger.load(l.save()).apply { clearBaseline() }
        // Another phone, up for weeks with a big counter: nothing invented.
        assertEquals(0, restored.add(60_000, at(4, 12), at(1, 0) - 20L * 86_400_000L, zone))
        assertEquals(500, restored.steps("2026-12-04"))
        assertEquals(300, restored.add(60_300, at(4, 13), at(1, 0) - 20L * 86_400_000L, zone))
    }

    // ---- Calendar edges ----

    @Test fun splitsAcrossTheDaylightSavingNight() {
        // US clocks go back on 1 Nov 2026: that day has 25 hours.
        val l = StepLedger()
        val oct31 = ZonedDateTime.of(2026, 10, 31, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nov2 = ZonedDateTime.of(2026, 11, 2, 1, 0, 0, 0, zone).toInstant().toEpochMilli()
        l.add(0, oct31, oct31 - 3_600_000L, zone)
        l.add(2700, nov2, oct31 - 3_600_000L, zone) // 27 hours: 1 + 25 + 1
        assertEquals(100, l.steps("2026-10-31"))
        assertEquals(2500, l.steps("2026-11-01"))
        assertEquals(100, l.steps("2026-11-02"))
    }

    @Test fun leapDayIsItsOwnDay() {
        val l = StepLedger()
        val feb28 = ZonedDateTime.of(2028, 2, 28, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        val mar1 = ZonedDateTime.of(2028, 3, 1, 1, 0, 0, 0, zone).toInstant().toEpochMilli()
        l.add(0, feb28, feb28 - 3_600_000L, zone)
        l.add(2600, mar1, feb28 - 3_600_000L, zone) // 26 hours: 1 + 24 + 1
        assertEquals(100, l.steps("2028-02-28"))
        assertEquals(2400, l.steps("2028-02-29"))
        assertEquals(100, l.steps("2028-03-01"))
    }
}
