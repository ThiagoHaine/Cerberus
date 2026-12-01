package app.gamenative.gamefixes

import android.content.Context
import app.gamenative.install.FitGirlExtractorTool
import com.winlator.container.Container
import java.io.File
import java.io.RandomAccessFile
import timber.log.Timber

/**
 * Rewrites x64 `movabs r64, 0x10000000000` (2^40) immediates to a base inside Android's
 * 39-bit user VA (~0x8000000000).
 *
 * Some GameFramework titles (Portal Knights and siblings) place TLSF MemoryBlocks at
 * `2^40 + index<<32`. Stock Android rejects that preferred address with Win32 487
 * (`ERROR_INVALID_ADDRESS`), which surfaces as "could not setup memory system".
 * Relocating the base to 16 GiB keeps the same `index<<32` spacing while staying
 * under Wine's `0x7fffff0000` limit used on Android.
 */
class HighVaMemoryBaseFix(
    private val oldBase: Long = OLD_BASE,
    private val newBase: Long = NEW_BASE,
) : GameFix {
    override fun apply(
        context: Context,
        gameId: String,
        installPath: String,
        installPathWindows: String,
        container: Container,
    ): Boolean {
        val exeName = container.executablePath
            .trim()
            .removeSurrounding("\"")
            .replace('\\', '/')
            .substringAfterLast('/')
        if (exeName.isEmpty() || !exeName.endsWith(".exe", ignoreCase = true)) return false
        // Install helpers (arc-unpack) are not game PEs — false-positive movabs matches corrupt them.
        if (FitGirlExtractorTool.isToolName(exeName)) {
            Timber.tag(TAG).i("Skipping high-VA patch for install tool %s (%s)", exeName, gameId)
            return false
        }
        val target = File(installPath, exeName)
        if (!target.isFile) return false
        return try {
            patchFile(gameId, target)
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "High-VA memory base patch failed for %s (%s)", gameId, target.name)
            false
        }
    }

    private fun patchFile(gameId: String, target: File): Boolean {
        val oldImm = le64(oldBase)
        val newImm = le64(newBase)
        RandomAccessFile(target, "rw").use { file ->
            val length = file.length()
            if (length <= 0L || length > MAX_EXE_BYTES) {
                Timber.tag(TAG).w("Skipping %s for %s: size %d", target.name, gameId, length)
                return false
            }
            val data = ByteArray(length.toInt())
            file.readFully(data)
            val sites = findMovabsImmSites(data, oldImm)
            if (sites.isEmpty()) return false

            ensureBackup(target)

            for (offset in sites) {
                System.arraycopy(newImm, 0, data, offset + 2, 8)
            }
            file.seek(0)
            file.write(data)
            file.fd.sync()
            Timber.tag(TAG).i(
                "Rewrote %d high-VA movabs site(s) in %s for %s (%#x -> %#x)",
                sites.size,
                target.name,
                gameId,
                oldBase,
                newBase,
            )
            return true
        }
    }

    private fun ensureBackup(target: File) {
        val backupDir = File(target.parentFile, BACKUP_DIR)
        val backup = File(backupDir, target.name + ".orig")
        if (backup.isFile) return
        if (!backupDir.exists() && !backupDir.mkdirs()) {
            Timber.tag(TAG).w("Could not create backup dir %s", backupDir.path)
            return
        }
        target.copyTo(backup, overwrite = false)
    }

    companion object {
        const val TAG = "GameFixes"
        const val OLD_BASE = 0x10000000000L
        const val NEW_BASE = 0x400000000L
        private const val MAX_EXE_BYTES = 256L * 1024L * 1024L
        private const val BACKUP_DIR = ".cerberus-patch-backup"

        fun findMovabsImmSites(data: ByteArray, imm: ByteArray): List<Int> {
            require(imm.size == 8)
            val sites = ArrayList<Int>()
            var i = 0
            while (i <= data.size - 10) {
                val rex = data[i].toInt() and 0xFF
                val opcode = data[i + 1].toInt() and 0xFF
                // REX.W movabs r64, imm64 — 0x48/0x49 and opcode B8..BF
                if ((rex == 0x48 || rex == 0x49) && (opcode and 0xF8) == 0xB8) {
                    var match = true
                    for (b in 0 until 8) {
                        if (data[i + 2 + b] != imm[b]) {
                            match = false
                            break
                        }
                    }
                    if (match) {
                        sites += i
                        i += 10
                        continue
                    }
                }
                i++
            }
            return sites
        }

        private fun le64(value: Long): ByteArray {
            val out = ByteArray(8)
            var v = value
            for (i in 0 until 8) {
                out[i] = (v and 0xFF).toByte()
                v = v ushr 8
            }
            return out
        }
    }
}
