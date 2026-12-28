package app.gamenative.library

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.gamenative.utils.IcoDecoder
import app.gamenative.utils.IntentLaunchManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class GameLauncherPolicyTest {
    @Test
    fun readyTransitionRequestsAPinOnce() {
        assertTrue(pin(previous = "INSTALLING", state = "READY", executable = true))
        assertTrue(pin(previous = null, state = "READY", executable = true))
        assertFalse(pin(previous = "READY", state = "READY", executable = true))
    }

    @Test
    fun aFinishedInstallIsOfferedAShortcutUntilThePersonRefusesFromTheMenu() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val game = LibraryGame(
            id = "steam:570",
            title = "Dota 2",
            catalogueIdentity = "steam:570",
            folder = "/games/dota",
            executable = "dota.exe",
            workingDirectory = "",
            launchArgs = "",
            favorite = false,
            playTimeSeconds = 0,
            lastPlayedAt = null,
            installState = "READY",
            sessionStartedAt = null,
            lastHeartbeatAt = null,
            coverUrl = null,
        )
        assertFalse(LibraryLaunchers.shouldPrompt(context, game.copy(executable = " ")))
        assertFalse(LibraryLaunchers.shouldPrompt(context, game.copy(installState = "INSTALLING")))
        LauncherSuppressionStore.allow(context, game.id)
        val offered = CoroutineScope(Dispatchers.Main).async {
            LibraryLaunchers.shouldPrompt(context, game)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(withTimeout(5_000) { offered.await() })
        LauncherSuppressionStore.suppress(context, game.id)
        assertFalse(LibraryLaunchers.shouldPrompt(context, game))
        LauncherSuppressionStore.allow(context, game.id)
    }

    @Test
    fun aStoredRefusalBlocksTheAutomaticPinUntilCreateClearsIt() {
        assertFalse(
            pin(previous = "INSTALLING", state = "READY", executable = true, suppressed = true),
        )
        val context = ApplicationProvider.getApplicationContext<Context>()
        LauncherSuppressionStore.suppress(context, "steam:570")
        assertTrue(LauncherSuppressionStore.isSuppressed(context, "steam:570"))
        LauncherSuppressionStore.allow(context, "steam:570")
        assertFalse(LauncherSuppressionStore.isSuppressed(context, "steam:570"))
        assertTrue(pin(previous = "INSTALLING", state = "READY", executable = true, suppressed = false))
    }

    @Test
    fun shortcutLabelUsesTheOfficialNameAndDropsAReleaseSuffix() {
        assertEquals("Absolum", GameLauncherPolicy.shortcutLabel("Absolum – v02 r34045", "Absolum"))
        assertEquals("Absolum", GameLauncherPolicy.shortcutLabel("Absolum – v02 r34045", null))
        assertEquals("Absolum", GameLauncherPolicy.shortcutLabel("Absolum - v02 r34045", "  "))
        assertEquals("Half-Life 2", GameLauncherPolicy.shortcutLabel("Half-Life 2", null))
    }

    @Test
    fun menuFollowsTheEnabledPin() {
        assertEquals(GameLauncherPolicy.Menu.RemoveAndRecreate, GameLauncherPolicy.menu(pinnedAndEnabled = true))
        assertEquals(GameLauncherPolicy.Menu.Create, GameLauncherPolicy.menu(pinnedAndEnabled = false))
    }

    @Test
    fun theLaunchIntentCarriesTheLibraryIdAndNotTheStoreAppId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = LibraryLaunchers.launchIntent(context, "steam:570")
        assertEquals(IntentLaunchManager.ACTION_LAUNCH_GAME, intent.action)
        assertEquals("steam:570", intent.getStringExtra(IntentLaunchManager.EXTRA_LIBRARY_ID))
        assertFalse(intent.hasExtra("app_id"))
        val parsed = IntentLaunchManager.parseLaunchIntent(intent, context)
        assertEquals("steam:570", parsed?.libraryId)
        assertEquals("", parsed?.appId)
    }

    @Test
    fun anOldStoreLaunchIntentStillParses() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(IntentLaunchManager.ACTION_LAUNCH_GAME).apply {
            putExtra("app_id", 570)
            putExtra("game_source", "STEAM")
        }
        val parsed = IntentLaunchManager.parseLaunchIntent(intent, context)
        assertEquals("STEAM_570", parsed?.appId)
        assertNull(parsed?.libraryId)
    }

    @Test
    fun aFailedExtractorStillSelectsTheAppIcon() {
        val folder = File("build/launcher-icon-miss").apply { deleteRecursively(); mkdirs() }
        File(folder, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        assertNull(executableIconFile(folder.absolutePath, "Game.exe"))
        assertEquals(GameLauncherPolicy.Icon.App, GameLauncherPolicy.iconFor(steam = false, extracted = false))
        assertEquals(GameLauncherPolicy.Icon.Executable, GameLauncherPolicy.iconFor(steam = false, extracted = true))
        assertEquals(GameLauncherPolicy.Icon.Steam, GameLauncherPolicy.iconFor(steam = true, extracted = true))
        assertEquals(1904480L, GameLauncherPolicy.steamAppId("steam:1904480", "local:other"))
        assertEquals(570L, GameLauncherPolicy.steamAppId(null, "steam:570"))
        assertNull(GameLauncherPolicy.steamAppId("local:C:\\Games", "local:C:\\Games"))
    }

    @Test
    fun shortcutIdsStayStableAndDistinct() {
        assertEquals(GameLauncherPolicy.shortcutId("steam:570"), GameLauncherPolicy.shortcutId("steam:570"))
        assertNotEquals(GameLauncherPolicy.shortcutId("steam:570"), GameLauncherPolicy.shortcutId("steam:620"))
        assertTrue(GameLauncherPolicy.shortcutId("local:C:\\Games\\Probe").startsWith("cerberus_library_"))
    }

    @Test
    fun launchStepDoesNotStartASessionThatCannotPlayOrReplaceAnotherGame() {
        assertEquals(
            GameLauncherPolicy.LaunchStep.NotReady,
            GameLauncherPolicy.launchStep(true, true, false, false, null, "id"),
        )
        assertEquals(
            GameLauncherPolicy.LaunchStep.NotReady,
            GameLauncherPolicy.launchStep(false, false, false, false, null, "id"),
        )
        assertEquals(
            GameLauncherPolicy.LaunchStep.Resume,
            GameLauncherPolicy.launchStep(true, true, true, true, "id", "id"),
        )
        assertEquals(
            GameLauncherPolicy.LaunchStep.Blocked,
            GameLauncherPolicy.launchStep(true, true, true, true, "other", "id"),
        )
        assertEquals(
            GameLauncherPolicy.LaunchStep.Play,
            GameLauncherPolicy.launchStep(true, true, true, false, null, "id"),
        )
    }

    @Test
    fun icoDecoderPicksThePngAndWrapsADib() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1)
        val image = IcoDecoder.largestImage(ico(png))
        assertTrue(image!!.isPng)
        assertEquals(5, image.bytes.size)
        assertNull(IcoDecoder.largestImage(byteArrayOf(0, 0, 1, 0)))
        val dib = ByteArray(40)
        putI32(dib, 0, 40)
        putI32(dib, 4, 1)
        putI32(dib, 8, 2)
        val bmp = IcoDecoder.bmpFile(dib)
        assertEquals('B'.code.toByte(), bmp[0])
        assertEquals('M'.code.toByte(), bmp[1])
        assertEquals(1, i32(bmp, 14 + 8))
    }

    @Test
    fun recreateEnablesADisabledPinAndCreateRequestsWhenThePinIsGone() {
        assertEquals(GameLauncherPolicy.PinAction.Request, GameLauncherPolicy.pinAction(false, false))
        assertEquals(GameLauncherPolicy.PinAction.EnableAndUpdate, GameLauncherPolicy.pinAction(true, false))
        assertEquals(GameLauncherPolicy.PinAction.Update, GameLauncherPolicy.pinAction(true, true))
    }

    private fun pin(
        previous: String?,
        state: String,
        executable: Boolean,
        suppressed: Boolean = false,
        enabled: Boolean = false,
    ) = GameLauncherPolicy.shouldAutoPin(previous, state, executable, suppressed, enabled)

    private fun ico(payload: ByteArray): ByteArray {
        val out = ByteArray(22 + payload.size)
        out[2] = 1
        out[4] = 1
        out[6] = 16
        out[7] = 16
        putI32(out, 14, payload.size)
        putI32(out, 18, 22)
        payload.copyInto(out, 22)
        return out
    }

    private fun putI32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun i32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
}
