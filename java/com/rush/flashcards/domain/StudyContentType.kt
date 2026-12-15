package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CramDifficulty
import kotlin.random.Random

/**
 * The two kinds of content a person can choose to study.
 *
 * - [FLASHCARDS]: [CardType.BASIC] and [CardType.CLOZE] cards.
 * - [MCQ]: [CardType.MULTIPLE_CHOICE] cards.
 *
 * Every card belongs to exactly one content type, so filtering is strict: a card never appears in
 * the other type's queue, counts or progress.
 */
enum class StudyContentType(val label: String, val routeArg: String) {
    FLASHCARDS("Flashcards", "FLASHCARDS"),
    MCQ("MCQ", "MCQ");

    companion object {
        /** Route value meaning "do not filter by type" (legacy behaviour / deep links). */
        const val ALL_ROUTE_ARG = "ALL"

        fun fromRouteArg(arg: String?): StudyContentType? =
            entries.firstOrNull { it.routeArg == arg }
    }
}

fun CardType.toStudyContentType(): StudyContentType = when (this) {
    CardType.BASIC, CardType.CLOZE -> StudyContentType.FLASHCARDS
    CardType.MULTIPLE_CHOICE -> StudyContentType.MCQ
}

/** What the type-selection screen shows for one content type. All numbers describe only that type. */
data class StudyTypeOption(
    val type: StudyContentType,
    /** All non-deleted cards of this type in scope. */
    val totalCards: Int,
    /** RECALL: cards that open in the review queue right now (== due + new). */
    val recallQueueSize: Int,
    /** RECALL: queued cards that have already been learned (not NEW). */
    val recallDueCards: Int,
    /** RECALL: queued cards that are NEW. */
    val recallNewCards: Int,
    /** CRAM: cards that open in the cram queue for the chosen difficulty filter. */
    val cramQueueSize: Int
)

/** Result of building a RECALL queue. */
data class RecallQueue(
    val cards: List<CardEntity>,
    val nextDueAtMs: Long?
)

object StudyTypeFilter {

    fun typeOf(card: CardEntity): StudyContentType = card.cardType.toStudyContentType()

    /** Types that have at least one card, always in the stable order Flashcards, MCQ. */
    fun availableTypes(cards: Iterable<CardEntity>): List<StudyContentType> {
        val present = HashSet<StudyContentType>()
        for (c in cards) {
            present.add(typeOf(c))
            if (present.size == StudyContentType.entries.size) break
        }
        return StudyContentType.entries.filter { it in present }
    }

    /** Strict filter. `type == null` means "no type filter" and returns [cards] unchanged. */
    fun filter(cards: List<CardEntity>, type: StudyContentType?): List<CardEntity> =
        if (type == null) cards else cards.filter { typeOf(it) == type }

    /** Parses the CRAM route filter argument ("ALL" or a comma list such as "EASY,DIFFICULT"). */
    fun parseCramFilter(arg: String?): Set<CramDifficulty> {
        if (arg.isNullOrBlank() || arg == "ALL") return emptySet()
        return arg.split(",")
            .mapNotNull { token -> runCatching { CramDifficulty.valueOf(token.trim()) }.getOrNull() }
            .toSet()
    }

    /**
     * Builds one [StudyTypeOption] per type that has cards. Duplicate card ids are ignored.
     * The queue sizes use the exact same predicates as the real queue builders so the numbers on the
     * selection screen equal the number of cards the review session opens with.
     */
    fun buildOptions(
        cards: List<CardEntity>,
        nowMs: Long = System.currentTimeMillis(),
        cramDifficulties: Set<CramDifficulty> = emptySet()
    ): List<StudyTypeOption> {
        val seen = HashSet<String>()
        val unique = cards.filter { seen.add(it.id) }
        return availableTypes(unique).map { type ->
            val ofType = filter(unique, type)
            val queued = ofType.filter { DeckOrganizer.isCardDueForRecall(it, nowMs) }
            StudyTypeOption(
                type = type,
                totalCards = ofType.size,
                recallQueueSize = queued.size,
                recallDueCards = queued.count { it.status != CardStatus.NEW },
                recallNewCards = queued.count { it.status == CardStatus.NEW },
                cramQueueSize = DeckOrganizer.buildCramQueue(ofType, cramDifficulties).size
            )
        }
    }
}

/**
 * Type-aware wrappers around the existing [DeckOrganizer] queue builders. The scheduling, ordering and
 * interleaving logic is exactly the existing one; only the candidate cards are filtered first.
 */
object StudyQueues {

    fun recall(
        cardsBySubdeck: Map<String, List<CardEntity>>,
        type: StudyContentType?,
        nowMs: Long = System.currentTimeMillis(),
        random: Random = Random.Default
    ): RecallQueue {
        val scoped = if (type == null) cardsBySubdeck else cardsBySubdeck.mapValues { (_, v) -> StudyTypeFilter.filter(v, type) }
        val queue = DeckOrganizer.buildCombinedMainDeckQueue(scoped, nowMs, random)
        val nextDue = DeckOrganizer.nextDueTimestamp(scoped.values.flatten(), nowMs)
        return RecallQueue(queue, nextDue)
    }

    fun cram(
        cards: List<CardEntity>,
        type: StudyContentType?,
        difficulties: Set<CramDifficulty> = emptySet(),
        random: Random = Random.Default
    ): List<CardEntity> =
        DeckOrganizer.buildCramQueue(StudyTypeFilter.filter(cards, type), difficulties, random)
}
