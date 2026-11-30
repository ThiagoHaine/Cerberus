package app.gamenative.ui.screen.cerberus

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.library.LibraryAction
import app.gamenative.library.LibraryGame
import app.gamenative.library.libraryAction

@Composable
internal fun CerberusHomePane(
    games: List<LibraryGame>,
    onExplore: () -> Unit,
    onLibrary: () -> Unit,
    onSources: () -> Unit,
    onRuntime: () -> Unit = {},
    onImportFolder: () -> Unit,
    onGameAction: (LibraryGame) -> Unit,
    onOpenGame: (LibraryGame) -> Unit,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val recentGames = remember(games) {
        games.filter { it.lastPlayedAt != null || it.installState == "READY" }
            .sortedByDescending { it.lastPlayedAt ?: 0L }
    }
    val favoriteGames = remember(games) {
        games.filter { it.favorite }
    }
    val featuredGame = remember(games, recentGames, favoriteGames) {
        recentGames.firstOrNull() ?: favoriteGames.firstOrNull() ?: games.firstOrNull()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = CerberusTokens.spaceLg,
            vertical = CerberusTokens.spaceMd,
        ),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXl),
    ) {
        // Atalho de pesquisa rápida
        item(key = "quick_search") {
            QuickSearchBar(onClick = onExplore)
        }

        // Hero Banner principal
        item(key = "hero") {
            if (featuredGame != null) {
                val action = libraryAction(featuredGame.installState)
                val status = cerberusInstallStatus(featuredGame.installState)
                val notInstalled = featuredGame.installState.isBlank() || featuredGame.installState == "CATALOGUE"
                val subtitle = when {
                    featuredGame.playTimeSeconds > 0L && !notInstalled ->
                        "${stringResource(status.labelRes)} · ${formatPlayTime(featuredGame.playTimeSeconds)}"
                    featuredGame.playTimeSeconds > 0L -> formatPlayTime(featuredGame.playTimeSeconds)
                    notInstalled -> null
                    else -> stringResource(status.labelRes)
                }
                CerberusHeroBanner(
                    eyebrow = stringResource(
                        if (featuredGame.lastPlayedAt != null) R.string.cerberus_home_continue
                        else R.string.cerberus_home_your_library,
                    ),
                    title = featuredGame.title,
                    subtitle = subtitle,
                    actionLabel = stringResource(cerberusActionLabel(action)),
                    actionIcon = if (action == LibraryAction.PLAY) Icons.Rounded.PlayArrow else Icons.Rounded.Explore,
                    bannerUrl = steamHeroBannerUrl(featuredGame.catalogueIdentity, null, featuredGame.coverUrl),
                    onAction = { onGameAction(featuredGame) },
                    height = if (landscape) 188.dp else 216.dp,
                )
            } else {
                CerberusHeroBanner(
                    eyebrow = stringResource(R.string.cerberus_title),
                    title = stringResource(R.string.cerberus_home_discover_title),
                    subtitle = stringResource(R.string.cerberus_home_lead),
                    actionLabel = stringResource(R.string.cerberus_explore),
                    actionIcon = Icons.Rounded.Explore,
                    bannerUrl = null,
                    onAction = onExplore,
                    height = if (landscape) 176.dp else 196.dp,
                )
            }
        }

        // Continuar jogando
        if (recentGames.isNotEmpty()) {
            item(key = "continue_playing") {
                HorizontalGameShelf(
                    title = stringResource(R.string.cerberus_home_continue),
                    games = recentGames.take(10),
                    actionLabel = stringResource(R.string.cerberus_see_all),
                    onSeeAll = onLibrary,
                    onOpenGame = onOpenGame,
                )
            }
        }

        // Favoritos
        if (favoriteGames.isNotEmpty()) {
            item(key = "favorites") {
                HorizontalGameShelf(
                    title = stringResource(R.string.cerberus_home_favorites),
                    games = favoriteGames.take(10),
                    actionLabel = stringResource(R.string.cerberus_see_all),
                    onSeeAll = onLibrary,
                    onOpenGame = onOpenGame,
                )
            }
        }

        // Sua biblioteca (quando há jogos além dos recentes ou quando recentes está vazio)
        if (games.isNotEmpty()) {
            item(key = "library_shelf") {
                HorizontalGameShelf(
                    title = stringResource(R.string.cerberus_home_your_library),
                    games = games.take(12),
                    actionLabel = stringResource(R.string.cerberus_see_all),
                    onSeeAll = onLibrary,
                    onOpenGame = onOpenGame,
                )
            }
        }

        // Acesso rápido compacto (Importar pasta e Fontes)
        item(key = "quick_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                CerberusSectionHeader(title = stringResource(R.string.cerberus_home_quick_actions))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                ) {
                    QuickActionCard(
                        icon = Icons.Rounded.Source,
                        title = stringResource(R.string.sources_title),
                        subtitle = stringResource(R.string.cerberus_sources_subtitle),
                        onClick = onSources,
                        modifier = Modifier.weight(1f),
                    )
                    QuickActionCard(
                        icon = Icons.Rounded.CreateNewFolder,
                        title = stringResource(R.string.cerberus_import_folder),
                        subtitle = stringResource(R.string.cerberus_import_folder_subtitle),
                        onClick = onImportFolder,
                        modifier = Modifier.weight(1f),
                    )
                }
                QuickActionCard(
                    icon = Icons.Rounded.DesktopWindows,
                    title = stringResource(R.string.cerberus_runtime),
                    subtitle = stringResource(R.string.cerberus_runtime_subtitle),
                    onClick = onRuntime,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "bottom_spacer") {
            Spacer(Modifier.height(CerberusTokens.spaceMd))
        }
    }
}

@Composable
private fun QuickSearchBar(onClick: () -> Unit) {
    val shape = RoundedCornerShape(CerberusTokens.radiusLg)
    Surface(
        onClick = onClick,
        shape = shape,
        color = CerberusTokens.bgSurface,
        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .cerberusFocusRing(shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CerberusTokens.spaceLg, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = CerberusTokens.textSecondary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.cerberus_home_search_placeholder),
                style = MaterialTheme.typography.bodyMedium,
                color = CerberusTokens.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HorizontalGameShelf(
    title: String,
    games: List<LibraryGame>,
    actionLabel: String,
    onSeeAll: () -> Unit,
    onOpenGame: (LibraryGame) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
        CerberusSectionHeader(
            title = title,
            actionLabel = actionLabel,
            onAction = onSeeAll,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            items(games, key = { it.id }) { game ->
                val status = cerberusInstallStatus(game.installState)
                val notInstalled = game.installState.isBlank() || game.installState == "CATALOGUE"
                CerberusPosterCard(
                    title = game.title,
                    primaryCoverUrl = steamPortraitCoverUrl(game.catalogueIdentity, game.coverUrl),
                    fallbackCoverUrl = game.coverUrl ?: steamHeaderArtwork(game.catalogueIdentity),
                    extraCoverUrls = steamCoverExtras(game.catalogueIdentity, game.coverUrl),
                    subtitle = if (game.playTimeSeconds > 0L) formatPlayTime(game.playTimeSeconds) else null,
                    badge = if (notInstalled) null else status,
                    favorite = game.favorite,
                    onClick = { onOpenGame(game) },
                    modifier = Modifier.width(132.dp),
                )
            }
        }
    }
}

@Composable
private fun QuickActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(CerberusTokens.radiusMd)
    Surface(
        onClick = onClick,
        shape = shape,
        color = CerberusTokens.bgSurface,
        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
        modifier = modifier
            .heightIn(min = 84.dp)
            .cerberusFocusRing(shape),
    ) {
        Column(
            modifier = Modifier.padding(CerberusTokens.spaceMd),
            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CerberusTokens.accentContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = CerberusTokens.accentLight,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = CerberusTokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = CerberusTokens.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0E12, widthDp = 390, heightDp = 844)
@Preview(showBackground = true, backgroundColor = 0xFF0D0E12, widthDp = 844, heightDp = 390)
@Composable
private fun PreviewCerberusHomePane() {
    CerberusTheme {
        val sample = listOf(
            LibraryGame(
                id = "steam:504230",
                title = "Celeste",
                catalogueIdentity = "steam:504230",
                folder = "/games/celeste",
                executable = "Celeste.exe",
                workingDirectory = "",
                launchArgs = "",
                favorite = true,
                playTimeSeconds = 5400,
                lastPlayedAt = 1000L,
                installState = "READY",
                sessionStartedAt = null,
                lastHeartbeatAt = null,
                coverUrl = null,
            ),
            LibraryGame(
                id = "steam:367520",
                title = "Hollow Knight",
                catalogueIdentity = "steam:367520",
                folder = null,
                executable = null,
                workingDirectory = "",
                launchArgs = "",
                favorite = false,
                playTimeSeconds = 0,
                lastPlayedAt = null,
                installState = "CATALOGUE",
                sessionStartedAt = null,
                lastHeartbeatAt = null,
                coverUrl = null,
            ),
        )
        CerberusHomePane(
            games = sample,
            onExplore = {},
            onLibrary = {},
            onSources = {},
            onImportFolder = {},
            onGameAction = {},
            onOpenGame = {},
        )
    }
}
