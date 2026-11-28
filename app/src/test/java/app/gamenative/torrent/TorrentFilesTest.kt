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
        val files = TorrentFiles.listFiles(bytes)
        assertEquals(1, files.size)
        assertEquals("CerberusNote.txt", files.single().path)
        assertEquals(63L, files.single().length)
    }

    @Test
    fun multiFileTorrentKeepsIndexes() {
        val bytes = "d4:infod5:filesld6:lengthi1e4:pathl5:a.txteed6:lengthi2e4:pathl5:b.txteee4:name4:noteee".toByteArray(Charsets.US_ASCII)
        val files = TorrentFiles.listFiles(bytes)
        assertEquals(listOf("note/a.txt", "note/b.txt"), files.map { it.path })
        assertEquals(listOf(0, 1), files.map { it.index })
        assertEquals(listOf(1L, 2L), files.map { it.length })
    }
}
