package app.gamenative.install

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PayloadLocatorTest {
    @Test
    fun primaryInstallerSkipsTheDlcSetup() {
        val chosen = PayloadLocator.primaryInstaller(
            listOf(
                "Moonlighter GOG/DLC/setup_moonlighter_-_between_dimensions_1.14.37_(48034).exe",
                "Moonlighter GOG/setup_moonlighter_1.14.37_(48034).exe",
                "_CommonRedist/vcredist_x64.exe",
            ),
        )
        assertEquals("Moonlighter GOG/setup_moonlighter_1.14.37_(48034).exe", chosen)
    }

    @Test
    fun gogHandlerIsNotAGameExecutable() {
        assertTrue(PayloadLocator.isAuxiliary("handler.exe"))
        assertTrue(!PayloadLocator.isGameExecutable("handler.exe"))
        assertTrue(PayloadLocator.isGameExecutable("MinaTheHollower.exe"))
    }
}
