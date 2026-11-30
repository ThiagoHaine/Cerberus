package app.gamenative.install

import java.io.File

/**
 * Extração no próprio Android, sem Wine, Box64 ou FEX.
 * ZIP usa a biblioteca da plataforma. RAR, RAR5 e 7z usam o libarchive já
 * empacotado no aplicativo, em ARM64 e com o alinhamento de 16 KB medido na
 * SPEC 04. O libarchive também lê os volumes seguintes quando estão ao lado
 * do primeiro. Nenhum executável é aberto durante a extração.
 */
object NativeArchiveExtractor {
    const val LIBRARY = "libarchive"

    fun extract(
        archive: File,
        destination: File,
        availableBytes: Long,
        cancelled: () -> Boolean = { false },
        progress: (written: Long) -> Unit = {},
        password: String? = null,
    ): InstallInspection = ArchiveExtractor.extract(archive, destination, availableBytes, cancelled, progress, password)
}
