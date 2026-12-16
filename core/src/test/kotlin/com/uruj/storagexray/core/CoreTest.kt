package com.uruj.storagexray.core

import org.junit.Assert.*
import org.junit.Test
import com.uruj.storagexray.core.Units.DAY_MS
import com.uruj.storagexray.core.Units.GB
import com.uruj.storagexray.core.Units.MB

class UnitsTest {
    @Test fun formats() {
        assertEquals("0 B", Units.bytes(0))
        assertEquals("999 B", Units.bytes(999))
        assertEquals("1 kB", Units.bytes(1000))
        assertEquals("1.5 MB", Units.bytes(1_500_000))
        assertEquals("250 MB", Units.bytes(250 * MB))
        assertEquals("1.2 GB", Units.bytes(1_234_000_000))
        assertEquals("128 GB", Units.bytes(128 * GB))
        assertEquals("+2 GB", Units.delta(2 * GB))
        assertEquals("-300 MB", Units.delta(-300 * MB))
        assertEquals("no change", Units.delta(0))
        assertEquals("-1.5 GB", Units.bytes(-1_500_000_000))
    }
}

class ClassifierTest {
    @Test fun whatsappModernAndLegacy() {
        val c = Classifier.classify("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent/IMG-20240101-WA0001.jpg")
        assertEquals(ChatApp.WHATSAPP, c.chat); assertEquals(ChatKind.IMAGES, c.chatKind); assertTrue(c.sent); assertEquals(Category.CHATS, c.category)
        val v = Classifier.classify("WhatsApp/Media/WhatsApp Video/VID-1.mp4")
        assertEquals(ChatKind.VIDEOS, v.chatKind); assertFalse(v.sent)
        val vn = Classifier.classify("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/202401/PTT-1.opus")
        assertEquals(ChatKind.VOICE_NOTES, vn.chatKind)
        val b = Classifier.classify("Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Documents/x.pdf")
        assertEquals(ChatApp.WHATSAPP_BUSINESS, b.chat); assertEquals(ChatKind.DOCUMENTS, b.chatKind)
        val db = Classifier.classify("Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db.crypt14")
        assertEquals(ChatKind.OTHER, db.chatKind)
    }

    @Test fun telegram() {
        assertEquals(ChatKind.VIDEOS, Classifier.classify("Telegram/Telegram Video/a.mp4").chatKind)
        assertEquals(ChatKind.DOCUMENTS, Classifier.classify("Android/media/org.telegram.messenger/Telegram/Telegram Documents/a.zip").chatKind)
    }

    @Test fun cameraScreenshotsDownloads() {
        assertTrue(Classifier.classify("DCIM/Camera/IMG_1.jpg").camera)
        assertTrue(Classifier.classify("DCIM/Screenshots/Screenshot_2024.png").screenshot)
        assertFalse(Classifier.classify("DCIM/Screenshots/Screenshot_2024.png").camera)
        assertTrue(Classifier.classify("Pictures/Screenshots/a.png").screenshot)
        val d = Classifier.classify("Download/movie.mkv")
        assertTrue(d.download); assertEquals(Category.DOWNLOADS, d.category)
        assertEquals(Category.APKS, Classifier.classify("Download/app.apk").category)
        assertEquals(Category.AUDIO, Classifier.classify("Music/song.mp3").category)
        assertEquals(Category.OTHER, Classifier.classify("foo/bar.bin").category)
        assertTrue(Classifier.classify(".hidden/x/a.jpg").hidden)
        assertEquals(MediaType.OTHER, Classifier.classify("noextension").media)
    }
}

class GrowthTest {
    private fun snap(t: Long, free: Long, vararg apps: AppSize, folders: Map<String, Long> = emptyMap()) =
        Snapshot(t, 128 * GB, free, apps.associateBy { it.pkg }, folders)

    @Test fun appChangesSplitParts() {
        val a = snap(0, 50 * GB, AppSize("s", 100 * MB, 1 * GB, 800 * MB))
        val b = snap(DAY_MS, 48 * GB, AppSize("s", 110 * MB, 3 * GB, 2500 * MB), AppSize("n", 50 * MB, 10 * MB, 0))
        val ch = Growth.appChanges(a, b)
        val s = ch.first { it.key == "s" }
        assertEquals(2010 * MB, s.delta)
        assertEquals(10 * MB, s.appDelta)
        assertEquals(1700 * MB, s.cacheDelta)
        assertEquals(300 * MB, s.dataDelta)
        assertEquals("cache", s.mainPart)
        assertTrue(ch.first { it.key == "n" }.isNew)
        assertEquals("s", ch.first().key)
    }

    @Test fun goneApp() {
        val a = snap(0, 1, AppSize("x", 1, 2, 0)); val b = snap(1, 1)
        assertTrue(Growth.appChanges(a, b).single().isGone)
    }

    @Test fun baselinePicksOlderOrOldest() {
        val h = listOf(snap(10, 0), snap(20, 0), snap(30, 0))
        assertEquals(20, Growth.baseline(h, 25)!!.time)
        assertEquals(10, Growth.baseline(h, 5)!!.time)
        assertNull(Growth.baseline(emptyList(), 5))
        assertTrue(Growth.recentAppChanges(listOf(snap(1, 0)), DAY_MS).isEmpty())
    }

    @Test fun onlyGrowsAndPerDay() {
        val up = (0..5).map { Point(it * DAY_MS, 1 * GB + it * 100 * MB) }
        assertTrue(Growth.onlyGrows(up))
        assertEquals(100 * MB, Growth.perDay(up))
        val dips = up.toMutableList().also { it[3] = Point(3 * DAY_MS, 500 * MB) }
        assertFalse(Growth.onlyGrows(dips))
        assertFalse(Growth.onlyGrows(up.take(3)))
        assertEquals(0, Growth.perDay(listOf(Point(0, 0), Point(1000, 5))))
    }

    @Test fun jumpsAndWeekday() {
        val h = listOf(snap(0, 0, AppSize("a", 0, 1 * GB, 0)), snap(DAY_MS, 0, AppSize("a", 0, 3 * GB, 0)))
        assertEquals("a", Growth.jumps(h).single().second.key)
        // 5 Jan 1970 was a Monday.
        val mon = 4 * DAY_MS + DAY_MS / 2
        val wd = Growth.byWeekday(listOf(Point(mon - DAY_MS, 0), Point(mon, 7 * GB)), 0)
        assertEquals(7 * GB, wd[0])
    }
}

class RefillTest {
    private fun p(day: Double, mb: Long) = Point((day * DAY_MS).toLong(), mb * MB)

    @Test fun dataBucketCatchesCacheKeptInData() {
        // Spotify: 2 GB of downloads plus a 720 MB song cache in its data. Clearing the cache drops data by 27%.
        val s = listOf(p(0.0, 2720), p(1.0, 2000), p(2.5, 2600), p(4.0, 2720), p(5.0, 2010), p(6.0, 2700))
        val r = Refill.analyse(s, 7 * DAY_MS, RefillBucket.DATA)
        assertEquals(RefillVerdict.REFILLER, r.verdict)
        assertEquals(RefillBucket.DATA, r.bucket)
        // The cache-bucket rule would miss it: data never fell to 40%.
        assertEquals(RefillVerdict.UNKNOWN, Refill.analyse(s, 7 * DAY_MS).verdict)
        val t = InsightEngine.refillText(r, "com.spotify.music", "Spotify")
        assertEquals("Clearing Spotify doesn't last", t.title)
        assertTrue(t.body, t.body.contains("song cache inside its data") && t.body.contains("2 times"))
        assertEquals(Confidence.MEASURED, t.confidence)
    }

    @Test fun unknownAppDataRefillIsOnlyLikely() {
        val r = Refill.analyse(listOf(p(0.0, 1000), p(1.0, 400), p(2.0, 950)), 3 * DAY_MS, RefillBucket.DATA)
        assertEquals(RefillVerdict.LIKELY_REFILLER, r.verdict)
        val t = InsightEngine.refillText(r, "x.y", "Chatty")
        assertEquals(Confidence.LIKELY, t.confidence)
        assertTrue(t.body, t.body.contains("If you deleted downloads or chats on purpose"))
    }

    @Test fun deletingRealDataDoesNotLookLikeARefill() {
        // Deleted 1.5 GB of downloads and it stayed gone: clearing helped, not a refill.
        val kept = listOf(p(0.0, 3000), p(1.0, 1500), p(4.0, 1550), p(10.0, 1600))
        assertEquals(RefillVerdict.CLEARING_HELPS, Refill.analyse(kept, 11 * DAY_MS, RefillBucket.DATA).verdict)
        // Small drops in big data, like one chat deleted, are ignored.
        val small = listOf(p(0.0, 5000), p(1.0, 4920), p(2.0, 5000))
        assertEquals(RefillVerdict.UNKNOWN, Refill.analyse(small, 3 * DAY_MS, RefillBucket.DATA).verdict)
        // A reinstall between two snapshots is the app starting over, not a clear.
        val reinstall = listOf(p(0.0, 1000), p(2.0, 10), p(3.0, 900))
        assertEquals(RefillVerdict.UNKNOWN, Refill.analyse(reinstall, 4 * DAY_MS, RefillBucket.DATA, reinstalledAt = DAY_MS).verdict)
    }

    @Test fun dropInsideItsWeekIsWatchedWithProgress() {
        // Spotify cleared today: data fell 720 MB, and 180 MB has come back.
        val s = listOf(p(0.0, 2720), p(1.0, 2000), p(1.5, 2180))
        val r = Refill.analyse(s, (1.5 * DAY_MS).toLong(), RefillBucket.DATA)
        assertEquals(RefillVerdict.UNKNOWN, r.verdict)
        assertNotNull(r.pending)
        assertEquals(0.25, r.pendingBack, 0.01)
        val t = InsightEngine.watchText(r, "com.spotify.music", "Spotify", (1.5 * DAY_MS).toLong())!!
        assertEquals("Watching Spotify for a refill", t.title)
        assertTrue(t.body, t.body.startsWith("Its song cache (kept in its data) dropped by 720 MB today. It's back to 25% of that so far."))
        // The insight shows only while no refiller card covers the app.
        val snap = Snapshot((1.5 * DAY_MS).toLong(), 100 * GB, 50 * GB)
        val cards = InsightEngine.build(InsightInput(listOf(snap), mapOf("com.spotify.music" to "Spotify"), emptyMap(), emptyMap(),
            snap.time, 0, watching = mapOf("com.spotify.music" to r)))
        assertEquals(1, cards.count { it.kind == InsightKind.WATCHING })
        // A week later with no refill, the watch ends and clearing counts as having helped.
        val late = Refill.analyse(s, 9 * DAY_MS, RefillBucket.DATA)
        assertEquals(null, late.pending)
        assertEquals(RefillVerdict.CLEARING_HELPS, late.verdict)
        // Once it is back, there is a refill and no watch.
        val back = Refill.analyse(s + p(3.0, 2600), 3 * DAY_MS, RefillBucket.DATA)
        assertEquals(null, back.pending)
        assertEquals(RefillVerdict.LIKELY_REFILLER, back.verdict)
    }

    @Test fun stoppedBackgroundSnapshotsAreSaid() {
        val now = 10 * DAY_MS
        val snap = Snapshot(now, 100 * GB, 50 * GB)
        fun cards(first: Long, bg: Long) = InsightEngine.build(InsightInput(listOf(snap), emptyMap(), emptyMap(), emptyMap(), now, 0,
            lastBackground = bg, firstSnapshot = first)).filter { it.kind == InsightKind.PAUSED }
        assertEquals(1, cards(now - 3 * DAY_MS, now - 2 * DAY_MS).size)
        assertEquals(0, cards(now - 3 * DAY_MS, now - 5 * Units.HOUR_MS).size)
        assertEquals(0, cards(now - 3 * Units.HOUR_MS, 0).size) // first day: too early to tell
    }

    @Test fun pickPrefersTheStrongerBucketAndCacheOnATie() {
        val cache = Refill.analyse(listOf(p(0.0, 1000), p(1.0, 10), p(3.0, 800)), 4 * DAY_MS)
        val data = Refill.analyse(listOf(p(0.0, 2000), p(1.0, 1000), p(3.0, 1900)), 4 * DAY_MS, RefillBucket.DATA)
        assertEquals(RefillBucket.CACHE, Refill.pick(cache, data)!!.bucket)
        val none = Refill.analyse(emptyList(), 0)
        assertEquals(RefillBucket.DATA, Refill.pick(none, data)!!.bucket)
        assertEquals(null, Refill.pick(null, null))
    }

    @Test fun refillerAfterTwoRefills() {
        val s = listOf(p(0.0, 2000), p(1.0, 2100), p(1.2, 10), p(2.0, 900), p(3.5, 1600), p(5.0, 2000), p(5.1, 5), p(6.0, 1500))
        val r = Refill.analyse(s, (7 * DAY_MS))
        assertEquals(RefillVerdict.REFILLER, r.verdict)
        assertEquals(2, r.events.size)
        assertNotNull(r.typicalDays)
    }

    @Test fun clearingHelps() {
        val s = listOf(p(0.0, 1000), p(1.0, 50), p(4.0, 100), p(9.0, 120))
        assertEquals(RefillVerdict.CLEARING_HELPS, Refill.analyse(s, (10 * DAY_MS)).verdict)
    }

    @Test fun smallCachesAndNoClearsAreUnknown() {
        assertEquals(RefillVerdict.UNKNOWN, Refill.analyse(listOf(p(0.0, 30), p(1.0, 1), p(2.0, 30)), 3 * DAY_MS).verdict)
        assertEquals(RefillVerdict.UNKNOWN, Refill.analyse(listOf(p(0.0, 300), p(1.0, 320)), 3 * DAY_MS).verdict)
        assertEquals(RefillVerdict.UNKNOWN, Refill.analyse(emptyList(), 0).verdict)
    }

    @Test fun likelyAfterOneRefillOutsideWindowIgnored() {
        val once = listOf(p(0.0, 1000), p(1.0, 10), p(3.0, 800))
        assertEquals(RefillVerdict.LIKELY_REFILLER, Refill.analyse(once, 4 * DAY_MS).verdict)
        val late = listOf(p(0.0, 1000), p(1.0, 10), p(9.0, 800))
        assertEquals(RefillVerdict.CLEARING_HELPS, Refill.analyse(late, 10 * DAY_MS).verdict)
    }
}

class ForecastTest {
    private fun snaps(days: Int, freeStart: Long, perDay: Long) = (0..days).map {
        Snapshot(it * DAY_MS, 128 * GB, freeStart - it * perDay)
    }

    @Test fun fillingUp() {
        val f = Forecast.forecast(snaps(6, 10 * GB, 500 * MB))
        assertTrue(f is ForecastResult.FillingUp)
        f as ForecastResult.FillingUp
        assertEquals(500 * MB, f.perDay)
        // free at day 6 = 7 GB; 6.5 GB of room at 0.5 GB/day = 13 days later.
        assertEquals(19 * DAY_MS, f.fullAt)
        assertFalse(f.alreadyFull)
    }

    @Test fun steadyNotEnoughAndFull() {
        assertTrue(Forecast.forecast(snaps(6, 10 * GB, 1 * MB)) is ForecastResult.Steady)
        assertTrue(Forecast.forecast(snaps(1, 10 * GB, 1 * GB)) is ForecastResult.NotEnoughData)
        assertTrue(Forecast.forecast(emptyList()) is ForecastResult.NotEnoughData)
        val full = Forecast.forecast(snaps(5, 3 * GB, 600 * MB)) as ForecastResult.FillingUp
        assertTrue(full.alreadyFull)
        // Shrinking usage is steady.
        assertTrue(Forecast.forecast(snaps(6, 10 * GB, -1 * GB)) is ForecastResult.Steady)
    }

    @Test fun slopeEdgeCases() {
        assertEquals(0.0, Forecast.slope(listOf(Point(5, 1), Point(5, 9))), 0.0)
        assertEquals(2.0, Forecast.slope(listOf(Point(0, 0), Point(1, 2), Point(2, 4))), 1e-9)
    }
}

class DuplicateTest {
    private fun f(path: String, size: Long, mod: Long = 0) = FileEntry(path, size, mod)

    @Test fun findsAndKeepsCameraOriginal() {
        val files = listOf(
            f("/s/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent/a.jpg", 50_000, 5),
            f("/s/DCIM/Camera/IMG_1.jpg", 50_000, 9),
            f("/s/Download/a(1).jpg", 50_000, 1),
            f("/s/Download/other.jpg", 50_000, 1),
            f("/s/tiny1", 10, 1), f("/s/tiny2", 10, 1),
        )
        val content = mapOf(
            files[0].path to "A", files[1].path to "A", files[2].path to "A", files[3].path to "B",
            files[4].path to "T", files[5].path to "T",
        )
        val finder = DuplicateFinder({ content[it.path]?.take(1) }, { content[it.path] })
        val groups = finder.find(files)
        assertEquals(1, groups.size)
        assertEquals("/s/DCIM/Camera/IMG_1.jpg", groups[0].keep.path)
        assertEquals(100_000, groups[0].wasted)
        assertEquals(2, groups[0].extras.size)
    }

    @Test fun unreadableAndSamePathSkipped() {
        val a = f("/x/a", 20_000); val b = f("/x/b", 20_000)
        assertTrue(DuplicateFinder({ null }, { "h" }).find(listOf(a, b)).isEmpty())
        assertTrue(DuplicateFinder({ "q" }, { "h" }).find(listOf(a, a)).isEmpty())
        assertTrue(DuplicateFinder({ "q" }, { "h" }).find(listOf(a, b), cancelled = { true }).isEmpty())
    }

    @Test fun keeperPrefersOldestWithinSameRank() {
        val k = Keeper.pick(listOf(f("/s/Pictures/b.jpg", 1, 20), f("/s/Pictures/a.jpg", 1, 10)))
        assertEquals("/s/Pictures/a.jpg", k.path)
    }
}

class ImageMathTest {
    @Test fun dHashAndHamming() {
        val grad = IntArray(72) { (it % 9) * 20 }     // left to right brighter: no bit set
        val rev = IntArray(72) { 200 - (it % 9) * 20 }  // darker: all bits set
        assertEquals(0L, ImageMath.dHash(grad))
        assertEquals(-1L, ImageMath.dHash(rev))
        assertEquals(64, ImageMath.hamming(0L, -1L))
        assertEquals(0, ImageMath.hamming(5L, 5L))
    }

    @Test(expected = IllegalArgumentException::class) fun dHashWrongSize() { ImageMath.dHash(IntArray(10)) }

    @Test fun sharpnessFlatVsEdges() {
        val w = 32; val h = 32
        val flat = IntArray(w * h) { 128 }
        val checker = IntArray(w * h) { i -> if (((i % w) + (i / w)) % 2 == 0) 0 else 255 }
        assertEquals(0.0, ImageMath.laplacianVariance(flat, w, h), 1e-9)
        assertTrue(ImageMath.laplacianVariance(checker, w, h) > ImageMath.BLURRY_BELOW)
        assertEquals(0.0, ImageMath.laplacianVariance(IntArray(4), 2, 2), 0.0)
        assertEquals(128.0, ImageMath.meanBrightness(flat), 1e-9)
    }

    @Test fun similarGroupsByTimeAndDistance() {
        fun pp(path: String, t: Long, hash: Long, sharp: Double, size: Long = 1000) = PhotoPrint(FileEntry(path, size, t), hash, sharp)
        val prints = listOf(
            pp("a", 0, 0b1111L, 100.0), pp("b", 1000, 0b0111L, 300.0), pp("c", 2000, -1L, 50.0),
            pp("d", 60 * 60_000L, 0b1111L, 80.0),
        )
        val g = SimilarPhotos.group(prints)
        assertEquals(1, g.size)
        assertEquals(setOf("a", "b"), g[0].photos.map { it.file.path }.toSet())
        assertEquals("b", g[0].keep.file.path)
        assertEquals(1000, g[0].wasted)
        assertTrue(SimilarPhotos.group(emptyList()).isEmpty())
    }
}

class RulesTest {
    private val now = 1000 * DAY_MS
    private fun check(rule: Rule, rel: String, ageDays: Long, size: Long = 5 * MB): Boolean {
        val f = FileEntry("/storage/emulated/0/$rel", size, now - ageDays * DAY_MS)
        return RuleEngine.matches(rule, rel, f, Classifier.classify(rel), now)
    }

    @Test fun whatsappVideoAge() {
        val r = RuleEngine.presets.first { it.target == RuleTarget.WHATSAPP_VIDEOS }
        assertTrue(check(r, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/v.mp4", 40))
        assertFalse(check(r, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/v.mp4", 10))
        assertFalse(check(r, "DCIM/Camera/v.mp4", 400))
    }

    @Test fun sentFilterSizeAndFolder() {
        val r = Rule(name = "x", target = RuleTarget.WHATSAPP_IMAGES, olderThanDays = 0, sent = SentFilter.RECEIVED, minBytes = 1 * MB)
        assertTrue(check(r, "WhatsApp/Media/WhatsApp Images/a.jpg", 1))
        assertFalse(check(r, "WhatsApp/Media/WhatsApp Images/Sent/a.jpg", 1))
        assertFalse(check(r, "WhatsApp/Media/WhatsApp Images/a.jpg", 1, size = 1000))
        val folder = Rule(name = "f", target = RuleTarget.FOLDER, folder = "/Movies/Edits/", olderThanDays = 0)
        assertTrue(check(folder, "Movies/Edits/a.mp4", 0))
        assertFalse(check(folder, "Movies/EditsOld/a.mp4", 0))
        assertFalse(check(folder.copy(folder = ""), "Movies/Edits/a.mp4", 0))
    }

    @Test fun whatsappAllNeverTouchesDatabases() {
        val r = Rule(name = "all", target = RuleTarget.WHATSAPP_ALL, olderThanDays = 0)
        assertFalse(check(r, "Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db.crypt14", 100))
        assertTrue(check(r, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/a.mp3", 100))
    }

    @Test fun presetsAreOffByDefault() { assertTrue(RuleEngine.presets.none { it.enabled }) }
}

class BinTest {
    @Test fun restoreTargetAvoidsOverwrite() {
        val existing = mutableSetOf("/s/a.jpg")
        assertEquals("/s/b.jpg", BinMath.restoreTarget("/s/b.jpg", { it in existing }))
        assertEquals("/s/a (restored).jpg", BinMath.restoreTarget("/s/a.jpg", { it in existing }))
        existing += "/s/a (restored).jpg"
        assertEquals("/s/a (restored 2).jpg", BinMath.restoreTarget("/s/a.jpg", { it in existing }))
        existing += "/s/.nomedia"
        assertEquals("/s/.nomedia (restored)", BinMath.restoreTarget("/s/.nomedia", { it in existing }))
        existing += "/s/my.folder"
        assertEquals("/s/my.folder (restored)", BinMath.restoreTarget("/s/my.folder", { it in existing }, isFolder = true))
    }

    @Test fun expiryAndGrouping() {
        val items = listOf(
            BinItem(1, "/a", "/b", 100, 0, BinMath.expiry(0), "x"),
            BinItem(2, "/a", "/b", 50, DAY_MS, BinMath.expiry(DAY_MS), "x"),
        )
        assertEquals(listOf(1L), BinMath.expired(items, 7 * DAY_MS).map { it.id })
        assertEquals(2, BinMath.freesByDay(items, 0).size)
        assertEquals("5__a_b.jpg", BinMath.binName(5, "a/b.jpg"))
        assertEquals("5__file", BinMath.binName(5, ""))
    }
}

class GhostsTest {
    @Test fun findsUninstalledPackageFolders() {
        val folders = mapOf(
            "/storage/emulated/0/Android/data/com.gone.app" to 500 * MB,
            "/storage/emulated/0/Android/media/com.whatsapp" to 2 * GB,
            "/storage/emulated/0/Telegram" to 300 * MB,
            "/storage/emulated/0/Android/data/com.uruj.storagexray.debug" to 1 * MB,
            "/storage/emulated/0/Movies" to 1 * GB,
            "/storage/emulated/0/Android/data/.thumbnails" to 1,
            "/storage/emulated/0/Some/Telegram" to 1 * GB,
        )
        val installed = setOf("com.whatsapp")
        val l = Ghosts.find(folders, { it in installed })
        assertEquals(listOf("com.gone.app", "org.telegram.messenger"), l.map { it.pkg })
    }
}

class BudgetTest {
    @Test fun alertsOnceThenWeekly() {
        val b = Budget("s", true, 1 * GB)
        val first = Budgets.check(b, 2 * GB, 100)
        assertTrue(first.alertNow); assertTrue(first.nowOver)
        val again = Budgets.check(b.copy(over = true, lastAlertAt = 100), 2 * GB, 100 + DAY_MS)
        assertFalse(again.alertNow)
        val week = Budgets.check(b.copy(over = true, lastAlertAt = 100), 2 * GB, 100 + 7 * DAY_MS)
        assertTrue(week.alertNow)
        val under = Budgets.check(b.copy(over = true), 500 * MB, 5)
        assertFalse(under.alertNow); assertFalse(under.nowOver)
    }
}

class InsightTest {
    @Test fun buildsGrowerForecastRefillAndUnused() {
        val now = 20 * DAY_MS
        val h = (0..10).map { d ->
            Snapshot(10 * DAY_MS + d * DAY_MS, 128 * GB, 20 * GB - d * 600 * MB, mapOf(
                "com.spotify.music" to AppSize("com.spotify.music", 100 * MB, (1000 + d * 200L) * MB, (800 + d * 200L) * MB),
                "old.app" to AppSize("old.app", 600 * MB, 100 * MB, 0),
            ), mapOf("/s" to (5000 + d * 100L) * MB, "/s/WhatsApp" to (1000 + d * 100L) * MB))
        }
        val refill = Refill.analyse(listOf(Point(0, 2 * GB), Point(DAY_MS, 0), Point(2 * DAY_MS, 2 * GB), Point(3 * DAY_MS, 0), Point(4 * DAY_MS, 2 * GB)), now)
        val ins = InsightEngine.build(InsightInput(h, mapOf("com.spotify.music" to "Spotify"), mapOf("old.app" to -15 * DAY_MS),
            mapOf("com.spotify.music" to refill), now, 0, binPendingBytes = 10 * MB, freedLast30Days = 1 * GB))
        val kinds = ins.map { it.kind }.toSet()
        assertTrue(InsightKind.FORECAST in kinds)
        assertTrue(InsightKind.GROWER in kinds)
        assertTrue(InsightKind.REFILLER in kinds)
        assertTrue(InsightKind.UNUSED_APP in kinds)
        assertTrue(InsightKind.ONLY_GROWS in kinds)
        assertTrue(InsightKind.BIN_PENDING in kinds)
        assertTrue(InsightKind.CLEANED in kinds)
        assertTrue(ins.first { it.kind == InsightKind.GROWER }.title.startsWith("Spotify grew"))
        assertEquals(ins.sortedByDescending { it.priority }, ins)
    }

    @Test fun freshInstallStillGetsInsights() {
        val one = Snapshot(0, 128 * GB, 10 * GB, mapOf(
            "com.spotify.music" to AppSize("com.spotify.music", 100 * MB, 3 * GB, 2 * GB),
            "com.google.android.apps.photos" to AppSize("com.google.android.apps.photos", 200 * MB, 4 * GB, 100 * MB),
            "small.app" to AppSize("small.app", 50 * MB, 50 * MB, 100 * MB),
        ))
        val labels = mapOf("com.spotify.music" to "Spotify", "com.google.android.apps.photos" to "Photos")
        val ins = InsightEngine.build(InsightInput(listOf(one), labels, emptyMap(), emptyMap(), DAY_MS, 0))
        val kinds = ins.map { it.kind }
        assertTrue(InsightKind.NEARLY_FULL in kinds)
        assertTrue(ins.single { it.kind == InsightKind.BIG_CACHE }.title.startsWith("Spotify holds"))
        assertEquals("Photos is your biggest app", ins.single { it.kind == InsightKind.BIG_APP }.title)
        // No install dates, so nothing is called new.
        assertFalse(InsightKind.NEW_APP in kinds)
        // The same app is never named twice.
        assertEquals(ins.mapNotNull { it.pkg }.size, ins.mapNotNull { it.pkg }.toSet().size)
        // A roomy phone with small apps gets no filler cards.
        val roomy = InsightEngine.build(InsightInput(listOf(one.copy(freeBytes = 100 * GB, apps = mapOf("small.app" to one.apps["small.app"]!!))),
            emptyMap(), emptyMap(), emptyMap(), DAY_MS, 0))
        assertTrue(roomy.isEmpty())
    }

    @Test fun newAppComesFromInstallDateNotMissingSnapshot() {
        val now = 30 * DAY_MS
        val big = AppSize("com.spotify.music", 100 * MB, 3 * GB, 0)
        // The older snapshot was taken without usage access, so it has no apps at all.
        val h = listOf(Snapshot(now - 5 * DAY_MS, 128 * GB, 60 * GB), Snapshot(now, 128 * GB, 59 * GB, mapOf(big.pkg to big)))
        val old = InsightEngine.build(InsightInput(h, emptyMap(), emptyMap(), emptyMap(), now, 0, installedAt = mapOf(big.pkg to now - 300 * DAY_MS)))
        assertTrue(old.none { it.kind == InsightKind.NEW_APP || it.kind == InsightKind.GROWER })
        assertTrue(Growth.recentAppChanges(h, 7 * DAY_MS).isEmpty())
        val fresh = InsightEngine.build(InsightInput(h, emptyMap(), emptyMap(), emptyMap(), now, 0, installedAt = mapOf(big.pkg to now - 2 * DAY_MS)))
        assertEquals(1, fresh.count { it.kind == InsightKind.NEW_APP })
        // The latest snapshot losing its app sizes doesn't read as every app shrinking.
        assertTrue(Growth.recentAppChanges(h + Snapshot(now + 1, 128 * GB, 59 * GB), 7 * DAY_MS).isEmpty())
    }

    @Test fun folderGrowthShowsOnlyTheFolderThatGrew() {
        val r = "/storage/emulated/0"
        fun ch(k: String, d: Long) = Change(k, 1 * GB, 1 * GB + d)
        // 112 MB of WhatsApp media shows at every level, plus 42 MB of small stuff elsewhere.
        val one = Growth.explainFolders(listOf(ch(r, 154 * MB), ch("$r/Android", 112 * MB), ch("$r/Android/media", 112 * MB), ch("$r/Android/media/com.whatsapp", 112 * MB)))
        assertEquals(listOf("$r/Android/media/com.whatsapp"), one.map { it.key })
        assertEquals(112 * MB, one[0].delta)
        // A parent that grew far beyond its listed child stays, with only the rest.
        val two = Growth.explainFolders(listOf(ch(r, 3 * GB), ch("$r/Android", 2 * GB), ch("$r/Android/media", 112 * MB), ch("$r/Android/media/com.whatsapp", 112 * MB), ch("$r/Movies", -500 * MB)))
        val android = two.single { it.key == "$r/Android" }
        assertTrue(android.rest); assertEquals(2 * GB - 112 * MB, android.delta)
        assertTrue(two.none { it.key == r || it.key == "$r/Android/media" })
        assertEquals(-500 * MB, two.single { it.key == "$r/Movies" }.delta)
        // Siblings both count toward their parent.
        val three = Growth.explainFolders(listOf(ch(r, 300 * MB), ch("$r/DCIM", 300 * MB), ch("$r/DCIM/Camera", 200 * MB), ch("$r/DCIM/Screenshots", 100 * MB)))
        assertEquals(setOf("$r/DCIM/Camera", "$r/DCIM/Screenshots"), three.map { it.key }.toSet())
        assertTrue(Growth.explainFolders(emptyList()).isEmpty())
    }

    @Test fun folderNames() {
        val l = mapOf("com.whatsapp" to "WhatsApp")
        assertEquals("WhatsApp media", FolderNames.name("/storage/emulated/0/Android/media/com.whatsapp", l))
        assertEquals("Phone storage", FolderNames.name("/storage/emulated/0", l))
        assertEquals("Camera", FolderNames.name("/storage/emulated/0/DCIM/Camera", l))
        assertEquals("some.game game data", FolderNames.name("/storage/1A2B-3C4D/Android/obb/some.game", l))
        assertEquals("DCIM/Camera", FolderNames.relative("/storage/1A2B-3C4D/DCIM/Camera"))
        assertEquals("SD card", FolderNames.name("/storage/1A2B-3C4D", l))
    }

    @Test fun folderSubtitleNeverRepeatsTheName() {
        val l = mapOf("com.whatsapp" to "WhatsApp")
        fun w(p: String) = FolderNames.where(p, FolderNames.name(p, l))
        assertEquals("in phone storage", w("/storage/emulated/0/Download"))
        assertEquals("in DCIM", w("/storage/emulated/0/DCIM/Camera"))
        assertEquals("Android/media/com.whatsapp", w("/storage/emulated/0/Android/media/com.whatsapp"))
        assertEquals("in SD card", w("/storage/1A2B-3C4D/Movies"))
        assertEquals("whole phone storage", w("/storage/emulated/0"))
    }

    private fun spotify(cacheDelta: Long, dataDelta: Long) =
        Change("com.spotify.music", 1000 * MB, 1000 * MB + cacheDelta + dataDelta, dataDelta = dataDelta, cacheDelta = cacheDelta)

    @Test fun growerNamesCacheKeptInData() {
        val (body, conf) = InsightEngine.growerText(spotify(2 * MB, 313 * MB), "Spotify", null)
        assertTrue(body, body.startsWith("Mostly its song cache, which Spotify keeps inside its data"))
        assertTrue(body, body.contains("data +313 MB · cache +2 MB"))
        assertEquals(Confidence.MEASURED, conf)
        // An unknown app's data growth is described as data, with what data can be.
        val other = Change("x.y", 0, 300 * MB, dataDelta = 300 * MB)
        assertTrue(InsightEngine.growerText(other, "X", null).first.startsWith("data +300 MB. Data is what the app saved"))
    }

    @Test fun shrinkingAppNamesThePartThatShrank() {
        val c = Change("a", 900 * MB, 500 * MB, appDelta = 5 * MB, dataDelta = 10 * MB, cacheDelta = -415 * MB)
        assertEquals("cache", c.mainPart)
        assertEquals("cache -415 MB · data +10 MB · app +5 MB", c.parts())
    }

    @Test fun emptyHistoryGivesNothing() {
        assertTrue(InsightEngine.build(InsightInput(emptyList(), emptyMap(), emptyMap(), emptyMap(), 0, 0)).isEmpty())
    }
}

class SafetyTest {
    @Test fun chatAndVideos() {
        val now = 100 * DAY_MS
        val f = FileEntry("/s/x.mp4", 200 * MB, 0)
        assertEquals(Safety.CAREFUL, SafetyRules.forLargeVideo(f, Classifier.classify("DCIM/Camera/x.mp4")).safety)
        val doc = SafetyRules.forChat(f, Classifier.classify("WhatsApp/Media/WhatsApp Documents/a.pdf"), now)
        assertEquals(Safety.CAREFUL, doc.safety); assertFalse(doc.preselected)
        val st = SafetyRules.forChat(f, Classifier.classify("WhatsApp/Media/WhatsApp Stickers/a.webp"), now)
        assertTrue(st.preselected)
        assertFalse(SafetyRules.forBlurry(f, Classifier.classify("DCIM/Camera/a.jpg")).preselected)
    }
}

class Build7Test {
    @Test fun telegramForkKeepsItsFolder() {
        val folders = mapOf("/storage/emulated/0/Telegram" to 300 * MB)
        assertTrue(Ghosts.find(folders, { it == "tw.nekomimi.nekogram" }).isEmpty())
        assertEquals(1, Ghosts.find(folders, { false }).size)
    }

    @Test fun nearlyFullSteadyPhoneIsNotCalledFine() {
        val h = (0..14).map { Snapshot(it * DAY_MS, 128 * GB, 6 * GB) }
        val ins = InsightEngine.build(InsightInput(h, emptyMap(), emptyMap(), emptyMap(), 14 * DAY_MS, 0))
        assertFalse(ins.any { it.title == "Not filling up" })
        assertTrue(ins.any { it.kind == InsightKind.NEARLY_FULL })
    }
}
