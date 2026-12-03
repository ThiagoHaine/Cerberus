package app.gamenative.ui.screen.cerberus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class CerberusInstallsPayloadTest {
    @Test
    fun missingDownloadFolderIsFoundByTheSameNameOnAnotherRoot() {
        val root = File("build/payload-relocated").apply { deleteRecursively(); mkdirs() }
        val missing = File(root, "downloads/ab12cd").apply { mkdirs() }
        missing.deleteRecursively()
        val moved = File(root, "CustomGames/ab12cd").apply { mkdirs() }
        File(moved, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val resolved = CerberusInstalls.resolvePayloadFolder(missing, listOf(File(root, "CustomGames")))

        assertEquals(moved.absolutePath, resolved.absolutePath)
    }

    @Test
    fun anExistingInstallerFolderIsNotReplacedByAnotherCopy() {
        val root = File("build/payload-kept").apply { deleteRecursively(); mkdirs() }
        val recorded = File(root, "downloads/ab12cd").apply { mkdirs() }
        File(recorded, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val other = File(root, "CustomGames/ab12cd").apply { mkdirs() }
        File(other, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val resolved = CerberusInstalls.resolvePayloadFolder(recorded, listOf(File(root, "CustomGames")))

        assertEquals(recorded.absolutePath, resolved.absolutePath)
    }
}
