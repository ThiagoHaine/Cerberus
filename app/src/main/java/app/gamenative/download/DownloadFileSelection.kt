package app.gamenative.download

/** Converte a seleção mostrada no diálogo no conjunto que o motor deve ignorar. */
internal object DownloadFileSelection {
    fun ignored(fileIndices: List<Int>, included: Set<Int>?): Set<Int> {
        if (included == null) return emptySet()
        return fileIndices.filter { it !in included }.toSet()
    }
}
