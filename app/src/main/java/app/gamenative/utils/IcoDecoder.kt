package app.gamenative.utils

/**
 * Picks the largest image inside a Windows .ico and, when that image is a DIB
 * rather than a PNG, wraps it as a BMP the platform decoder can read.
 */
object IcoDecoder {
    data class Image(val isPng: Boolean, val bytes: ByteArray)

    fun largestImage(ico: ByteArray): Image? {
        if (ico.size < 6) return null
        if (u16(ico, 2) != 1) return null
        val count = u16(ico, 4)
        if (count <= 0 || count > 64 || 6 + count * 16 > ico.size) return null
        var best: Image? = null
        var bestArea = -1
        for (index in 0 until count) {
            val base = 6 + index * 16
            val width = ico[base].toInt() and 0xFF
            val height = ico[base + 1].toInt() and 0xFF
            val size = i32(ico, base + 8)
            val offset = i32(ico, base + 12)
            if (size <= 0 || offset < 0 || offset > ico.size || size > ico.size - offset) continue
            val area = (if (width == 0) 256 else width) * (if (height == 0) 256 else height)
            if (area < bestArea) continue
            val payload = ico.copyOfRange(offset, offset + size)
            bestArea = area
            best = Image(isPng = isPng(payload), bytes = payload)
        }
        return best
    }

    fun bmpFile(dib: ByteArray): ByteArray {
        if (dib.size < 40) return dib
        val fixed = dib.copyOf()
        val width = i32(fixed, 4)
        val height = i32(fixed, 8)
        if (width > 0 && height >= width * 2) putI32(fixed, 8, height / 2)
        val headerSize = i32(fixed, 0).coerceAtLeast(40)
        val bitCount = u16(fixed, 14)
        val colorsUsed = if (fixed.size >= 36) i32(fixed, 32) else 0
        val palette = when {
            bitCount > 8 -> 0
            colorsUsed > 0 -> colorsUsed
            else -> 1 shl bitCount.coerceAtMost(8)
        }
        val pixelOffset = 14 + headerSize + palette * 4
        val file = ByteArray(14 + fixed.size)
        file[0] = 'B'.code.toByte()
        file[1] = 'M'.code.toByte()
        putI32(file, 2, file.size)
        putI32(file, 10, pixelOffset)
        System.arraycopy(fixed, 0, file, 14, fixed.size)
        return file
    }

    private fun isPng(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() &&
            bytes[3] == 'G'.code.toByte()

    private fun u16(bytes: ByteArray, offset: Int): Int {
        if (offset + 1 >= bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun i32(bytes: ByteArray, offset: Int): Int {
        if (offset + 3 >= bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun putI32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
