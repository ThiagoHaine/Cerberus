package app.gamenative.library

import java.security.MessageDigest

/**
 * Decides when a Cerberus library game gets a pinned shortcut, which menu
 * actions to show, and how a shortcut tap should open the game.
 * Android's ShortcutManager stays outside this type so the rules can be tested
 * without a launcher.
 */
object GameLauncherPolicy {
    const val READY = "READY"

    enum class Menu { Create, RemoveAndRecreate }

    enum class Icon { Steam, Executable, App }

    enum class PinAction { Request, EnableAndUpdate, Update }

    enum class LaunchStep { NotReady, Resume, Blocked, Play }

    fun shortcutId(libraryId: String): String {
        val raw = "cerberus_library_$libraryId"
        val safe = raw.length <= 180 && raw.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
        if (safe) return raw
        val digest = MessageDigest.getInstance("SHA-256").digest(libraryId.toByteArray(Charsets.UTF_8))
        val hash = digest.take(8).joinToString("") { byte -> "%02x".format(byte) }
        val slug = buildString {
            for (ch in libraryId) {
                if (length >= 48) break
                if (ch.isLetterOrDigit()) {
                    append(ch)
                } else if (isEmpty() || last() != '_') {
                    append('_')
                }
            }
        }.trim('_').ifEmpty { "game" }
        return "cerberus_library_${slug}_$hash"
    }

    fun menu(pinnedAndEnabled: Boolean): Menu =
        if (pinnedAndEnabled) Menu.RemoveAndRecreate else Menu.Create

    /**
     * Shortcut label. The Steam or catalogue name wins. The library title is the
     * release name and may end with a version, as in "Absolum – v02 r34045".
     */
    fun shortcutLabel(libraryTitle: String, officialName: String?): String {
        officialName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val trimmed = libraryTitle.trim()
        val parts = trimmed.split(Regex("\\s+[–—-]\\s+"), limit = 2)
        if (parts.size < 2) return trimmed
        val suffix = parts[1].trim()
        return if (suffix.matches(Regex("(?i)v\\d.*"))) parts[0].trim() else trimmed
    }

    fun steamAppId(catalogueIdentity: String?, libraryId: String): Long? {
        val raw = listOf(catalogueIdentity, libraryId).firstOrNull { it?.startsWith("steam:") == true } ?: return null
        return raw.removePrefix("steam:").toLongOrNull()?.takeIf { it > 0 }
    }

    /** Steam client icon first, then the executable, then the Cerberus icon. */
    fun iconFor(steam: Boolean, extracted: Boolean): Icon = when {
        steam -> Icon.Steam
        extracted -> Icon.Executable
        else -> Icon.App
    }

    fun pinAction(hasPin: Boolean, enabled: Boolean): PinAction = when {
        !hasPin -> PinAction.Request
        !enabled -> PinAction.EnableAndUpdate
        else -> PinAction.Update
    }

    /**
     * True only on the transition into READY with an executable. A row that is
     * already READY is left alone, so games installed before this feature are
     * not pinned on the next open. A stored refusal or an enabled pin also blocks
     * the automatic request.
     */
    fun shouldAutoPin(
        previousState: String?,
        newState: String,
        hasExecutable: Boolean,
        suppressed: Boolean,
        pinEnabled: Boolean,
    ): Boolean {
        if (suppressed || pinEnabled) return false
        if (!hasExecutable || newState != READY) return false
        return previousState != READY
    }

    fun launchStep(
        gameFound: Boolean,
        hasFolder: Boolean,
        hasExecutable: Boolean,
        sessionRunning: Boolean,
        playingLibraryId: String?,
        requestedId: String,
    ): LaunchStep {
        if (!gameFound || !hasFolder || !hasExecutable) return LaunchStep.NotReady
        if (sessionRunning && playingLibraryId == requestedId) return LaunchStep.Resume
        if (sessionRunning) return LaunchStep.Blocked
        return LaunchStep.Play
    }
}
