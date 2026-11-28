package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gamenative.R
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage

enum class CerberusDestination { Home, Explore, Library, Downloads }

@Composable
fun CerberusDestinationBar(
    selected: CerberusDestination,
    landscape: Boolean,
    onSelect: (CerberusDestination) -> Unit,
    focusRequester: FocusRequester? = null,
) {
    if (landscape) {
        NavigationRail(containerColor = CerberusTokens.panel) {
            CerberusDestination.entries.forEach { item ->
                NavigationRailItem(
                    modifier = if (item == selected && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier,
                    selected = selected == item,
                    onClick = { onSelect(item) },
                    icon = { DestinationIcon(item, selected) },
                    label = { Text(stringResource(destinationLabel(item)), color = CerberusTokens.paper, maxLines = 1) },
                )
            }
        }
    } else {
        NavigationBar(containerColor = CerberusTokens.panel) {
            CerberusDestination.entries.forEach { item ->
                NavigationBarItem(
                    modifier = if (item == selected && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier,
                    selected = selected == item,
                    onClick = { onSelect(item) },
                    icon = { DestinationIcon(item, selected) },
                    label = { Text(stringResource(destinationLabel(item)), color = CerberusTokens.paper, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

@Composable
fun CerberusHero(title: String, body: String, action: String, onAction: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CerberusTokens.spaceMd))
            .background(CerberusTokens.panel)
            .padding(CerberusTokens.spaceLg),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
    ) {
        Text(title, color = CerberusTokens.paper)
        if (body.isNotBlank()) Text(body, color = CerberusTokens.muted)
        Button(onClick = onAction, modifier = Modifier.fillMaxWidth().heightIn(min = CerberusTokens.touch)) {
            Text(action)
        }
    }
}

@Composable
fun CerberusCover(title: String, coverUrl: String?, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(CerberusTokens.spaceSm)
    if (coverUrl.isNullOrBlank()) {
        Box(
            modifier = modifier.clip(shape).background(CerberusTokens.panel),
            contentAlignment = Alignment.Center,
        ) {
            Text(title.take(1).uppercase(), color = CerberusTokens.accent)
        }
    } else {
        CoilImage(
            imageModel = { coverUrl },
            imageOptions = ImageOptions(contentScale = ContentScale.Crop, contentDescription = title),
            modifier = modifier.clip(shape),
            failure = {
                Box(Modifier.fillMaxSize().background(CerberusTokens.panel), contentAlignment = Alignment.Center) {
                    Text(title.take(1).uppercase(), color = CerberusTokens.accent)
                }
            },
        )
    }
}

@Composable
fun CerberusEmptyState(title: String, body: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = CerberusTokens.spaceXl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
    ) {
        Text(title, color = CerberusTokens.paper)
        Text(body, color = CerberusTokens.muted)
        if (action != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.heightIn(min = CerberusTokens.touch)) { Text(action) }
        }
    }
}

@Composable
fun CerberusErrorState(message: String, onRetry: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CerberusTokens.spaceSm))
            .background(CerberusTokens.panel)
            .padding(CerberusTokens.spaceLg),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
    ) {
        Text(message, color = CerberusTokens.danger)
        if (onRetry != null) {
            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                Text(stringResource(R.string.cerberus_retry), color = CerberusTokens.paper)
            }
        }
    }
}

@Composable
fun CerberusSkeleton(lines: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
        repeat(lines) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (it == 0) 120.dp else 18.dp)
                    .clip(RoundedCornerShape(CerberusTokens.spaceSm))
                    .background(CerberusTokens.panel),
            )
        }
    }
}

@Composable
fun CerberusDownloadRow(name: String, detail: String, progress: Float) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CerberusTokens.spaceSm))
            .background(CerberusTokens.panel)
            .padding(CerberusTokens.spaceMd)
            .cerberusFocusRing(),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs),
    ) {
        Text(name, color = CerberusTokens.paper, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(detail, color = CerberusTokens.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(top = CerberusTokens.spaceSm),
            color = CerberusTokens.accent,
            trackColor = CerberusTokens.ink,
        )
    }
}

@Composable
private fun DestinationIcon(item: CerberusDestination, selected: CerberusDestination) {
    Icon(
        when (item) {
            CerberusDestination.Home -> Icons.Default.Home
            CerberusDestination.Explore -> Icons.Default.Search
            CerberusDestination.Library -> Icons.Default.Star
            CerberusDestination.Downloads -> Icons.Default.Download
        },
        contentDescription = stringResource(destinationLabel(item)),
        tint = if (item == selected) CerberusTokens.accent else CerberusTokens.muted,
        modifier = Modifier.size(24.dp),
    )
}

private fun destinationLabel(item: CerberusDestination): Int = when (item) {
    CerberusDestination.Home -> R.string.cerberus_home
    CerberusDestination.Explore -> R.string.cerberus_explore
    CerberusDestination.Library -> R.string.cerberus_library
    CerberusDestination.Downloads -> R.string.cerberus_downloads
}

@Composable
fun CerberusSectionPreview(section: CerberusDestination, libraryEmpty: Boolean, downloadsFailed: Boolean) {
    Column(Modifier.fillMaxSize().background(CerberusTokens.ink).padding(CerberusTokens.spaceLg)) {
        when (section) {
            CerberusDestination.Home -> Text(stringResource(R.string.cerberus_home_lead), color = CerberusTokens.paper)
            CerberusDestination.Explore -> Text(stringResource(R.string.catalogue_title), color = CerberusTokens.paper)
            CerberusDestination.Library -> {
                if (libraryEmpty) {
                    CerberusEmptyState(
                        title = stringResource(R.string.cerberus_library_empty),
                        body = stringResource(R.string.cerberus_home_lead),
                    )
                } else {
                    Text(stringResource(R.string.cerberus_library), color = CerberusTokens.paper)
                }
            }
            CerberusDestination.Downloads -> {
                if (downloadsFailed) {
                    CerberusErrorState(message = stringResource(R.string.cerberus_downloads_error))
                } else {
                    CerberusEmptyState(
                        title = stringResource(R.string.cerberus_downloads_empty),
                        body = stringResource(R.string.cerberus_home_lead),
                    )
                }
            }
        }
    }
}
