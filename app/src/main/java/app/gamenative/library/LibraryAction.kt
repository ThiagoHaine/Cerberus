package app.gamenative.library

enum class LibraryAction {
    PLAY,
    OBTAIN,
    RUN_INSTALLER,
    CONFIRM,
    LOCATE,
    RETRY,
    WAIT,
}

fun libraryAction(installState: String): LibraryAction = when (installState) {
    InstallReady -> LibraryAction.PLAY
    "CATALOGUE" -> LibraryAction.OBTAIN
    "AWAITING_SESSION" -> LibraryAction.RUN_INSTALLER
    "PENDING" -> LibraryAction.PLAY
    "INSTALLING" -> LibraryAction.CONFIRM
    "MISSING" -> LibraryAction.LOCATE
    "FAILED" -> LibraryAction.RETRY
    else -> LibraryAction.WAIT
}

private const val InstallReady = "READY"
