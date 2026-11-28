package app.gamenative.optimize

import app.gamenative.data.GameSource
import java.io.File
import org.json.JSONObject

/**
 * Identity sent with an optimization request. Store catalogues are not consulted.
 * A local Windows game is identified by the id already embedded in its container.
 */
object OptimizeIdentity {
    fun storeId(source: GameSource, gameId: Int, containerAppId: String): String? {
        if (source != GameSource.CUSTOM_GAME) return null
        return gameId.toString().takeIf { it.isNotEmpty() }
    }

    fun putStoreIds(game: JSONObject, source: GameSource, gameId: Int) = Unit

    fun build(source: GameSource, gameId: Int, install: File?): String? = null
}
