package app.gamenative.sources

import java.io.File
import java.io.OutputStreamWriter

/**
 * Documento sintético no formato das fontes. Os magnetos apontam para
 * `example.test` e títulos fictícios; nada aqui é um índice de terceiros.
 */
internal object SourceFixtures {
    fun write(file: File, targetBytes: Long) {
        file.parentFile?.mkdirs()
        OutputStreamWriter(file.outputStream(), Charsets.UTF_8).use { out ->
            var written = 0
            fun emit(text: String) {
                out.write(text)
                written += text.length
            }
            emit("{\"name\":\"Authorized fixture\",\"downloads\":[")
            var index = 0
            val padding = "a".repeat(4096)
            while (written < targetBytes) {
                if (index > 0) emit(",")
                val hash = index.toString(16).padStart(40, '0')
                emit("{\"title\":\"Authorized Fixture Game $index\"")
                emit(",\"fileSize\":\"1 MB\",\"uploadDate\":\"2026-01-01\"")
                emit(",\"note\":\"$padding\"")
                emit(",\"uris\":[\"magnet:?xt=urn:btih:$hash\"]")
                emit(",\"uriGroups\":[[\"https://example.test/files/$index.rar\"]]}")
                index++
                if (index % 64 == 0) out.flush()
            }
            emit("]}")
            out.flush()
        }
    }
}
