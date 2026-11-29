package app.gamenative.sources

/**
 * Limites de segurança da importação. O padrão cabe um índice Hydra real
 * (dezenas de megabytes) e as fixtures de validação até 100 MB, sem segurar
 * o documento inteiro na memória.
 */
data class SourceLimits(
    val maxDocumentBytes: Long = DEFAULT_MAX_BYTES,
    val maxRecords: Int = 250_000,
    val maxUrisPerRecord: Int = 8,
    val maxTitleChars: Int = 400,
    val maxUriChars: Int = 64 * 1024,
    val batchSize: Int = 200,
    val maxRedirects: Int = 5,
) {
    init {
        require(maxDocumentBytes > 0)
        require(maxRecords > 0)
        require(batchSize > 0)
        require(maxRedirects >= 0)
    }

    companion object {
        const val DEFAULT_MAX_BYTES: Long = 128L * 1024 * 1024
    }
}
