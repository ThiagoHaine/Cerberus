package app.gamenative.ui.screen.cerberus

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A notificação de download pede a aba Downloads sem depender da pilha de navegação. */
internal object CerberusNavigation {
    const val ACTION_OPEN_DOWNLOADS = "app.cerberus.OPEN_DOWNLOADS"

    private val requests = MutableStateFlow(0)
    val openDownloads: StateFlow<Int> = requests

    fun requestDownloads() {
        requests.value += 1
    }
}
