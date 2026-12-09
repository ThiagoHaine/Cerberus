package app.gamenative.ui.screen.cerberus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.gamenative.update.AppRelease
import app.gamenative.update.AppUpdatePrompt
import app.gamenative.update.AppUpdateSession
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CerberusUpdateDialogTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun offerShowsTheChangelogAndCloseDismissesIt() {
        var open by mutableStateOf(true)
        rule.setContent {
            CerberusTheme {
                if (open) {
                    CerberusUpdateOfferDialog(
                        release = AppRelease(
                            tagName = "v0.4.4",
                            title = "Cerberus 0.4.4",
                            changelog = "FitGirl codecs stay on one block at a time.",
                            apkName = "Cerberus-0.4.4.apk",
                            downloadUrl = "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.4/Cerberus-0.4.4.apk",
                            sizeBytes = 10L,
                            sha256 = null,
                        ),
                        onUpdate = {},
                        onClose = { open = false },
                    )
                }
            }
        }
        rule.onNodeWithText("FitGirl codecs stay on one block at a time.").assertIsDisplayed()
        rule.onNodeWithText("Update").assertIsDisplayed()
        rule.onNodeWithText("Close").assertIsDisplayed()
        rule.onNodeWithText("Close").performClick()
        rule.onAllNodesWithText("FitGirl codecs stay on one block at a time.").assertCountEquals(0)
    }

    @Test
    fun pressingUpdateDoesNotCrash() {
        val prompt = AppUpdateSession.prompt
        prompt.release = AppRelease(
            tagName = "v0.4.4",
            title = "Cerberus 0.4.4",
            changelog = "FitGirl codecs stay on one block at a time.",
            apkName = "Cerberus-0.4.4.apk",
            downloadUrl = "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.4/Cerberus-0.4.4.apk",
            sizeBytes = 10L,
            sha256 = null,
        )
        prompt.phase = AppUpdatePrompt.Phase.Offer
        rule.setContent {
            CerberusTheme {
                CerberusAppUpdate(gameRunning = false)
            }
        }
        rule.onNodeWithText("Update").performClick()
        rule.waitForIdle()
        val phase = prompt.phase
        check(
            phase == AppUpdatePrompt.Phase.AwaitingPermission ||
                phase == AppUpdatePrompt.Phase.Downloading ||
                phase == AppUpdatePrompt.Phase.Failed ||
                phase == AppUpdatePrompt.Phase.Offer,
        )
    }

    @After
    fun resetPrompt() {
        val prompt = AppUpdateSession.prompt
        prompt.checkJob?.cancel()
        prompt.downloadJob?.cancel()
        prompt.phase = AppUpdatePrompt.Phase.Idle
        prompt.release = null
        prompt.failure = null
        prompt.suppressUntilStop = false
        prompt.gameRunning = false
    }
}
