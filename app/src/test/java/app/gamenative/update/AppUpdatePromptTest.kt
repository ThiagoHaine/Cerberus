package app.gamenative.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatePromptTest {
    @Test
    fun closeIsForgottenOnlyAfterTheAppLeaves() {
        val prompt = AppUpdatePrompt()
        prompt.phase = AppUpdatePrompt.Phase.Offer
        prompt.dismiss()
        assertFalse(prompt.shouldCheck())
        prompt.onStop(changingConfigurations = true)
        assertFalse(prompt.shouldCheck())
        prompt.onStop(changingConfigurations = false)
        assertTrue(prompt.shouldCheck())
    }

    @Test
    fun aRunningDownloadAndAGameBothSkipTheCheck() {
        val downloading = AppUpdatePrompt()
        downloading.phase = AppUpdatePrompt.Phase.Downloading
        assertFalse(downloading.shouldCheck())
        downloading.onStop(changingConfigurations = false)
        assertFalse(downloading.shouldCheck())

        val playing = AppUpdatePrompt()
        playing.gameRunning = true
        assertFalse(playing.shouldCheck())
    }
}
