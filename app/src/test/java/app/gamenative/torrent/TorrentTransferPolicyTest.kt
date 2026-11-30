package app.gamenative.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentTransferPolicyTest {
    @Test
    fun aProbeResumeIsDiscardedAndANormalResumeIsKept() {
        val probe = "name20:fetch_magnet___magnet:?xt=urn:btih:abc".toByteArray()
        assertFalse(TorrentTransferPolicy.resumeIsReusable(probe))
        assertFalse(TorrentTransferPolicy.resumeIsReusable(ByteArray(0)))
        assertTrue(TorrentTransferPolicy.resumeIsReusable("name6:Sintel".toByteArray()))
    }

    @Test
    fun theSameSavePathIsReusedAndAMetadataProbeIsRemovedFirst() {
        assertEquals(
            TorrentTransferPolicy.Disposition.ADD,
            TorrentTransferPolicy.disposition(null, "/torrents/abc"),
        )
        assertEquals(
            TorrentTransferPolicy.Disposition.ADOPT,
            TorrentTransferPolicy.disposition("/torrents/abc", "/torrents/abc/"),
        )
        assertEquals(
            TorrentTransferPolicy.Disposition.REMOVE_THEN_ADD,
            TorrentTransferPolicy.disposition("/torrents/metadata", "/torrents/abc"),
        )
    }

    @Test
    fun blockedFlagsAreCorrectedAndAnEmptySwarmIsNotHammered() {
        assertEquals(
            TorrentTransferPolicy.Step.CORRECT_FLAGS,
            TorrentTransferPolicy.recover(
                wantsDownload = true,
                blockedByFlags = true,
                corrections = 0,
                peers = 0,
                payloadBytes = 0,
                trackerPeers = null,
                millisSinceAnnounce = 0,
                announces = 0,
                networkChanged = false,
            ),
        )
        assertEquals(
            TorrentTransferPolicy.Step.NONE,
            TorrentTransferPolicy.recover(
                wantsDownload = true,
                blockedByFlags = true,
                corrections = TorrentTransferPolicy.MAX_FLAG_CORRECTIONS,
                peers = 0,
                payloadBytes = 0,
                trackerPeers = null,
                millisSinceAnnounce = 60_000,
                announces = 0,
                networkChanged = false,
            ),
        )
        assertEquals(
            TorrentTransferPolicy.Step.NONE,
            TorrentTransferPolicy.recover(
                wantsDownload = true,
                blockedByFlags = false,
                corrections = 0,
                peers = 0,
                payloadBytes = 0,
                trackerPeers = 0,
                millisSinceAnnounce = 120_000,
                announces = 1,
                networkChanged = false,
            ),
        )
        assertEquals(
            TorrentTransferPolicy.Step.ANNOUNCE,
            TorrentTransferPolicy.recover(
                wantsDownload = true,
                blockedByFlags = false,
                corrections = 0,
                peers = 0,
                payloadBytes = 0,
                trackerPeers = 4,
                millisSinceAnnounce = 15_000,
                announces = 0,
                networkChanged = false,
            ),
        )
        assertEquals(
            TorrentTransferPolicy.Step.NONE,
            TorrentTransferPolicy.recover(
                wantsDownload = false,
                blockedByFlags = true,
                corrections = 0,
                peers = 0,
                payloadBytes = 0,
                trackerPeers = null,
                millisSinceAnnounce = 0,
                announces = 0,
                networkChanged = true,
            ),
        )
    }
}
