package app.gamenative.service

/**
 * Tracks the single local game session. Store presence announcements are gone.
 */
object ActiveGameRegistry {
    @Volatile
    private var activeAppId: Int? = null

    fun getAppId(): Int? = activeAppId

    @Synchronized
    fun set(appId: Int) {
        activeAppId = appId
    }

    @Synchronized
    fun clearIfMatches(appId: Int) {
        if (activeAppId == appId) activeAppId = null
    }

    @Synchronized
    fun clear() {
        activeAppId = null
    }
}
