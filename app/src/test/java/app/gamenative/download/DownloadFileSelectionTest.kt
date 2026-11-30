package app.gamenative.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFileSelectionTest {
    @Test
    fun nullSelectionDownloadsEveryFile() {
        assertTrue(DownloadFileSelection.ignored(listOf(0, 1, 2), null).isEmpty())
    }

    @Test
    fun anUncheckedFileIsIgnoredAndTheOthersStay() {
        assertEquals(setOf(1), DownloadFileSelection.ignored(listOf(0, 1, 2), setOf(0, 2)))
    }
}
