package com.uruj.storagexray.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.uruj.storagexray.bin.BinResult
import com.uruj.storagexray.bin.SafeBin
import com.uruj.storagexray.core.AppSize
import com.uruj.storagexray.core.BinItem
import com.uruj.storagexray.core.Budget
import com.uruj.storagexray.core.Candidate
import com.uruj.storagexray.core.Change
import com.uruj.storagexray.core.Forecast
import com.uruj.storagexray.core.ForecastResult
import com.uruj.storagexray.core.Growth
import com.uruj.storagexray.core.Insight
import com.uruj.storagexray.core.InsightEngine
import com.uruj.storagexray.core.InsightInput
import com.uruj.storagexray.core.Point
import com.uruj.storagexray.core.Refill
import com.uruj.storagexray.core.RefillBucket
import com.uruj.storagexray.core.RefillReport
import com.uruj.storagexray.core.Rule
import com.uruj.storagexray.core.RuleEngine
import com.uruj.storagexray.core.Snapshot
import com.uruj.storagexray.core.Units
import com.uruj.storagexray.data.AppMeta
import com.uruj.storagexray.data.Db
import com.uruj.storagexray.data.PowerChange
import com.uruj.storagexray.data.Prefs
import com.uruj.storagexray.data.Transfer
import java.io.File
import com.uruj.storagexray.data.TimelineEvent
import com.uruj.storagexray.power.PowerPack
import com.uruj.storagexray.scan.AppInfo
import com.uruj.storagexray.scan.AppStats
import com.uruj.storagexray.scan.CleanReport
import com.uruj.storagexray.scan.FileScanner
import com.uruj.storagexray.scan.Finders
import com.uruj.storagexray.scan.PermState
import com.uruj.storagexray.scan.Perms
import com.uruj.storagexray.scan.PhotoAnalyzer
import com.uruj.storagexray.scan.ScanResult
import com.uruj.storagexray.scan.Snapshotter
import com.uruj.storagexray.scan.Volumes
import com.uruj.storagexray.shizuku.ShizukuShell
import com.uruj.storagexray.shizuku.ShizukuState
import com.uruj.storagexray.shizuku.ShizukuTools
import com.uruj.storagexray.widget.XrayWidget
import com.uruj.storagexray.archive.ArchiveServer
import com.uruj.storagexray.archive.ArchiveState
import com.uruj.storagexray.core.FileEntry
import com.uruj.storagexray.shrink.Shrinker
import com.uruj.storagexray.work.Engine
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The stages of a refresh, in order. */
enum class Phase(val label: String) { APPS("Apps"), FILES("Files"), FINDERS("Copies"), PHOTOS("Photos") }

/**
 * Progress of a refresh: which stage it is in, a line of text, running counts, and for the photo
 * stage a done-of-total with a time estimate.
 */
data class Progress(
    val step: String,
    val files: Int = 0,
    val bytes: Long = 0,
    val phase: Phase? = null,
    val done: Int = 0,
    val total: Int = 0,
    val etaMs: Long? = null,
) {
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

/** Total and free space read straight from Android, shown before the first snapshot exists. */
data class LiveSpace(val total: Long, val free: Long)

data class AppRow(
    val info: AppInfo,
    val size: AppSize?,
    val weekDelta: Long,
    val lastUsed: Long?,
    val refill: RefillReport?,
    val budget: Budget?,
    /** A drop still inside its week, waiting to see whether it comes back. */
    val watch: RefillReport? = null,
)

/** Everything the X-ray tab shows. */
data class Overview(
    val latest: Snapshot? = null,
    val used: List<Point> = emptyList(),
    val forecast: ForecastResult = ForecastResult.NotEnoughData(0.0),
    val weekApps: List<Change> = emptyList(),
    val weekFolders: List<Change> = emptyList(),
    val insights: List<Insight> = emptyList(),
    val events: List<TimelineEvent> = emptyList(),
    val snapshots: Int = 0,
    val firstSnapshot: Long = 0,
    val binBytes: Long = 0,
    val freedTotal: Long = 0,
    val freed30: Long = 0,
    val systemBytes: Long = 0,
    val appsBytes: Long = 0,
    val cacheBytes: Long = 0,
)

/** One-off messages shown as a snackbar. */
/** What a rule's "Run now" is doing, shown on its card. */
sealed interface RuleRunState {
    data object Waiting : RuleRunState
    data object Running : RuleRunState
    data class Done(val text: String, val undo: List<Long> = emptyList(), val found: Boolean = false) : RuleRunState
}

data class Toast(val text: String, val undoBin: List<Long> = emptyList(), val id: Long = System.nanoTime())

class XrayViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    val db = Db.get(ctx)
    val prefs = Prefs(ctx)
    private val bin = SafeBin(ctx)
    private val power = PowerPack(ctx)

    private val _perms = MutableStateFlow(Perms.state(ctx)); val perms: StateFlow<PermState> = _perms.asStateFlow()
    private val _progress = MutableStateFlow<Progress?>(null); val progress: StateFlow<Progress?> = _progress.asStateFlow()
    private val _scan = MutableStateFlow(ScanHolder.scan); val scan: StateFlow<ScanResult?> = _scan.asStateFlow()
    private val _report = MutableStateFlow(ScanHolder.report); val report: StateFlow<CleanReport?> = _report.asStateFlow()
    private val _overview = MutableStateFlow(Overview()); val overview: StateFlow<Overview> = _overview.asStateFlow()
    private val _apps = MutableStateFlow<List<AppRow>>(emptyList()); val apps: StateFlow<List<AppRow>> = _apps.asStateFlow()
    private val _bin = MutableStateFlow<List<BinItem>>(emptyList()); val binItems: StateFlow<List<BinItem>> = _bin.asStateFlow()
    private val _rules = MutableStateFlow<List<Db.RuleRow>>(emptyList()); val rules: StateFlow<List<Db.RuleRow>> = _rules.asStateFlow()
    private val _shizuku = MutableStateFlow(ShizukuState.NOT_RUNNING); val shizuku: StateFlow<ShizukuState> = _shizuku.asStateFlow()
    private val _powerLog = MutableStateFlow<List<PowerChange>>(emptyList()); val powerLog: StateFlow<List<PowerChange>> = _powerLog.asStateFlow()
    private val _privateSizes = MutableStateFlow<Map<String, Long>>(emptyMap()); val privateSizes: StateFlow<Map<String, Long>> = _privateSizes.asStateFlow()
    private val _ruleRuns = MutableStateFlow<Map<Long, RuleRunState>>(emptyMap()); val ruleRuns: StateFlow<Map<Long, RuleRunState>> = _ruleRuns.asStateFlow()
    private fun setRun(id: Long, s: RuleRunState?) { _ruleRuns.update { if (s == null) it - id else it + (id to s) } }
    private val _toast = MutableStateFlow<Toast?>(null); val toast: StateFlow<Toast?> = _toast.asStateFlow()
    private val _busy = MutableStateFlow(false); val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _live = MutableStateFlow<LiveSpace?>(null); val live: StateFlow<LiveSpace?> = _live.asStateFlow()

    private var refreshJob: Job? = null
    private var meta: Map<String, AppMeta> = emptyMap()

    /** The old app after its data moved: it shows the moved screen and touches nothing. */
    private val quiet get() = com.uruj.storagexray.BuildConfig.LEGACY && prefs.handedOver

    init {
        if (!quiet) seedRules()
        viewModelScope.launch(Dispatchers.IO) {
            if (quiet) return@launch
            bin.recover()
            // The app closed while a new screen density waited for "Keep": put the old one back.
            prefs.pendingDensityRevert.toLongOrNull()?.let { id -> revertDensityNow(id) }
            loadFromDb()
        }
    }

    fun say(text: String, undoBin: List<Long> = emptyList()) { _toast.value = Toast(text, undoBin) }
    fun toastShown() { _toast.value = null }

    fun labels(): Map<String, String> = meta.mapValues { it.value.label }

    fun label(pkg: String) = meta[pkg]?.label ?: _apps.value.firstOrNull { it.info.pkg == pkg }?.info?.label ?: pkg

    fun onResume() {
        _perms.value = Perms.state(ctx)
        checkMove()
        if (quiet) return
        _shizuku.value = ShizukuShell.state()
        val stale = System.currentTimeMillis() - prefs.lastScanAt > 10 * 60_000L || _scan.value == null
        if (prefs.onboarded && stale && refreshJob?.isActive != true) refresh("open")
    }

    /** Scans files, takes a snapshot, runs the finders and reloads everything. */
    fun refresh(reason: String = "manual") {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val p = Perms.state(ctx); _perms.value = p
                _progress.value = Progress("Measuring apps", phase = Phase.APPS)
                runCatching { AppStats.totals(ctx, false) }.getOrNull()?.let { if (it.totalBytes > 0) _live.value = LiveSpace(it.totalBytes, it.freeBytes) }
                // On the very first run, record apps and free space straight away so every screen has
                // numbers while the slower file walk runs.
                if (db.snapshotCount() == 0) { Snapshotter(ctx).take("first", null); loadFromDb() }
                var scan: ScanResult? = null
                if (p.allFiles) {
                    val vols = Volumes.list(ctx)
                    // After the first walk we know roughly how many files to expect, so the bar can fill for real.
                    val expect = prefs.lastWalkFiles
                    val walkStart = System.currentTimeMillis()
                    scan = FileScanner { files, bytes, cur ->
                        val name = cur.substringAfterLast('/').ifBlank { "files" }
                        _progress.value = if (expect > 0) {
                            val done = files.coerceAtMost((expect * 0.99).toInt())
                            val spent = System.currentTimeMillis() - walkStart
                            val eta = if (spent > 3_000 && done > 0) spent * (expect - done) / done else null
                            Progress(name, files, bytes, Phase.FILES, done, expect, eta)
                        } else Progress(name, files, bytes, Phase.FILES)
                    }.scan(vols)
                    prefs.lastWalkFiles = scan.files.size
                    ScanHolder.scan = scan; _scan.value = scan
                    prefs.lastScanAt = System.currentTimeMillis(); prefs.lastWalkAt = prefs.lastScanAt
                }
                _progress.value = Progress("Saving snapshot", scan?.files?.size ?: 0, scan?.files?.sumOf { it.size } ?: 0, Phase.FINDERS)
                Snapshotter(ctx).take(reason, scan)
                loadFromDb()
                if (scan != null) {
                    val n = scan.files.size; val b = scan.files.sumOf { it.size }
                    var photoStart = 0L; var photoBase = 0
                    val report = Finders(ctx.packageManager, PhotoAnalyzer(db),
                        onStep = { step -> _progress.value = Progress(step, n, b, if (step.contains("photo", true)) Phase.PHOTOS else Phase.FINDERS) },
                        onPartial = { partial -> ScanHolder.report = partial; _report.value = partial },
                        onPhotos = { done, total ->
                            val now = System.currentTimeMillis()
                            if (photoStart == 0L) { photoStart = now; photoBase = done }
                            val measured = done - photoBase
                            val eta = if (measured >= 24) (now - photoStart) * (total - done) / measured else null
                            _progress.value = Progress("Checking photos for blur and look-alikes", n, b, Phase.PHOTOS, done, total, eta)
                        },
                    ).run(scan, appData = _overview.value.latest?.apps?.mapValues { (it.value.dataBytes - it.value.cacheBytes).coerceAtLeast(0) } ?: emptyMap())
                    ScanHolder.report = report; _report.value = report
                }
                Engine.maintenance(ctx)
                if (_shizuku.value == ShizukuState.READY && prefs.shizukuMode) _privateSizes.value = ShizukuTools.privateFolderSizes()
                loadFromDb()
                runCatching { XrayWidget.refresh(ctx) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                prefs.lastSnapshotError = (e.message ?: e.toString()).take(200)
                say("Scan stopped: ${e.message ?: "unknown error"}")
            } finally {
                _progress.value = null
            }
        }
    }

    fun cancelRefresh() { refreshJob?.cancel() }

    private fun loadFromDb() {
        val now = System.currentTimeMillis()
        val zone = TimeZone.getDefault().getOffset(now).toLong()
        meta = db.appMeta()
        val history = db.history(now - 90 * Units.DAY_MS, withFolders = true)
        val labels = meta.mapValues { it.value.label }
        val lastUsed = if (_perms.value.usageAccess) AppStats.lastUsed(ctx) else emptyMap()
        val installed = AppStats.installTimes(ctx)
        // Watch both of Android's buckets: some apps (Spotify) keep their cache inside their data.
        val caches = db.allCacheSeries(now - 60 * Units.DAY_MS)
        val datas = db.allDataSeries(now - 60 * Units.DAY_MS)
        val watching = HashMap<String, RefillReport>()
        val refills = (caches.keys + datas.keys).mapNotNull { pkg ->
            val c = caches[pkg]?.let { Refill.analyse(it, now, RefillBucket.CACHE, installed[pkg]) }
            val d = datas[pkg]?.let { Refill.analyse(it, now, RefillBucket.DATA, installed[pkg]) }
            // A drop in both buckets at once (Clear storage) is watched in cache, Android's own label.
            (listOfNotNull(c, d).firstOrNull { it.pending != null })?.let { watching[pkg] = it }
            Refill.pick(c, d)?.let { pkg to it }
        }.toMap()
        val binItems = bin.items()
        val freed30 = db.freedSince(now - 30 * Units.DAY_MS)
        val insights = InsightEngine.build(InsightInput(history, labels, lastUsed, refills, now, zone, binItems.sumOf { it.size }, freed30, installed,
            watching = watching, lastBackground = db.lastSnapshotAt("background"), firstSnapshot = db.firstSnapshotAt()))
        val latest = history.lastOrNull()
        val week = Growth.recentAppChanges(history, 7 * Units.DAY_MS)
        val folderWeek = latest?.let { l -> Growth.baseline(history.filter { it.folders.isNotEmpty() }, now - 7 * Units.DAY_MS)?.takeIf { it.time != l.time && l.folders.isNotEmpty() }?.let { Growth.explainFolders(Growth.folderChanges(it, l)) } } ?: emptyList()
        val totals = AppStats.totals(ctx, _perms.value.usageAccess)
        val appsBytes = latest?.apps?.values?.sumOf { it.total } ?: 0
        val shared = totals.sharedTotal ?: 0
        val system = latest?.let { (it.usedBytes - appsBytes - shared).coerceAtLeast(0) } ?: 0
        _overview.value = Overview(
            latest = latest,
            used = history.map { Point(it.time, it.usedBytes) },
            forecast = Forecast.forecast(history),
            weekApps = week.filter { it.delta != 0L },
            weekFolders = folderWeek,
            insights = insights,
            events = db.events(now - 90 * Units.DAY_MS),
            snapshots = db.snapshotCount(),
            firstSnapshot = meta.values.minOfOrNull { it.firstSeen } ?: now,
            binBytes = binItems.sumOf { it.size },
            freedTotal = prefs.totalFreed,
            freed30 = freed30,
            systemBytes = system,
            appsBytes = appsBytes,
            cacheBytes = latest?.apps?.values?.sumOf { it.cacheBytes } ?: 0,
        )
        val infos = AppStats.apps(ctx, withSizes = false)
        val budgets = db.budgets().associateBy { it.key }
        val weekBy = week.associateBy { it.key }
        _apps.value = infos.map { i ->
            AppRow(i, latest?.apps?.get(i.pkg), weekBy[i.pkg]?.delta ?: 0, lastUsed[i.pkg], refills[i.pkg], budgets[i.pkg], watching[i.pkg])
        }.sortedByDescending { it.size?.total ?: 0 }
        _bin.value = binItems
        _rules.value = db.rules()
        _powerLog.value = db.powerLog()
    }

    fun reload() = viewModelScope.launch(Dispatchers.IO) { loadFromDb() }

    // ---- cleaning ----

    fun moveToBin(items: List<Candidate>, source: String, onDone: (BinResult) -> Unit = {}) = viewModelScope.launch(Dispatchers.IO) {
        _busy.value = true
        val res = bin.move(items, source)
        dropFromReport(items.map { it.file.path }.toSet() - res.failed.toSet())
        loadFromDb()
        _busy.value = false
        say(if (res.failed.isEmpty()) "Moved ${res.moved} to the safe bin, ${Units.bytes(res.bytes)}"
            else "Moved ${res.moved}. ${res.failed.size} couldn't be moved", res.ids)
        withContext(Dispatchers.Main) { onDone(res) }
    }

    private fun dropFromReport(paths: Set<String>) {
        val r = _report.value ?: return
        val groups = r.groups.map { g -> g.copy(candidates = g.candidates.filter { it.file.path !in paths }) }.filter { it.candidates.isNotEmpty() }
        val nr = r.copy(groups = groups); ScanHolder.report = nr; _report.value = nr
    }

    fun restore(items: List<BinItem>) = viewModelScope.launch(Dispatchers.IO) {
        var ok = 0
        for (i in items) if (bin.restore(i) != null) ok++
        loadFromDb()
        say(if (ok == items.size) "Restored $ok" else "Restored $ok of ${items.size}")
    }

    fun undoBin(ids: List<Long>) = viewModelScope.launch(Dispatchers.IO) {
        val items = db.binItems().filter { it.id in ids }
        var ok = 0
        for (i in items) if (bin.restore(i) != null) ok++
        loadFromDb()
        say("Put back $ok")
    }

    fun purge(items: List<BinItem>) = viewModelScope.launch(Dispatchers.IO) {
        val freed = bin.purge(items)
        loadFromDb()
        say("Freed ${Units.bytes(freed)}")
    }

    // ---- rules and budgets ----

    private fun seedRules() {
        if (prefs.presetsSeeded) return
        RuleEngine.presets.forEach { db.saveRule(it) }
        prefs.presetsSeeded = true
    }

    fun saveRule(r: Rule) = viewModelScope.launch(Dispatchers.IO) { db.saveRule(r); _rules.value = db.rules(); if (r.id != 0L) setRun(r.id, null) }
    fun deleteRule(id: Long) = viewModelScope.launch(Dispatchers.IO) { db.deleteRule(id); _rules.value = db.rules() }

    /** Counts what a rule would match right now, without moving anything. */
    fun previewRule(r: Rule, onResult: (Int, Long) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        val s = _scan.value ?: return@launch withContext(Dispatchers.Main) { onResult(-1, 0) }
        val id = if (r.id == 0L) db.saveRule(r.copy(enabled = false)) else { db.saveRule(r); r.id }
        val run = Engine.runRules(ctx, s, onlyId = id, dryRun = true).firstOrNull()
        if (r.id == 0L) db.deleteRule(id)
        withContext(Dispatchers.Main) { onResult(run?.count ?: 0, run?.bytes ?: 0) }
    }

    /**
     * Runs one rule against the latest file list. If a scan is running it waits for it, so the rule sees
     * fresh files, and the card says so. The result stays on the card, with Undo for anything moved.
     */
    fun runRuleNow(id: Long) {
        val cur = _ruleRuns.value[id]
        if (cur == RuleRunState.Waiting || cur == RuleRunState.Running) return
        setRun(id, if (refreshJob?.isActive == true) RuleRunState.Waiting else RuleRunState.Running)
        viewModelScope.launch(Dispatchers.IO) {
            if (!Perms.state(ctx).allFiles) { setRun(id, RuleRunState.Done("Needs All files access to see your files. Turn it on in Settings.")); return@launch }
            if (refreshJob?.isActive == true) { setRun(id, RuleRunState.Waiting); refreshJob?.join() }
            if (_scan.value == null) { setRun(id, RuleRunState.Waiting); refresh("rule"); refreshJob?.join() }
            val s = _scan.value ?: return@launch setRun(id, RuleRunState.Done("Couldn't read your files. Try Scan now on X-ray first."))
            setRun(id, RuleRunState.Running)
            val started = System.currentTimeMillis()
            val run = try { Engine.runRules(ctx, s, onlyId = id).firstOrNull() } catch (e: Throwable) {
                return@launch setRun(id, RuleRunState.Done("Stopped: ${e.message ?: "unknown error"}"))
            }
            // Keep "Running" up long enough to be seen, even when the rule finishes instantly.
            val spent = System.currentTimeMillis() - started
            if (spent < 700) kotlinx.coroutines.delay(700 - spent)
            loadFromDb()
            setRun(id, when {
                run == null -> RuleRunState.Done("This rule no longer exists")
                run.count == 0 -> RuleRunState.Done("Nothing matched just now")
                run.notifyOnly -> RuleRunState.Done("Found ${Units.count(run.count, "file")}, ${Units.bytes(run.bytes)}. Nothing was moved.", found = true)
                else -> RuleRunState.Done("Moved ${Units.count(run.count, "file")} to the safe bin, ${Units.bytes(run.bytes)}", run.binIds, found = true)
            })
        }
    }

    fun undoRuleRun(id: Long, ids: List<Long>) = viewModelScope.launch(Dispatchers.IO) {
        val items = db.binItems().filter { it.id in ids }
        var ok = 0
        for (i in items) if (bin.restore(i) != null) ok++
        loadFromDb()
        setRun(id, RuleRunState.Done("Put back ${Units.count(ok, "file")}"))
    }

    fun clearRuleRun(id: Long) = setRun(id, null)

    fun setBudget(key: String, isApp: Boolean, limit: Long?) = viewModelScope.launch(Dispatchers.IO) {
        db.setBudget(key, isApp, limit); loadFromDb()
        say(if (limit == null) "Budget removed" else "I'll tell you when it goes over ${Units.bytes(limit)}")
    }

    // ---- settings ----

    fun setTheme(m: com.uruj.storagexray.ui.theme.ThemeMode) {
        prefs.theme = m.name
        com.uruj.storagexray.ui.theme.X.use(m)
    }

    // ---- moving to the URUJ Labs app, and backups ----

    sealed interface MoveHint {
        /** Old app: offer to hand the data over. */
        data object HandOver : MoveHint
        /** New app: the old app or its transfer file is here and nothing has come in yet. */
        data class BringIn(val hasFile: Boolean) : MoveHint
        /** New app: the data came in and the old app is still installed. */
        data object RemoveOld : MoveHint
    }

    sealed interface MoveState {
        data object Idle : MoveState
        data class Working(val text: String) : MoveState
        data class Saved(val manifest: Transfer.Manifest, val file: File, val handedOver: Boolean) : MoveState
        data class Done(val result: Transfer.Result.Done) : MoveState
        data class Already(val at: Long) : MoveState
        data class Failed(val reason: String) : MoveState
    }

    private val _moveHint = MutableStateFlow<MoveHint?>(null); val moveHint: StateFlow<MoveHint?> = _moveHint.asStateFlow()
    private val _handedOver = MutableStateFlow(quiet); val handedOver: StateFlow<Boolean> = _handedOver.asStateFlow()
    private val _move = MutableStateFlow<MoveState>(MoveState.Idle); val move: StateFlow<MoveState> = _move.asStateFlow()
    private val _transferFiles = MutableStateFlow<List<Pair<File, Transfer.Manifest>>>(emptyList())
    val transferFiles: StateFlow<List<Pair<File, Transfer.Manifest>>> = _transferFiles.asStateFlow()
    private val _oldInstalled = MutableStateFlow(false); val oldInstalled: StateFlow<Boolean> = _oldInstalled.asStateFlow()

    fun checkMove() = viewModelScope.launch(Dispatchers.IO) {
        val legacy = com.uruj.storagexray.BuildConfig.LEGACY
        val files = if (Perms.allFiles(ctx)) Transfer.files().mapNotNull { f -> Transfer.readManifest(f)?.let { f to it } } else emptyList()
        val old = Transfer.oldAppInstalled(ctx)
        // Once the old app is gone, its transfer file has done its job.
        if (!legacy && prefs.importedTransferId.isNotEmpty() && !old && Transfer.cleanUpAfterMove(ctx)) say("Removed the transfer file the old app left in Downloads")
        _transferFiles.value = if (!legacy && prefs.importedTransferId.isNotEmpty() && !old) files.filter { it.first.exists() } else files
        _oldInstalled.value = old
        _moveHint.value = when {
            legacy -> if (prefs.handedOver) null else MoveHint.HandOver
            prefs.importedTransferId.isEmpty() && (old || files.any { it.second.fromPackage == Transfer.OLD_PACKAGE }) ->
                MoveHint.BringIn(files.any { it.second.fromPackage == Transfer.OLD_PACKAGE })
            prefs.importedTransferId.isNotEmpty() && old -> MoveHint.RemoveOld
            else -> null
        }
    }

    /** Old app: save everything for the new app, then go quiet so the two never act on the same safe bin. */
    fun handOver() = viewModelScope.launch(Dispatchers.IO) {
        _move.value = MoveState.Working("Saving your history, safe bin, rules and settings…")
        refreshJob?.cancel()
        com.uruj.storagexray.work.SnapshotWorker.cancel(ctx)
        try {
            val f = File(Transfer.folder(), Transfer.MOVE_FILE)
            val m = Transfer.export(ctx, f)
            prefs.handedOver = true
            _move.value = MoveState.Saved(m, f, handedOver = true)
        } catch (e: Exception) {
            com.uruj.storagexray.work.SnapshotWorker.schedule(ctx)
            _move.value = MoveState.Failed("Nothing changed. ${e.message ?: e.javaClass.simpleName}")
        }
        checkMove()
    }

    /** Old app: show the moved screen once the person has read the result. */
    fun finishHandOver() { _handedOver.value = quiet }

    /** Old app: take the move back, for example if the new app couldn't be installed. */
    fun undoHandOver() {
        prefs.handedOver = false
        _handedOver.value = false
        _move.value = MoveState.Idle
        com.uruj.storagexray.work.SnapshotWorker.schedule(ctx)
        checkMove()
        refresh("open")
    }

    /** Any app: save a backup copy of everything to Downloads. */
    fun saveBackup() = viewModelScope.launch(Dispatchers.IO) {
        _move.value = MoveState.Working("Saving a copy of everything…")
        try {
            val day = java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.US).format(java.util.Date())
            val f = File(Transfer.folder(), "storage-xray-backup-$day.sxr")
            _move.value = MoveState.Saved(Transfer.export(ctx, f), f, handedOver = false)
        } catch (e: Exception) {
            _move.value = MoveState.Failed("Couldn't save the copy. ${e.message ?: e.javaClass.simpleName}")
        }
        checkMove()
    }

    fun bringIn(file: File) = viewModelScope.launch(Dispatchers.IO) {
        _move.value = MoveState.Working("Bringing your data in…")
        refreshJob?.cancel()
        _move.value = when (val r = Transfer.import(ctx, file)) {
            is Transfer.Result.Done -> {
                runCatching { com.uruj.storagexray.ui.theme.ThemeMode.valueOf(prefs.theme) }.getOrNull()?.let {
                    kotlinx.coroutines.withContext(Dispatchers.Main) { com.uruj.storagexray.ui.theme.X.use(it) }
                }
                com.uruj.storagexray.work.SnapshotWorker.schedule(ctx)
                loadFromDb()
                MoveState.Done(r)
            }
            is Transfer.Result.Already -> MoveState.Already(r.at)
            is Transfer.Result.Failed -> MoveState.Failed(r.reason)
        }
        checkMove()
    }

    fun resetMove() { _move.value = MoveState.Idle }

    fun finishOnboarding() {
        prefs.onboarded = true
        com.uruj.storagexray.work.SnapshotWorker.schedule(ctx)
        _perms.value = Perms.state(ctx)
        refresh("first")
    }

    fun clearHistory() = viewModelScope.launch(Dispatchers.IO) { db.clearHistory(); Snapshotter(ctx).take("reset", _scan.value); loadFromDb(); say("History cleared") }

    // ---- Shizuku and Power Pack ----

    fun checkShizuku() { _shizuku.value = ShizukuShell.state() }

    fun setShizukuMode(on: Boolean) {
        prefs.shizukuMode = on
        if (on && ShizukuShell.state() == ShizukuState.NEEDS_PERMISSION) ShizukuShell.requestPermission()
        checkShizuku()
        if (on) loadPrivateSizes()
    }

    fun loadPrivateSizes() = viewModelScope.launch(Dispatchers.IO) {
        if (ShizukuShell.state() == ShizukuState.READY) _privateSizes.value = ShizukuTools.privateFolderSizes()
    }

    fun clearCache(pkg: String) = viewModelScope.launch(Dispatchers.IO) {
        _busy.value = true
        val before = db.appSeries(pkg).lastOrNull()?.second?.cacheBytes ?: 0
        val err = ShizukuTools.clearCache(pkg)
        if (err == null) {
            db.addEvent(System.currentTimeMillis(), "cache", "Cleared ${label(pkg)} cache", before, pkg)
            Snapshotter(ctx).take("cache", null)
            loadFromDb()
            say("Cleared ${label(pkg)} cache. I'll watch whether it comes back")
        } else say("Couldn't clear it: $err")
        _busy.value = false
    }

    fun clearAllCaches() = viewModelScope.launch(Dispatchers.IO) {
        _busy.value = true
        val before = _overview.value.cacheBytes
        val err = ShizukuTools.clearAllCaches()
        if (err == null) {
            Snapshotter(ctx).take("cache", null); loadFromDb()
            val freed = (before - _overview.value.cacheBytes).coerceAtLeast(0)
            db.addEvent(System.currentTimeMillis(), "cache", "Cleared every app's cache", freed)
            say("Cleared caches, ${Units.bytes(freed)} freed")
        } else say("Couldn't clear caches: $err")
        _busy.value = false
    }

    fun powerAction(block: suspend PowerPack.() -> PowerPack.Outcome) = viewModelScope.launch(Dispatchers.IO) {
        if (ShizukuShell.state() != ShizukuState.READY) { say("Start Shizuku first"); return@launch }
        _busy.value = true
        val o = power.block()
        _powerLog.value = db.powerLog()
        _busy.value = false
        say(o.message)
    }

    fun undoPower(c: PowerChange) = powerAction { undo(c) }

    suspend fun currentSetting(ns: String, key: String) = withContext(Dispatchers.IO) { power.current(ns, key) }

    // ---- screen density with a timed revert ----

    private val _densityLeft = MutableStateFlow(0); val densityLeft: StateFlow<Int> = _densityLeft.asStateFlow()
    private var densityJob: Job? = null

    /** Applies a new density and puts the old one back after 15 seconds unless the user taps Keep. */
    fun setDensity(dpi: Int) = viewModelScope.launch(Dispatchers.IO) {
        if (ShizukuShell.state() != ShizukuState.READY) { say("Start Shizuku first"); return@launch }
        val o = power.density(dpi)
        _powerLog.value = db.powerLog()
        if (!o.ok) { say(o.message); return@launch }
        prefs.pendingDensityRevert = o.logId.toString()
        densityJob?.cancel()
        densityJob = viewModelScope.launch(Dispatchers.IO) {
            for (i in 15 downTo 1) { _densityLeft.value = i; kotlinx.coroutines.delay(1000) }
            _densityLeft.value = 0
            prefs.pendingDensityRevert.toLongOrNull()?.let { revertDensityNow(it) }
        }
    }

    fun keepDensity() { densityJob?.cancel(); _densityLeft.value = 0; prefs.pendingDensityRevert = ""; say("Kept the new size") }

    fun revertDensity() {
        densityJob?.cancel(); _densityLeft.value = 0
        viewModelScope.launch(Dispatchers.IO) { prefs.pendingDensityRevert.toLongOrNull()?.let { revertDensityNow(it) }; say("Put the old size back") }
    }

    private suspend fun revertDensityNow(id: Long) {
        prefs.pendingDensityRevert = ""
        if (ShizukuShell.state() != ShizukuState.READY) return
        db.powerLog().firstOrNull { it.id == id && !it.undone }?.let { power.undo(it) }
        _powerLog.value = db.powerLog()
    }

    fun loadPowerLog() = viewModelScope.launch(Dispatchers.IO) { _powerLog.value = db.powerLog() }

    // ---- shrink ----

    private val _shrinking = MutableStateFlow<Progress?>(null); val shrinking: StateFlow<Progress?> = _shrinking.asStateFlow()
    private var shrinkJob: Job? = null

    /** Shrinks photos and videos one at a time. Originals go to the safe bin. */
    fun shrink(items: List<FileEntry>, videoHeight: Int) {
        if (shrinkJob?.isActive == true) return
        shrinkJob = viewModelScope.launch(Dispatchers.IO) {
            val s = Shrinker(ctx)
            var saved = 0L; var done = 0; var skipped = 0
            try {
                items.forEachIndexed { i, f ->
                    _shrinking.value = Progress("Shrinking ${i + 1} of ${items.size}: ${f.name}", i, saved)
                    val photo = f.extension in setOf("jpg", "jpeg", "png", "webp", "heic", "heif")
                    val r = if (photo) s.photo(f) else s.video(f, videoHeight)
                    if (r.newSize != null) { saved += r.saved; done++ } else skipped++
                }
            } finally {
                _shrinking.value = null
                if (done > 0) db.addEvent(System.currentTimeMillis(), "shrink", "Shrank ${Units.count(done, "file")}", saved)
                dropFromReport(items.map { it.path }.toSet())
                loadFromDb()
                say(if (done == 0) "Nothing got smaller, so I kept every file as it was"
                    else "Saved ${Units.bytes(saved)} on ${Units.count(done, "file")}" + (if (skipped > 0) ", kept $skipped that were already small" else "") + ". Originals are in the safe bin")
            }
        }
    }

    fun cancelShrink() { shrinkJob?.cancel() }

    // ---- archive to computer ----

    private var archiveServer: ArchiveServer? = null
    private val _archive = MutableStateFlow<StateFlow<ArchiveState>>(MutableStateFlow(ArchiveState()))
    val archive: StateFlow<StateFlow<ArchiveState>> = _archive.asStateFlow()

    fun startArchive(files: List<FileEntry>) {
        archiveServer?.stop()
        val s = ArchiveServer(files); archiveServer = s
        _archive.value = s.state
        viewModelScope.launch(Dispatchers.IO) { s.start() }
    }

    fun stopArchive() { archiveServer?.stop() }

    override fun onCleared() { archiveServer?.stop(); super.onCleared() }
}

/** Keeps the last scan in memory for the whole process, so screens and the widget share it. */
object ScanHolder {
    @Volatile var scan: ScanResult? = null
    @Volatile var report: CleanReport? = null
}
