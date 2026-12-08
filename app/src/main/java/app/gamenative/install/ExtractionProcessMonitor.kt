package app.gamenative.install

import com.winlator.core.ProcessHelper
import java.io.File
import timber.log.Timber

/**
 * Samples the app's own /proc tree while an unpack session is open.
 * Other UIDs are not visible, and the sample is not a guarantee against the trimmer.
 * The peak file keeps the largest sample. A later, smaller sample does not replace it.
 * Birth and exit of each pid go to [ExtractionRuntime.TRACE_NAME].
 */
object ExtractionProcessMonitor {
    private val lock = Any()
    @Volatile private var running = false
    private var thread: Thread? = null
    private var peak = 0

    fun start(pack: File) {
        synchronized(lock) {
            stopLocked()
            peak = 0
            running = true
            val worker = Thread({
                val seen = HashMap<Int, Seen>()
                val peakRows = ArrayList<ProcessHelper.ProcessSample>()
                val trace = File(pack, ExtractionRuntime.TRACE_NAME)
                runCatching { trace.writeText("") }
                while (running) {
                    val sample = runCatching { ProcessHelper.sampleOwnProcesses() }.getOrNull()
                        ?.filter { row -> !isProbe(row.cmdline) }
                    if (sample != null) {
                        val now = System.currentTimeMillis()
                        recordChanges(trace, seen, sample, now)
                        if (sample.size >= peak) {
                            peak = sample.size
                            peakRows.clear()
                            peakRows.addAll(sample)
                        }
                        write(pack, sample.size, peakRows)
                    }
                    try {
                        Thread.sleep(1000)
                    } catch (stopped: InterruptedException) {
                        break
                    }
                }
                val last = runCatching { ProcessHelper.sampleOwnProcesses() }.getOrNull()
                    ?.filter { row -> !isProbe(row.cmdline) }
                if (last != null) {
                    val now = System.currentTimeMillis()
                    recordChanges(trace, seen, last, now)
                    if (last.size >= peak) {
                        peak = last.size
                        peakRows.clear()
                        peakRows.addAll(last)
                    }
                    write(pack, last.size, peakRows)
                }
            }, "cerberus-proc-sample")
            worker.isDaemon = true
            thread = worker
            worker.start()
        }
        Timber.tag("CerberusInstall").i("process sample started pack=%s", pack.absolutePath)
    }

    fun stop() {
        synchronized(lock) { stopLocked() }
    }

    fun peak(): Int = peak

    private fun stopLocked() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private class Seen(val bornMs: Long, val kind: String)

    private fun recordChanges(
        trace: File,
        seen: MutableMap<Int, Seen>,
        sample: List<ProcessHelper.ProcessSample>,
        now: Long,
    ) {
        val alive = HashSet<Int>(sample.size)
        val lines = StringBuilder()
        for (row in sample) {
            alive.add(row.pid)
            if (seen.containsKey(row.pid)) continue
            val kind = kindOf(row.cmdline)
            seen[row.pid] = Seen(now, kind)
            lines.append('+').append(' ')
            lines.append(now).append(' ')
            lines.append(row.pid).append(' ')
            lines.append(row.ppid).append(' ')
            lines.append(row.rssKb).append(' ')
            lines.append(kind).append(' ')
            lines.append(row.cmdline.replace('\n', ' '))
            lines.append('\n')
        }
        val dead = ArrayList<Int>()
        for (pid in seen.keys) if (!alive.contains(pid)) dead.add(pid)
        for (pid in dead) {
            val prior = seen.remove(pid) ?: continue
            lines.append('-').append(' ')
            lines.append(now).append(' ')
            lines.append(pid).append(' ')
            lines.append(now - prior.bornMs).append(' ')
            lines.append(prior.kind).append('\n')
        }
        if (lines.isNotEmpty()) runCatching { trace.appendText(lines.toString()) }
    }

    private fun write(pack: File, latest: Int, peakRows: List<ProcessHelper.ProcessSample>) {
        val body = buildString {
            append("peak=").append(peak.coerceAtLeast(latest)).append("\n")
            append("latest=").append(latest).append("\n")
            append("count=").append(peakRows.size).append("\n")
            for (row in peakRows) {
                append(row.pid).append(' ')
                append(row.ppid).append(' ')
                append(row.rssKb).append(' ')
                append(kindOf(row.cmdline)).append(' ')
                append(row.cmdline.replace('\n', ' '))
                append('\n')
            }
        }
        runCatching { File(pack, ExtractionRuntime.PEAK_NAME).writeText(body) }
    }

    /** adb run-as shells share this UID and were inflating the peak. */
    private fun isProbe(cmdline: String): Boolean {
        val text = cmdline.lowercase()
        return "sh -c" in text || text.trimStart().startsWith("grep ")
    }

    private fun kindOf(cmdline: String): String {
        val text = cmdline.lowercase()
        return when {
            "conhost.exe" in text && "--headless" in text -> "conhost-headless"
            "conhost.exe" in text -> "conhost"
            "mpz.exe" in text -> "mpz"
            "oggre_dec" in text -> "oggre"
            "cls-host" in text -> "cls-host"
            "unarc-host" in text -> "unarc-host"
            "cls-srep" in text -> "srep"
            "cls-magic2" in text || "magic2" in text -> "magic2"
            "xtool.exe" in text -> "xtool"
            "arc-unpack.exe" in text -> "arc-unpack"
            "wineserver" in text -> "wineserver"
            "services.exe" in text -> "services"
            "winedevice" in text -> "winedevice"
            "plugplay" in text -> "plugplay"
            "rpcss" in text -> "rpcss"
            "svchost" in text -> "svchost"
            "explorer.exe" in text -> "explorer"
            "tabtip" in text -> "tabtip"
            "cmd.exe" in text -> "cmd"
            "cerberus-console-log" in text -> "console-log"
            "pulseaudio" in text || "pulse" in text -> "pulse"
            text.isBlank() -> "unnamed"
            ".exe" !in text && "wine" !in text -> "app"
            else -> "other"
        }
    }
}
