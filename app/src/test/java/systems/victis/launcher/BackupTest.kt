package systems.victis.launcher

import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import systems.victis.launcher.core.StepLedger

class BackupTest {
    private fun file(vararg lines: String) = (listOf("victis-launcher-backup 1") + lines).joinToString("\n", postfix = "\n").toByteArray()

    private fun storeWith(vararg values: Pair<String, Any>): Store {
        val prefs = FakePrefs()
        values.forEach { (k, v) -> prefs.map[k] = v }
        return Store(prefs)
    }

    private fun backupOf(store: Store): ByteArray = ByteArrayOutputStream().also { Backup.write(store, it) }.toByteArray()

    @Test fun roundTripKeepsEverything() {
        val ledger = "v1\nlast=-1,0,0\nmoved=5\nd 2026-12-04 1234\n"
        val store = storeWith("goal" to 9000, "all_day" to true, "bed_start" to 0L, "favorites" to "a/b/0\nc/d/0", Store.LEDGER to ledger)
        val back = Store(FakePrefs())
        assertTrue(Backup.read(back, backupOf(store).inputStream()))
        assertEquals(store.prefs.all, back.prefs.all)
    }

    @Test fun aWordWhereANumberBelongsIsLeftOutAndTheAppStillReadsIt() {
        // Before: "goal" came back as a String and every read of the goal threw ClassCastException,
        // crashing the home screen each time it opened.
        val back = Store(FakePrefs())
        assertTrue(Backup.read(back, file("s\tgoal\tseven thousand", "b\tall_day\t1", "i\tsteps.ledger\t5", "i\tstride\t80").inputStream()))
        assertFalse(back.prefs.contains("goal"))
        assertFalse(back.prefs.contains("all_day"))
        assertFalse(back.prefs.contains("steps.ledger"))
        assertEquals(7000, back.stepGoal)
        assertEquals(80, back.strideCm)
        assertEquals(0, back.ledger().days.size)
    }

    @Test fun aFileCutShortIsRefusedAndChangesNothing() {
        val store = storeWith("goal" to 9000, Store.LEDGER to "v1\nd 2026-12-04 1234\n")
        val whole = backupOf(storeWith("goal" to 12000, Store.LEDGER to "v1\nd 2026-12-01 5\nd 2026-12-04 1234\n"))
        val cut = whole.copyOf(whole.size - 7)
        assertFalse(Backup.read(store, cut.inputStream()))
        assertEquals(9000, store.stepGoal)
        assertEquals(1234, store.ledger().steps("2026-12-04"))
    }

    @Test fun aHugeFileIsRefusedWithoutReadingItAll() {
        var served = 0L
        val endless = object : InputStream() {
            override fun read(): Int { served++; return 'a'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int { java.util.Arrays.fill(b, off, off + len, 'a'.code.toByte()); served += len; return len }
        }
        val store = storeWith("goal" to 9000)
        assertFalse(Backup.read(store, endless))
        assertTrue(served <= Backup.MAX_BYTES + 8192)
        assertEquals(9000, store.stepGoal)
    }

    @Test fun notABackupIsRefused() {
        assertNull(Backup.parse("hello\n".toByteArray()))
        assertNull(Backup.parse(ByteArray(0)))
        assertNull(Backup.parse(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0, 0)))
    }

    @Test fun aByteOrderMarkFromAnEditorIsFine() {
        val withBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + file("i\tgoal\t8000")
        assertEquals(8000, Backup.parse(withBom)!!["goal"])
    }

    @Test fun windowsLineEndingsStillLoad() {
        val crlf = "victis-launcher-backup 1\r\ni\tgoal\t8000\r\ns\tfavorites\ta/b/0\r\n".toByteArray()
        val v = Backup.parse(crlf)!!
        assertEquals(8000, v["goal"])
        assertEquals("a/b/0", v["favorites"])
    }

    @Test fun badValuesAreSkippedNotCrashing() {
        val v = Backup.parse(file("i\tgoal\t99999999999", "l\tbed_start\tsoon", "b\tasked_steps\tmaybe", "x\tgoal\t1", "\t\t", "s\t\tno key", "ii\tgoal\t5"))!!
        assertTrue(v.isEmpty())
    }

    @Test fun loadingABackupForgetsTheOldPhonesCounter() {
        // The backup's last reading: counter 2,000 on the old phone. The new phone has been up for weeks
        // and its counter reads 60,000. Before, the next reading compared the two and could add tens of
        // thousands of steps that were never walked.
        val old = StepLedger(lastCounter = 2000, lastTimeMs = 1_800_000_000_000L, lastBootMs = 1_799_990_000_000L)
        old.days["2026-12-04"] = 4321
        val back = Store(FakePrefs())
        assertTrue(Backup.read(back, backupOf(storeWith(Store.LEDGER to old.save())).inputStream()))
        val ledger = back.ledger()
        assertEquals(-1, ledger.lastCounter)
        assertEquals(4321, ledger.steps("2026-12-04"))
    }

    @Test fun unknownSettingsFromANewerVersionComeThrough() {
        val v = Backup.parse(file("i\tsomething_new\t3"))!!
        assertEquals(3, v["something_new"])
    }

    @Test fun theCopyKeptBeforeLoadingBringsEverythingBack() {
        val mine = storeWith("goal" to 9000, "all_day" to true, "bed_start" to 0L, "favorites" to "a/b/0\nc/d/0")
        val before = HashMap(mine.prefs.all)
        val kept = Backup.text(mine)
        assertTrue(Backup.read(mine, file("i\tgoal\t4000", "s\tfavorites\tx/y/0").inputStream()))
        assertEquals(4000, mine.prefs.all["goal"])
        // Bring back loads the kept copy: everything is as it was before the backup was loaded.
        assertTrue(Backup.read(mine, kept.toByteArray().inputStream()))
        assertEquals(before, mine.prefs.all)
    }
}
