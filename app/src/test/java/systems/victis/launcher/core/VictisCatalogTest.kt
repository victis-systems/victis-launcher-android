package systems.victis.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VictisCatalogTest {

    private val apps = VictisCatalog.apps

    @Test fun listsApps() {
        assertTrue(apps.isNotEmpty())
    }

    @Test fun eachAppAppearsOnce() {
        assertEquals(apps.size, apps.map { it.packageName }.toSet().size)
        assertEquals(apps.size, apps.map { it.name }.toSet().size)
        assertEquals(apps.size, apps.map { it.download }.toSet().size)
    }

    @Test fun downloadsAreApksOnTheVictisSite() {
        for (a in apps.filter { !it.webOnly }) {
            assertTrue(a.download, a.download.matches(Regex("""https://victis\.systems/apk/[a-z-]+\.apk""")))
        }
    }

    @Test fun webOnlyAppsOpenTheirVictisWebVersion() {
        for (a in apps.filter { it.webOnly }) {
            assertTrue(a.download, a.download.matches(Regex("""https://[a-z-]+\.victis\.systems/""")))
        }
    }

    @Test fun pagesAreVictisPagesOverHttps() {
        for (a in apps) {
            assertTrue(a.page, a.page.matches(Regex("""https://([a-z-]+\.)?victis\.systems/[a-z/-]*""")))
        }
    }

    @Test fun packagesAreVictisPackages() {
        for (a in apps) assertTrue(a.packageName, a.packageName.matches(Regex("""systems\.victis\.[a-z]+""")))
        assertFalse(apps.any { it.packageName == "systems.victis.launcher" })
    }

    @Test fun nothingPrivateIsListed() {
        val privateWords = listOf("pro", "analyze", "brain", "dream", "sleep", "dev", "job hunt", "legacy")
        for (a in apps) {
            val words = a.name.lowercase()
            for (w in privateWords) assertFalse("${a.name} looks like a private app ($w)", Regex("""\b$w\b""").containsMatchIn(words))
        }
    }

    @Test fun everyGroupShownHasApps() {
        val grouped = VictisCatalog.grouped()
        assertTrue(grouped.all { it.second.isNotEmpty() })
        assertEquals(apps.size, grouped.sumOf { it.second.size })
    }
}
