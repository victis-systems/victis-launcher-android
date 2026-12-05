package systems.victis.launcher.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import systems.victis.launcher.core.AutoBed.Signs

class AutoBedTest {
    @Test fun hoursThatCrossMidnight() {
        assertTrue(AutoBed.inHours(22, 21, 5))
        assertTrue(AutoBed.inHours(0, 21, 5))
        assertTrue(AutoBed.inHours(4, 21, 5))
        assertFalse(AutoBed.inHours(5, 21, 5))
        assertFalse(AutoBed.inHours(14, 21, 5))
    }

    @Test fun hoursInOneDay() {
        assertTrue(AutoBed.inHours(14, 13, 16))
        assertFalse(AutoBed.inHours(16, 13, 16))
        assertTrue(AutoBed.inHours(3, 8, 8)) // the same hour means all day
    }

    @Test fun darkChargingFaceDownIsBed() {
        assertTrue(AutoBed.looksLikeBed(Signs(charging = true, lux = 1f, near = false, z = -9.8f)))
    }

    @Test fun darkChargingCoveredIsBed() {
        assertTrue(AutoBed.looksLikeBed(Signs(charging = true, lux = 0f, near = true, z = 9.8f)))
    }

    @Test fun notChargingIsNotBed() {
        assertFalse(AutoBed.looksLikeBed(Signs(charging = false, lux = 0f, near = true, z = -9.8f)))
    }

    @Test fun aLitRoomIsNotBed() {
        assertFalse(AutoBed.looksLikeBed(Signs(charging = true, lux = 120f, near = true, z = -9.8f)))
    }

    @Test fun faceUpAndUncoveredIsNotBed() {
        assertFalse(AutoBed.looksLikeBed(Signs(charging = true, lux = 0f, near = false, z = 9.8f)))
    }

    @Test fun noLightSensorLetsTheOtherSignsDecide() {
        assertTrue(AutoBed.looksLikeBed(Signs(charging = true, lux = null, near = null, z = -9.8f)))
        assertFalse(AutoBed.looksLikeBed(Signs(charging = true, lux = null, near = null, z = null)))
    }
}
