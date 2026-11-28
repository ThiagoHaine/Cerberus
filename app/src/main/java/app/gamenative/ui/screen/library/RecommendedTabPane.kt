package app.gamenative.ui.screen.library

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import app.gamenative.data.LibraryItem
import app.gamenative.ui.enums.PaneType

@Composable
fun RecommendedTabPane(
    currentPaneType: PaneType,
    onNavigate: (LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
    firstCarouselItemFocusRequester: FocusRequester? = null,
    firstGridItemFocusRequester: FocusRequester? = null,
    focusTargetListIndex: Int = 0,
    onFocusedIndexChanged: (Int) -> Unit = {},
    onItemCountChanged: (Int) -> Unit = {},
) {
    Box(modifier)
}
