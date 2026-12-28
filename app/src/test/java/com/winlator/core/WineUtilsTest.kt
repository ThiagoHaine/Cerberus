package com.winlator.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.winlator.container.Container
import com.winlator.xenvironment.ImageFs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
class WineUtilsTest {
    private lateinit var context: Context
    private lateinit var container: Container
    private lateinit var rootDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        container = mockk(relaxed = true)
        rootDir = createTempDirectory(prefix = "wine-utils-test").toFile()
        File(rootDir, ".wine/dosdevices").mkdirs()
    }

    @After
    fun tearDown() {
        unmockkAll()
        rootDir.deleteRecursively()
    }

    @Test
    fun createDosdevicesSymlinks_usesCanonicalImageFsRootForZDrive() {
        val imageFs = mockk<ImageFs>()
        val nonCanonicalRoot = File(rootDir, "imagefs/../imagefs-real")
        val canonicalRoot = nonCanonicalRoot.absoluteFile.canonicalPath
        val expectedDosdevicesPath = File(rootDir, ".wine/dosdevices").path

        every { container.rootDir } returns rootDir
        every { container.drives } returns "D:/downloads;E:/storage"
        every { container.drivesIterator() } returns emptyList<Array<String>>()

        mockkStatic(ImageFs::class)
        every { ImageFs.find(context) } returns imageFs
        every { imageFs.rootDir } returns nonCanonicalRoot

        mockkStatic(FileUtils::class)
        every { FileUtils.symlink(any<String>(), any<String>()) } just runs

        WineUtils.createDosdevicesSymlinks(context, container)

        verify { FileUtils.symlink("../drive_c", "$expectedDosdevicesPath/c:") }
        verify { FileUtils.symlink(canonicalRoot, "$expectedDosdevicesPath/z:") }
    }

    @Test
    fun ensureGamepadServices_autoStartsWinebusAndKeepsThemWhenOnlyEssential() {
        val systemReg = File(rootDir, ".wine/system.reg")
        systemReg.parentFile?.mkdirs()
        systemReg.writeText(
            "WINE REGISTRY Version 2\n\n" +
                "[System\\\\ControlSet001\\\\Services\\\\PlugPlay] 1700000000\n" +
                "\"Start\"=dword:00000003\n\n" +
                "[System\\\\ControlSet001\\\\Services\\\\winebus] 1700000000\n" +
                "\"Start\"=dword:00000003\n\n" +
                "[System\\\\ControlSet001\\\\Services\\\\winehid] 1700000000\n" +
                "\"Start\"=dword:00000003\n\n" +
                "[System\\\\ControlSet001\\\\Services\\\\Spooler] 1700000000\n" +
                "\"Start\"=dword:00000003\n",
        )

        WineUtils.ensureGamepadServices(systemReg)
        WineUtils.changeServicesStatus(systemReg, true)

        val text = systemReg.readText()
        assertEquals("dword:00000002", startValue(text, "PlugPlay"))
        assertEquals("dword:00000002", startValue(text, "winebus"))
        assertEquals("dword:00000002", startValue(text, "winehid"))
        assertEquals("dword:00000004", startValue(text, "Spooler"))
    }

    @Test
    fun ensureCurrentWineDrivers_dropsStaleUpperDriversAndKeepsUnknownFiles() {
        val upperWine = File(rootDir, "upper/.wine")
        val baseWine = File(rootDir, "base/.wine")
        val upperDrivers = File(upperWine, "drive_c/windows/system32/drivers")
        val baseDrivers = File(baseWine, "drive_c/windows/system32/drivers")
        upperDrivers.mkdirs()
        baseDrivers.mkdirs()

        File(upperDrivers, "winebus.sys").writeBytes(byteArrayOf(0x4D, 0x5A, 0x90.toByte()))
        File(baseDrivers, "winebus.sys").writeBytes(byteArrayOf(0x4D, 0x5A, 0x78))
        File(upperDrivers, "winehid.sys").writeBytes(byteArrayOf(0x4D, 0x5A, 0x78))
        File(baseDrivers, "winehid.sys").writeBytes(byteArrayOf(0x4D, 0x5A, 0x78))
        File(upperDrivers, "custom.sys").writeBytes(byteArrayOf(0x01, 0x02))

        val removed = WineUtils.ensureCurrentWineDrivers(upperWine, baseWine)

        assertEquals(1, removed)
        assertEquals(false, File(upperDrivers, "winebus.sys").exists())
        assertEquals(true, File(upperDrivers, "winehid.sys").exists())
        assertEquals(true, File(upperDrivers, "custom.sys").exists())
        assertEquals(true, File(baseDrivers, "winebus.sys").exists())
    }

    @Test
    fun ensureOverlayEmulatorDlls_copiesFexAndWowboxIntoLowerSystem32() {
        val source = File(rootDir, "xuser/system32").apply { mkdirs() }
        val lowerWine = File(rootDir, "base/.wine")
        File(source, "libarm64ecfex.dll").writeBytes(byteArrayOf(0x4D, 0x5A, 0x01))
        File(source, "libwow64fex.dll").writeBytes(byteArrayOf(0x4D, 0x5A, 0x02))
        File(source, "wowbox64.dll").writeBytes(byteArrayOf(0x4D, 0x5A, 0x03))
        File(source, "unrelated.dll").writeBytes(byteArrayOf(0x00))

        val copied = WineUtils.ensureOverlayEmulatorDlls(source, lowerWine)
        val dest = File(lowerWine, "drive_c/windows/system32")

        assertEquals(3, copied)
        assertEquals(true, File(dest, "libarm64ecfex.dll").isFile)
        assertEquals(true, File(dest, "libwow64fex.dll").isFile)
        assertEquals(true, File(dest, "wowbox64.dll").isFile)
        assertEquals(false, File(dest, "unrelated.dll").exists())
        assertEquals(0, WineUtils.ensureOverlayEmulatorDlls(source, lowerWine))
    }

    @Test
    fun ensureOverlayDxWrapperDlls_copiesDxvkIntoUpperPrefix() {
        val sourceWindows = File(rootDir, "xuser/windows")
        val sourceSystem32 = File(sourceWindows, "system32").apply { mkdirs() }
        val sourceSyswow64 = File(sourceWindows, "syswow64").apply { mkdirs() }
        val upperWine = File(rootDir, "upper/.wine")
        File(sourceSystem32, "d3d11.dll").writeBytes(byteArrayOf(0x4D, 0x5A, 0x11))
        File(sourceSystem32, "dxgi.dll").writeBytes(byteArrayOf(0x4D, 0x5A, 0x12))
        File(sourceSyswow64, "d3d9.dll").writeBytes(byteArrayOf(0x4D, 0x5A, 0x09))
        File(sourceSystem32, "ntdll.dll").writeBytes(byteArrayOf(0x00))

        val copied = WineUtils.ensureOverlayDxWrapperDlls(sourceWindows, upperWine)

        assertEquals(3, copied)
        assertEquals(true, File(upperWine, "drive_c/windows/system32/d3d11.dll").isFile)
        assertEquals(true, File(upperWine, "drive_c/windows/system32/dxgi.dll").isFile)
        assertEquals(true, File(upperWine, "drive_c/windows/syswow64/d3d9.dll").isFile)
        assertEquals(false, File(upperWine, "drive_c/windows/system32/ntdll.dll").exists())
        assertEquals(0, WineUtils.ensureOverlayDxWrapperDlls(sourceWindows, upperWine))
    }

    private fun startValue(registry: String, service: String): String? {
        val header = "[System\\\\ControlSet001\\\\Services\\\\$service]"
        val start = registry.indexOf(header)
        if (start < 0) return null
        val block = registry.substring(start).lineSequence().drop(1).takeWhile { !it.startsWith("[") }
        return block.firstOrNull { it.startsWith("\"Start\"=") }?.substringAfter("=")
    }
}
