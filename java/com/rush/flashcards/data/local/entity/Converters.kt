package com.rush.flashcards.data.local.entity

import androidx.room.TypeConverter

enum class DeckSourceType { LOCAL, QUIZLET, BACKUP }
enum class CardStatus { NEW, LEARNING, REVIEW, RELEARNING }
enum class ReviewRating(val code: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }
enum class CramDifficulty { NONE, EASY, MODERATE, DIFFICULT }
enum class StudyMode { RECALL, CRAM }

enum class CardType(val label: String) {
    BASIC("Basic"),
    CLOZE("Cloze Deletion"),
    MULTIPLE_CHOICE("Multiple Choice")
}

enum class StudyCardFilter(val label: String) {
    FLASHCARDS("Flashcards"),
    MCQ("MCQ")
}

enum class DiagnosticAssessmentStatus {
    IN_PROGRESS,
    COMPLETED,
    ABANDONED
}

enum class DiagnosticClassification(val label: String) {
    DIFFICULT("Difficult"),
    MODERATE("Moderate"),
    NEVER_TAKEN("Never Taken")
}

enum class CramSessionStatus {
    IN_PROGRESS,
    COMPLETED,
    ABANDONED
}

enum class CramEvaluation(val label: String) {
    RIGHT("Right"),
    WRONG("Wrong")
}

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

    @TypeConverter fun fromCramDifficulty(v: CramDifficulty): String = v.name
    @TypeConverter fun toCramDifficulty(v: String): CramDifficulty =
        runCatching { CramDifficulty.valueOf(v) }.getOrDefault(CramDifficulty.NONE)

    @TypeConverter fun fromCardType(v: CardType): String = v.name
    @TypeConverter fun toCardType(v: String): CardType =
        runCatching { CardType.valueOf(v) }.getOrDefault(CardType.BASIC)

    @TypeConverter
    fun fromActivityType(value: ActivityType): String = value.name

    @TypeConverter
    fun toActivityType(value: String): ActivityType =
        runCatching { ActivityType.valueOf(value) }.getOrDefault(ActivityType.CARD_ADDED)

    @TypeConverter
    fun fromDiagnosticAssessmentStatus(v: DiagnosticAssessmentStatus): String = v.name

    @TypeConverter
    fun toDiagnosticAssessmentStatus(v: String): DiagnosticAssessmentStatus =
        runCatching { DiagnosticAssessmentStatus.valueOf(v) }.getOrDefault(DiagnosticAssessmentStatus.IN_PROGRESS)

    @TypeConverter
    fun fromDiagnosticClassification(v: DiagnosticClassification): String = v.name

    @TypeConverter
    fun toDiagnosticClassification(v: String): DiagnosticClassification =
        runCatching { DiagnosticClassification.valueOf(v) }.getOrDefault(DiagnosticClassification.MODERATE)

    @TypeConverter
    fun fromCramSessionStatus(v: CramSessionStatus): String = v.name

    @TypeConverter
    fun toCramSessionStatus(v: String): CramSessionStatus =
        runCatching { CramSessionStatus.valueOf(v) }.getOrDefault(CramSessionStatus.IN_PROGRESS)

    @TypeConverter
    fun fromCramEvaluation(v: CramEvaluation?): String? = v?.name

    @TypeConverter
    fun toCramEvaluation(v: String?): CramEvaluation? =
        v?.let { raw -> runCatching { CramEvaluation.valueOf(raw) }.getOrNull() }
}
