package systems.victis.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAppsTest {
    private val list = listOf("a", "b", "c", "d")

    @Test fun addPutsItLastAndNeverTwice() {
        assertEquals(listOf("a", "b", "c", "d", "e"), HomeApps.add(list, "e"))
        assertEquals(list, HomeApps.add(list, "b"))
    }

    @Test fun removeTakesItOff() {
        assertEquals(listOf("a", "c", "d"), HomeApps.remove(list, "b"))
        assertEquals(list, HomeApps.remove(list, "zzz"))
    }

    @Test fun moveUp() {
        assertEquals(listOf("a", "c", "b", "d"), HomeApps.moveUp(list, "c"))
        assertEquals(list, HomeApps.moveUp(list, "a"))
        assertEquals(list, HomeApps.moveUp(list, "zzz"))
    }

    @Test fun moveDown() {
        assertEquals(listOf("a", "c", "b", "d"), HomeApps.moveDown(list, "b"))
        assertEquals(list, HomeApps.moveDown(list, "d"))
        assertEquals(list, HomeApps.moveDown(list, "zzz"))
    }

    @Test fun moveToTop() {
        assertEquals(listOf("d", "a", "b", "c"), HomeApps.moveToTop(list, "d"))
        assertEquals(listOf("b", "a", "c", "d"), HomeApps.moveToTop(list, "b"))
        assertEquals(list, HomeApps.moveToTop(list, "a"))
        assertEquals(list, HomeApps.moveToTop(list, "zzz"))
    }

    @Test fun whatTheMenuOffers() {
        assertFalse(HomeApps.canMoveUp(list, "a"))
        assertTrue(HomeApps.canMoveUp(list, "b"))
        assertTrue(HomeApps.canMoveDown(list, "c"))
        assertFalse(HomeApps.canMoveDown(list, "d"))
        assertFalse(HomeApps.canMoveDown(list, "zzz"))
        // Second in the list: Move up already puts it at the top.
        assertFalse(HomeApps.canMoveToTop(list, "b"))
        assertTrue(HomeApps.canMoveToTop(list, "c"))
        assertFalse(HomeApps.canMoveDown(listOf("a"), "a"))
    }

    @Test fun theListGivenIsLeftAlone() {
        val before = list.toList()
        HomeApps.moveDown(list, "a"); HomeApps.moveToTop(list, "d"); HomeApps.remove(list, "b")
        assertEquals(before, list)
    }
}
