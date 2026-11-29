package app.gamenative.download

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class MetadataLoad {
    data class Ready(val analysis: DownloadAnalysis) : MetadataLoad()
    data object WaitingForPeers : MetadataLoad()
    data class Failed(val code: String) : MetadataLoad()
}

object DownloadMetadataBus {
    private val state = MutableStateFlow<MetadataLoad?>(null)
    val loads: StateFlow<MetadataLoad?> = state.asStateFlow()

    fun publish(load: MetadataLoad) {
        state.value = load
    }

    fun clear() {
        state.value = null
    }
}
