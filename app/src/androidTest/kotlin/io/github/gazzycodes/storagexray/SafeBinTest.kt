package io.github.gazzycodes.storagexray

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gazzycodes.storagexray.bin.SafeBin
import io.github.gazzycodes.storagexray.core.Candidate
import io.github.gazzycodes.storagexray.core.FileEntry
import io.github.gazzycodes.storagexray.core.Safety
import io.github.gazzycodes.storagexray.data.Db
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SafeBinTest {
    private val dir get() = File(E2E.root, "XrayE2E/bin")
    private val bin get() = SafeBin(E2E.ctx)

    @Before fun setUp() { E2E.grantAccess(); E2E.clean(dir) }
    @After fun tearDown() { E2E.clean(dir); bin.purge(bin.items().filter { it.originalPath.contains("/XrayE2E/") }) }

    private fun cand(f: File, folder: Boolean = false) =
        Candidate(FileEntry(f.absolutePath, if (folder) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length(), f.lastModified()), Safety.SAFE, "test", isFolder = folder)

    @Test fun moveRestoreAndPurge() {
        val f = E2E.bytes(File(dir, "a.bin"), 50_000)
        val res = bin.move(listOf(cand(f)), "Test")
        assertEquals(1, res.moved)
        assertFalse("original should be gone", f.exists())
        val item = bin.items().first { it.id == res.ids.single() }
        assertTrue("file should be in the bin", File(item.binPath).exists())
        assertTrue(item.binPath.contains(".StorageXrayBin"))
        assertEquals(f.absolutePath, bin.restore(item))
        assertTrue(f.exists())
        assertEquals("restored file size", 50_000L, f.length())
        assertTrue(bin.items().none { it.id == item.id })

        val res2 = bin.move(listOf(cand(f)), "Test")
        val item2 = bin.items().first { it.id == res2.ids.single() }
        assertEquals("second move size", 50_000L, item2.size)
        assertTrue("bin copy exists before purge", File(item2.binPath).exists())
        assertEquals("bytes freed by purge", 50_000L, bin.purge(listOf(item2)))
        assertFalse(File(item2.binPath).exists())
        assertFalse(f.exists())
    }

    @Test fun restoreNeverOverwrites() {
        val f = E2E.bytes(File(dir, "photo.jpg"), 20_000, seed = 1)
        val res = bin.move(listOf(cand(f)), "Test")
        E2E.bytes(f, 10_000, seed = 2) // a new file now has the same name
        val item = bin.items().first { it.id == res.ids.single() }
        val target = bin.restore(item)
        assertNotNull(target)
        assertTrue(target != f.absolutePath)
        assertEquals(10_000L, f.length())
        assertEquals(20_000L, File(target!!).length())
    }

    @Test fun wholeFolders() {
        val folder = File(dir, "leftover").apply { mkdirs() }
        E2E.bytes(File(folder, "x/1.bin"), 4_000); E2E.bytes(File(folder, "2.bin"), 6_000)
        val res = bin.move(listOf(cand(folder, folder = true)), "Test")
        assertEquals(1, res.moved)
        assertFalse(folder.exists())
        val item = bin.items().first { it.id == res.ids.single() }
        assertTrue(item.isFolder)
        assertEquals(10_000L, item.size)
        bin.restore(item)
        assertTrue(File(folder, "x/1.bin").exists())
    }

    @Test fun missingFileIsReportedNotCrashed() {
        val ghost = File(dir, "never-existed.bin")
        val res = bin.move(listOf(Candidate(FileEntry(ghost.absolutePath, 10, 0), Safety.SAFE, "test")), "Test")
        assertEquals(0, res.moved)
        assertEquals(listOf(ghost.absolutePath), res.failed)
    }

    @Test fun recoversAfterACrashMidMove() {
        // A row reserved but never confirmed, with the file already renamed into the bin.
        val db = Db.get(E2E.ctx)
        val f = E2E.bytes(File(dir, "crash.bin"), 12_000)
        val now = System.currentTimeMillis()
        val id = db.reserveBin(f.absolutePath, f.length(), now, now + 86_400_000, "Test", false)
        val binDir = File(E2E.root, ".StorageXrayBin").apply { mkdirs() }
        val moved = File(binDir, "${id}__crash.bin")
        assertTrue(f.renameTo(moved))
        bin.recover()
        val item = bin.items().firstOrNull { it.id == id }
        assertNotNull("the bin should keep the file it holds", item)
        assertEquals(moved.absolutePath, item!!.binPath)
        bin.restore(item)
        assertTrue(f.exists())
    }
}
