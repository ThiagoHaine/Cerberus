package app.gamenative.catalogue

import app.gamenative.R

/** Nomes de gênero como a ficha pública os entrega em inglês, mapeados para o idioma do app. */
internal object CatalogueGenres {
    fun labelRes(description: String): Int? = when (CatalogueText.fold(description)) {
        "action" -> R.string.genre_action
        "adventure" -> R.string.genre_adventure
        "casual" -> R.string.genre_casual
        "indie" -> R.string.genre_indie
        "massively multiplayer" -> R.string.genre_mmo
        "racing" -> R.string.genre_racing
        "rpg" -> R.string.genre_rpg
        "simulation" -> R.string.genre_simulation
        "sports" -> R.string.genre_sports
        "strategy" -> R.string.genre_strategy
        "free to play" -> R.string.genre_free_to_play
        "early access" -> R.string.genre_early_access
        else -> null
    }
}
