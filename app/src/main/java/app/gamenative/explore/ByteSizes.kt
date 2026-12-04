package app.gamenative.explore

import java.time.LocalDate
import java.time.ZoneOffset

internal object ByteSizes {
    private val pattern = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*(tb|gb|mb|kb|b)\b""", RegexOption.IGNORE_CASE)

    fun parse(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val match = pattern.find(raw.trim()) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        if (value < 0) return null
        val multiplier = when (match.groupValues[2].lowercase()) {
            "tb" -> 1024.0 * 1024 * 1024 * 1024
            "gb" -> 1024.0 * 1024 * 1024
            "mb" -> 1024.0 * 1024
            "kb" -> 1024.0
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }

    /** Data de publicação da entrada, quando a fonte a informa. Não é a data de importação. */
    fun publishedAt(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("""(\d{4})-(\d{2})-(\d{2})""").find(raw.trim()) ?: return null
        return runCatching {
            LocalDate.of(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt())
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }
}

internal object SourceLinks {
    fun merge(rows: List<SourceLink>): List<SourceLink> {
        if (rows.isEmpty()) return emptyList()
        return rows.groupBy { it.appId }.map { (appId, group) ->
            val sizes = group.mapNotNull { it.sizeBytes }
            val dates = group.mapNotNull { it.publishedAt }
            SourceLink(
                appId = appId,
                title = group.firstOrNull { it.title.isNotBlank() }?.title ?: "steam:$appId",
                sizeBytes = sizes.minOrNull(),
                publishedAt = dates.maxOrNull(),
            )
        }
    }
}
