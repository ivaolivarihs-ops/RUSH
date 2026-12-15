package com.rush.flashcards.ui.navigation

import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.StudyContentType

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

    /** Optional `type` query argument: FLASHCARDS, MCQ, or ALL (no type filtering, the legacy behaviour). */
    const val ARG_TYPE = "type"
    const val REVIEWER = "review/{deckId}?type={type}"
    const val REVIEW_MAIN_DECK = "review_main/{deckId}?type={type}"
    const val REVIEW_CRAM = "review_cram/{deckId}/{filter}?type={type}"

    /** Flashcards / MCQ selection shown before every RECALL or CRAM session. */
    const val STUDY_TYPE = "study_type/{deckId}/{mode}/{filter}"

    fun deckDetail(deckId: String) = "deck/$deckId"
    fun reviewer(deckId: String, type: StudyContentType? = null) = "review/$deckId?type=${typeArg(type)}"
    fun reviewMainDeck(deckId: String, type: StudyContentType? = null) = "review_main/$deckId?type=${typeArg(type)}"
    fun reviewCram(deckId: String, filter: String = "ALL", type: StudyContentType? = null) =
        "review_cram/$deckId/$filter?type=${typeArg(type)}"

    /** [filter] is only meaningful for CRAM ("ALL" or a comma list of difficulties). */
    fun studyType(deckId: String, mode: StudyMode, filter: String = "ALL") = "study_type/$deckId/${mode.name}/$filter"

    private fun typeArg(type: StudyContentType?) = type?.routeArg ?: StudyContentType.ALL_ROUTE_ARG
}
