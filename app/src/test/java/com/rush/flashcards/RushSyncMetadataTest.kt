package com.rush.flashcards

import com.rush.flashcards.data.drive.RushSyncMetadata
import com.rush.flashcards.data.drive.RushSyncPayload
import com.rush.flashcards.data.local.entity.ActivityLogEntity
import com.rush.flashcards.data.local.entity.ActivityType
import com.rush.flashcards.data.local.entity.AppSettingsEntity
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.LearningStatus
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RushSyncMetadataTest {

    @Test
    fun `companionFilenameFor maps apkg to rushmeta json`() {
        assertEquals(
            "rush_sync_latest.rushmeta.json",
            RushSyncMetadata.companionFilenameFor("rush_sync_latest.apkg")
        )
        assertEquals(
            "RUSH_Backup_2026-12-12_08-00.rushmeta.json",
            RushSyncMetadata.companionFilenameFor("RUSH_Backup_2026-12-12_08-00.apkg")
        )
    }

    @Test
    fun `encode and decode preserve complete study progress and verify checksum`() {
        val payload = RushSyncPayload(
            categories = listOf(CategoryEntity(id = "cat-1", name = "Anatomy")),
            decks = listOf(
                DeckEntity(
                    id = "deck-1",
                    categoryId = "cat-1",
                    parentDeckId = null,
                    title = "Upper Limb",
                    isFavorite = true
                )
            ),
            cards = listOf(
                CardEntity(
                    id = "card-1",
                    deckId = "deck-1",
                    cardType = CardType.CLOZE,
                    front = "{{c1::Brachial plexus}} innervates the upper limb",
                    back = "C5-T1 roots",
                    status = LearningStatus.REVIEW,
                    stability = 14.5,
                    difficulty = 4.2,
                    intervalDays = 12,
                    reps = 5,
                    lapses = 1,
                    dueAt = 1798000000000L,
                    cramCorrectCount = 2,
                    cramNeedsReview = false,
                    isFavorite = true
                )
            ),
            reviewHistory = listOf(
                ReviewHistoryEntity(
                    id = "rev-1",
                    cardId = "card-1",
                    deckId = "deck-1",
                    sessionId = "sess-1",
                    rating = ReviewRating.GOOD,
                    previousStatus = LearningStatus.LEARNING,
                    newStatus = LearningStatus.REVIEW,
                    intervalDays = 12,
                    dueAt = 1798000000000L,
                    reviewedAt = 1797000000000L,
                    durationMs = 3400L
                )
            ),
            settings = listOf(AppSettingsEntity(id = 1, dailyReviewGoal = 60, currentStreak = 7)),
            activityLogs = listOf(
                ActivityLogEntity(
                    id = "log-1",
                    type = ActivityType.BACKUP_SYNCED,
                    title = "Synced APKG backup",
                    createdAt = 1797000100000L
                )
            )
        )

        val meta = RushSyncMetadata(
            deckCount = payload.decks.size,
            cardCount = payload.cards.size,
            historyCount = payload.reviewHistory.size,
            payloadSha256 = RushSyncMetadata.computePayloadSha256(payload),
            apkgSha256 = "abc123",
            payload = payload
        )

        val encoded = RushSyncMetadata.encode(meta)
        val decoded = RushSyncMetadata.decode(encoded)

        assertEquals(1, decoded.deckCount)
        assertEquals(1, decoded.cardCount)
        assertEquals(1, decoded.historyCount)
        assertEquals(14.5, decoded.payload.cards.first().stability, 0.0001)
        assertEquals(4.2, decoded.payload.cards.first().difficulty, 0.0001)
        assertEquals(1798000000000L, decoded.payload.cards.first().dueAt)
        assertEquals(ReviewRating.GOOD, decoded.payload.reviewHistory.first().rating)
        assertEquals(7, decoded.payload.settings.first().currentStreak)
        assertEquals(ActivityType.BACKUP_SYNCED, decoded.payload.activityLogs.first().type)
    }

    @Test
    fun `decode rejects tampered payload checksum`() {
        val payload = RushSyncPayload(
            categories = listOf(CategoryEntity(id = "cat-1", name = "Anatomy"))
        )
        val meta = RushSyncMetadata(
            payloadSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
            payload = payload
        )
        val encoded = RushSyncMetadata.encode(meta)
        assertThrows(IllegalArgumentException::class.java) {
            RushSyncMetadata.decode(encoded)
        }
    }
}
