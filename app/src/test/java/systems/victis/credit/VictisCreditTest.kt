package systems.victis.credit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VictisCreditTest {
    @Test
    fun opensExactlyTheVictisSiteWithNothingAdded() {
        assertEquals("https://victis.systems", VictisCredit.URL)
        assertFalse(VictisCredit.URL.contains('?'))
        assertFalse(VictisCredit.URL.contains('#'))
    }

    @Test
    fun saysWhoMadeItAndWhereTheTapGoes() {
        assertEquals("Created by Victis Systems", VictisCredit.TEXT)
        assertEquals("Created by Victis Systems, opens victis.systems in your browser", VictisCredit.DESCRIPTION)
    }
}
