package systems.victis.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderTest {
    private val h = 3_600_000L
    private val now = 1_800_000_000_000L

    @Test fun remindsAfterAnHourStillInHours() =
        assertTrue(StepService.reminderDue(now, now - 61 * 60_000L, 0, 14, 9, 20))

    @Test fun notBeforeAnHour() =
        assertFalse(StepService.reminderDue(now, now - 30 * 60_000L, 0, 14, 9, 20))

    @Test fun notOutsideHours() =
        assertFalse(StepService.reminderDue(now, now - 2 * h, 0, 22, 9, 20))

    @Test fun notTwiceInTwoHours() =
        assertFalse(StepService.reminderDue(now, now - 2 * h, now - h, 14, 9, 20))

    @Test fun hoursCanWrapPastMidnight() {
        assertTrue(StepService.reminderDue(now, now - 2 * h, 0, 23, 22, 6))
        assertTrue(StepService.reminderDue(now, now - 2 * h, 0, 2, 22, 6))
        assertFalse(StepService.reminderDue(now, now - 2 * h, 0, 12, 22, 6))
    }

    @Test fun neverWithoutAnyMovementYet() =
        assertFalse(StepService.reminderDue(now, 0, 0, 14, 9, 20))
}
