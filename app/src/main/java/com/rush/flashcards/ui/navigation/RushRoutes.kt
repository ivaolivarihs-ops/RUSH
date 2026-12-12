package com.rush.flashcards.ui.navigation

object RushRoutes {
    const val HOME = "home"
    const val ALL_DECKS = "all_decks"
    const val CATEGORIES = "categories"
    const val FAVORITES = "favorites"
    const val RECENTLY_STUDIED = "recently_studied"
    const val HISTORY = "history"
    const val IMPORT = "import"
    const val CREATE = "create"
    const val EXPORT = "export"
    const val TRASH = "trash"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val DECK_DETAIL = "deck/{deckId}"
    const val REVIEWER = "review/{deckId}"
    const val REVIEW_MAIN_DECK = "review_main/{deckId}"
    const val REVIEW_CRAM = "review_cram/{deckId}/{filter}"
    const val REVIEW_FAVORITES = "review_favorites"

    fun deckDetail(deckId: String) = "deck/$deckId"
    fun reviewer(deckId: String) = "review/$deckId"
    fun reviewMainDeck(deckId: String) = "review_main/$deckId"
    fun reviewCram(deckId: String, filter: String = "ALL") = "review_cram/$deckId/$filter"
}
