package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.domain.StudyContentType
import com.rush.flashcards.domain.StudyQueues
import com.rush.flashcards.domain.StudyTypeFilter
import com.rush.flashcards.domain.toStudyContentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StudyTypeFilterTest {

    private val now = 1_000_000L

    private fun card(
        id: String,
        type: CardType = CardType.BASIC,
        deckId: String = "d1",
        status: CardStatus = CardStatus.NEW,
        dueAt: Long? = null,
        cram: CramDifficulty = CramDifficulty.NONE
    ) = CardEntity(
        id = id, deckId = deckId, front = "f$id", back = "b$id",
        cardType = type, status = status, dueAt = dueAt, cramDifficulty = cram
    )

    private val mixed = listOf(
        card("basic-new", CardType.BASIC),
        card("cloze-due", CardType.CLOZE, status = CardStatus.REVIEW, dueAt = now - 10, cram = CramDifficulty.EASY),
        card("mcq-new", CardType.MULTIPLE_CHOICE),
        card("mcq-due", CardType.MULTIPLE_CHOICE, status = CardStatus.REVIEW, dueAt = now - 5, cram = CramDifficulty.DIFFICULT),
        card("mcq-future", CardType.MULTIPLE_CHOICE, status = CardStatus.REVIEW, dueAt = now + 500, cram = CramDifficulty.DIFFICULT),
        card("basic-future", CardType.BASIC, status = CardStatus.REVIEW, dueAt = now + 900)
    )

    @Test
    fun cardTypesMapToExactlyOneContentType() {
        assertEquals(StudyContentType.FLASHCARDS, CardType.BASIC.toStudyContentType())
        assertEquals(StudyContentType.FLASHCARDS, CardType.CLOZE.toStudyContentType())
        assertEquals(StudyContentType.MCQ, CardType.MULTIPLE_CHOICE.toStudyContentType())
        // every CardType is covered (guards against a new enum value silently falling out of both lists)
        CardType.entries.forEach { assertTrue(it.toStudyContentType() in StudyContentType.entries) }
    }

    @Test
    fun availableTypes_reflectDeckContents() {
        assertEquals(emptyList<StudyContentType>(), StudyTypeFilter.availableTypes(emptyList()))
        assertEquals(
            listOf(StudyContentType.FLASHCARDS),
            StudyTypeFilter.availableTypes(listOf(card("a", CardType.BASIC), card("b", CardType.CLOZE)))
        )
        assertEquals(
            listOf(StudyContentType.MCQ),
            StudyTypeFilter.availableTypes(listOf(card("a", CardType.MULTIPLE_CHOICE)))
        )
        assertEquals(
            listOf(StudyContentType.FLASHCARDS, StudyContentType.MCQ),
            StudyTypeFilter.availableTypes(mixed)
        )
    }

    @Test
    fun filter_isStrict_andNullMeansNoFilter() {
        val flash = StudyTypeFilter.filter(mixed, StudyContentType.FLASHCARDS)
        val mcq = StudyTypeFilter.filter(mixed, StudyContentType.MCQ)
        assertEquals(setOf("basic-new", "cloze-due", "basic-future"), flash.map { it.id }.toSet())
        assertEquals(setOf("mcq-new", "mcq-due", "mcq-future"), mcq.map { it.id }.toSet())
        assertTrue(flash.map { it.id }.intersect(mcq.map { it.id }.toSet()).isEmpty())
        assertEquals(mixed.size, flash.size + mcq.size)
        assertSame(mixed, StudyTypeFilter.filter(mixed, null))
    }

    @Test
    fun recall_flashcards_onlyContainsDueAndNewFlashcards() {
        val q = StudyQueues.recall(mapOf("d1" to mixed), StudyContentType.FLASHCARDS, now, Random(1))
        assertEquals(setOf("basic-new", "cloze-due"), q.cards.map { it.id }.toSet())
        assertEquals("next due must come from flashcards only", now + 900, q.nextDueAtMs)
    }

    @Test
    fun recall_mcq_onlyContainsDueAndNewMcq() {
        val q = StudyQueues.recall(mapOf("d1" to mixed), StudyContentType.MCQ, now, Random(1))
        assertEquals(setOf("mcq-new", "mcq-due"), q.cards.map { it.id }.toSet())
        assertEquals("next due must come from MCQ only", now + 500, q.nextDueAtMs)
    }

    @Test
    fun recall_withoutFilter_keepsLegacyBehaviour() {
        val legacy = DeckOrganizer.buildCombinedMainDeckQueue(mapOf("d1" to mixed), now, Random(1))
        val q = StudyQueues.recall(mapOf("d1" to mixed), null, now, Random(1))
        assertEquals(legacy.map { it.id }, q.cards.map { it.id })
        assertEquals(now + 500, q.nextDueAtMs)
    }

    @Test
    fun recall_acrossSubdecks_filtersEverySubdeckAndHasNoDuplicates() {
        val sub1 = listOf(card("a1", CardType.BASIC, "s1"), card("m1", CardType.MULTIPLE_CHOICE, "s1"))
        val sub2 = listOf(card("a2", CardType.CLOZE, "s2"), card("m2", CardType.MULTIPLE_CHOICE, "s2"))
        val bySub = mapOf("s1" to sub1, "s2" to sub2)
        val flash = StudyQueues.recall(bySub, StudyContentType.FLASHCARDS, now, Random(3)).cards
        val mcq = StudyQueues.recall(bySub, StudyContentType.MCQ, now, Random(3)).cards
        assertEquals(setOf("a1", "a2"), flash.map { it.id }.toSet())
        assertEquals(setOf("m1", "m2"), mcq.map { it.id }.toSet())
        assertEquals(flash.size, flash.map { it.id }.toSet().size)
    }

    @Test
    fun cram_isStrictlyFiltered_andRespectsDifficultySelection() {
        val flash = StudyQueues.cram(mixed, StudyContentType.FLASHCARDS, emptySet(), Random(1))
        assertEquals(setOf("basic-new", "cloze-due", "basic-future"), flash.map { it.id }.toSet())

        val mcqDifficult = StudyQueues.cram(mixed, StudyContentType.MCQ, setOf(CramDifficulty.DIFFICULT), Random(1))
        assertEquals(setOf("mcq-due", "mcq-future"), mcqDifficult.map { it.id }.toSet())

        val flashDifficult = StudyQueues.cram(mixed, StudyContentType.FLASHCARDS, setOf(CramDifficulty.DIFFICULT), Random(1))
        assertTrue("no flashcard is DIFFICULT in this fixture", flashDifficult.isEmpty())

        val all = StudyQueues.cram(mixed, null, emptySet(), Random(1))
        assertEquals(mixed.size, all.size)
    }

    @Test
    fun cram_ignoresDuplicateIds() {
        val dup = mixed + mixed
        val q = StudyQueues.cram(dup, StudyContentType.MCQ, emptySet(), Random(1))
        assertEquals(3, q.size)
    }

    @Test
    fun options_countsMatchTheRealQueues_forEveryType() {
        val options = StudyTypeFilter.buildOptions(mixed, now)
        assertEquals(listOf(StudyContentType.FLASHCARDS, StudyContentType.MCQ), options.map { it.type })
        options.forEach { opt ->
            val recall = StudyQueues.recall(mapOf("d1" to mixed), opt.type, now, Random(1))
            assertEquals("recall queue size for ${opt.type}", recall.cards.size, opt.recallQueueSize)
            assertEquals(opt.recallQueueSize, opt.recallDueCards + opt.recallNewCards)
            val cram = StudyQueues.cram(mixed, opt.type, emptySet(), Random(1))
            assertEquals("cram queue size for ${opt.type}", cram.size, opt.cramQueueSize)
            assertEquals(StudyTypeFilter.filter(mixed, opt.type).size, opt.totalCards)
        }
        val flash = options.first { it.type == StudyContentType.FLASHCARDS }
        assertEquals(3, flash.totalCards); assertEquals(2, flash.recallQueueSize)
        assertEquals(1, flash.recallDueCards); assertEquals(1, flash.recallNewCards)
        val mcq = options.first { it.type == StudyContentType.MCQ }
        assertEquals(3, mcq.totalCards); assertEquals(2, mcq.recallQueueSize)
        assertEquals(1, mcq.recallDueCards); assertEquals(1, mcq.recallNewCards)
    }

    @Test
    fun options_cramCountFollowsTheChosenDifficultyFilter() {
        val diff = StudyTypeFilter.buildOptions(mixed, now, setOf(CramDifficulty.DIFFICULT))
        assertEquals(0, diff.first { it.type == StudyContentType.FLASHCARDS }.cramQueueSize)
        assertEquals(2, diff.first { it.type == StudyContentType.MCQ }.cramQueueSize)
    }

    @Test
    fun options_onlyListTypesThatExist_andDedupeCards() {
        val flashOnly = listOf(card("a"), card("a"), card("b", CardType.CLOZE))
        val options = StudyTypeFilter.buildOptions(flashOnly, now)
        assertEquals(1, options.size)
        assertEquals(StudyContentType.FLASHCARDS, options.single().type)
        assertEquals(2, options.single().totalCards)
        assertTrue(StudyTypeFilter.buildOptions(emptyList(), now).isEmpty())
    }

    @Test
    fun filtering_neverAltersCardDataOrFsrsState() {
        val original = card("x", CardType.MULTIPLE_CHOICE, status = CardStatus.REVIEW, dueAt = now - 1)
            .copy(difficulty = 6.25, stability = 12.5, intervalDays = 9.0, lapses = 3, isFavorite = true, reviewCount = 11)
        val filtered = StudyTypeFilter.filter(listOf(original), StudyContentType.MCQ).single()
        assertSame("same instance, nothing copied or modified", original, filtered)
        val queued = StudyQueues.recall(mapOf("d1" to listOf(original)), StudyContentType.MCQ, now).cards.single()
        assertEquals(original, queued)
    }

    @Test
    fun routeArgsAndCramFilterParsing() {
        assertEquals(StudyContentType.FLASHCARDS, StudyContentType.fromRouteArg("FLASHCARDS"))
        assertEquals(StudyContentType.MCQ, StudyContentType.fromRouteArg("MCQ"))
        assertNull(StudyContentType.fromRouteArg("ALL"))
        assertNull(StudyContentType.fromRouteArg(null))
        assertNull(StudyContentType.fromRouteArg("garbage"))

        assertTrue(StudyTypeFilter.parseCramFilter("ALL").isEmpty())
        assertTrue(StudyTypeFilter.parseCramFilter(null).isEmpty())
        assertEquals(
            setOf(CramDifficulty.EASY, CramDifficulty.DIFFICULT),
            StudyTypeFilter.parseCramFilter("EASY,DIFFICULT")
        )
        assertEquals(setOf(CramDifficulty.EASY), StudyTypeFilter.parseCramFilter("EASY,bogus"))
        assertFalse(StudyTypeFilter.parseCramFilter("MODERATE").isEmpty())
    }
}
