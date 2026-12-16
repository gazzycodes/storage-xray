package io.github.gazzycodes.storagexray

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gazzycodes.storagexray.core.FinderKind
import io.github.gazzycodes.storagexray.core.Units
import io.github.gazzycodes.storagexray.data.Db
import io.github.gazzycodes.storagexray.scan.FileScanner
import io.github.gazzycodes.storagexray.scan.Finders
import io.github.gazzycodes.storagexray.scan.PhotoAnalyzer
import io.github.gazzycodes.storagexray.scan.Snapshotter
import io.github.gazzycodes.storagexray.scan.Volumes
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanAndFindTest {
    private val base get() = File(E2E.root, "XrayE2E/scan")
    private val download get() = File(E2E.root, "Download/XrayE2E")
    private val whatsapp get() = File(E2E.root, "WhatsApp/Media/WhatsApp Images")
    private val camera get() = File(E2E.root, "DCIM/XrayE2E")

    @Before fun setUp() { E2E.grantAccess(); tearDown() }
    @After fun tearDown() { E2E.clean(base, download, File(E2E.root, "WhatsApp"), camera) }

    @Test fun scannerCountsSizesAndSkipsTheBin(): Unit = runBlocking {
        E2E.bytes(File(base, "a/b/c/deep.bin"), 30_000)
        E2E.bytes(File(base, "a/top.bin"), 20_000)
        File(base, "empty/inner").mkdirs()
        E2E.bytes(File(E2E.root, ".StorageXrayBin/999__hidden.bin"), 10_000)
        val s = FileScanner().scan(Volumes.list(E2E.ctx))
        assertEquals(50_000L, s.folderSizes[File(base, "a").absolutePath])
        assertEquals(30_000L, s.folderSizes[File(base, "a/b").absolutePath])
        assertEquals(2, s.folderCounts[File(base, "a").absolutePath])
        assertTrue(s.files.none { it.path.contains("/.StorageXrayBin/") })
        assertTrue(s.emptyFolders.any { it.endsWith("XrayE2E/scan/empty/inner") })
        File(E2E.root, ".StorageXrayBin/999__hidden.bin").delete()
    }

    @Test fun findsCopiesOldDownloadsBlurAndEmptyFolders(): Unit = runBlocking {
        // Both copies sit in Download, so they count as same-place copies (one copy in another
        // folder would make it a cross-app copy instead).
        val payload = E2E.bytes(File(download, "report.pdf"), 200_000, seed = 42)
        payload.copyTo(File(download, "report (1).pdf"))
        val shot = E2E.photo(File(camera, "IMG_1.jpg"), seed = 3)
        shot.copyTo(File(whatsapp, "IMG-20240101-WA0001.jpg"))
        val old = E2E.bytes(File(download, "old-installer.zip"), 80_000, seed = 9)
        old.setLastModified(System.currentTimeMillis() - 90 * Units.DAY_MS)
        E2E.photo(File(camera, "IMG_blur.jpg"), sharp = false)
        File(download, "nothing/here").mkdirs()

        val vols = Volumes.list(E2E.ctx)
        val s = FileScanner().scan(vols)
        val r = Finders(E2E.ctx.packageManager, PhotoAnalyzer(Db.get(E2E.ctx))).run(s)

        val dups = r.group(FinderKind.DUPLICATES)?.candidates?.map { it.file.path } ?: emptyList()
        assertTrue("one of the two reports is an extra copy: $dups", dups.any { it.startsWith(download.absolutePath) && it.endsWith(".pdf") })
        assertFalse("never both copies", dups.containsAll(listOf(File(download, "report.pdf").absolutePath, File(download, "report (1).pdf").absolutePath)))

        val cross = r.group(FinderKind.CROSS_APP)?.candidates?.map { it.file.path } ?: emptyList()
        assertTrue("the WhatsApp copy of a camera photo: $cross", cross.any { it.contains("WhatsApp") })
        assertFalse("the camera original is kept", cross.contains(shot.absolutePath))

        val oldDl = r.group(FinderKind.OLD_DOWNLOADS)?.candidates?.map { it.file.path } ?: emptyList()
        assertTrue(oldDl.contains(old.absolutePath))

        val blurry = r.group(FinderKind.BLURRY)?.candidates?.map { it.file.path } ?: emptyList()
        assertTrue("blurry: $blurry", blurry.any { it.endsWith("IMG_blur.jpg") })
        assertFalse(blurry.any { it.endsWith("IMG_1.jpg") })

        val empty = r.group(FinderKind.EMPTY_FOLDERS)?.candidates?.map { it.file.path } ?: emptyList()
        assertTrue(empty.any { it.endsWith("Download/XrayE2E/nothing/here") || it.endsWith("Download/XrayE2E/nothing") })

        assertNotNull(r.chats.keys.firstOrNull())
        // Nothing under Android/data is ever offered.
        assertTrue(r.groups.flatMap { it.candidates }.none { it.file.path.contains("/Android/data/") })
    }

    @Test fun snapshotsAreStoredAndRead(): Unit = runBlocking {
        val db = Db.get(E2E.ctx)
        val before = db.snapshotCount()
        val s = FileScanner().scan(Volumes.list(E2E.ctx))
        val snap = Snapshotter(E2E.ctx).take("test", s)
        assertTrue(snap.totalBytes > 0)
        assertEquals(before + 1, db.snapshotCount())
        assertTrue(db.usedSeries(0).isNotEmpty())
        assertTrue("installed apps are measured with usage access", snap.apps.isNotEmpty())
    }
}
