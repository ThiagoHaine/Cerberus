package app.gamenative.install

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameInstallerTest {
    @Test
    fun oneExecutableIsReadyAndTwoOrNoneFail() {
        val root = File("build/installer-test").apply { deleteRecursively(); mkdirs() }
        val empty = File(root, "empty").apply { mkdirs() }
        assertEquals(InstallState.FAILED, GameInstaller.inspect(empty).state)
        assertNull(GameInstaller.inspect(empty).executable)

        val single = File(root, "single").apply { mkdirs() }
        File(single, "CerberusProbe.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(single, "unins000.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val ready = GameInstaller.inspect(single)
        assertEquals(InstallState.READY, ready.state)
        assertEquals("CerberusProbe.exe", ready.executable)

        File(single, "other.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        assertEquals(InstallState.FAILED, GameInstaller.inspect(single).state)
    }
}
