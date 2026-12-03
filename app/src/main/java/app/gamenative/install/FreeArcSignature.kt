package app.gamenative.install

import java.io.File

/**
 * innoextract 1.9 reads the Don't Starve installer once the data signature says 5.4.2.
 * The original Setup.exe is never written. Only that exact 5.4.3 signature is rewritten.
 */
object FreeArcSignature {
    val FROM: ByteArray = "Inno Setup Setup Data (5.4.3)".toByteArray(Charsets.US_ASCII)
    val TO: ByteArray = "Inno Setup Setup Data (5.4.2)".toByteArray(Charsets.US_ASCII)

    data class Patch(val replacements: Int, val contained543: Boolean)

    fun patchCopy(source: File, destination: File): Patch {
        val data = source.readBytes()
        val contained = indexOf(data, FROM) >= 0
        var replacements = 0
        var cursor = 0
        while (true) {
            val at = indexOf(data, FROM, cursor)
            if (at < 0) break
            TO.copyInto(data, at)
            replacements += 1
            cursor = at + TO.size
        }
        destination.parentFile?.mkdirs()
        destination.writeBytes(data)
        return Patch(replacements, contained)
    }

    fun containsSignature(file: File, signature: ByteArray): Boolean {
        if (!file.isFile) return false
        return indexOf(file.readBytes(), signature) >= 0
    }

    private fun indexOf(data: ByteArray, needle: ByteArray, start: Int = 0): Int {
        if (needle.isEmpty() || data.size < needle.size) return -1
        val last = data.size - needle.size
        for (index in start..last) {
            var matches = true
            for (offset in needle.indices) {
                if (data[index + offset] != needle[offset]) {
                    matches = false
                    break
                }
            }
            if (matches) return index
        }
        return -1
    }
}
