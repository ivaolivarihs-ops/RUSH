package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.CramEvaluation
import com.rush.flashcards.data.local.entity.CramQuestionStateEntity
import com.rush.flashcards.data.local.entity.CramSessionEntity
import com.rush.flashcards.data.local.entity.CramSessionStatus
import com.rush.flashcards.domain.CramSessionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CramSessionEngineTest {

    @Test
    fun `computeScoreSummary counts only manually evaluated questions and ignores unevaluated selections`() {
        val states = listOf(
            CramQuestionStateEntity(
                id = "q1",
                sessionId = "s1",
                cardId = "c1",
                orderIndex = 0,
                selectedChoiceLabel = "A",
                isRationaleRevealed = true,
                evaluation = CramEvaluation.RIGHT,
                evaluatedAt = 100L,
                updatedAt = 100L
            ),
            CramQuestionStateEntity(
                id = "q2",
                sessionId = "s1",
                cardId = "c2",
                orderIndex = 1,
                selectedChoiceLabel = "B",
                isRationaleRevealed = true,
                evaluation = CramEvaluation.WRONG,
                evaluatedAt = 200L,
                updatedAt = 200L
            ),
            CramQuestionStateEntity(
                id = "q3",
                sessionId = "s1",
                cardId = "c3",
                orderIndex = 2,
                selectedChoiceLabel = "C",
                isRationaleRevealed = true,
                evaluation = null,
                evaluatedAt = null,
                updatedAt = 300L
            )
        )

        val summary = CramSessionEngine.computeScoreSummary(totalQuestions = 5, states = states)
        assertEquals(5, summary.totalQuestions)
        assertEquals(2, summary.evaluatedCount)
        assertEquals(1, summary.correctCount)
        assertEquals(1, summary.wrongCount)
        assertEquals(3, summary.unevaluatedCount)
        assertEquals(50, summary.scoreOutOf100)
        assertEquals(50, summary.accuracyPercent)
    }

    @Test
    fun `changing evaluation between RIGHT and WRONG updates score without creating duplicates`() {
        val initialSession = CramSessionEntity(
            id = "s1",
            deckId = "d1",
            difficultyFilterKey = "ALL",
            totalQuestions = 2,
            status = CramSessionStatus.IN_PROGRESS
        )

        val (afterQ1Right, states1) = CramSessionEngine.applyManualEvaluation(
            session = initialSession,
            existingStates = emptyList(),
            cardId = "c1",
            orderIndex = 0,
            evaluation = CramEvaluation.RIGHT,
            nowMs = 1000L,
            idProvider = { "state_c1" }
        )
        assertEquals(1, states1.size)
        assertEquals(1, afterQ1Right.correctCount)
        assertEquals(0, afterQ1Right.wrongCount)
        assertEquals(100, afterQ1Right.scoreOutOf100)

        val (afterQ2Wrong, states2) = CramSessionEngine.applyManualEvaluation(
            session = afterQ1Right,
            existingStates = states1,
            cardId = "c2",
            orderIndex = 1,
            evaluation = CramEvaluation.WRONG,
            nowMs = 2000L,
            idProvider = { "state_c2" }
        )
        assertEquals(2, states2.size)
        assertEquals(1, afterQ2Wrong.correctCount)
        assertEquals(1, afterQ2Wrong.wrongCount)
        assertEquals(50, afterQ2Wrong.scoreOutOf100)

        // Flip c2 from WRONG -> RIGHT and verify count stays deduplicated at 2 evaluated records
        val (afterQ2Flipped, states3) = CramSessionEngine.applyManualEvaluation(
            session = afterQ2Wrong,
            existingStates = states2,
            cardId = "c2",
            orderIndex = 1,
            evaluation = CramEvaluation.RIGHT,
            nowMs = 3000L,
            idProvider = { "should_not_create_duplicate" }
        )
        assertEquals(2, states3.size)
        assertEquals(2, afterQ2Flipped.evaluatedCount)
        assertEquals(2, afterQ2Flipped.correctCount)
        assertEquals(0, afterQ2Flipped.wrongCount)
        assertEquals(100, afterQ2Flipped.scoreOutOf100)
        assertEquals(100, afterQ2Flipped.accuracyPercent)
    }

    @Test
    fun `finalizeSession computes rounded percentage like 78 out of 100 and marks COMPLETED`() {
        val states = (1..9).map { idx ->
            CramQuestionStateEntity(
                id = "st_$idx",
                sessionId = "s_pct",
                cardId = "c_$idx",
                orderIndex = idx - 1,
                isRationaleRevealed = true,
                evaluation = if (idx <= 7) CramEvaluation.RIGHT else CramEvaluation.WRONG,
                evaluatedAt = 100L + idx,
                updatedAt = 100L + idx
            )
        }
        val session = CramSessionEntity(
            id = "s_pct",
            deckId = "d1",
            difficultyFilterKey = "ALL",
            totalQuestions = 9,
            status = CramSessionStatus.IN_PROGRESS
        )

        val finalized = CramSessionEngine.finalizeSession(session, states, nowMs = 9999L)
        assertEquals(CramSessionStatus.COMPLETED, finalized.status)
        assertEquals(7, finalized.correctCount)
        assertEquals(2, finalized.wrongCount)
        assertEquals(78, finalized.scoreOutOf100)
        assertEquals(78, finalized.accuracyPercent)
        assertEquals(9999L, finalized.completedAt)
    }

    @Test
    fun `queue ordering, remaining shuffle, and canonical difficulty filters round-trip cleanly`() {
        val key = CramSessionEngine.canonicalDifficultyFilterKey(
            setOf(CramDifficulty.MODERATE, CramDifficulty.DIFFICULT, CramDifficulty.NONE)
        )
        assertEquals("DIFFICULT,MODERATE", key)
        assertEquals(
            setOf(CramDifficulty.DIFFICULT, CramDifficulty.MODERATE),
            CramSessionEngine.parseDifficultyFilterArg(key)
        )
        assertEquals("ALL", CramSessionEngine.canonicalDifficultyFilterKey(emptySet()))
        assertTrue(CramSessionEngine.parseDifficultyFilterArg("ALL").isEmpty())

        val cards = listOf("c1", "c2", "c3", "c4").map { id ->
            CardEntity(id = id, deckId = "d1", front = "Q $id", back = "A $id", cardType = CardType.MULTIPLE_CHOICE)
        }
        val encoded = CramSessionEngine.encodeCardIdsOrder(listOf("c3", "c1", "c4", "c2"))
        val decoded = CramSessionEngine.decodeCardIdsOrder(encoded)
        val restored = CramSessionEngine.resolveOrderedQueueCards(decoded, cards)
        assertEquals(listOf("c3", "c1", "c4", "c2"), restored.map { it.id })

        val reordered = CramSessionEngine.reorderRemainingCardIds(
            currentOrder = decoded,
            fromIndex = 2,
            shuffledRemainingIds = listOf("c2", "c4")
        )
        assertEquals(listOf("c3", "c1", "c2", "c4"), reordered)
        assertNull(statesFindDuplicateCheck())
    }

    private fun statesFindDuplicateCheck(): String? {
        val duplicateRows = listOf(
            CramQuestionStateEntity(
                id = "old",
                sessionId = "s",
                cardId = "c1",
                orderIndex = 0,
                evaluation = CramEvaluation.WRONG,
                updatedAt = 100L
            ),
            CramQuestionStateEntity(
                id = "new",
                sessionId = "s",
                cardId = "c1",
                orderIndex = 0,
                evaluation = CramEvaluation.RIGHT,
                updatedAt = 200L
            )
        )
        val summary = CramSessionEngine.computeScoreSummary(totalQuestions = 1, states = duplicateRows)
        assertEquals(1, summary.evaluatedCount)
        assertEquals(1, summary.correctCount)
        assertEquals(0, summary.wrongCount)
        return null
    }
}
