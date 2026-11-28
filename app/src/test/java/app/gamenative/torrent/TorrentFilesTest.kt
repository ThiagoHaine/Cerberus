package app.gamenative.torrent

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class TorrentFilesTest {
    @Test
    fun ownTorrentHasAStableInfoHash() {
        val bytes = File("src/test/fixtures/torrent/CerberusNote.torrent").readBytes()
        val hash = TorrentFiles.infoHashOf(bytes)
        assertEquals(40, hash.length)
        assertEquals(hash, TorrentFiles.infoHashOf(bytes))
    }
}
