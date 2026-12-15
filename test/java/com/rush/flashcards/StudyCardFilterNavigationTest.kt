package com.rush.flashcards

import com.rush.flashcards.data.local.dao.DeckCardAggregate
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.StudyCardFilter
import com.rush.flashcards.domain.CardTypeDetector
import com.rush.flashcards.domain.ClozeParser
import com.rush.flashcards.domain.DeckModeStats
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.navigation.RushRoutes
import com.rush.flashcards.ui.screens.resolveReviewerMcqMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StudyCardFilterNavigationTest {

    private fun extractCardTypeArg(route: String): String? {
        if (!route.contains("cardType=")) return null
        return route.substringAfter("cardType=").substringBefore("&")
    }

    private fun buildRecursiveFixture(nowMs: Long): Triple<List<DeckEntity>, List<CardEntity>, Map<String, List<CardEntity>>> {
        val mainDeck = DeckEntity(id = "main", title = "Medicine", isMainDeck = true)
        val cardioSub = DeckEntity(id = "sub_cardio", title = "Cardiology", parentDeckId = "main")
        val renalSub = DeckEntity(id = "sub_renal", title = "Renal", parentDeckId = "sub_cardio")
        val decks = listOf(mainDeck, cardioSub, renalSub)

        val basicDue = CardEntity(
            id = "basic_due",
            deckId = "main",
            front = "Normal resting heart rate?",
            back = "60-100 bpm",
            cardType = CardType.BASIC,
            status = CardStatus.REVIEW,
            dueAt = nowMs - 5_000L,
            cramDifficulty = CramDifficulty.EASY
        )
        val clozeNew = CardEntity(
            id = "cloze_new",
            deckId = "sub_cardio",
            front = "{{c1::SA node}} is the primary pacemaker and {{c2::AV node}} delays conduction.",
            back = "Cardiac conduction",
            cardType = CardType.CLOZE,
            status = CardStatus.NEW,
            dueAt = null,
            cramDifficulty = CramDifficulty.DIFFICULT
        )
        val mcqDue = CardEntity(
            id = "mcq_due",
            deckId = "sub_cardio",
            front = "First-line therapy for STEMI?\nA. Immediate reperfusion\nB. Observation\nC. Oral iron",
            back = "A",
            cardType = CardType.MULTIPLE_CHOICE,
            status = CardStatus.REVIEW,
            dueAt = nowMs - 2_000L,
            cramDifficulty = CramDifficulty.MODERATE
        )
        val legacyMcqNew = CardEntity(
            id = "legacy_mcq_new",
            deckId = "sub_renal",
            front = "Primary hormone regulating water reabsorption?\nA. ADH\nB. Insulin\nC. Glucagon",
            back = "A",
            cardType = CardType.BASIC,
            status = CardStatus.NEW,
            dueAt = null,
            cramDifficulty = CramDifficulty.DIFFICULT
        )
        val basicFuture = CardEntity(
            id = "basic_future",
            deckId = "sub_renal",
            front = "GFR normal range?",
            back = "90-120 mL/min",
            cardType = CardType.BASIC,
            status = CardStatus.REVIEW,
            dueAt = nowMs + 15_000L,
            cramDifficulty = CramDifficulty.MODERATE
        )
        val mcqFuture = CardEntity(
            id = "mcq_future",
            deckId = "sub_renal",
            front = "Loop diuretic site of action?\nA. Thick ascending limb\nB. PCT\nC. Collecting duct",
            back = "A",
            cardType = CardType.MULTIPLE_CHOICE,
            status = CardStatus.REVIEW,
            dueAt = nowMs + 90_000L,
            cramDifficulty = CramDifficulty.EASY
        )

        val allCards = listOf(basicDue, clozeNew, mcqDue, legacyMcqNew, basicFuture, mcqFuture)
        val cardsByDeck = allCards.groupBy { it.deckId }
        return Triple(decks, allCards, cardsByDeck)
    }

    @Test
    fun `route encoding omits cardType for All and encodes FLASHCARDS and MCQ for all review routes`() {
        assertEquals("review/d1", RushRoutes.reviewer("d1", null))
        assertEquals("review/d1?cardType=FLASHCARDS", RushRoutes.reviewer("d1", StudyCardFilter.FLASHCARDS))
        assertEquals("review/d1?cardType=MCQ", RushRoutes.reviewer("d1", StudyCardFilter.MCQ))

        assertEquals("review_main/m1", RushRoutes.reviewMainDeck("m1", null))
        assertEquals("review_main/m1?cardType=FLASHCARDS", RushRoutes.reviewMainDeck("m1", StudyCardFilter.FLASHCARDS))
        assertEquals("review_main/m1?cardType=MCQ", RushRoutes.reviewMainDeck("m1", StudyCardFilter.MCQ))

        assertEquals("review_cram/m1/ALL", RushRoutes.reviewCram("m1", "ALL", null))
        assertEquals(
            "review_cram/m1/DIFFICULT,MODERATE?cardType=FLASHCARDS",
            RushRoutes.reviewCram("m1", "DIFFICULT,MODERATE", StudyCardFilter.FLASHCARDS)
        )
        assertEquals(
            "review_cram/m1/ALL?cardType=MCQ",
            RushRoutes.reviewCram("m1", "ALL", StudyCardFilter.MCQ)
        )

        assertNull(parseStudyCardFilter(extractCardTypeArg(RushRoutes.reviewMainDeck("m1", null))))
        assertEquals(
            StudyCardFilter.FLASHCARDS,
            parseStudyCardFilter(extractCardTypeArg(RushRoutes.reviewMainDeck("m1", StudyCardFilter.FLASHCARDS)))
        )
        assertEquals(
            StudyCardFilter.MCQ,
            parseStudyCardFilter(extractCardTypeArg(RushRoutes.reviewCram("m1", "ALL", StudyCardFilter.MCQ)))
        )
        assertNull(parseStudyCardFilter(extractCardTypeArg("review/d1?cardType=UNKNOWN")))
    }

    @Test
    fun `production parseStudyCardFilter normalizes case whitespace and invalid inputs`() {
        assertNull(parseStudyCardFilter(null))
        assertNull(parseStudyCardFilter(""))
        assertNull(parseStudyCardFilter("   \t  "))

        assertEquals(StudyCardFilter.FLASHCARDS, parseStudyCardFilter("FLASHCARDS"))
        assertEquals(StudyCardFilter.FLASHCARDS, parseStudyCardFilter("flashcards"))
        assertEquals(StudyCardFilter.FLASHCARDS, parseStudyCardFilter("  Flashcards  "))

        assertEquals(StudyCardFilter.MCQ, parseStudyCardFilter("MCQ"))
        assertEquals(StudyCardFilter.MCQ, parseStudyCardFilter("mcq"))
        assertEquals(StudyCardFilter.MCQ, parseStudyCardFilter("  mCq\n"))

        assertNull(parseStudyCardFilter("ALL"))
        assertNull(parseStudyCardFilter("BASIC"))
        assertNull(parseStudyCardFilter("CLOZE"))
        assertNull(parseStudyCardFilter("UNKNOWN"))
    }

    @Test
    fun `split counts compute accurate totals due new and cram buckets across recursive subdecks`() {
        val now = 1_000_000L
        val (decks, allCards, _) = buildRecursiveFixture(now)

        val stats = DeckOrganizer.computeDeckModeStats("main", decks, allCards, nowMs = now)

        assertEquals(6, stats.totalCardsFor(null))
        assertEquals(3, stats.flashcardCount)
        assertEquals(3, stats.totalCardsFor(StudyCardFilter.FLASHCARDS))
        assertEquals(3, stats.mcqCount)
        assertEquals(3, stats.totalCardsFor(StudyCardFilter.MCQ))

        // Due & New splits
        assertEquals(2, stats.dueCardsFor(null))
        assertEquals(1, stats.dueCardsFor(StudyCardFilter.FLASHCARDS))
        assertEquals(1, stats.dueCardsFor(StudyCardFilter.MCQ))

        assertEquals(2, stats.newCardsFor(null))
        assertEquals(1, stats.newCardsFor(StudyCardFilter.FLASHCARDS))
        assertEquals(1, stats.newCardsFor(StudyCardFilter.MCQ))

        // Difficulty splits
        assertEquals(1, stats.easyCountFor(StudyCardFilter.FLASHCARDS))
        assertEquals(1, stats.moderateCountFor(StudyCardFilter.FLASHCARDS))
        assertEquals(1, stats.difficultCountFor(StudyCardFilter.FLASHCARDS))

        assertEquals(1, stats.easyCountFor(StudyCardFilter.MCQ))
        assertEquals(1, stats.moderateCountFor(StudyCardFilter.MCQ))
        assertEquals(1, stats.difficultCountFor(StudyCardFilter.MCQ))
    }

    @Test
    fun `computeDeckModeStatsFromAggregates reclassifies legacy MCQs while preserving manual BASIC overrides and overall totals`() {
        val now = 2_000_000L
        val main = DeckEntity(id = "main", title = "Medicine", isMainDeck = true)
        val sub1 = DeckEntity(id = "sub1", title = "Cardiology", parentDeckId = "main")
        val sub2 = DeckEntity(id = "sub2", title = "Renal", parentDeckId = "sub1")
        val unrelated = DeckEntity(id = "other", title = "Other")
        val decks = listOf(main, sub1, sub2, unrelated)

        // SQL aggregates group strictly by stored cardType column before legacy BASIC inspection:
        // - main: 1 true BASIC (due, EASY) + 1 legacy BASIC MCQ (due, MODERATE) -> flashcardCount = 2, mcqCount = 0
        // - sub1: 1 explicit MULTIPLE_CHOICE (due, EASY) + 1 legacy BASIC MCQ (NEW, DIFFICULT) + 1 manual BASIC override (NEW, EASY) -> flashcardCount = 2, mcqCount = 1
        // - sub2: 1 legacy BASIC MCQ (scheduled future, EASY) -> flashcardCount = 1, mcqCount = 0
        val aggregates = listOf(
            DeckCardAggregate(
                deckId = "main",
                totalCount = 2,
                knownCount = 2,
                difficultCount = 0,
                newCount = 0,
                dueCount = 2,
                cramEasyCount = 1,
                cramModerateCount = 1,
                cramDifficultCount = 0,
                flashcardCount = 2,
                flashcardNewCount = 0,
                flashcardDueCount = 2,
                flashcardCramEasyCount = 1,
                flashcardCramModerateCount = 1,
                flashcardCramDifficultCount = 0,
                mcqCount = 0
            ),
            DeckCardAggregate(
                deckId = "sub1",
                totalCount = 3,
                knownCount = 1,
                difficultCount = 1,
                newCount = 2,
                dueCount = 1,
                cramEasyCount = 2,
                cramModerateCount = 0,
                cramDifficultCount = 1,
                flashcardCount = 2,
                flashcardNewCount = 2,
                flashcardDueCount = 0,
                flashcardCramEasyCount = 1,
                flashcardCramModerateCount = 0,
                flashcardCramDifficultCount = 1,
                mcqCount = 1,
                mcqNewCount = 0,
                mcqDueCount = 1,
                mcqCramEasyCount = 1,
                mcqCramModerateCount = 0,
                mcqCramDifficultCount = 0
            ),
            DeckCardAggregate(
                deckId = "sub2",
                totalCount = 1,
                knownCount = 1,
                difficultCount = 0,
                newCount = 0,
                dueCount = 0,
                cramEasyCount = 1,
                cramModerateCount = 0,
                cramDifficultCount = 0,
                flashcardCount = 1,
                flashcardNewCount = 0,
                flashcardDueCount = 0,
                flashcardCramEasyCount = 1,
                flashcardCramModerateCount = 0,
                flashcardCramDifficultCount = 0,
                mcqCount = 0
            )
        )

        val legacyMcqDue = CardEntity(
            id = "legacy_due",
            deckId = "main",
            front = "Drug of choice for anaphylaxis?\nA. Epinephrine\nB. Loratadine\nC. Albuterol",
            back = "A",
            cardType = CardType.BASIC,
            status = CardStatus.REVIEW,
            dueAt = now - 5_000L,
            cramDifficulty = CramDifficulty.MODERATE
        )
        val legacyMcqNew = CardEntity(
            id = "legacy_new",
            deckId = "sub1",
            front = "Most common cause of community-acquired pneumonia?\nA. Streptococcus pneumoniae\nB. Klebsiella\nC. Legionella",
            back = "A",
            cardType = CardType.BASIC,
            status = CardStatus.NEW,
            dueAt = null,
            cramDifficulty = CramDifficulty.DIFFICULT
        )
        val legacyMcqFuture = CardEntity(
            id = "legacy_future",
            deckId = "sub2",
            front = "Site of action of thiazide diuretics?\nA. Distal convoluted tubule\nB. Loop of Henle\nC. Proximal tubule",
            back = "A",
            cardType = CardType.BASIC,
            status = CardStatus.REVIEW,
            dueAt = now + 60_000L,
            cramDifficulty = CramDifficulty.EASY
        )

        val manualOverrideFront = "List the diagnostic triad components:\nA. Fever\nB. Rash\nC. Arthralgia"
        val manualDetection = CardTypeDetector.detect(
            front = manualOverrideFront,
            back = "All three components",
            explicitCardType = CardType.BASIC,
            manualOverride = true
        )
        val manualBasicOverride = CardEntity(
            id = "manual_basic",
            deckId = "sub1",
            front = manualOverrideFront,
            back = "All three components",
            cardType = CardType.BASIC,
            typeMetadataJson = manualDetection.metadataJson,
            status = CardStatus.NEW,
            dueAt = null,
            cramDifficulty = CramDifficulty.EASY
        )
        assertEquals(CardType.BASIC, CardTypeDetector.resolveEffectiveCardType(manualBasicOverride))

        // Out-of-scope, soft-deleted, and duplicate candidates should not affect main deck stats
        val deletedLegacy = legacyMcqDue.copy(id = "deleted_legacy", deletedAt = now - 100L)
        val unrelatedLegacy = legacyMcqDue.copy(id = "unrelated_legacy", deckId = "other")

        val stats = DeckOrganizer.computeDeckModeStatsFromAggregates(
            rootDeckId = "main",
            allDecks = decks,
            aggregates = aggregates,
            legacyBasicCards = listOf(
                legacyMcqDue,
                legacyMcqDue,
                legacyMcqNew,
                legacyMcqFuture,
                manualBasicOverride,
                deletedLegacy,
                unrelatedLegacy
            ),
            nowMs = now
        )

        // Overall deck totals remain strictly unchanged after legacy MCQ reclassification
        assertEquals(6, stats.totalCards)
        assertEquals(3, stats.dueCards)
        assertEquals(2, stats.newCards)
        assertEquals(4, stats.easyCount)
        assertEquals(1, stats.moderateCount)
        assertEquals(1, stats.difficultCount)

        // Flashcards retain true BASIC + manual BASIC override (2 total: 1 due EASY, 1 new EASY)
        assertEquals(2, stats.flashcardCount)
        assertEquals(1, stats.flashcardDueCards)
        assertEquals(1, stats.flashcardNewCards)
        assertEquals(2, stats.flashcardEasyCount)
        assertEquals(0, stats.flashcardModerateCount)
        assertEquals(0, stats.flashcardDifficultCount)

        // MCQs include the 1 explicit MCQ + 3 auto-detected legacy BASIC MCQs (4 total: 2 due, 1 new, 1 scheduled)
        assertEquals(4, stats.mcqCount)
        assertEquals(2, stats.mcqDueCards)
        assertEquals(1, stats.mcqNewCards)
        assertEquals(2, stats.mcqEasyCount)
        assertEquals(1, stats.mcqModerateCount)
        assertEquals(1, stats.mcqDifficultCount)

        // Partition invariant across split buckets
        assertEquals(stats.totalCards, stats.flashcardCount + stats.mcqCount)
        assertEquals(stats.dueCards, stats.flashcardDueCards + stats.mcqDueCards)
        assertEquals(stats.newCards, stats.flashcardNewCards + stats.mcqNewCards)
    }

    @Test
    fun `resolveEffectiveStudyCardFilter preserves explicit format selection and resolves defaults`() {
        val mcqOnlyStats = DeckModeStats(
            totalCards = 4,
            flashcardCount = 0,
            mcqCount = 4
        )
        assertFalse(mcqOnlyStats.hasFlashcards)
        assertTrue(mcqOnlyStats.hasMcq)
        assertEquals(
            StudyCardFilter.MCQ,
            DeckOrganizer.resolveEffectiveStudyCardFilter(null, mcqOnlyStats)
        )
        assertEquals(
            StudyCardFilter.FLASHCARDS,
            DeckOrganizer.resolveEffectiveStudyCardFilter(StudyCardFilter.FLASHCARDS, mcqOnlyStats)
        )
        assertEquals(
            StudyCardFilter.MCQ,
            DeckOrganizer.resolveEffectiveStudyCardFilter(StudyCardFilter.MCQ, mcqOnlyStats)
        )

        val flashcardsOnlyStats = DeckModeStats(
            totalCards = 5,
            flashcardCount = 5,
            mcqCount = 0
        )
        assertTrue(flashcardsOnlyStats.hasFlashcards)
        assertFalse(flashcardsOnlyStats.hasMcq)
        assertEquals(
            StudyCardFilter.FLASHCARDS,
            DeckOrganizer.resolveEffectiveStudyCardFilter(null, flashcardsOnlyStats)
        )
        assertEquals(
            StudyCardFilter.FLASHCARDS,
            DeckOrganizer.resolveEffectiveStudyCardFilter(StudyCardFilter.FLASHCARDS, flashcardsOnlyStats)
        )
        assertEquals(
            StudyCardFilter.MCQ,
            DeckOrganizer.resolveEffectiveStudyCardFilter(StudyCardFilter.MCQ, flashcardsOnlyStats)
        )

        val emptyStats = DeckModeStats()
        assertEquals(
            StudyCardFilter.FLASHCARDS,
            DeckOrganizer.resolveEffectiveStudyCardFilter(null, emptyStats)
        )
        assertEquals(
            StudyCardFilter.FLASHCARDS,
            DeckOrganizer.resolveEffectiveStudyCardFilter(StudyCardFilter.FLASHCARDS, emptyStats)
        )
        assertEquals(
            StudyCardFilter.MCQ,
            DeckOrganizer.resolveEffectiveStudyCardFilter(StudyCardFilter.MCQ, emptyStats)
        )

        val mixedStats = DeckModeStats(
            totalCards = 7,
            flashcardCount = 4,
            mcqCount = 3
        )
        assertEquals(
            StudyCardFilter.FLASHCARDS,
            DeckOrganizer.resolveEffectiveStudyCardFilter(null, mixedStats)
        )
        assertEquals(
            StudyCardFilter.FLASHCARDS,
            DeckOrganizer.resolveEffectiveStudyCardFilter(StudyCardFilter.FLASHCARDS, mixedStats)
        )
        assertEquals(
            StudyCardFilter.MCQ,
            DeckOrganizer.resolveEffectiveStudyCardFilter(StudyCardFilter.MCQ, mixedStats)
        )
    }

    @Test
    fun `reviewer MCQ classification honors legacy auto-detection and blocks manual BASIC or CLOZE overrides`() {
        val mcqPrompt = "Most specific autoantibody for SLE?\nA. Anti-dsDNA\nB. Anti-CCP\nC. Anti-mitochondrial"

        // 1. Explicit MULTIPLE_CHOICE card resolves MCQ metadata
        val explicitDetected = CardTypeDetector.detect(
            front = mcqPrompt,
            back = "A",
            explicitCardType = CardType.MULTIPLE_CHOICE,
            manualOverride = true
        )
        val explicitMcqCard = CardEntity(
            id = "explicit_mcq",
            deckId = "d1",
            front = mcqPrompt,
            back = "A",
            cardType = CardType.MULTIPLE_CHOICE,
            typeMetadataJson = explicitDetected.metadataJson
        )
        assertEquals(CardType.MULTIPLE_CHOICE, CardTypeDetector.resolveEffectiveCardType(explicitMcqCard))
        val resolvedExplicitMeta = resolveReviewerMcqMetadata(explicitMcqCard)
        assertEquals(3, resolvedExplicitMeta?.choices?.size)
        assertEquals("A", resolvedExplicitMeta?.correctAnswer)

        // 2. Legacy BASIC card without manualOverride auto-detects as MULTIPLE_CHOICE
        val legacyMcqCard = CardEntity(
            id = "legacy_mcq",
            deckId = "d1",
            front = mcqPrompt,
            back = "A",
            cardType = CardType.BASIC,
            typeMetadataJson = null
        )
        assertEquals(CardType.MULTIPLE_CHOICE, CardTypeDetector.resolveEffectiveCardType(legacyMcqCard))
        val resolvedLegacyMeta = resolveReviewerMcqMetadata(legacyMcqCard)
        assertEquals(3, resolvedLegacyMeta?.choices?.size)

        // 3. Manually overridden BASIC card (even with residual McqMetadata and A/B/C text) MUST NOT render as MCQ
        val overriddenBasicCard = CardTypeDetector.classifyManually(explicitMcqCard, CardType.BASIC)
        assertEquals(CardType.BASIC, overriddenBasicCard.cardType)
        assertEquals(CardType.BASIC, CardTypeDetector.resolveEffectiveCardType(overriddenBasicCard))
        assertNull(resolveReviewerMcqMetadata(overriddenBasicCard))

        // 4. Manually overridden CLOZE card MUST NOT render as MCQ
        val clozeWithOptionsFront = "{{c1::Anti-dsDNA}} is specific for SLE:\nA. True\nB. False\nC. Unknown"
        val clozeCardBase = CardEntity(
            id = "manual_cloze",
            deckId = "d1",
            front = clozeWithOptionsFront,
            back = "Anti-dsDNA",
            cardType = CardType.CLOZE
        )
        val overriddenClozeCard = CardTypeDetector.classifyManually(clozeCardBase, CardType.CLOZE)
        assertEquals(CardType.CLOZE, overriddenClozeCard.cardType)
        assertEquals(CardType.CLOZE, CardTypeDetector.resolveEffectiveCardType(overriddenClozeCard))
        assertNull(resolveReviewerMcqMetadata(overriddenClozeCard))
    }

    @Test
    fun `recall filtering isolates All Flashcards and MCQ across single and recursive subdeck queues`() {
        val now = 1_000_000L
        val (decks, _, cardsByDeck) = buildRecursiveFixture(now)

        val allQueue = DeckOrganizer.buildCombinedRecursiveQueue(
            rootDeckId = "main",
            allDecks = decks,
            cardsByDeck = cardsByDeck,
            nowMs = now,
            random = Random(7),
            cardFilter = null
        )
        assertEquals(setOf("basic_due", "cloze_new", "mcq_due", "legacy_mcq_new"), allQueue.map { it.id }.toSet())

        val flashcardQueue = DeckOrganizer.buildCombinedRecursiveQueue(
            rootDeckId = "main",
            allDecks = decks,
            cardsByDeck = cardsByDeck,
            nowMs = now,
            random = Random(7),
            cardFilter = StudyCardFilter.FLASHCARDS
        )
        assertEquals(setOf("basic_due", "cloze_new"), flashcardQueue.map { it.id }.toSet())

        // Verify reviewer prompt expansion only contains Flashcards (1 basic + 2 cloze deletions = 3 prompts)
        val flashcardPrompts = ClozeParser.expandCardsForStudy(flashcardQueue)
        assertEquals(3, flashcardPrompts.size)
        assertTrue(flashcardPrompts.all { it.card.id in setOf("basic_due", "cloze_new") })

        val mcqQueue = DeckOrganizer.buildCombinedRecursiveQueue(
            rootDeckId = "main",
            allDecks = decks,
            cardsByDeck = cardsByDeck,
            nowMs = now,
            random = Random(7),
            cardFilter = StudyCardFilter.MCQ
        )
        assertEquals(setOf("mcq_due", "legacy_mcq_new"), mcqQueue.map { it.id }.toSet())

        val mcqPrompts = ClozeParser.expandCardsForStudy(mcqQueue)
        assertEquals(2, mcqPrompts.size)
        assertTrue(mcqPrompts.all { it.card.id in setOf("mcq_due", "legacy_mcq_new") })

        // Single-deck buildStudyQueue also honors cardFilter
        val cardioOnlyMcq = DeckOrganizer.buildStudyQueue(
            cards = cardsByDeck["sub_cardio"].orEmpty(),
            nowMs = now,
            cardFilter = StudyCardFilter.MCQ
        )
        assertEquals(listOf("mcq_due"), cardioOnlyMcq.map { it.id })
    }

    @Test
    fun `cram filtering combines StudyCardFilter and CramDifficulty across recursive deck scope`() {
        val now = 1_000_000L
        val (decks, allCards, _) = buildRecursiveFixture(now)
        val scopeIds = DeckOrganizer.collectDescendantDeckIds("main", decks).toSet()
        val scopedCards = allCards.filter { it.deckId in scopeIds }

        val allCram = DeckOrganizer.buildCramQueue(scopedCards, emptySet(), Random(11), cardFilter = null)
        assertEquals(6, allCram.size)

        val flashcardsAllCram = DeckOrganizer.buildCramQueue(
            scopedCards,
            emptySet(),
            Random(11),
            cardFilter = StudyCardFilter.FLASHCARDS
        )
        assertEquals(setOf("basic_due", "cloze_new", "basic_future"), flashcardsAllCram.map { it.id }.toSet())

        val mcqAllCram = DeckOrganizer.buildCramQueue(
            scopedCards,
            emptySet(),
            Random(11),
            cardFilter = StudyCardFilter.MCQ
        )
        assertEquals(setOf("mcq_due", "legacy_mcq_new", "mcq_future"), mcqAllCram.map { it.id }.toSet())

        val mcqDifficultCram = DeckOrganizer.buildCramQueue(
            scopedCards,
            setOf(CramDifficulty.DIFFICULT),
            Random(11),
            cardFilter = StudyCardFilter.MCQ
        )
        assertEquals(listOf("legacy_mcq_new"), mcqDifficultCram.map { it.id })

        val flashcardsDifficultCram = DeckOrganizer.buildCramQueue(
            scopedCards,
            setOf(CramDifficulty.DIFFICULT),
            Random(11),
            cardFilter = StudyCardFilter.FLASHCARDS
        )
        assertEquals(listOf("cloze_new"), flashcardsDifficultCram.map { it.id })
    }

    @Test
    fun `nextDueTimestamp respects active StudyCardFilter`() {
        val now = 1_000_000L
        val (_, allCards, _) = buildRecursiveFixture(now)

        assertEquals(now + 15_000L, DeckOrganizer.nextDueTimestamp(allCards, nowMs = now, cardFilter = null))
        assertEquals(
            now + 15_000L,
            DeckOrganizer.nextDueTimestamp(allCards, nowMs = now, cardFilter = StudyCardFilter.FLASHCARDS)
        )
        assertEquals(
            now + 90_000L,
            DeckOrganizer.nextDueTimestamp(allCards, nowMs = now, cardFilter = StudyCardFilter.MCQ)
        )

        val onlyFlashcardFuture = allCards.filter { it.id != "mcq_future" }
        assertNull(
            DeckOrganizer.nextDueTimestamp(
                onlyFlashcardFuture,
                nowMs = now,
                cardFilter = StudyCardFilter.MCQ
            )
        )
    }
}
