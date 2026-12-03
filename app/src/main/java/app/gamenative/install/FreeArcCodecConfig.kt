package app.gamenative.install

/**
 * Stage decoders validated on the Thor. No `unarc =` line: that sends the whole
 * archive to the 32-bit host which reserved 2 GB and aborted wineserver.
 */
object FreeArcCodecConfig {
    /** Memory cap that still reproduced the PC hashes on the device. */
    val CLS_INI: String = """
        [Srep]
        Bufsize=24m
        Memory=256m
        TempPath=.\

        [lolz]
        Bufsize=32m
        MaxThreadsUsage=50%
        MaxMemoryUsage=256m
        ldmfTempPath=.\
        ldmfMaxMemoryUsage=32m
        ldmfDeleteTmp=1
    """.trimIndent().replace("\n", "\r\n") + "\r\n"

    fun winePath(absolutePath: String): String {
        val slashed = absolutePath.replace('/', '\\')
        return if (slashed.length >= 2 && slashed[1] == ':') slashed else "Z:$slashed"
    }

    fun toml(codecDirWine: String): String {
        val dir = codecDirWine.trimEnd('\\')
        return buildString {
            append("codec_dir = ").append(quote(dir)).append("\r\n\r\n")
            method("xtool", "$dir\\XTool.exe decode -t100p - -")
            method("lolz", "$dir\\cls-lolz_x64.exe {input} {output}")
            method("dispack070", "$dir\\dispack070.exe {input} {output}")
            method("delta", "$dir\\delta.exe {input} {output}")
        }
    }

    private fun StringBuilder.method(name: String, command: String) {
        append("[methods.").append(name).append("]\r\n")
        append("cmd = ").append(quote(command)).append("\r\n")
        append("header = false\r\n\r\n")
    }

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
