package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.DeckSourceType

/**
 * Field-level undo/redo model.
 *
 * Instead of storing and re-writing whole rows (which could overwrite unrelated changes made to the
 * same row since, e.g. cram practice counters), an undoable operation records only the fields it
 * actually changed, with their exact before/after values. Undo writes the "before" values back onto
 * the row as it is now; redo writes the "after" values. Ids, content, FSRS state, favorites, metadata
 * and every untouched field are carried over unchanged.
 */
class FieldAccessor<E>(
    val name: String,
    val read: (E) -> Any?,
    val write: (E, Any?) -> E
)

data class FieldChange(
    val field: String,
    val before: Any?,
    val after: Any?
)

/** All changed fields of one entity row, identified by the entity id. */
data class EntityPatch(
    val id: String,
    val changes: List<FieldChange>
)

class EntityFieldSet<E : Any>(private val accessors: List<FieldAccessor<E>>) {
    private val byName = accessors.associateBy { it.name }

    val fieldNames: List<String> get() = accessors.map { it.name }

    /** Returns the patch turning [before] into [after], or null when nothing differs. */
    fun diff(id: String, before: E, after: E): EntityPatch? {
        val changes = ArrayList<FieldChange>()
        for (a in accessors) {
            val b = a.read(before)
            val n = a.read(after)
            if (b != n) changes.add(FieldChange(a.name, b, n))
        }
        return if (changes.isEmpty()) null else EntityPatch(id, changes)
    }

    /** Applies the "before" values (undo) or the "after" values (redo) onto [entity]. */
    fun apply(entity: E, patch: EntityPatch, toBefore: Boolean): E {
        var result = entity
        for (c in patch.changes) {
            val accessor = byName[c.field]
                ?: throw IllegalStateException("Unknown field '${c.field}' in undo patch")
            result = accessor.write(result, if (toBefore) c.before else c.after)
        }
        return result
    }

    /** Diffs two snapshots of the same ids. Rows present on only one side are ignored. */
    fun diffAll(before: List<E>, after: List<E>, idOf: (E) -> String): List<EntityPatch> {
        val afterById = after.associateBy(idOf)
        val out = ArrayList<EntityPatch>()
        for (b in before) {
            val id = idOf(b)
            val a = afterById[id] ?: continue
            diff(id, b, a)?.let { out.add(it) }
        }
        return out
    }
}

/** Every mutable [CardEntity] column. `id` and `createdAt` are immutable and intentionally excluded. */
object CardFields {
    val set = EntityFieldSet<CardEntity>(
        listOf(
            FieldAccessor("deckId", { it.deckId }, { e, v -> e.copy(deckId = v as String) }),
            FieldAccessor("front", { it.front }, { e, v -> e.copy(front = v as String) }),
            FieldAccessor("back", { it.back }, { e, v -> e.copy(back = v as String) }),
            FieldAccessor("notes", { it.notes }, { e, v -> e.copy(notes = v as String) }),
            FieldAccessor("categoryId", { it.categoryId }, { e, v -> e.copy(categoryId = v as String?) }),
            FieldAccessor("cardType", { it.cardType }, { e, v -> e.copy(cardType = v as CardType) }),
            FieldAccessor("typeMetadataJson", { it.typeMetadataJson }, { e, v -> e.copy(typeMetadataJson = v as String?) }),
            FieldAccessor("isFavorite", { it.isFavorite }, { e, v -> e.copy(isFavorite = v as Boolean) }),
            FieldAccessor("cramDifficulty", { it.cramDifficulty }, { e, v -> e.copy(cramDifficulty = v as CramDifficulty) }),
            FieldAccessor("cramReviewCount", { it.cramReviewCount }, { e, v -> e.copy(cramReviewCount = v as Int) }),
            FieldAccessor("lastCramStudiedAt", { it.lastCramStudiedAt }, { e, v -> e.copy(lastCramStudiedAt = v as Long?) }),
            FieldAccessor("status", { it.status }, { e, v -> e.copy(status = v as CardStatus) }),
            FieldAccessor("difficulty", { it.difficulty }, { e, v -> e.copy(difficulty = v as Double) }),
            FieldAccessor("stability", { it.stability }, { e, v -> e.copy(stability = v as Double) }),
            FieldAccessor("intervalDays", { it.intervalDays }, { e, v -> e.copy(intervalDays = v as Double) }),
            FieldAccessor("previousIntervalDays", { it.previousIntervalDays }, { e, v -> e.copy(previousIntervalDays = v as Double) }),
            FieldAccessor("learningStepIndex", { it.learningStepIndex }, { e, v -> e.copy(learningStepIndex = v as Int) }),
            FieldAccessor("reviewCount", { it.reviewCount }, { e, v -> e.copy(reviewCount = v as Int) }),
            FieldAccessor("correctCount", { it.correctCount }, { e, v -> e.copy(correctCount = v as Int) }),
            FieldAccessor("lapses", { it.lapses }, { e, v -> e.copy(lapses = v as Int) }),
            FieldAccessor("lastReviewedAt", { it.lastReviewedAt }, { e, v -> e.copy(lastReviewedAt = v as Long?) }),
            FieldAccessor("dueAt", { it.dueAt }, { e, v -> e.copy(dueAt = v as Long?) }),
            FieldAccessor("sortOrder", { it.sortOrder }, { e, v -> e.copy(sortOrder = v as Int) }),
            FieldAccessor("updatedAt", { it.updatedAt }, { e, v -> e.copy(updatedAt = v as Long) }),
            FieldAccessor("deletedAt", { it.deletedAt }, { e, v -> e.copy(deletedAt = v as Long?) })
        )
    )

    fun diff(before: List<CardEntity>, after: List<CardEntity>): List<EntityPatch> =
        set.diffAll(before, after) { it.id }
}

/** Every mutable [DeckEntity] column. `id` and `createdAt` are immutable and intentionally excluded. */
object DeckFields {
    val set = EntityFieldSet<DeckEntity>(
        listOf(
            FieldAccessor("title", { it.title }, { e, v -> e.copy(title = v as String) }),
            FieldAccessor("description", { it.description }, { e, v -> e.copy(description = v as String) }),
            FieldAccessor("categoryId", { it.categoryId }, { e, v -> e.copy(categoryId = v as String?) }),
            FieldAccessor("parentDeckId", { it.parentDeckId }, { e, v -> e.copy(parentDeckId = v as String?) }),
            FieldAccessor("isMainDeck", { it.isMainDeck }, { e, v -> e.copy(isMainDeck = v as Boolean) }),
            FieldAccessor("coverIcon", { it.coverIcon }, { e, v -> e.copy(coverIcon = v as String) }),
            FieldAccessor("sourceType", { it.sourceType }, { e, v -> e.copy(sourceType = v as DeckSourceType) }),
            FieldAccessor("sourceUrl", { it.sourceUrl }, { e, v -> e.copy(sourceUrl = v as String?) }),
            FieldAccessor("isPinned", { it.isPinned }, { e, v -> e.copy(isPinned = v as Boolean) }),
            FieldAccessor("isFavorite", { it.isFavorite }, { e, v -> e.copy(isFavorite = v as Boolean) }),
            FieldAccessor("isArchived", { it.isArchived }, { e, v -> e.copy(isArchived = v as Boolean) }),
            FieldAccessor("sortOrder", { it.sortOrder }, { e, v -> e.copy(sortOrder = v as Int) }),
            FieldAccessor("activityClearedAt", { it.activityClearedAt }, { e, v -> e.copy(activityClearedAt = v as Long?) }),
            FieldAccessor("updatedAt", { it.updatedAt }, { e, v -> e.copy(updatedAt = v as Long) }),
            FieldAccessor("lastStudiedAt", { it.lastStudiedAt }, { e, v -> e.copy(lastStudiedAt = v as Long?) }),
            FieldAccessor("deletedAt", { it.deletedAt }, { e, v -> e.copy(deletedAt = v as Long?) })
        )
    )

    fun diff(before: List<DeckEntity>, after: List<DeckEntity>): List<EntityPatch> =
        set.diffAll(before, after) { it.id }
}

/** Every mutable [CategoryEntity] column. `id` and `createdAt` are immutable and intentionally excluded. */
object CategoryFields {
    val set = EntityFieldSet<CategoryEntity>(
        listOf(
            FieldAccessor("name", { it.name }, { e, v -> e.copy(name = v as String) }),
            FieldAccessor("parentCategoryId", { it.parentCategoryId }, { e, v -> e.copy(parentCategoryId = v as String?) }),
            FieldAccessor("description", { it.description }, { e, v -> e.copy(description = v as String) }),
            FieldAccessor("colorHex", { it.colorHex }, { e, v -> e.copy(colorHex = v as String) }),
            FieldAccessor("sortOrder", { it.sortOrder }, { e, v -> e.copy(sortOrder = v as Int) }),
            FieldAccessor("updatedAt", { it.updatedAt }, { e, v -> e.copy(updatedAt = v as Long) }),
            FieldAccessor("deletedAt", { it.deletedAt }, { e, v -> e.copy(deletedAt = v as Long?) })
        )
    )

    fun diff(before: List<CategoryEntity>, after: List<CategoryEntity>): List<EntityPatch> =
        set.diffAll(before, after) { it.id }
}

/** Builds a [UndoableAction.DataChange] from before/after snapshots and merges consecutive changes. */
object UndoChangeBuilder {

    /**
     * Diffs the before/after snapshots. Returns null when nothing changed (so a no-op or fully rejected
     * operation never creates an undo step).
     */
    fun build(
        description: String,
        cardsBefore: List<CardEntity> = emptyList(),
        cardsAfter: List<CardEntity> = emptyList(),
        decksBefore: List<DeckEntity> = emptyList(),
        decksAfter: List<DeckEntity> = emptyList(),
        categoriesBefore: List<CategoryEntity> = emptyList(),
        categoriesAfter: List<CategoryEntity> = emptyList(),
        historyDeckBefore: Map<String, String> = emptyMap(),
        historyDeckAfter: Map<String, String> = emptyMap(),
        imageSideBefore: Map<String, com.rush.flashcards.data.local.entity.CardSide> = emptyMap(),
        imageSideAfter: Map<String, com.rush.flashcards.data.local.entity.CardSide> = emptyMap()
    ): UndoableAction.DataChange? {
        val change = UndoableAction.DataChange(
            description = description,
            cardPatches = CardFields.diff(cardsBefore, cardsAfter),
            deckPatches = DeckFields.diff(decksBefore, decksAfter),
            categoryPatches = CategoryFields.diff(categoriesBefore, categoriesAfter),
            historyDeckPatches = historyDeckBefore.mapNotNull { (id, b) ->
                val a = historyDeckAfter[id]
                if (a != null && a != b) HistoryDeckPatch(id, b, a) else null
            },
            imageSidePatches = imageSideBefore.mapNotNull { (id, b) ->
                val a = imageSideAfter[id]
                if (a != null && a != b) ImageSidePatch(id, b, a) else null
            }
        )
        return if (change.isEmpty) null else change
    }

    /**
     * Combines two consecutive changes of the same rows into one: the earlier "before" and the later
     * "after" win, and fields that end up unchanged are dropped. The result may be empty (the later change
     * reverted the earlier one).
     */
    fun merge(earlier: UndoableAction.DataChange, later: UndoableAction.DataChange): UndoableAction.DataChange =
        UndoableAction.DataChange(
            description = later.description,
            cardPatches = mergePatches(earlier.cardPatches, later.cardPatches),
            deckPatches = mergePatches(earlier.deckPatches, later.deckPatches),
            categoryPatches = mergePatches(earlier.categoryPatches, later.categoryPatches),
            historyDeckPatches = mergeLinks(
                earlier.historyDeckPatches, later.historyDeckPatches,
                id = { it.historyId }, before = { it.before }, after = { it.after },
                make = { id, b, a -> HistoryDeckPatch(id, b, a) }
            ),
            imageSidePatches = mergeLinks(
                earlier.imageSidePatches, later.imageSidePatches,
                id = { it.imageId }, before = { it.before }, after = { it.after },
                make = { id, b, a -> ImageSidePatch(id, b, a) }
            )
        )

    private fun mergePatches(earlier: List<EntityPatch>, later: List<EntityPatch>): List<EntityPatch> {
        val byId = LinkedHashMap<String, LinkedHashMap<String, FieldChange>>()
        for (p in earlier) {
            val m = byId.getOrPut(p.id) { LinkedHashMap() }
            p.changes.forEach { m[it.field] = it }
        }
        for (p in later) {
            val m = byId.getOrPut(p.id) { LinkedHashMap() }
            for (c in p.changes) {
                val prior = m[c.field]
                m[c.field] = if (prior == null) c else FieldChange(c.field, prior.before, c.after)
            }
        }
        return byId.mapNotNull { (id, fields) ->
            val real = fields.values.filter { it.before != it.after }
            if (real.isEmpty()) null else EntityPatch(id, real)
        }
    }

    private fun <T, V> mergeLinks(
        earlier: List<T>,
        later: List<T>,
        id: (T) -> String,
        before: (T) -> V,
        after: (T) -> V,
        make: (String, V, V) -> T
    ): List<T> {
        val firstBefore = LinkedHashMap<String, V>()
        val lastAfter = LinkedHashMap<String, V>()
        for (p in earlier + later) {
            firstBefore.putIfAbsent(id(p), before(p))
            lastAfter[id(p)] = after(p)
        }
        return firstBefore.mapNotNull { (k, b) ->
            val a = lastAfter.getValue(k)
            if (a != b) make(k, b, a) else null
        }
    }
}
