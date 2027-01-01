package com.uruj.storagexray

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uruj.storagexray.bin.SafeBin
import com.uruj.storagexray.core.AppSize
import com.uruj.storagexray.core.Candidate
import com.uruj.storagexray.core.FileEntry
import com.uruj.storagexray.core.Rule
import com.uruj.storagexray.core.RuleTarget
import com.uruj.storagexray.core.Safety
import com.uruj.storagexray.core.Snapshot
import com.uruj.storagexray.data.Db
import com.uruj.storagexray.data.Prefs
import com.uruj.storagexray.data.Transfer
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The transfer file: save, bring back in, never twice, damaged files change nothing, the app's
 * own safe bin items survive, and a binned file can be put back after the move.
 */
@RunWith(AndroidJUnit4::class)
class TransferTest {
    private val dir get() = File(E2E.root, "XrayE2E/transfer")
    private val file get() = File(E2E.root, "XrayE2E/transfer-out/t.sxr")
    private val db get() = Db.get(E2E.ctx)
    private val prefs get() = Prefs(E2E.ctx)
    private val bin get() = SafeBin(E2E.ctx)
    private val day = 86_400_000L

    @Before fun setUp() { E2E.grantAccess(); wipe(); prefs.importedTransferId = "" }
    @After fun tearDown() { bin.purge(bin.items().filter { it.originalPath.contains("/XrayE2E/") }); wipe(); prefs.importedTransferId = "" }

    private fun wipe() { E2E.clean(dir, file.parentFile!!); clearDb() }

    /** A fresh install's empty database; the transfer file stays. */
    private fun clearDb() { val r = db.raw(); for (t in Db.TABLES) r.delete(t, null, null) }

    private fun counts() = Db.TABLES.associateWith { t -> db.raw().rawQuery("SELECT COUNT(*) FROM $t", null).use { it.moveToFirst(); it.getLong(0) } }

    private fun cand(f: File) = Candidate(FileEntry(f.absolutePath, f.length(), f.lastModified()), Safety.SAFE, "test")

    /** A month of history, rules, a budget, an event, a Power log line and two files in the safe bin. */
    private fun seed(now: Long) {
        for (d in 30 downTo 1) db.insertSnapshot(Snapshot(now - d * day, 128L shl 30, (40L shl 30) - d * (1L shl 26),
            mapOf("com.example.big" to AppSize("com.example.big", 100L shl 20, (2L shl 30) + d, 300L shl 20), "com.example.small" to AppSize("com.example.small", 10, 20, 5)),
            mapOf("/storage/emulated/0/DCIM" to (5L shl 30) + d, "/storage/emulated/0/Download" to (1L shl 30))), "background")
        db.upsertApps(mapOf("com.example.big" to "Big app", "com.example.small" to "Small app"), now)
        db.saveRule(Rule(name = "Old downloads", target = RuleTarget.entries.first(), olderThanDays = 60))
        db.setBudget("com.example.big", true, 3L shl 30)
        db.addEvent(now - day, "install", "Big app installed", 0, "com.example.big")
        db.logPower(now - day, "freeze", "com.example.small", "Froze Small app", "unfreeze")
        val res = bin.move(listOf(cand(E2E.bytes(File(dir, "a.bin"), 40_000)), cand(E2E.bytes(File(dir, "b.bin"), 20_000, seed = 2))), "Test")
        assertEquals(2, res.moved)
        prefs.binKeepDays = 14
        prefs.theme = "GEEK"
    }

    @Test fun savesAndBringsBackEverything() {
        val now = System.currentTimeMillis()
        seed(now)
        val before = counts()
        val m = Transfer.export(E2E.ctx, file, now)
        assertEquals(before, m.counts)
        assertEquals(2, m.binItems)
        // A fresh install: nothing recorded, other settings.
        clearDb(); prefs.binKeepDays = 7; prefs.theme = "DARK"
        val r = Transfer.import(E2E.ctx, file, now)
        assertTrue("import should succeed: $r", r is Transfer.Result.Done)
        assertEquals(before, counts())
        assertEquals(14, prefs.binKeepDays)
        assertEquals("GEEK", prefs.theme)
        assertEquals(m.transferId, prefs.importedTransferId)
        // A binned file can be put back by this app after the move, to its original place.
        val item = bin.items().first { it.originalPath.endsWith("/a.bin") }
        assertEquals(File(dir, "a.bin").absolutePath, bin.restore(item))
        assertEquals(40_000L, File(dir, "a.bin").length())
        prefs.theme = "DARK"
    }

    @Test fun sameFileNeverComesInTwice() {
        val now = System.currentTimeMillis()
        seed(now)
        Transfer.export(E2E.ctx, file, now)
        assertTrue(Transfer.import(E2E.ctx, file, now) is Transfer.Result.Done)
        val after = counts()
        assertTrue(Transfer.import(E2E.ctx, file, now) is Transfer.Result.Already)
        assertEquals(after, counts())
        prefs.theme = "DARK"
    }

    @Test fun damagedFileChangesNothing() {
        val now = System.currentTimeMillis()
        seed(now)
        Transfer.export(E2E.ctx, file, now)
        val before = counts()
        // Cut the file short: the zip no longer reads.
        val bytes = file.readBytes(); file.writeBytes(bytes.copyOf(bytes.size / 2))
        val r = Transfer.import(E2E.ctx, file, now)
        assertTrue("should fail: $r", r is Transfer.Result.Failed)
        assertEquals(before, counts())
        assertEquals("", prefs.importedTransferId)
        // Not a transfer file at all.
        file.writeText("hello")
        assertTrue(Transfer.import(E2E.ctx, file, now) is Transfer.Result.Failed)
        assertEquals(before, counts())
        prefs.theme = "DARK"
    }

    @Test fun keepsThisAppsOwnBinItemsAndNewerSnapshots() {
        val now = System.currentTimeMillis()
        seed(now)
        Transfer.export(E2E.ctx, file, now)
        val fileCounts = counts()
        // The new app recorded a little of its own before the file came in.
        clearDb()
        db.insertSnapshot(Snapshot(now + day, 128L shl 30, 30L shl 30, mapOf("com.example.big" to AppSize("com.example.big", 1, 2, 3))), "open")
        val own = bin.move(listOf(cand(E2E.bytes(File(dir, "own.bin"), 10_000, seed = 3))), "Test")
        assertEquals(1, own.moved)
        val r = Transfer.import(E2E.ctx, file, now)
        assertTrue("import should succeed: $r", r is Transfer.Result.Done)
        val after = counts()
        assertEquals(fileCounts["snapshots"]!! + 1, after["snapshots"])
        assertEquals(fileCounts["bin"]!! + 1, after["bin"])
        val ownItem = bin.items().first { it.originalPath.endsWith("/own.bin") }
        assertTrue(File(ownItem.binPath).exists())
        assertFalse("ids stay unique", bin.items().groupBy { it.id }.any { it.value.size > 1 })
        prefs.theme = "DARK"
    }
}
