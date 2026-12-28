package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.gamenative.library.LibraryGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en")
class CerberusShellComposeTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun navigationShowsEmptyLibraryAndDownloadError() {
        var section by mutableStateOf(CerberusDestination.Home)
        rule.setContent {
            CerberusTheme {
                Column {
                    CerberusDestinationBar(selected = section, landscape = false, onSelect = { section = it })
                    CerberusSectionPreview(section = section, libraryEmpty = true, downloadsFailed = true)
                }
            }
        }
        rule.onAllNodesWithText("Explore").onFirst().performClick()
        rule.onAllNodesWithText("Explore").onFirst().assertIsDisplayed()
        rule.onNodeWithText("Library").performClick()
        rule.onNodeWithText("Your library is empty").assertIsDisplayed()
        rule.onNodeWithText("Downloads").performClick()
        rule.onNodeWithText("Could not load downloads.").assertIsDisplayed()
    }

    @Test
    fun landscapeNavigationRailSwitchesSections() {
        var section by mutableStateOf(CerberusDestination.Home)
        rule.setContent {
            CerberusTheme {
                Row {
                    CerberusDestinationBar(selected = section, landscape = true, onSelect = { section = it })
                    CerberusSectionPreview(section = section, libraryEmpty = true, downloadsFailed = false)
                }
            }
        }
        rule.onNodeWithText("Downloads").performClick()
        rule.onNodeWithText("No downloads yet").assertIsDisplayed()
    }

    @Test
    fun largeFontKeepsThePrimaryTarget() {
        rule.setContent {
            CerberusTheme {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2f)) {
                    CerberusPrimaryButton(text = "Play", onClick = {})
                }
            }
        }
        rule.onNodeWithText("Play").assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(qualifiers = "en-w411dp-h891dp")
    fun libraryHidesRawInternalStatesAndShowsHumanLabels() {
        val sample = listOf(
            LibraryGame(
                id = "steam:504230",
                title = "Celeste",
                catalogueIdentity = "steam:504230",
                folder = null,
                executable = null,
                workingDirectory = "",
                launchArgs = "",
                favorite = true,
                playTimeSeconds = 0,
                lastPlayedAt = null,
                installState = "CATALOGUE",
                sessionStartedAt = null,
                lastHeartbeatAt = null,
                coverUrl = null,
            ),
        )
        rule.setContent {
            CerberusTheme {
                CerberusLibraryPane(
                    games = sample,
                    onImport = {},
                    onExplore = {},
                    onOpenSheet = {},
                    onAction = {},
                    onChooseExecutable = { _, _, _, _ -> },
                    onResetProfile = {},
                    onFavorite = {},
                    onRemove = { _, _ -> },
                )
            }
        }
        rule.onNodeWithText("Celeste").assertIsDisplayed()
        // Catalogue cards omit the status row; the human action is Download.
        rule.onAllNodesWithText("Download").onFirst().assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("CATALOGUE").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("Not installed").fetchSemanticsNodes().size)
    }

    @Test
    fun formattersProduceHumanReadableOutput() {
        assertEquals("0 B", formatBytes(0))
        assertTrue(formatBytes(1536L * 1024L).contains("MB"))
        assertEquals("2h 30m", formatPlayTime(150 * 60))
        assertEquals(
            "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/504230/library_600x900.jpg",
            steamPortraitCoverUrl("steam:504230", null),
        )
    }
}
