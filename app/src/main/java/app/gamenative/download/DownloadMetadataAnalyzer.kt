package app.gamenative.download

enum class InstallationStrategy {
    DIRECT,
    NATIVE_ARCHIVE,
    NATIVE_INSTALLER,
    WINDOWS_INSTALLER,
    DISK_IMAGE,
    UNKNOWN,
}

enum class AnalysisConfidence { HIGH, MEDIUM, LOW }

data class ContentFile(val index: Int, val path: String, val bytes: Long)

data class VolumeGroup(val label: String, val indexes: List<Int>, val format: String, val complete: Boolean)

data class DownloadAnalysis(
    val strategy: InstallationStrategy,
    val confidence: AnalysisConfidence,
    val evidence: List<String>,
    val warnings: List<String>,
    val files: List<ContentFile>,
    val groups: List<VolumeGroup>,
    val selectedBytes: Long,
    val recommendedFreeBytes: Long,
    val formatLabel: String,
)

/**
 * Classifica a árvore de um torrent pela estrutura dos arquivos.
 * O nome do fornecedor não entra na decisão. A classificação não promete
 * que o runtime Windows vai executar o jogo.
 */
object DownloadMetadataAnalyzer {
    const val MARGIN_BYTES = 64L * 1024L * 1024L
    const val WARNING_WINDOWS = "WINDOWS_INSTALLER"
    const val WARNING_ARCHIVE = "ARCHIVE_SPACE"
    const val WARNING_DISK = "DISK_IMAGE"
    const val WARNING_UNKNOWN = "UNKNOWN"
    const val WARNING_PARTIAL = "PARTIAL_VOLUME"
    const val WARNING_REDIST = "REDIST_PRESENT"

    private val supportedArchive = setOf("zip", "rar", "7z", "tar", "tgz", "gz")
    private val redist = Regex("(?i)(^|/)(_?commonredist|redist|prerequisites)(/|$)")
    private val installerFile = Regex("(?i)(^|/)(setup|install|installer)\\.exe$|(?i)\\.msi$")

    fun analyze(files: List<ContentFile>, selected: Set<Int>? = null): DownloadAnalysis {
        val chosen = files.filter { selected == null || it.index in selected }
        val groups = volumeGroups(files)
        val selectedGroups = groups.filter { group -> group.indexes.any { selected == null || it in selected } }
        val partial = selectedGroups.any { group ->
            val picked = group.indexes.count { selected == null || it in selected }
            !group.complete || (selected != null && picked != group.indexes.size)
        }
        val selectedBytes = chosen.sumOf { it.bytes.coerceAtLeast(0L) }
        val paths = chosen.map { it.path.replace('\\', '/') }
        val names = paths.map { it.substringAfterLast('/').lowercase() }
        val gameExecutables = paths.filter { looksLikeGameExecutable(it) }
        val rootInstallers = paths.filter { installerFile.containsMatchIn(it) && !redist.containsMatchIn(it) }
        val redistInstallers = paths.filter {
            redist.containsMatchIn(it) && it.endsWith(".exe", ignoreCase = true)
        }
        val archives = names.filter { archiveFormat(it) in supportedArchive }
        val disks = names.filter { it.endsWith(".iso") || it.endsWith(".img") }
        val archiveBytes = chosen.filter { archiveFormat(it.path.substringAfterLast('/')) in supportedArchive }.sumOf { it.bytes }
        val evidence = mutableListOf<String>()
        if (gameExecutables.isNotEmpty()) evidence += "game-executable"
        if (names.any { it.endsWith(".dll") }) evidence += "dll"
        if (names.any { it == "unityplayer.dll" } || paths.any { it.contains("_Data/", ignoreCase = true) }) evidence += "unity"
        if (names.any { it.endsWith("win64-shipping.exe") } || paths.any { it.contains("/Binaries/Win64/", ignoreCase = true) }) {
            evidence += "unreal"
        }
        if (archives.isNotEmpty()) evidence += "archive:${archives.size}"
        if (rootInstallers.isNotEmpty()) evidence += "windows-installer"
        if (redistInstallers.isNotEmpty()) evidence += "redist-installer"
        if (disks.isNotEmpty()) evidence += "disk-image"
        if (selectedGroups.isNotEmpty()) evidence += "volumes:${selectedGroups.size}"

        val archiveDominant = archiveBytes > 0 && archiveBytes * 2 >= selectedBytes.coerceAtLeast(1)
        val hasGameTree = gameExecutables.isNotEmpty() && (
            names.any { it.endsWith(".dll") } || "unity" in evidence || "unreal" in evidence
            )
        val fitGirl = app.gamenative.install.FitGirlRepackDetector.matchesPaths(paths)
        if (fitGirl) evidence += "fitgirl-repack"
        // FitGirl wins first: packs often ship redist .exe/.dll that look like a "game tree"
        // and would otherwise fall through to UNKNOWN / DIRECT before NATIVE_INSTALLER.
        val strategy = when {
            fitGirl -> InstallationStrategy.NATIVE_INSTALLER
            hasGameTree && archiveDominant -> InstallationStrategy.UNKNOWN
            hasGameTree && disks.isNotEmpty() -> InstallationStrategy.UNKNOWN
            hasGameTree -> InstallationStrategy.DIRECT
            rootInstallers.isNotEmpty() && gameExecutables.isEmpty() -> InstallationStrategy.WINDOWS_INSTALLER
            disks.isNotEmpty() && archives.isEmpty() -> InstallationStrategy.DISK_IMAGE
            archives.isNotEmpty() && disks.isEmpty() && gameExecutables.isEmpty() -> InstallationStrategy.NATIVE_ARCHIVE
            else -> InstallationStrategy.UNKNOWN
        }
        val confidence = when {
            strategy == InstallationStrategy.UNKNOWN -> AnalysisConfidence.LOW
            strategy == InstallationStrategy.DIRECT && ("unity" in evidence || "unreal" in evidence) -> AnalysisConfidence.HIGH
            strategy == InstallationStrategy.NATIVE_ARCHIVE && selectedGroups.all { it.complete } -> AnalysisConfidence.HIGH
            strategy == InstallationStrategy.WINDOWS_INSTALLER && rootInstallers.size == 1 -> AnalysisConfidence.HIGH
            strategy == InstallationStrategy.NATIVE_INSTALLER && fitGirl -> AnalysisConfidence.HIGH
            strategy == InstallationStrategy.DISK_IMAGE -> AnalysisConfidence.MEDIUM
            else -> AnalysisConfidence.MEDIUM
        }
        val warnings = buildList {
            if (strategy == InstallationStrategy.WINDOWS_INSTALLER || (rootInstallers.isNotEmpty() && !fitGirl)) {
                add(WARNING_WINDOWS)
            }
            if (strategy == InstallationStrategy.NATIVE_ARCHIVE || strategy == InstallationStrategy.NATIVE_INSTALLER) {
                add(WARNING_ARCHIVE)
            }
            if (strategy == InstallationStrategy.DISK_IMAGE || disks.isNotEmpty()) add(WARNING_DISK)
            if (strategy == InstallationStrategy.UNKNOWN) add(WARNING_UNKNOWN)
            if (partial) add(WARNING_PARTIAL)
            if (redistInstallers.isNotEmpty()) add(WARNING_REDIST)
        }.distinct()
        val recommended = if (
            strategy == InstallationStrategy.NATIVE_ARCHIVE ||
            strategy == InstallationStrategy.NATIVE_INSTALLER
        ) {
            selectedBytes * 3 + MARGIN_BYTES
        } else {
            selectedBytes + MARGIN_BYTES
        }
        return DownloadAnalysis(
            strategy = strategy,
            confidence = confidence,
            evidence = evidence,
            warnings = warnings,
            files = files,
            groups = groups,
            selectedBytes = selectedBytes,
            recommendedFreeBytes = recommended,
            formatLabel = formatLabel(strategy, names, selectedGroups),
        )
    }

    fun volumeGroups(files: List<ContentFile>): List<VolumeGroup> {
        val buckets = linkedMapOf<String, MutableList<ContentFile>>()
        files.forEach { file ->
            val key = volumeKey(file.path) ?: return@forEach
            buckets.getOrPut(key) { mutableListOf() }.add(file)
        }
        return buckets.map { (key, members) ->
            val format = archiveFormat(key.substringAfterLast('/')) ?: "archive"
            val leafs = members.map { it.path.substringAfterLast('/').lowercase() }
            VolumeGroup(
                label = key,
                indexes = members.map { it.index }.sorted(),
                format = format,
                complete = volumesLookComplete(leafs, format),
            )
        }.filter { group ->
            group.indexes.size > 1 || !group.complete
        }
    }

    fun looksLikeGameExecutable(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        if (!normalized.endsWith(".exe", ignoreCase = true)) return false
        if (redist.containsMatchIn(normalized)) return false
        if (installerFile.containsMatchIn(normalized)) return false
        // Keep torrent classification aligned with install-time payload rules.
        if (app.gamenative.install.PayloadLocator.isAuxiliary(normalized)) return false
        if (app.gamenative.install.PayloadLocator.isInstaller(normalized)) return false
        val name = normalized.substringAfterLast('/').lowercase()
        val blocked = listOf(
            "unins", "uninstall", "crash", "updater", "update", "vcredist", "vc_redist",
            "dxsetup", "dxwebsetup", "dotnet", "oalinst", "physx", "fitgirl-extractor", "arc-unpack",
        )
        return blocked.none { name.contains(it) }
    }

    private fun volumeKey(path: String): String? {
        val normalized = path.replace('\\', '/')
        val name = normalized.substringAfterLast('/')
        val folder = normalized.substringBeforeLast('/', "")
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        val lower = name.lowercase()
        Regex("(?i)^(.+)\\.part\\d+\\.rar$").find(lower)?.let { return prefix + it.groupValues[1] + ".rar" }
        Regex("(?i)^(.+)\\.r\\d{2}$").find(lower)?.let { return prefix + it.groupValues[1] + ".rar" }
        Regex("(?i)^(.+\\.7z)\\.\\d{3}$").find(lower)?.let { return prefix + it.groupValues[1] }
        Regex("(?i)^(.+)\\.z\\d{2}$").find(lower)?.let { return prefix + it.groupValues[1] + ".zip" }
        if (lower.endsWith(".rar") || lower.endsWith(".zip") || lower.endsWith(".7z")) {
            return prefix + lower
        }
        return null
    }

    private fun volumesLookComplete(names: List<String>, format: String): Boolean {
        val multipart = names.any {
            it.contains(".part") || it.contains(".7z.") ||
                Regex("\\.r\\d{2}$").containsMatchIn(it) || Regex("\\.z\\d{2}$").containsMatchIn(it)
        }
        if (!multipart) return names.size <= 1
        if (names.size <= 1) return false
        return when (format) {
            "rar" -> names.any { it.endsWith(".rar") && !Regex("\\.part\\d+\\.rar$").containsMatchIn(it) } ||
                names.any { Regex("\\.part0*1\\.rar$").containsMatchIn(it) }
            "7z" -> names.any { it.endsWith(".7z") || it.endsWith(".7z.001") }
            "zip" -> names.any { it.endsWith(".zip") }
            else -> true
        }
    }

    private fun archiveFormat(name: String): String? {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> "tar"
            lower.endsWith(".7z") || Regex("\\.7z\\.\\d{3}$").containsMatchIn(lower) -> "7z"
            lower.endsWith(".rar") || Regex("\\.r\\d{2}$").containsMatchIn(lower) -> "rar"
            lower.endsWith(".zip") || Regex("\\.z\\d{2}$").containsMatchIn(lower) -> "zip"
            lower.endsWith(".tar") -> "tar"
            else -> null
        }
    }

    private fun formatLabel(strategy: InstallationStrategy, names: List<String>, groups: List<VolumeGroup>): String {
        if (strategy == InstallationStrategy.NATIVE_INSTALLER && names.any { it.startsWith("fg") && it.endsWith(".bin") }) {
            return "FitGirl"
        }
        if (groups.isNotEmpty() && strategy != InstallationStrategy.NATIVE_INSTALLER) {
            return groups.joinToString(", ") { it.format }.uppercase()
        }
        val archive = names.firstNotNullOfOrNull { archiveFormat(it) }
        if (archive != null && strategy == InstallationStrategy.NATIVE_ARCHIVE) return archive.uppercase()
        return when (strategy) {
            InstallationStrategy.DIRECT -> "Windows"
            InstallationStrategy.WINDOWS_INSTALLER -> "Windows installer"
            InstallationStrategy.DISK_IMAGE -> "Disk image"
            InstallationStrategy.NATIVE_INSTALLER -> "FitGirl / FreeArc"
            InstallationStrategy.NATIVE_ARCHIVE -> archive?.uppercase() ?: "Archive"
            InstallationStrategy.UNKNOWN -> "Unknown"
        }
    }
}
