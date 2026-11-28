package app.gamenative.events

/**
 * In-process signals that the game screen still listens for.
 * Store logon, friends and cloud events are gone.
 */
sealed interface SteamEvent<T> : Event<T> {
    data object ForceCloseApp : SteamEvent<Unit>
    data class PlayingBlocked(val remoteAppName: String?) : SteamEvent<Unit>
}
