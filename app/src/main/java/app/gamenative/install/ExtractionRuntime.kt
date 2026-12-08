package app.gamenative.install

import android.content.Context
import com.winlator.container.Container
import com.winlator.container.ContainerOverlay
import com.winlator.core.envvars.EnvVars
import com.winlator.xenvironment.ImageFs
import java.io.File

/**
 * Process budget for FitGirl and FreeArc extraction.
 *
 * The Android phantom-process cap is a device setting (default 32) applied per app.
 * arc-unpack creates the codec processes itself, so the reservation is the
 * `--jobs`, `--heavy-jobs` and `ARC_UNPACK_*_WORKERS` values written before launch.
 * A file named [LEGACY_MARKER] in the pack keeps the previous command line.
 */
object ExtractionRuntime {
    const val CAP = 32
    const val MARGIN = 8
    const val WINE_BASE = 12
    const val DEFAULT_STAGES = 4
    const val MAX_WORKERS = 4
    const val LEGACY_MARKER = "cerberus-extraction-legacy"
    const val PLAN_NAME = "cerberus-extraction-plan.txt"
    const val HANDLED_NAME = "cerberus-extraction-handled"
    const val CHAINS_NAME = "cerberus-arc-chains.txt"
    const val PEAK_NAME = "cerberus-proc-peak.txt"
    const val TRACE_NAME = "cerberus-proc-trace.txt"
    const val FREEARC_DONE = "cerberus-freearc.done"
    const val KEEP_CONHOST_MARKER = "cerberus-keep-conhost"
    const val KEEP_DESKTOP_MARKER = "cerberus-keep-desktop"
    const val SKIP_HEADLESS_CONHOST = "CERBERUS_SKIP_HEADLESS_CONHOST"

    const val XTOOL_WORKERS = "ARC_UNPACK_XTOOL_WORKERS"
    const val PRECOMP_WORKERS = "ARC_UNPACK_PRECOMP_WORKERS"
    const val BINK_WORKERS = "ARC_UNPACK_BINK_WORKERS"
    const val LZO_WORKERS = "ARC_UNPACK_LZO1XL_WORKERS"

    private val stageTokens = setOf(
        "xtool", "srep", "lolz", "magic2", "magic", "precomp", "lzma", "lzma2",
        "delta", "dispack", "unarc", "mpz", "fogg", "bcm", "bink",
    )

    data class Plan(
        val jobs: Int,
        val heavyJobs: Int,
        val workers: Int,
    )

    fun winePrefix(context: Context): File =
        File(ImageFs.find(context).rootDir, "home/xuser-extract/.wine")

    /**
     * A prefix left by wineboot without the overlay marker has no DLLs. The game
     * prefix stays untouched; this one is a thin upper over the same base.
     */
    fun sidecarNeedsRebuild(prefix: File): Boolean {
        if (!prefix.isDirectory) return false
        if (File(prefix, ContainerOverlay.OVERLAY_DIR).isDirectory) return false
        return File(prefix, "system.reg").isFile || File(prefix, "dosdevices").isDirectory
    }

    fun prepareSidecar(context: Context, container: Container): File {
        val prefix = winePrefix(context)
        val base = File(container.basePrefix)
        if (sidecarNeedsRebuild(prefix)) prefix.deleteRecursively()
        if (!File(prefix, ContainerOverlay.OVERLAY_DIR).isDirectory) {
            if (!base.isDirectory || !ContainerOverlay.createThinPrefix(base, prefix)) prefix.mkdirs()
        }
        val systemReg = File(prefix, "system.reg")
        if (systemReg.isFile) {
            runCatching { com.winlator.core.WineUtils.changeServicesStatus(systemReg, true) }
        }
        File(context.filesDir, "cerberus-first-conhost").delete()
        File(context.filesDir, "cerberus-skip-conhost").delete()
        val pack = app.gamenative.utils.ContainerUtils.getADrivePath(container.drives)?.let { File(it) }
        val marker = File(prefix, ".cerberus-skip-conhost")
        File(prefix, ".cerberus-first-conhost").delete()
        if (suppressHeadlessConhost(pack)) marker.writeText("1") else marker.delete()
        return prefix
    }

    /** Point libgnoverlay at the sidecar so kernel32 comes from the shared base prefix. */
    fun retargetOverlay(context: Context, container: Container, envVars: EnvVars) {
        val lower = File(container.basePrefix)
        if (!lower.isDirectory) return
        val upperPath = ContainerOverlay.canonicalHostPath(winePrefix(context))
        val imageFs = ImageFs.find(context)
        val aliases = ContainerOverlay.aliases(
            upperPath,
            imageFs.rootDir.absolutePath,
            ImageFs.getImageFsSharedDir(context).absolutePath,
        )
        envVars.put(ContainerOverlay.ENV_UPPER, upperPath)
        envVars.put(ContainerOverlay.ENV_LOWER, ContainerOverlay.canonicalHostPath(lower))
        envVars.put(ContainerOverlay.ENV_ALIASES, aliases.joinToString(":"))
        val pack = app.gamenative.utils.ContainerUtils.getADrivePath(container.drives)?.let { File(it) }
        if (suppressHeadlessConhost(pack)) envVars.put(SKIP_HEADLESS_CONHOST, "1")
    }

    /**
     * Extraction sessions drop Wine's headless conhost. The legacy marker and
     * [KEEP_CONHOST_MARKER] keep the previous console behavior.
     */
    fun suppressHeadlessConhost(folder: File?): Boolean {
        if (folder == null || legacyRequested(folder)) return false
        return !File(folder, KEEP_CONHOST_MARKER).isFile
    }

    /**
     * FitGirl extraction launches arc-unpack directly. [KEEP_DESKTOP_MARKER] restores
     * the explorer, cmd and console-log path. Game sessions never read this.
     */
    fun headlessRequested(folder: File?): Boolean {
        if (folder == null || legacyRequested(folder)) return false
        return !File(folder, KEEP_DESKTOP_MARKER).isFile
    }

    fun isLauncher(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val name = path.replace('\\', '/').substringAfterLast('/')
        return name.equals(FitGirlExtractorTool.BAT_NAME, ignoreCase = true) ||
            FreeArcExtractorTool.isLauncherName(name)
    }

    fun legacyRequested(folder: File): Boolean = File(folder, LEGACY_MARKER).isFile

    fun isExtractionSession(folder: File?, executable: String?): Boolean {
        if (folder == null || legacyRequested(folder)) return false
        return isLauncher(executable)
    }

    /** Slots left for codec processes after the Wine base and the safety margin. */
    fun codecSlots(wineBase: Int = WINE_BASE, margin: Int = MARGIN, cap: Int = CAP): Int =
        (cap - wineBase - margin).coerceAtLeast(1)

    /**
     * One job costs [stages] processes when each codec runs a single worker.
     * Several independent volumes keep workers at 1. A single volume may use the
     * spare slots, capped at [MAX_WORKERS], on the codecs that honor the env vars.
     */
    fun compute(
        volumes: Int,
        stages: Int,
        wineBase: Int = WINE_BASE,
        margin: Int = MARGIN,
        cap: Int = CAP,
    ): Plan {
        val slots = codecSlots(wineBase, margin, cap)
        val stageCost = stages.coerceAtLeast(1)
        var jobs = minOf(volumes.coerceAtLeast(1), slots / stageCost)
        if (jobs < 1) jobs = 1
        while (jobs > 1 && jobs * stageCost > slots) jobs -= 1
        val workers = if (jobs > 1) {
            1
        } else {
            (slots - (stageCost - 1)).coerceIn(1, MAX_WORKERS)
        }
        return Plan(jobs = jobs, heavyJobs = 1, workers = workers)
    }

    /**
     * srep and magic2 spawn `-idx` children and a conhost each. That cost is not in
     * `--jobs` times the stage count. Cuphead at `--jobs 3` reached 46 processes and
     * the trimmer killed the session (status 137). Those chains stay at one job.
     */
    fun chainIsUncontrolled(listText: String?): Boolean {
        if (listText.isNullOrBlank()) return true
        val lower = listText.lowercase()
        return "srep" in lower || "magic2" in lower
    }

    fun planFor(folder: File): Plan {
        readPlan(folder)?.let { return it }
        val listed = chainsFile(folder).takeIf { it.isFile }?.let { readText(it) }
        if (chainIsUncontrolled(listed)) return Plan(jobs = 1, heavyJobs = 1, workers = 1)
        val stages = listed?.let { maxStages(it) } ?: DEFAULT_STAGES
        val volumes = FitGirlRepackDetector.volumes(folder).size.coerceAtLeast(1)
        return compute(volumes, stages)
    }

    /** The bat never reaches `exit=` when the trimmer kills wineserver. */
    fun recordGuestStatus(folder: File, status: Int) {
        val logFile = File(folder, FitGirlExtractorTool.LOG_NAME)
        val existing = if (logFile.isFile) readText(logFile) else ""
        if (exitCode(existing) != null) return
        logFile.appendText("exit=$status\r\n", Charsets.US_ASCII)
    }

    fun reduce(plan: Plan): Plan = Plan(
        jobs = (plan.jobs - 1).coerceAtLeast(1),
        heavyJobs = 1,
        workers = 1,
    )

    /**
     * Status 137 is not enough. The trimmer is the likely cause only when the
     * tool itself printed no error and the sampled tree was already near the cap.
     */
    fun shouldReduce(exitCode: Int?, toolError: Boolean, peakProcesses: Int?, cap: Int = CAP): Boolean {
        if (exitCode != 137 || toolError || peakProcesses == null) return false
        return peakProcesses >= cap - MARGIN
    }

    fun toolReportedError(log: String): Boolean =
        log.lineSequence().any { line ->
            val trimmed = line.trim()
            trimmed.startsWith("error:", ignoreCase = true) &&
                !trimmed.startsWith("error=cancelled", ignoreCase = true)
        }

    fun exitCode(log: String): Int? =
        Regex("(?m)^exit=(\\d+)\\s*$").find(log)?.groupValues?.get(1)?.toIntOrNull()

    fun peakProcesses(text: String): Int? =
        Regex("(?m)^peak=(\\d+)\\s*$").find(text)?.groupValues?.get(1)?.toIntOrNull()

    /** Longest codec chain in `arc-unpack list` text. Null when no known codec appears. */
    fun maxStages(listText: String): Int? {
        var best = 0
        for (line in listText.lineSequence()) {
            val hits = line.split(Regex("[^A-Za-z0-9]+"))
                .map { it.lowercase() }
                .count { token -> token in stageTokens }
            if (hits > best) best = hits
        }
        return best.takeIf { it > 0 }
    }

    fun workerEnv(workers: Int): Map<String, String> {
        val value = workers.coerceAtLeast(1).toString()
        return linkedMapOf(
            XTOOL_WORKERS to value,
            PRECOMP_WORKERS to value,
            BINK_WORKERS to value,
            LZO_WORKERS to value,
        )
    }

    fun workerLines(workers: Int): String =
        workerEnv(workers).entries.joinToString("\r\n") { (key, value) -> "set $key=$value" }

    /**
     * Reads the log and the process peak once per distinct outcome and, when the
     * failure matches an external trim, stores a smaller plan for the next launch.
     */
    fun noteOutcome(folder: File) {
        val logFile = File(folder, FitGirlExtractorTool.LOG_NAME)
        val peakFile = File(folder, PEAK_NAME)
        if (!logFile.isFile && !peakFile.isFile) return
        val log = if (logFile.isFile) readText(logFile) else ""
        val peakText = if (peakFile.isFile) readText(peakFile) else ""
        val stamp = "${logFile.length()}:${peakText.length}:${exitCode(log)}:${peakProcesses(peakText)}"
        val handled = File(folder, HANDLED_NAME)
        if (handled.isFile && handled.readText() == stamp) return
        val plan = readPlan(folder) ?: planFor(folder)
        if (shouldReduce(exitCode(log), toolReportedError(log), peakProcesses(peakText))) {
            writePlan(folder, reduce(plan))
        }
        handled.writeText(stamp)
    }

    fun readPlan(folder: File): Plan? {
        val file = File(folder, PLAN_NAME)
        if (!file.isFile) return null
        val values = readText(file).lineSequence().mapNotNull { line ->
            val parts = line.split('=', limit = 2)
            if (parts.size == 2) parts[0].trim() to parts[1].trim() else null
        }.toMap()
        val jobs = values["jobs"]?.toIntOrNull() ?: return null
        val heavy = values["heavy"]?.toIntOrNull() ?: 1
        val workers = values["workers"]?.toIntOrNull() ?: 1
        if (jobs < 1 || heavy < 1 || workers < 1) return null
        return Plan(jobs, heavy, workers)
    }

    fun writePlan(folder: File, plan: Plan) {
        File(folder, PLAN_NAME).writeText(
            "jobs=${plan.jobs}\r\nheavy=${plan.heavyJobs}\r\nworkers=${plan.workers}\r\n",
            Charsets.US_ASCII,
        )
    }

    fun chainsFile(folder: File): File = File(folder, CHAINS_NAME)

    fun completedFreeArcVolumes(work: File): Set<String> {
        val file = File(work, FREEARC_DONE)
        if (!file.isFile) return emptySet()
        return readText(file).lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private fun readText(file: File): String =
        runCatching { file.readText(Charsets.ISO_8859_1) }.getOrDefault("")
}
