package app.gamenative.install

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionRuntimeTest {
    @Test
    fun fourVolumesStayInsideTheCodecBudget() {
        val plan = ExtractionRuntime.compute(volumes = 4, stages = 4)
        assertEquals(3, plan.jobs)
        assertEquals(1, plan.heavyJobs)
        assertEquals(1, plan.workers)
        assertTrue(plan.jobs * 4 <= ExtractionRuntime.codecSlots())
    }

    @Test
    fun oneVolumeUsesSpareSlotsAsWorkers() {
        val plan = ExtractionRuntime.compute(volumes = 1, stages = 4)
        assertEquals(1, plan.jobs)
        assertEquals(4, plan.workers)
    }

    @Test
    fun reduceStopsAtASingleJob() {
        val once = ExtractionRuntime.reduce(ExtractionRuntime.Plan(jobs = 2, heavyJobs = 1, workers = 3))
        assertEquals(1, once.jobs)
        assertEquals(1, once.workers)
        assertEquals(1, once.heavyJobs)
        assertEquals(once, ExtractionRuntime.reduce(once))
    }

    @Test
    fun exit137ReducesOnlyWithANearCapSampleAndNoToolError() {
        assertFalse(ExtractionRuntime.shouldReduce(137, toolError = false, peakProcesses = null))
        assertFalse(ExtractionRuntime.shouldReduce(137, toolError = true, peakProcesses = 30))
        assertFalse(ExtractionRuntime.shouldReduce(1, toolError = false, peakProcesses = 30))
        assertFalse(ExtractionRuntime.shouldReduce(137, toolError = false, peakProcesses = 23))
        assertTrue(ExtractionRuntime.shouldReduce(137, toolError = false, peakProcesses = 24))
        assertTrue(ExtractionRuntime.toolReportedError("error: not enough space\nexit=1\n"))
        assertFalse(ExtractionRuntime.toolReportedError("exit=137\n"))
    }

    @Test
    fun incompleteSidecarWithoutOverlayIsRebuilt() {
        val prefix = File("build/extract-sidecar").apply { deleteRecursively(); mkdirs() }
        File(prefix, "system.reg").writeText("WINE REGISTRY")
        File(prefix, "dosdevices").mkdirs()
        assertTrue(ExtractionRuntime.sidecarNeedsRebuild(prefix))
        File(prefix, ".gnoverlay").mkdirs()
        assertFalse(ExtractionRuntime.sidecarNeedsRebuild(prefix))
        assertFalse(ExtractionRuntime.sidecarNeedsRebuild(File(prefix, "missing")))
    }

    @Test
    fun srepOrMagic2KeepsASingleJob() {
        val pack = File("build/extract-uncontrolled").apply { deleteRecursively(); mkdirs() }
        File(pack, "fg-01.bin").writeBytes(byteArrayOf(1))
        File(pack, "fg-02.bin").writeBytes(byteArrayOf(1))
        assertTrue(ExtractionRuntime.chainIsUncontrolled(null))
        assertTrue(ExtractionRuntime.chainIsUncontrolled("block 1: xt2uo+srep:m3yf+magic2"))
        assertEquals(1, ExtractionRuntime.planFor(pack).jobs)
        File(pack, ExtractionRuntime.CHAINS_NAME).writeText("fg-01.bin xt2uo+srep:m3yf+magic2\n")
        val planned = ExtractionRuntime.planFor(pack)
        assertEquals(1, planned.jobs)
        assertEquals(1, planned.workers)
        assertEquals(1, planned.heavyJobs)
    }

    @Test
    fun progressComesFromTheLogAndIgnoresABareNumber() {
        val empty = ExtractionProgress.parse("")
        assertEquals(ExtractionProgress.Stage.PREPARING, empty.stage)
        assertNull(empty.percent)
        val running = ExtractionProgress.parse("arc-unpack install fg-02.bin\n[##] 40%\n")
        assertEquals(ExtractionProgress.Stage.EXTRACTING, running.stage)
        assertEquals(40, running.percent)
        assertEquals("fg-02.bin", running.volume)
        val done = ExtractionProgress.parse("exit=0\n")
        assertEquals(ExtractionProgress.Stage.DONE, done.stage)
        val failed = ExtractionProgress.parse("error: disk full\nexit=1\n")
        assertEquals(ExtractionProgress.Stage.FAILED, failed.stage)
        assertNull(ExtractionProgress.parse("build 150%\n").percent)
        assertTrue(ExtractionProgress.parse("evshim: noise\n").lines.isEmpty())
    }

    @Test
    fun headlessConhostSuppressionStaysOffForLegacyAndTheMarker() {
        val pack = File("build/extract-conhost").apply { deleteRecursively(); mkdirs() }
        assertTrue(ExtractionRuntime.suppressHeadlessConhost(pack))
        File(pack, ExtractionRuntime.KEEP_CONHOST_MARKER).writeText("1")
        assertFalse(ExtractionRuntime.suppressHeadlessConhost(pack))
        File(pack, ExtractionRuntime.KEEP_CONHOST_MARKER).delete()
        File(pack, ExtractionRuntime.LEGACY_MARKER).writeText("1")
        assertFalse(ExtractionRuntime.suppressHeadlessConhost(pack))
        assertFalse(ExtractionRuntime.suppressHeadlessConhost(null))
    }

    @Test
    fun headlessLaunchIsTheDefaultAndAMarkerRestoresTheDesktop() {
        val pack = File("build/extract-headless").apply { deleteRecursively(); mkdirs() }
        assertTrue(ExtractionRuntime.headlessRequested(pack))
        File(pack, ExtractionRuntime.KEEP_DESKTOP_MARKER).writeText("1")
        assertFalse(ExtractionRuntime.headlessRequested(pack))
        File(pack, ExtractionRuntime.KEEP_DESKTOP_MARKER).delete()
        File(pack, ExtractionRuntime.LEGACY_MARKER).writeText("1")
        assertFalse(ExtractionRuntime.headlessRequested(pack))
        val command = FitGirlExtractorTool.headlessWineCommand(
            ExtractionRuntime.Plan(jobs = 1, heavyJobs = 1, workers = 1),
            pack,
        )
        assertTrue(command.startsWith("wine A:\\arc-unpack.exe install "))
        assertTrue(command.contains("--jobs 1"))
        assertTrue(command.contains(FitGirlExtractor.stagingGuest(pack)))
        assertFalse(command.contains("explorer"))
        assertFalse(command.contains("cmd"))
        val volumeOnly = ExtractionProgress.parse("fg-01.bin\n")
        assertEquals(ExtractionProgress.Stage.EXTRACTING, volumeOnly.stage)
        assertNull(volumeOnly.percent)
        val timed = ExtractionProgress.parse("fg-01.bin [##] 10%  20 MiB/s  ETA 12:40\n")
        assertEquals("12:40", timed.eta)
        assertEquals("Cuphead", ExtractionProgress.displayName("Cuphead [FitGirl Repack]"))
    }

    @Test
    fun killedGuestStillRecordsExit137() {
        val pack = File("build/extract-status").apply { deleteRecursively(); mkdirs() }
        ExtractionRuntime.recordGuestStatus(pack, 137)
        val log = File(pack, FitGirlExtractorTool.LOG_NAME).readText()
        assertEquals(137, ExtractionRuntime.exitCode(log))
        ExtractionRuntime.recordGuestStatus(pack, 1)
        assertEquals(137, ExtractionRuntime.exitCode(File(pack, FitGirlExtractorTool.LOG_NAME).readText()))
    }

    @Test
    fun chainTextCountsCodecsOnALine() {
        assertEquals(3, ExtractionRuntime.maxStages("fg-01.bin  xtool + srep + lolz"))
        assertNull(ExtractionRuntime.maxStages("header only"))
    }

    @Test
    fun budgetBatCapsWorkersAndLegacyBatStaysOnTheOldCommand() {
        val pack = File("build/extract-budget").apply { deleteRecursively(); mkdirs() }
        File(pack, "fg-01.bin").writeBytes(byteArrayOf(1))
        File(pack, "fg-02.bin").writeBytes(byteArrayOf(1))
        val text = FitGirlExtractorTool.writeBudgetBat(
            pack,
            plan = ExtractionRuntime.Plan(jobs = 2, heavyJobs = 1, workers = 1),
        ).readText()
        assertTrue(text.contains("install --no-elevate --memory-limit 4 --heavy-jobs 1 --jobs 2 ."))
        assertTrue(text.contains("set ARC_UNPACK_XTOOL_WORKERS=1"))
        assertTrue(text.contains("set ARC_UNPACK_PRECOMP_WORKERS=1"))
        assertTrue(text.contains("set ARC_UNPACK_BINK_WORKERS=1"))
        assertTrue(text.contains("set ARC_UNPACK_LZO1XL_WORKERS=1"))
        assertTrue(text.contains("arc-unpack.exe list \"fg-01.bin\""))
        assertFalse(text.contains("--no-script"))

        File(pack, ExtractionRuntime.LEGACY_MARKER).writeText("1")
        val legacy = FitGirlExtractorTool.writeSessionBat(pack).readText()
        assertTrue(legacy.contains("install --no-elevate --memory-limit 4 --jobs 2 . ${FitGirlExtractor.stagingGuest(pack)}"))
        assertFalse(legacy.contains("--heavy-jobs"))
        assertFalse(legacy.contains("ARC_UNPACK_XTOOL_WORKERS"))
    }

    @Test
    fun noteOutcomeLowersThePlanOnce() {
        val pack = File("build/extract-note").apply { deleteRecursively(); mkdirs() }
        File(pack, "fg-01.bin").writeBytes(byteArrayOf(1))
        File(pack, FitGirlExtractorTool.LOG_NAME).writeText("exit=137\n")
        File(pack, ExtractionRuntime.PEAK_NAME).writeText("peak=30\n")
        ExtractionRuntime.writePlan(pack, ExtractionRuntime.Plan(jobs = 3, heavyJobs = 1, workers = 1))
        ExtractionRuntime.noteOutcome(pack)
        assertEquals(2, ExtractionRuntime.readPlan(pack)!!.jobs)
        ExtractionRuntime.noteOutcome(pack)
        assertEquals(2, ExtractionRuntime.readPlan(pack)!!.jobs)
    }

    @Test
    fun freeArcResumeSkipsAFinishedVolumeAndCapsWorkers() {
        val work = File("build/freearc-done-runtime").apply { deleteRecursively(); mkdirs() }
        File(work, ExtractionRuntime.FREEARC_DONE).writeText("game-1.bin\n")
        assertEquals(setOf("game-1.bin"), ExtractionRuntime.completedFreeArcVolumes(work))
        val script = FreeArcExtractorTool.script(
            listOf("game-3.bin"),
            "Z:\\work",
            "Z:\\out",
            resume = true,
        )
        assertTrue(script.contains("extract --no-tune --jobs 1 --overwrite --heavy-jobs 1"))
        assertTrue(script.contains("set ARC_UNPACK_XTOOL_WORKERS=1"))
        assertTrue(script.contains("cerberus-freearc.done"))
        val first = FreeArcExtractorTool.script(listOf("game-1.bin"), "Z:\\work", "Z:\\out")
        assertTrue(first.contains("extract --no-tune --jobs 1 --heavy-jobs 1"))
        assertFalse(first.contains("--overwrite"))
    }
}
