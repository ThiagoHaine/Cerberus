package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CerberusShellComposeTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun navigationShowsEmptyLibraryAndDownloadError() {
        var section by mutableStateOf(CerberusDestination.Home)
        rule.setContent {
            Column {
                CerberusDestinationBar(selected = section, landscape = false, onSelect = { section = it })
                CerberusSectionPreview(section = section, libraryEmpty = true, downloadsFailed = true)
            }
        }
        rule.onNodeWithText("Explore").performClick()
        rule.onNodeWithText("Catalogue").assertIsDisplayed()
        rule.onNodeWithText("Library").performClick()
        rule.onNodeWithText("The library is empty.").assertIsDisplayed()
        rule.onNodeWithText("Downloads").performClick()
        rule.onNodeWithText("Downloads could not be read.").assertIsDisplayed()
    }

    @Test
    fun largeFontKeepsThePrimaryTarget() {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2f)) {
                Button(onClick = {}, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                    Text("Play")
                }
            }
        }
        rule.onNodeWithText("Play").assertHeightIsAtLeast(48.dp)
    }
}
