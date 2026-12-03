package app.gamenative.torrent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentJobResumeTest {
    @Test
    fun anInterruptedDownloadRestartsAndAPausedOneDoesNot() {
        assertTrue(job(TorrentState.DOWNLOADING, total = 1000, downloaded = 400).shouldResumeAfterRestart())
        assertTrue(job(TorrentState.QUEUED, total = 0, downloaded = 0).shouldResumeAfterRestart())
        assertFalse(job(TorrentState.PAUSED, total = 1000, downloaded = 400).shouldResumeAfterRestart())
        assertFalse(job(TorrentState.DOWNLOADING, total = 1000, downloaded = 1000).shouldResumeAfterRestart())
        assertFalse(job(TorrentState.COMPLETED, total = 1000, downloaded = 1000).shouldResumeAfterRestart())
        assertFalse(job(TorrentState.FAILED, total = 1000, downloaded = 10).shouldResumeAfterRestart())
        assertFalse(job(TorrentState.CANCELLED, total = 1000, downloaded = 10).shouldResumeAfterRestart())
    }

    private fun job(state: TorrentState, total: Long, downloaded: Long) = TorrentJob(
        id = 1,
        infoHash = "0123456789abcdef0123456789abcdef01234567",
        name = "Leaves",
        uri = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
        saveDir = "/torrents/leaves",
        resumePath = "/torrents/leaves/resume.data",
        state = state,
        totalBytes = total,
        downloadedBytes = downloaded,
        downloadRate = 0,
        uploadRate = 0,
        peers = 0,
        ignoredFiles = "",
        catalogueIdentity = null,
        error = null,
    )
}
