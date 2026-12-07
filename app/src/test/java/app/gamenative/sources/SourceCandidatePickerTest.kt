package app.gamenative.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceCandidatePickerTest {
    @Test
    fun newestUsesTheLatestValidDateAndKeepsTheClickedItemUntouched() {
        val older = candidate(id = 1, sourceId = 1, date = "2024-01-01", uri = "magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
        val newer = candidate(id = 2, sourceId = 1, date = "2026-11-02", uri = "magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
        val invalid = candidate(id = 3, sourceId = 9, date = "nao-e-data", uri = "magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc")
        val chosen = SourceCandidatePicker.newest(listOf(older, invalid, newer))
        assertEquals(newer.id, chosen?.id)
        assertEquals(newer.uris.first(), SourceCandidatePicker.downloadUri(newer))
        assertEquals(older.uris.first(), SourceCandidatePicker.downloadUri(older))
    }

    @Test
    fun tieBreaksBySourceThenCandidateAndMissingDatesDoNotWin() {
        val sameDayLow = candidate(id = 4, sourceId = 2, date = "2026-05-01T00:00:00Z")
        val sameDayHigh = candidate(id = 8, sourceId = 2, date = "2026-05-01")
        val otherSource = candidate(id = 99, sourceId = 1, date = "2026-05-01")
        val blank = candidate(id = 100, sourceId = 50, date = " ")
        val chosen = SourceCandidatePicker.newest(listOf(blank, sameDayLow, otherSource, sameDayHigh))
        assertEquals(sameDayHigh.id, chosen?.id)
        assertNull(SourceCandidatePicker.publishedAt(" "))
        assertNull(SourceCandidatePicker.publishedAt("2026-13-40"))
        assertNull(SourceCandidatePicker.publishedAt(null))
    }

    @Test
    fun newestFirstPutsTheLatestDateOnTopAndMissingDatesLast() {
        val older = candidate(id = 1, sourceId = 1, date = "2024-01-01")
        val newer = candidate(id = 2, sourceId = 1, date = "02/11/2026")
        val mid = candidate(id = 3, sourceId = 1, date = "2025-06-15")
        val blank = candidate(id = 4, sourceId = 1, date = null)
        val ordered = SourceCandidatePicker.newestFirst(listOf(older, blank, mid, newer))
        assertEquals(listOf(newer.id, mid.id, older.id, blank.id), ordered.map { it.id })
    }

    @Test
    fun skipsItemsWithoutATorrentUri() {
        val http = candidate(id = 1, sourceId = 1, date = "2026-01-01", uri = "https://example.test/game.zip")
        val torrent = candidate(id = 2, sourceId = 1, date = "2020-01-01", uri = "https://example.test/files/game.torrent")
        assertEquals(2L, SourceCandidatePicker.newest(listOf(http, torrent))?.id)
        assertNull(SourceCandidatePicker.newest(listOf(http)))
    }

    private fun candidate(
        id: Long,
        sourceId: Long,
        date: String?,
        uri: String = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
    ) = SourceCandidate(
        id = id,
        sourceId = sourceId,
        title = "Item $id",
        fileSize = "1 MB",
        uploadDate = date,
        uris = listOf(uri),
        catalogueIdentity = "steam:1",
        ambiguous = false,
        revision = 1,
    )
}
