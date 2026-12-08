package app.gamenative.install

import java.io.File
import java.io.FileInputStream

/**
 * Reads the unpack log the existing console watcher already rewrites.
 * Percentages come only from that text. A missing number stays unknown.
 */
object ExtractionProgress {
    const val TAIL_BYTES = 64 * 1024
    const val MAX_LINES = 200

    enum class Stage {
        PREPARING,
        ANALYZING,
        EXTRACTING,
        DONE,
        FAILED,
    }

    data class Snapshot(
        val stage: Stage,
        val percent: Int?,
        val volume: String?,
        val lines: List<String>,
        val exitCode: Int?,
        val eta: String? = null,
    )

    private val percentPattern = Regex("""(?<![\d.])(\d{1,3})%""")
    private val volumePattern = Regex("""(fg[-_][A-Za-z0-9._-]*\.bin)""", RegexOption.IGNORE_CASE)
    private val etaPattern = Regex("""ETA\s+(\S+)""")
    private val repackSuffix = Regex("""\s*\[[^\]]*(?:FitGirl|Repack)[^\]]*\]\s*$""", RegexOption.IGNORE_CASE)

    /** Folder names end with the repack tag. The install screen shows the game name. */
    fun displayName(raw: String): String {
        val stripped = raw.replace(repackSuffix, "").trim()
        return stripped.ifBlank { raw.trim() }
    }

    fun read(folder: File): Snapshot = parse(readTail(File(folder, FitGirlExtractorTool.LOG_NAME)))

    fun parse(text: String): Snapshot {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n')
            .lineSequence()
            .map { it.trimEnd() }
            .filter { line ->
                line.isNotBlank() && !line.startsWith("evshim:", ignoreCase = true)
            }
            .toList()
        var percent: Int? = null
        var volume: String? = null
        var eta: String? = null
        for (line in lines) {
            volumePattern.find(line)?.groupValues?.get(1)?.let { volume = it }
            etaPattern.find(line)?.groupValues?.get(1)?.let { eta = it }
            val values = percentPattern.findAll(line)
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .filter { it in 0..100 }
                .toList()
            if (values.isNotEmpty()) percent = values.last()
        }
        val exit = ExtractionRuntime.exitCode(text)
        val stage = when {
            exit == 0 -> Stage.DONE
            exit != null -> Stage.FAILED
            percent != null || volume != null -> Stage.EXTRACTING
            lines.any { line ->
                line.contains("arc-unpack", ignoreCase = true) ||
                    line.contains(" list ", ignoreCase = true)
            } -> Stage.ANALYZING
            else -> Stage.PREPARING
        }
        val tail = if (lines.size > MAX_LINES) lines.takeLast(MAX_LINES) else lines
        return Snapshot(stage, percent, volume, tail, exit, eta)
    }

    private fun readTail(log: File): String {
        if (!log.isFile) return ""
        return try {
            FileInputStream(log).use { input ->
                val length = log.length()
                val start = (length - TAIL_BYTES).coerceAtLeast(0L)
                if (start > 0L) input.skip(start)
                input.readBytes().toString(Charsets.UTF_8)
            }
        } catch (ignored: Exception) {
            ""
        }
    }
}
