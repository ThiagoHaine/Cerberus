package app.gamenative.gamefixes

import android.content.Context
import app.gamenative.data.GameSource
import app.gamenative.install.FitGirlExtractorTool
import app.gamenative.install.FreeArcExtractorTool
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import com.winlator.container.Container
import java.io.File
import timber.log.Timber

object GameFixesRegistry {
    private const val GAME_DRIVE_LETTER = "A"

    private val fixes: Map<Pair<GameSource, String>, GameFix> = listOf(
        CUSTOM_GAME_Fix_WowB_ARM64,
    ).associateBy { it.gameSource to it.gameId }

    /** Applied to every custom game before launch (Android 39-bit VA compatibility). */
    private val globalFixes: List<GameFix> = listOf(
        HighVaMemoryBaseFix(),
    )

    private var fixesProvider: () -> Map<Pair<GameSource, String>, GameFix> = { fixes }
    private var globalFixesProvider: () -> List<GameFix> = { globalFixes }

    fun applyFor(context: Context, appId: String, container: Container) {
        val source = ContainerUtils.extractGameSourceFromContainerId(appId)
        if (source != GameSource.CUSTOM_GAME) return
        val exe = CustomGameScanner.getLaunchExecutable(container)
        if (exe.isEmpty()) return
        val catalogId = exe.substringAfterLast('\\').substringAfterLast('/').lowercase()
        // Never rewrite FitGirl unpack helpers; they are not game executables.
        if (FitGirlExtractorTool.isToolName(catalogId) || FreeArcExtractorTool.isLauncherName(catalogId)) {
            Timber.i("GameFixesRegistry: Skipping fixes for install tool: $catalogId")
            return
        }
        val path = CustomGameScanner.getFolderPathFromAppId(appId) ?: return
        if (path.isEmpty() || !File(path).exists()) return
        val letter = Container.drivesIterator(container.drives)
            .firstOrNull { it[1] == path }?.get(0) ?: GAME_DRIVE_LETTER
        val windowsPath = "$letter:\\"
        Timber.i("GameFixesRegistry: Applying global fixes for game: $source $catalogId")
        for (fix in globalFixesProvider()) {
            runCatching { fix.apply(context, catalogId, path, windowsPath, container) }
                .onFailure { Timber.tag("GameFixes").w(it, "Global fix failed for %s", catalogId) }
        }
        val fix = fixesProvider()[source to catalogId] ?: return
        Timber.i("GameFixesRegistry: Applying keyed fixes for game: $source $catalogId")
        fix.apply(context, catalogId, path, windowsPath, container)
    }

    internal fun setFixesProviderForTests(provider: (() -> Map<Pair<GameSource, String>, GameFix>)?) {
        fixesProvider = provider ?: { fixes }
    }

    internal fun setGlobalFixesProviderForTests(provider: (() -> List<GameFix>)?) {
        globalFixesProvider = provider ?: { globalFixes }
    }
}
