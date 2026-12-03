package app.gamenative.install

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstalledFolderTest {
    @Test
    fun emptyTorrentFolderUsesTheContainerThatAlreadySelectedTheGame() {
        val root = File("build/installed-folder-torch").apply { deleteRecursively(); mkdirs() }
        val torrent = File(root, "7e88a249").apply { mkdirs() }
        val game = File(root, "Torchlight 3 [FitGirl Repack]").apply { mkdirs() }
        val nested = File(game, "Frontiers/Binaries/Win64").apply { mkdirs() }
        File(nested, "Frontiers-Win64-Shipping.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(game, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val resolved = InstalledFolder.resolve(
            title = "Torchlight III",
            recorded = torrent,
            roots = emptyList(),
            containers = listOf(
                InstalledFolder.KnownContainer(
                    game,
                    "Frontiers/Binaries/Win64/Frontiers-Win64-Shipping.exe",
                ),
            ),
        )
        assertEquals(game.absolutePath, resolved?.absolutePath)
    }

    @Test
    fun recordedFolderWithAGameExecutableIsKept() {
        val root = File("build/installed-folder-keep").apply { deleteRecursively(); mkdirs() }
        val recorded = File(root, "recorded").apply { mkdirs() }
        File(recorded, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val other = File(root, "Torchlight 3").apply { mkdirs() }
        File(other, "Other.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val resolved = InstalledFolder.resolve(
            title = "Torchlight III",
            recorded = recorded,
            roots = listOf(root),
            containers = listOf(InstalledFolder.KnownContainer(other, "Other.exe")),
        )
        assertEquals(recorded.absolutePath, resolved?.absolutePath)
    }

    @Test
    fun unrelatedContainerIsIgnored() {
        val root = File("build/installed-folder-other").apply { deleteRecursively(); mkdirs() }
        val torrent = File(root, "torrent").apply { mkdirs() }
        val hollow = File(root, "Hollow Knight [FitGirl Repack]").apply { mkdirs() }
        File(hollow, "hollow_knight.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val resolved = InstalledFolder.resolve(
            title = "Torchlight III",
            recorded = torrent,
            roots = listOf(root),
            containers = listOf(InstalledFolder.KnownContainer(hollow, "hollow_knight.exe")),
        )
        assertNull(resolved)
    }

    @Test
    fun customGamesRootIsUsedWhenNoContainerMatches() {
        val root = File("build/installed-folder-scan").apply { deleteRecursively(); mkdirs() }
        val games = File(root, "CustomGames").apply { mkdirs() }
        val game = File(games, "Torchlight 3 [FitGirl Repack]").apply { mkdirs() }
        File(game, "Frontiers.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(game, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val resolved = InstalledFolder.resolve(
            title = "Torchlight III",
            recorded = File(root, "missing-torrent"),
            roots = listOf(games),
        )
        assertEquals(game.absolutePath, resolved?.absolutePath)
    }
}
