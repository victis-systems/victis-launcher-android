package systems.victis.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchTest {
    private val apps = listOf(
        "Calculator", "Calendar", "Camera", "Café Finder", "Clock", "Google Maps", "Maps.me", "Messages",
        "Settings", "Victis Launcher", "Whats App", "YouTube",
    )

    private fun find(query: String) = AppSearch.rank(apps, query) { it }

    @Test fun nothingTypedShowsEverythingInOrder() {
        assertEquals(apps, find(""))
        assertEquals(apps, find("   "))
    }

    @Test fun theStartOfTheNameComesFirst() {
        assertEquals(listOf("Calculator", "Calendar"), find("cal"))
        assertEquals(listOf("Settings"), find("Settings"))
    }

    @Test fun capitalsDoNotMatter() {
        assertEquals(listOf("Settings"), find("SETT"))
        assertEquals(listOf("YouTube"), find("youtube"))
    }

    @Test fun theStartOfAnyWordIsFound() {
        // Maps.me starts with it, so it comes before Google Maps, where it's the second word.
        assertEquals(listOf("Maps.me", "Google Maps"), find("maps"))
        assertEquals(listOf("Victis Launcher"), find("laun"))
    }

    @Test fun twoWordStartsAreFound() {
        assertEquals(listOf("Google Maps"), find("goo ma"))
    }

    @Test fun firstLettersOfTheWordsAreFound() {
        assertEquals(listOf("Victis Launcher"), find("vl"))
        assertEquals(listOf("Google Maps"), find("gm"))
    }

    @Test fun accentsDoNotHaveToBeTyped() {
        assertEquals(listOf("Café Finder"), find("cafe"))
        assertEquals(listOf("Café Finder"), find("café"))
    }

    @Test fun spacesDoNotHaveToMatch() {
        assertEquals(listOf("Whats App"), find("whatsapp"))
        assertEquals(listOf("YouTube"), find("you tube"))
    }

    @Test fun anyPartOfTheNameIsFoundAfterBetterMatches() {
        // "me" starts Messages, then the second word of Maps.me; it's only in the middle of Camera.
        assertEquals(listOf("Messages", "Maps.me", "Camera"), find("me"))
    }

    @Test fun somethingThatIsNotThereFindsNothing() {
        assertTrue(find("zzz").isEmpty())
        assertEquals(AppSearch.NO_MATCH, AppSearch.score("Clock", "lock screen"))
    }

    @Test fun oddCharactersDoNotCrash() {
        assertTrue(find("***").isEmpty())
        assertEquals(listOf("Maps.me", "Messages", "Camera"), find(".me"))
        assertEquals(emptyList<String>(), AppSearch.rank(emptyList<String>(), "a") { it })
    }

    @Test fun foldAndWords() {
        assertEquals("cafe finder", AppSearch.fold("Café Finder"))
        assertEquals(listOf("maps", "me"), AppSearch.words("maps.me"))
        assertEquals(emptyList<String>(), AppSearch.words(" - "))
    }
}
