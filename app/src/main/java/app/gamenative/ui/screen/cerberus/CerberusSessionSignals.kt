package app.gamenative.ui.screen.cerberus

import android.app.GameManager
import android.app.GameState
import android.content.Context
import android.os.Build

/**
 * O HUD de FPS do Cerberus só existe dentro da sessão X11 e começa desligado.
 * O contador que aparece sobre o launcher, quando existe, é o do modo jogo do
 * aparelho: o manifesto marca o processo inteiro como jogo. Aqui o launcher
 * avisa que não está em gameplay, e a sessão avisa quando um jogo começa.
 */
internal object CerberusSessionSignals {
    fun setInGame(context: Context, playing: Boolean) {
        if (Build.VERSION.SDK_INT < 33) return
        val manager = context.getSystemService(GameManager::class.java) ?: return
        val mode = if (playing) GameState.MODE_GAMEPLAY_INTERRUPTIBLE else GameState.MODE_CONTENT
        runCatching { manager.setGameState(GameState(false, mode)) }
    }
}
