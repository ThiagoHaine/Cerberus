package app.gamenative.library

import com.winlator.container.Container
import java.io.File

/**
 * The last runtime profile used for a library game, stored beside the game folder.
 * `mode=restore-default` is applied once on the next launch and then replaced by a snapshot.
 * An absent file leaves the container the user already configured.
 */
object RuntimeProfile {
    const val FILE = ".cerberus-profile.txt"

    fun writeRestore(folder: File) {
        if (!folder.isDirectory) return
        File(folder, FILE).writeText("mode=restore-default\n")
    }

    fun mode(text: String): String =
        text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("mode=") }
            ?.substringAfter("mode=")
            .orEmpty()

    fun capture(container: Container): String = buildString {
        appendLine("mode=snapshot")
        appendLine("screenSize=${container.getScreenSize()}")
        appendLine("graphicsDriver=${container.getGraphicsDriver()}")
        appendLine("graphicsDriverConfig=${container.getGraphicsDriverConfig()}")
        appendLine("dxwrapper=${container.getDXWrapper()}")
        appendLine("audioDriver=${container.getAudioDriver()}")
    }

    fun applyDefaults(container: Container) {
        container.setScreenSize(Container.DEFAULT_SCREEN_SIZE_16_9)
        container.setGraphicsDriver(Container.DEFAULT_GRAPHICS_DRIVER)
        container.setGraphicsDriverConfig(Container.DEFAULT_GRAPHICSDRIVERCONFIG)
        container.setDXWrapper(Container.DEFAULT_DXWRAPPER)
        container.setAudioDriver(Container.DEFAULT_AUDIO_DRIVER)
        container.saveData()
    }

    fun applyIfNeeded(container: Container, folder: File) {
        if (!folder.isDirectory) return
        val file = File(folder, FILE)
        val text = if (file.isFile) file.readText() else ""
        if (mode(text) == "restore-default") applyDefaults(container)
        if (text.isNotBlank()) file.writeText(capture(container))
    }
}
