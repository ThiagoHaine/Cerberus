package app.gamenative.ui.screen.catalogue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.gamenative.R
import app.gamenative.explore.CompatibilityFilter
import app.gamenative.explore.ExploreCatalog
import app.gamenative.explore.ExploreFilters
import app.gamenative.explore.ExploreGroup
import app.gamenative.explore.ExploreSort
import app.gamenative.explore.InstallationStatusFilter
import app.gamenative.explore.LibraryStatusFilter
import app.gamenative.explore.SourceFilterMode
import app.gamenative.explore.SteamTag
import app.gamenative.sources.DownloadSource
import app.gamenative.ui.screen.cerberus.CerberusFilterChip
import app.gamenative.ui.screen.cerberus.CerberusPrimaryButton
import app.gamenative.ui.screen.cerberus.CerberusSearchField
import app.gamenative.ui.screen.cerberus.CerberusSecondaryButton
import app.gamenative.ui.screen.cerberus.CerberusTokens
import androidx.compose.material3.MaterialTheme

private val SizePresets = listOf(
    null to R.string.explore_size_any,
    500L * 1024 * 1024 to R.string.explore_size_500,
    1L * 1024 * 1024 * 1024 to R.string.explore_size_1,
    2L * 1024 * 1024 * 1024 to R.string.explore_size_2,
    5L * 1024 * 1024 * 1024 to R.string.explore_size_5,
    10L * 1024 * 1024 * 1024 to R.string.explore_size_10,
    20L * 1024 * 1024 * 1024 to R.string.explore_size_20,
    50L * 1024 * 1024 * 1024 to R.string.explore_size_50,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExploreFilterSheet(
    applied: ExploreFilters,
    sources: List<DownloadSource>,
    counts: Map<Long, Int>,
    extraTags: List<SteamTag>,
    onDismiss: () -> Unit,
    onApply: (ExploreFilters) -> Unit,
) {
    var draft by remember { mutableStateOf(applied.copy(query = applied.query)) }
    var tagQuery by remember { mutableStateOf("") }
    var sourceQuery by remember { mutableStateOf("") }
    var customMb by remember {
        mutableStateOf(
            applied.maxDownloadSizeBytes
                ?.takeIf { bytes -> SizePresets.none { it.first == bytes } }
                ?.let { (it / (1024 * 1024)).toString() }
                .orEmpty(),
        )
    }
    val body = @Composable {
        FilterBody(
            draft = draft,
            sources = sources,
            counts = counts,
            extraTags = extraTags,
            tagQuery = tagQuery,
            sourceQuery = sourceQuery,
            customMb = customMb,
            onDraft = { draft = it },
            onTagQuery = { tagQuery = it },
            onSourceQuery = { sourceQuery = it },
            onCustomMb = { customMb = it },
            onDismiss = onDismiss,
            onApply = {
                val custom = customMb.toLongOrNull()?.takeIf { it > 0 }?.times(1024 * 1024)
                val size = if (draft.maxDownloadSizeBytes == CUSTOM_SENTINEL) custom else draft.maxDownloadSizeBytes
                onApply(draft.copy(maxDownloadSizeBytes = size))
            },
        )
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CerberusTokens.bgSurface,
    ) {
        body()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterBody(
    draft: ExploreFilters,
    sources: List<DownloadSource>,
    counts: Map<Long, Int>,
    extraTags: List<SteamTag>,
    tagQuery: String,
    sourceQuery: String,
    customMb: String,
    onDraft: (ExploreFilters) -> Unit,
    onTagQuery: (String) -> Unit,
    onSourceQuery: (String) -> Unit,
    onCustomMb: (String) -> Unit,
    onDismiss: () -> Unit,
    onApply: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(CerberusTokens.spaceLg),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
    ) {
        Text(stringResource(R.string.explore_title), style = MaterialTheme.typography.titleLarge, color = CerberusTokens.textPrimary)
        OptionGroup(R.string.explore_genres, ExploreGroup.GENRE, draft, onDraft)
        OptionGroup(R.string.explore_styles, ExploreGroup.STYLE, draft, onDraft)
        OptionGroup(R.string.explore_modes, ExploreGroup.MODE, draft, onDraft)
        OptionGroup(R.string.explore_features, ExploreGroup.FEATURE, draft, onDraft)
        Text(stringResource(R.string.explore_lang_note), style = MaterialTheme.typography.bodySmall, color = CerberusTokens.textMuted)
        Text(stringResource(R.string.explore_more_tags), style = MaterialTheme.typography.titleSmall, color = CerberusTokens.textPrimary)
        CerberusSearchField(value = tagQuery, onValueChange = onTagQuery, placeholder = stringResource(R.string.explore_more_tags_hint), onSearch = {})
        val shown = extraTags.filter { tag ->
            tag.id !in ExploreCatalog.presetTagIds &&
                (tagQuery.isBlank() || tag.name.contains(tagQuery, ignoreCase = true))
        }.take(24)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
            shown.forEach { tag ->
                CerberusFilterChip(
                    label = tag.name,
                    selected = tag.id in draft.extraTagIds,
                    onClick = {
                        val next = draft.extraTagIds.toMutableSet()
                        if (!next.add(tag.id)) next.remove(tag.id)
                        onDraft(draft.copy(extraTagIds = next))
                    },
                )
            }
        }
        Text(stringResource(R.string.explore_sources), style = MaterialTheme.typography.titleSmall, color = CerberusTokens.textPrimary)
        val active = sources.filter { it.enabled }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
            CerberusFilterChip(stringResource(R.string.explore_source_all), draft.sourceMode == SourceFilterMode.ALL_CATALOG, { onDraft(draft.copy(sourceMode = SourceFilterMode.ALL_CATALOG, sourceIds = emptySet())) })
            CerberusFilterChip(stringResource(R.string.explore_source_any), draft.sourceMode == SourceFilterMode.ANY_ACTIVE_SOURCE, { onDraft(draft.copy(sourceMode = SourceFilterMode.ANY_ACTIVE_SOURCE, sourceIds = emptySet())) })
            CerberusFilterChip(stringResource(R.string.explore_source_pick), draft.sourceMode == SourceFilterMode.SELECTED_SOURCES, { onDraft(draft.copy(sourceMode = SourceFilterMode.SELECTED_SOURCES)) })
        }
        if (active.isEmpty()) {
            Text(stringResource(R.string.explore_source_empty), style = MaterialTheme.typography.bodySmall, color = CerberusTokens.textSecondary)
        } else if (draft.sourceMode == SourceFilterMode.SELECTED_SOURCES) {
            if (active.size > 8) {
                CerberusSearchField(value = sourceQuery, onValueChange = onSourceQuery, placeholder = stringResource(R.string.sources_name_hint), onSearch = {})
            }
            active.filter { sourceQuery.isBlank() || it.name.contains(sourceQuery, ignoreCase = true) }.forEach { source ->
                val count = counts[source.id]
                val label = if (count != null) "${source.name} · ${stringResource(R.string.explore_games_count, count)}" else source.name
                CerberusFilterChip(
                    label = label,
                    selected = source.id in draft.sourceIds,
                    onClick = {
                        val next = draft.sourceIds.toMutableSet()
                        if (!next.add(source.id)) next.remove(source.id)
                        onDraft(draft.copy(sourceIds = next, sourceMode = SourceFilterMode.SELECTED_SOURCES))
                    },
                )
            }
        }
        SingleChoice(R.string.explore_state, listOf(
            InstallationStatusFilter.ALL to R.string.explore_all,
            InstallationStatusFilter.INSTALLED to R.string.explore_installed,
            InstallationStatusFilter.NOT_INSTALLED to R.string.explore_not_installed,
        ), draft.installationStatus) { onDraft(draft.copy(installationStatus = it)) }
        SingleChoice(R.string.explore_library, listOf(
            LibraryStatusFilter.ALL to R.string.explore_all,
            LibraryStatusFilter.IN_LIBRARY to R.string.explore_in_library,
            LibraryStatusFilter.NOT_IN_LIBRARY to R.string.explore_not_in_library,
        ), draft.libraryStatus) { onDraft(draft.copy(libraryStatus = it)) }
        SingleChoice(R.string.explore_compat, listOf(
            CompatibilityFilter.ALL to R.string.explore_all,
            CompatibilityFilter.VERIFIED to R.string.explore_compat_verified,
            CompatibilityFilter.UNTESTED to R.string.explore_compat_untested,
            CompatibilityFilter.FAILED to R.string.explore_compat_failed,
        ), draft.compatibility) { onDraft(draft.copy(compatibility = it)) }
        Text(stringResource(R.string.explore_size), style = MaterialTheme.typography.titleSmall, color = CerberusTokens.textPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
            SizePresets.forEach { (bytes, label) ->
                CerberusFilterChip(stringResource(label), draft.maxDownloadSizeBytes == bytes, { onDraft(draft.copy(maxDownloadSizeBytes = bytes)) })
            }
            CerberusFilterChip(stringResource(R.string.explore_size_custom), draft.maxDownloadSizeBytes == CUSTOM_SENTINEL || (draft.maxDownloadSizeBytes != null && SizePresets.none { it.first == draft.maxDownloadSizeBytes }), {
                onDraft(draft.copy(maxDownloadSizeBytes = CUSTOM_SENTINEL))
            })
        }
        if (draft.maxDownloadSizeBytes == CUSTOM_SENTINEL || (draft.maxDownloadSizeBytes != null && SizePresets.none { it.first == draft.maxDownloadSizeBytes })) {
            CerberusSearchField(value = customMb, onValueChange = onCustomMb, placeholder = stringResource(R.string.explore_size_custom_hint), onSearch = {})
        }
        Text(stringResource(R.string.explore_sort), style = MaterialTheme.typography.titleSmall, color = CerberusTokens.textPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
            sortChoices(draft).forEach { sort ->
                CerberusFilterChip(sortLabel(sort), draft.sort == sort, { onDraft(draft.copy(sort = sort)) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), modifier = Modifier.fillMaxWidth()) {
            CerberusSecondaryButton(
                text = stringResource(R.string.explore_clear),
                onClick = { onDraft(ExploreFilters(query = draft.query)) },
                modifier = Modifier.weight(1f),
            )
            CerberusPrimaryButton(
                text = stringResource(R.string.explore_apply),
                onClick = onApply,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionGroup(title: Int, group: ExploreGroup, draft: ExploreFilters, onDraft: (ExploreFilters) -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = CerberusTokens.textPrimary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
        ExploreCatalog.of(group).forEach { option ->
            val selected = option.key in draft.optionKeys
            CerberusFilterChip(
                label = stringResource(option.label),
                selected = selected,
                onClick = {
                    val next = draft.optionKeys.toMutableSet()
                    if (!next.add(option.key)) next.remove(option.key)
                    onDraft(draft.copy(optionKeys = next))
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> SingleChoice(title: Int, choices: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = CerberusTokens.textPrimary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
        choices.forEach { (value, label) ->
            CerberusFilterChip(stringResource(label), selected == value, onClick = { onSelect(value) })
        }
    }
}

@Composable
internal fun sortLabel(sort: ExploreSort): String = stringResource(
    when (sort) {
        ExploreSort.RELEVANCE -> R.string.explore_sort_relevance
        ExploreSort.TOP_SELLERS -> R.string.explore_sort_top_sellers
        ExploreSort.TOP_RATED -> R.string.explore_sort_top_rated
        ExploreSort.RELEASE_DATE_DESC -> R.string.explore_sort_newest
        ExploreSort.NAME_ASC -> R.string.explore_sort_name_asc
        ExploreSort.NAME_DESC -> R.string.explore_sort_name_desc
        ExploreSort.DOWNLOAD_SIZE_ASC -> R.string.explore_sort_size_asc
        ExploreSort.DOWNLOAD_SIZE_DESC -> R.string.explore_sort_size_desc
        ExploreSort.SOURCE_ADDED_DESC -> R.string.explore_sort_added
    },
)

internal fun sortChoices(filters: ExploreFilters): List<ExploreSort> =
    app.gamenative.explore.ExploreQueryPlanner.sorts(filters)

private const val CUSTOM_SENTINEL = -1L
