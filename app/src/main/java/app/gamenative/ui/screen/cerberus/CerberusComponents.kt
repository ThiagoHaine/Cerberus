package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.library.LibraryGame
import app.gamenative.library.LibraryLaunchers
import com.skydoves.landscapist.ImageOptions
import kotlinx.coroutines.launch
import com.skydoves.landscapist.coil.CoilImage

enum class CerberusDestination { Home, Explore, Library, Downloads }

@Composable
fun CerberusDestinationBar(
    selected: CerberusDestination,
    landscape: Boolean,
    onSelect: (CerberusDestination) -> Unit,
    focusRequester: FocusRequester? = null,
    bottomAction: (@Composable () -> Unit)? = null,
) {
    if (landscape) {
        NavigationRail(
            containerColor = CerberusTokens.bgSurface,
            contentColor = CerberusTokens.textPrimary,
            header = {
                Box(
                    modifier = Modifier
                        .padding(top = CerberusTokens.spaceMd, bottom = CerberusTokens.spaceSm)
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CerberusTokens.accentContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SportsEsports,
                        contentDescription = stringResource(R.string.cerberus_title),
                        tint = CerberusTokens.accentLight,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
        ) {
            Spacer(Modifier.height(CerberusTokens.spaceXs))
            CerberusDestination.entries.forEach { item ->
                val isSelected = selected == item
                NavigationRailItem(
                    modifier = (if (isSelected && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
                    selected = isSelected,
                    onClick = { onSelect(item) },
                    icon = { DestinationIcon(item, isSelected) },
                    label = {
                        Text(
                            text = stringResource(destinationLabel(item)),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                        )
                    },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = CerberusTokens.accentLight,
                        selectedTextColor = CerberusTokens.textPrimary,
                        indicatorColor = CerberusTokens.accentContainer,
                        unselectedIconColor = CerberusTokens.textSecondary,
                        unselectedTextColor = CerberusTokens.textSecondary,
                    ),
                )
            }
            if (bottomAction != null) {
                Spacer(Modifier.weight(1f))
                bottomAction()
                Spacer(Modifier.height(CerberusTokens.spaceMd))
            }
        }
    } else {
        Column {
            HorizontalDivider(color = CerberusTokens.borderSubtle, thickness = 1.dp)
            NavigationBar(
                containerColor = CerberusTokens.bgSurface,
                contentColor = CerberusTokens.textPrimary,
                tonalElevation = 0.dp,
            ) {
                CerberusDestination.entries.forEach { item ->
                    val isSelected = selected == item
                    NavigationBarItem(
                        modifier = (if (isSelected && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                            .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
                        selected = isSelected,
                        onClick = { onSelect(item) },
                        icon = { DestinationIcon(item, isSelected) },
                        label = {
                            Text(
                                text = stringResource(destinationLabel(item)),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                softWrap = false,
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = CerberusTokens.accentLight,
                            selectedTextColor = CerberusTokens.textPrimary,
                            indicatorColor = CerberusTokens.accentContainer,
                            unselectedIconColor = CerberusTokens.textSecondary,
                            unselectedTextColor = CerberusTokens.textSecondary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
fun CerberusTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Surface(
        color = CerberusTokens.bgBase,
        contentColor = CerberusTokens.textPrimary,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = CerberusTokens.spaceMd, vertical = CerberusTokens.spaceXs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
            ) {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(CerberusTokens.touch)
                            .cerberusFocusRing(CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cerberus_back),
                            tint = CerberusTokens.textPrimary,
                        )
                    }
                } else {
                    Spacer(Modifier.width(CerberusTokens.spaceXs))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = CerberusTokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = CerberusTokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs),
                    content = actions,
                )
            }
            HorizontalDivider(color = CerberusTokens.borderSubtle.copy(alpha = 0.7f), thickness = 1.dp)
        }
    }
}

@Composable
fun CerberusPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = CerberusTokens.touch)
            .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
        shape = RoundedCornerShape(CerberusTokens.radiusMd),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = CerberusTokens.accent,
            contentColor = CerberusTokens.onAccent,
            disabledContainerColor = CerberusTokens.bgSurfaceHigh,
            disabledContentColor = CerberusTokens.textDisabled,
        ),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(CerberusTokens.spaceSm))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

@Composable
fun CerberusTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = CerberusTokens.touch)
            .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
        shape = RoundedCornerShape(CerberusTokens.radiusMd),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = CerberusTokens.bgSurfaceHigh,
            contentColor = CerberusTokens.textPrimary,
            disabledContainerColor = CerberusTokens.bgSurfaceElevated,
            disabledContentColor = CerberusTokens.textDisabled,
        ),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(CerberusTokens.spaceSm))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

@Composable
fun CerberusSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = CerberusTokens.touch)
            .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
        shape = RoundedCornerShape(CerberusTokens.radiusMd),
        border = BorderStroke(1.dp, CerberusTokens.borderStrong),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = CerberusTokens.textPrimary,
            disabledContentColor = CerberusTokens.textDisabled,
        ),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(CerberusTokens.spaceSm))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

@Composable
fun CerberusSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = CerberusTokens.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = CerberusTokens.textSecondary,
            )
        },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cerberus_close),
                        tint = CerberusTokens.textSecondary,
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(CerberusTokens.radiusLg),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = CerberusTokens.textPrimary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = CerberusTokens.textPrimary,
            unfocusedTextColor = CerberusTokens.textPrimary,
            cursorColor = CerberusTokens.accentLight,
            focusedContainerColor = CerberusTokens.bgSurfaceElevated,
            unfocusedContainerColor = CerberusTokens.bgSurface,
            focusedBorderColor = CerberusTokens.accentBright,
            unfocusedBorderColor = CerberusTokens.borderSubtle,
        ),
    )
}

@Composable
fun CerberusFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 40.dp)
            .cerberusFocusRing(shape),
        shape = shape,
        color = if (selected) CerberusTokens.accentContainer else CerberusTokens.bgSurfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) CerberusTokens.accentBright else CerberusTokens.borderSubtle,
        ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) CerberusTokens.accentLight else CerberusTokens.textSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun CerberusStatusBadge(
    visual: CerberusStatusVisual,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(visual.containerColor)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(visual.dotColor),
        )
        Text(
            text = stringResource(visual.labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = visual.contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

@Composable
fun CerberusInstallStateRow(
    installState: String,
    canOverride: Boolean,
    onMarkInstalled: () -> Unit,
    onMarkAwaiting: () -> Unit,
    modifier: Modifier = Modifier,
    launcher: LibraryGame? = null,
) {
    var expanded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var pinnedEnabled by remember(launcher?.id) { mutableStateOf<Boolean?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(expanded, launcher?.id) {
        val game = launcher
        if (!expanded || game == null) return@LaunchedEffect
        pinnedEnabled = LibraryLaunchers.isEnabled(context, game.id)
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CerberusStatusBadge(
            visual = cerberusInstallStatus(installState),
            modifier = Modifier.weight(1f, fill = false),
        )
        if (canOverride) {
            Box {
                IconButton(
                    onClick = { expanded = true },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.cerberus_install_state_menu),
                        tint = CerberusTokens.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cerberus_mark_installed)) },
                        onClick = {
                            expanded = false
                            onMarkInstalled()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cerberus_mark_awaiting)) },
                        onClick = {
                            expanded = false
                            onMarkAwaiting()
                        },
                    )
                    val game = launcher
                    val enabledPin = pinnedEnabled
                    if (game != null && enabledPin != null) {
                        HorizontalDivider()
                        if (enabledPin) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cerberus_launcher_remove)) },
                                onClick = {
                                    expanded = false
                                    scope.launch { LibraryLaunchers.remove(context, game.id) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cerberus_launcher_recreate)) },
                                onClick = {
                                    expanded = false
                                    scope.launch { LibraryLaunchers.create(context, game) }
                                },
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cerberus_launcher_create)) },
                                onClick = {
                                    expanded = false
                                    scope.launch { LibraryLaunchers.create(context, game) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CerberusSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = CerberusTokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                modifier = Modifier.heightIn(min = CerberusTokens.touch),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = CerberusTokens.accentLight,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * Capa vertical 2:3 de jogo com fallback em cascata:
 * 1) [primaryUrl] (ex: Steam library_600x900.jpg)
 * 2) [fallbackUrl] (ex: header_image)
 * 3) Poster estilizado com gradiente escuro e iniciais
 */
@Composable
fun CerberusCoverPoster(
    title: String,
    primaryUrl: String?,
    fallbackUrl: String? = null,
    extraUrls: List<String> = emptyList(),
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CerberusTokens.radiusMd,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val urls = remember(primaryUrl, fallbackUrl, extraUrls) {
        (listOfNotNull(primaryUrl, fallbackUrl) + extraUrls)
            .filter { it.isNotBlank() }
            .distinct()
    }
    var index by remember(urls) { mutableIntStateOf(0) }
    var failedUrl by remember(urls) { mutableStateOf<String?>(null) }
    val current = urls.getOrNull(index)

    Box(
        modifier = modifier
            .clip(shape)
            .background(CerberusTokens.bgSurfaceElevated)
            .border(1.dp, CerberusTokens.borderSubtle.copy(alpha = 0.6f), shape),
    ) {
        if (current == null) {
            PosterPlaceholder(title)
        } else {
            CoilImage(
                imageModel = { current },
                imageOptions = ImageOptions(
                    contentScale = ContentScale.Crop,
                    contentDescription = title,
                ),
                modifier = Modifier.fillMaxSize(),
                loading = { PosterPlaceholder(title) },
                failure = {
                    LaunchedEffect(current) {
                        if (current != null && failedUrl != current && index < urls.lastIndex) {
                            failedUrl = current
                            index += 1
                        }
                    }
                    PosterPlaceholder(title)
                },
            )
        }
    }
}

@Composable
private fun PosterPlaceholder(title: String) {
    val initials = title
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.take(1).uppercase() }
        .ifBlank { "?" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        CerberusTokens.accentContainer,
                        CerberusTokens.bgSurfaceElevated,
                        CerberusTokens.bgSurface,
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs),
            modifier = Modifier.padding(CerberusTokens.spaceSm),
        ) {
            Text(
                text = initials,
                style = MaterialTheme.typography.headlineMedium,
                color = CerberusTokens.accentLight,
            )
        }
    }
}

/**
 * Compatibilidade com referências existentes a [CerberusCover].
 */
@Composable
fun CerberusCover(title: String, coverUrl: String?, modifier: Modifier = Modifier) {
    CerberusCoverPoster(title = title, primaryUrl = coverUrl, modifier = modifier)
}

@Composable
fun CerberusHeroBanner(
    eyebrow: String?,
    title: String,
    subtitle: String?,
    actionLabel: String,
    actionIcon: ImageVector?,
    bannerUrl: String?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
) {
    val shape = RoundedCornerShape(CerberusTokens.radiusLg)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        CerberusTokens.accentContainer,
                        CerberusTokens.bgSurfaceElevated,
                        CerberusTokens.bgSurface,
                    ),
                ),
            )
            .border(1.dp, CerberusTokens.borderSubtle, shape)
            .clickable(onClick = onAction)
            .cerberusFocusRing(shape),
    ) {
        if (!bannerUrl.isNullOrBlank()) {
            CoilImage(
                imageModel = { bannerUrl },
                imageOptions = ImageOptions(
                    contentScale = ContentScale.Crop,
                    contentDescription = title,
                ),
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Scrim escuro garantindo contraste AA para texto e botão
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to CerberusTokens.bgBase.copy(alpha = 0.25f),
                        0.45f to CerberusTokens.bgBase.copy(alpha = 0.65f),
                        1f to CerberusTokens.bgBase.copy(alpha = 0.94f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(CerberusTokens.spaceLg),
            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
        ) {
            if (!eyebrow.isNullOrBlank()) {
                Text(
                    text = eyebrow.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = CerberusTokens.accentLight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = CerberusTokens.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = CerberusTokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            CerberusPrimaryButton(
                text = actionLabel,
                icon = actionIcon,
                onClick = onAction,
            )
        }
    }
}

/**
 * Compatibilidade com referências antigas a [CerberusHero].
 */
@Composable
fun CerberusHero(title: String, body: String, action: String, onAction: () -> Unit) {
    CerberusHeroBanner(
        eyebrow = null,
        title = title,
        subtitle = body.takeIf { it.isNotBlank() },
        actionLabel = action,
        actionIcon = null,
        bannerUrl = null,
        onAction = onAction,
    )
}

@Composable
fun CerberusPosterCard(
    title: String,
    primaryCoverUrl: String?,
    fallbackCoverUrl: String? = null,
    extraCoverUrls: List<String> = emptyList(),
    subtitle: String? = null,
    badge: CerberusStatusVisual? = null,
    favorite: Boolean = false,
    onClick: () -> Unit,
    underTitle: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(CerberusTokens.radiusMd)
    Column(
        modifier = modifier
            .clip(shape)
            .background(CerberusTokens.bgSurface)
            .border(1.dp, CerberusTokens.borderSubtle.copy(alpha = 0.7f), shape)
            .clickable(onClick = onClick)
            .cerberusFocusRing(shape),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
        ) {
            CerberusCoverPoster(
                title = title,
                primaryUrl = primaryCoverUrl,
                fallbackUrl = fallbackCoverUrl,
                extraUrls = extraCoverUrls,
                cornerRadius = 0.dp,
                modifier = Modifier.fillMaxSize(),
            )
            if (badge != null) {
                CerberusStatusBadge(
                    visual = badge,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(CerberusTokens.spaceSm),
                )
            }
            if (favorite) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(CerberusTokens.spaceSm)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(CerberusTokens.bgBase.copy(alpha = 0.75f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = stringResource(R.string.cerberus_favorite),
                        tint = CerberusTokens.warning,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = CerberusTokens.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (underTitle != null) underTitle()
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = CerberusTokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (footer != null) {
                Spacer(Modifier.height(2.dp))
                footer()
            }
        }
    }
}

@Composable
fun CerberusSettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = CerberusTokens.textMuted,
            modifier = Modifier.padding(horizontal = CerberusTokens.spaceXs),
        )
        Surface(
            shape = RoundedCornerShape(CerberusTokens.radiusLg),
            color = CerberusTokens.bgSurface,
            border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun CerberusSettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    showDivider: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(onClick = onClick)
                .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd))
                .padding(horizontal = CerberusTokens.spaceLg, vertical = CerberusTokens.spaceMd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CerberusTokens.bgSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = CerberusTokens.accentLight,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = CerberusTokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = CerberusTokens.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = CerberusTokens.textMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                color = CerberusTokens.borderSubtle.copy(alpha = 0.65f),
                modifier = Modifier.padding(start = 68.dp),
            )
        }
    }
}

@Composable
fun CerberusEmptyState(
    title: String,
    body: String,
    icon: ImageVector = Icons.Rounded.SportsEsports,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CerberusTokens.radiusLg))
            .background(CerberusTokens.bgSurface)
            .border(1.dp, CerberusTokens.borderSubtle, RoundedCornerShape(CerberusTokens.radiusLg))
            .padding(horizontal = CerberusTokens.spaceXl, vertical = CerberusTokens.space2xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(CerberusTokens.accentContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = CerberusTokens.accentLight,
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = CerberusTokens.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = CerberusTokens.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(CerberusTokens.spaceXs))
            CerberusPrimaryButton(text = action, onClick = onAction)
        }
    }
}

@Composable
fun CerberusErrorState(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CerberusTokens.radiusMd))
            .background(CerberusTokens.dangerContainer)
            .border(1.dp, CerberusTokens.danger.copy(alpha = 0.4f), RoundedCornerShape(CerberusTokens.radiusMd))
            .padding(CerberusTokens.spaceLg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = CerberusTokens.onDangerContainer,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = CerberusTokens.onDangerContainer,
            modifier = Modifier.weight(1f),
        )
        if (onRetry != null) {
            TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = CerberusTokens.touch),
            ) {
                Text(
                    text = stringResource(R.string.cerberus_retry),
                    style = MaterialTheme.typography.labelLarge,
                    color = CerberusTokens.textPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun CerberusNoticeBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CerberusTokens.radiusMd))
            .background(CerberusTokens.accentContainer)
            .border(1.dp, CerberusTokens.accentBright.copy(alpha = 0.4f), RoundedCornerShape(CerberusTokens.radiusMd))
            .padding(horizontal = CerberusTokens.spaceMd, vertical = CerberusTokens.spaceSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = CerberusTokens.textPrimary,
            modifier = Modifier
                .weight(1f)
                .heightIn(max = 240.dp)
                .verticalScroll(rememberScrollState()),
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(CerberusTokens.touch),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cerberus_close),
                tint = CerberusTokens.accentLight,
            )
        }
    }
}

@Composable
fun CerberusSkeleton(lines: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd)) {
        repeat(lines) { index ->
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (index == lines - 1) 0.65f else 1f)
                    .height(if (index == 0) 136.dp else 20.dp)
                    .clip(RoundedCornerShape(CerberusTokens.radiusMd))
                    .background(CerberusTokens.bgSurfaceElevated),
            )
        }
    }
}

@Composable
fun CerberusDownloadRow(
    name: String,
    detail: String,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CerberusTokens.radiusMd))
            .background(CerberusTokens.bgSurface)
            .border(1.dp, CerberusTokens.borderSubtle, RoundedCornerShape(CerberusTokens.radiusMd))
            .padding(CerberusTokens.spaceMd)
            .cerberusFocusRing(),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs),
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            color = CerberusTokens.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = CerberusTokens.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = CerberusTokens.spaceSm)
                .height(6.dp)
                .clip(RoundedCornerShape(50)),
            color = CerberusTokens.accentBright,
            trackColor = CerberusTokens.bgSurfaceHigh,
        )
    }
}

@Composable
private fun DestinationIcon(item: CerberusDestination, selected: Boolean) {
    Icon(
        imageVector = when (item) {
            CerberusDestination.Home -> Icons.Rounded.Home
            CerberusDestination.Explore -> Icons.Rounded.Explore
            CerberusDestination.Library -> Icons.Rounded.SportsEsports
            CerberusDestination.Downloads -> Icons.Rounded.Download
        },
        contentDescription = stringResource(destinationLabel(item)),
        tint = if (selected) CerberusTokens.accentLight else CerberusTokens.textSecondary,
        modifier = Modifier.size(22.dp),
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
    CerberusTheme {
        Column(
            Modifier
                .fillMaxSize()
                .background(CerberusTokens.bgBase)
                .padding(CerberusTokens.spaceLg),
        ) {
            when (section) {
                CerberusDestination.Home -> Text(
                    text = stringResource(R.string.cerberus_home_lead),
                    style = MaterialTheme.typography.bodyLarge,
                    color = CerberusTokens.textPrimary,
                )
                CerberusDestination.Explore -> Text(
                    text = stringResource(R.string.catalogue_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = CerberusTokens.textPrimary,
                )
                CerberusDestination.Library -> {
                    if (libraryEmpty) {
                        CerberusEmptyState(
                            title = stringResource(R.string.cerberus_library_empty),
                            body = stringResource(R.string.cerberus_library_empty_body),
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.cerberus_library),
                            style = MaterialTheme.typography.titleLarge,
                            color = CerberusTokens.textPrimary,
                        )
                    }
                }
                CerberusDestination.Downloads -> {
                    if (downloadsFailed) {
                        CerberusErrorState(message = stringResource(R.string.cerberus_downloads_error))
                    } else {
                        CerberusEmptyState(
                            title = stringResource(R.string.cerberus_downloads_empty),
                            body = stringResource(R.string.cerberus_downloads_empty_body),
                        )
                    }
                }
            }
        }
    }
}
