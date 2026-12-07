package app.gamenative.sources

import app.gamenative.download.DownloadProtocol
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/**
 * Escolhe o item de fonte usado pelo botão principal da ficha.
 * A data mais recente vence. Data ausente ou ilegível não derruba a escolha:
 * ela perde para qualquer data válida. Empate de data usa o maior id de fonte
 * e, em seguida, o maior id do item, para o resultado não depender da ordem da lista.
 */
internal object SourceCandidatePicker {
    private val yearFirst = Regex("""^(\d{4})[./-](\d{1,2})[./-](\d{1,2})""")
    private val dayFirst = Regex("""^(\d{1,2})[./-](\d{1,2})[./-](\d{4})""")

    fun newest(candidates: List<SourceCandidate>): SourceCandidate? {
        return candidates
            .asSequence()
            .filter { downloadUri(it) != null }
            .maxWithOrNull(order)
    }

    /** Lista da ficha: data mais recente no topo. Sem data válida fica no fim. */
    fun newestFirst(candidates: List<SourceCandidate>): List<SourceCandidate> =
        candidates.sortedWith(order.reversed())

    fun downloadUri(candidate: SourceCandidate): String? =
        candidate.uris.firstOrNull { DownloadProtocol.isBitTorrent(it.trim()) }

    fun publishedAt(raw: String?): Long? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.all { it.isDigit() }) {
            val value = text.toLongOrNull() ?: return null
            return if (text.length >= 13) value else value * 1000L
        }
        parseInstant(text)?.let { return it }
        yearFirst.find(text)?.let { match ->
            return dateMillis(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt())
        }
        dayFirst.find(text)?.let { match ->
            return dateMillis(match.groupValues[3].toInt(), match.groupValues[2].toInt(), match.groupValues[1].toInt())
        }
        return null
    }

    private val order = compareBy<SourceCandidate> { publishedAt(it.uploadDate) ?: Long.MIN_VALUE }
        .thenBy { it.sourceId }
        .thenBy { it.id }
        .thenBy { it.title.lowercase() }

    private fun parseInstant(text: String): Long? {
        return try {
            Instant.parse(text).toEpochMilli()
        } catch (_: DateTimeParseException) {
            try {
                OffsetDateTime.parse(text).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                try {
                    LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
                } catch (_: DateTimeParseException) {
                    try {
                        LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    } catch (_: DateTimeParseException) {
                        null
                    }
                }
            }
        }
    }

    private fun dateMillis(year: Int, month: Int, day: Int): Long? {
        return try {
            LocalDate.of(year, month, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } catch (_: RuntimeException) {
            null
        }
    }
}
