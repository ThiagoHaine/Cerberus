package app.gamenative.ui.internal

import app.gamenative.BuildConfig
import app.gamenative.data.GameSource
import app.gamenative.data.LibraryItem

/** Preview-only library row. */
internal fun fakeAppInfo(idx: Int): LibraryItem {
    if (!BuildConfig.DEBUG) {
        throw RuntimeException("Fake app info shouldn't be used in release")
    }
    return LibraryItem(
        index = idx,
        appId = "${GameSource.CUSTOM_GAME.name}_$idx",
        name = "Baba Is You $idx",
        gameSource = GameSource.CUSTOM_GAME,
    )
}
