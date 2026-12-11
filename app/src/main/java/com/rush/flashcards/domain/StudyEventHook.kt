package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.ReviewResult

interface StudyEventHook {
    suspend fun onCardReviewed(card: CardEntity, result: ReviewResult)
    suspend fun onSessionCompleted(deckId: String, reviewedCount: Int)
}

object NoOpStudyEventHook : StudyEventHook {
    override suspend fun onCardReviewed(card: CardEntity, result: ReviewResult) = Unit
    override suspend fun onSessionCompleted(deckId: String, reviewedCount: Int) = Unit
}
