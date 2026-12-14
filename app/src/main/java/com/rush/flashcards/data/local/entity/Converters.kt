package com.rush.flashcards.data.local.entity

import androidx.room.TypeConverter

enum class DeckSourceType { LOCAL, QUIZLET, BACKUP }
enum class CardStatus { NEW, LEARNING, REVIEW, RELEARNING }
enum class ReviewRating(val code: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }

class Converters {
    @TypeConverter fun fromDeckSourceType(v: DeckSourceType): String = v.name
    @TypeConverter fun toDeckSourceType(v: String): DeckSourceType =
        runCatching { DeckSourceType.valueOf(v) }.getOrDefault(DeckSourceType.LOCAL)

    @TypeConverter fun fromCardStatus(v: CardStatus): String = v.name
    @TypeConverter fun toCardStatus(v: String): CardStatus =
        runCatching { CardStatus.valueOf(v) }.getOrDefault(CardStatus.NEW)

    @TypeConverter fun fromReviewRating(v: ReviewRating): String = v.name
    @TypeConverter fun toReviewRating(v: String): ReviewRating =
        runCatching { ReviewRating.valueOf(v) }.getOrDefault(ReviewRating.GOOD)
}
