package io.github.gazzycodes.storagexray

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gazzycodes.storagexray.bin.SafeBin
import io.github.gazzycodes.storagexray.core.FileEntry
import io.github.gazzycodes.storagexray.shrink.Shrinker
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShrinkTest {
    private val dir get() = File(E2E.root, "Pictures/XrayE2E")
    @Before fun setUp() { E2E.grantAccess(); E2E.clean(dir) }
    @After fun tearDown() {
        E2E.clean(dir)
        SafeBin(E2E.ctx).let { b -> b.purge(b.items().filter { it.originalPath.contains("/XrayE2E/") }) }
    }

    @Test fun bigPhotoGetsSmallerAndOriginalGoesToBin(): Unit = runBlocking {
        val f = E2E.photo(File(dir, "big.jpg"), 3000, 2000, quality = 100)
        val before = f.length()
        val r = Shrinker(E2E.ctx).photo(FileEntry(f.absolutePath, before, f.lastModified()))
        assertNull(r.error)
        assertNotNull(r.newSize)
        assertTrue("now ${f.length()}, was $before", f.length() < before * 0.8)
        assertTrue(SafeBin(E2E.ctx).items().any { it.originalPath == f.absolutePath && it.size == before })
    }

    @Test fun alreadySmallPhotoIsLeftAlone(): Unit = runBlocking {
        val f = E2E.photo(File(dir, "small.jpg"), 800, 600, quality = 60)
        val before = f.length()
        val r = Shrinker(E2E.ctx).photo(FileEntry(f.absolutePath, before, f.lastModified()))
        assertNull(r.newSize)
        assertEquals(before, f.length())
    }
}
