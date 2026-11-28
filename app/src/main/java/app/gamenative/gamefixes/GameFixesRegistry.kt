package app.gamenative.gamefixes

import android.content.Context
import app.gamenative.data.GameSource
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

    private var fixesProvider: () -> Map<Pair<GameSource, String>, GameFix> = { fixes }

    fun applyFor(context: Context, appId: String, container: Container) {
        val source = ContainerUtils.extractGameSourceFromContainerId(appId)
        if (source != GameSource.CUSTOM_GAME) return
        val exe = CustomGameScanner.getLaunchExecutable(container)
        if (exe.isEmpty()) return
        val catalogId = exe.substringAfterLast('\\').substringAfterLast('/').lowercase()
        Timber.i("GameFixesRegistry: Applying fixes for game: $source $catalogId if available")
        val fix = fixesProvider()[source to catalogId] ?: return
        val path = CustomGameScanner.getFolderPathFromAppId(appId) ?: return
        if (path.isEmpty() || !File(path).exists()) return
        val letter = Container.drivesIterator(container.drives)
            .firstOrNull { it[1] == path }?.get(0) ?: GAME_DRIVE_LETTER
        fix.apply(context, catalogId, path, "$letter:\\", container)
    }

    internal fun setFixesProviderForTests(provider: (() -> Map<Pair<GameSource, String>, GameFix>)?) {
        fixesProvider = provider ?: { fixes }
    }
}
