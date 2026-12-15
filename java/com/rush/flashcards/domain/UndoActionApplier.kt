package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity

/**
 * Thrown when an undo/redo cannot be applied safely (e.g. a referenced deck was permanently deleted
 * from Trash, or applying it would create a hierarchy cycle). The repository runs the applier inside a
 * database transaction, so throwing guarantees that NOTHING of the action is written.
 */
class UndoPreconditionException(message: String) : RuntimeException(message)

/** Outcome of applying an undo/redo. */
sealed interface UndoApplyResult {
    data object Applied : UndoApplyResult
    data class Failed(val reason: String) : UndoApplyResult
}

/**
 * The persistence primitives needed to apply any [UndoableAction]. The production implementation is
 * backed by Room DAOs (see RushRepository); tests use an in-memory implementation.
 * Implementations must NOT use delete-and-reinsert writes: card images and review history must never be
 * removed as a side effect.
 */
interface UndoStore {
    // ---- primitives used by the original single-item actions ----
    suspend fun upsertCard(card: CardEntity)
    suspend fun setDeckLastStudied(deckId: String, timestamp: Long?)
    suspend fun setHistoryDeletedAt(historyId: String, deletedAt: Long?)
    suspend fun setDeckFavorite(deckId: String, favorite: Boolean)
    suspend fun setCardFavorite(cardId: String, favorite: Boolean)
    suspend fun restoreDeckTree(deckId: String)
    suspend fun softDeleteDeckTree(deckId: String)
    suspend fun setCardDeletedAt(cardId: String, deletedAt: Long?)

    // ---- primitives used by DataChange ----
    suspend fun loadCards(ids: List<String>): List<CardEntity>
    suspend fun loadDecks(ids: List<String>): List<DeckEntity>
    suspend fun loadCategories(ids: List<String>): List<CategoryEntity>
    suspend fun saveCards(cards: List<CardEntity>)
    suspend fun saveDecks(decks: List<DeckEntity>)
    suspend fun saveCategories(categories: List<CategoryEntity>)
    suspend fun setHistoryDeck(historyIds: List<String>, deckId: String)
    suspend fun setImageSide(imageIds: List<String>, side: CardSide)
    suspend fun loadAllDecksIncludingDeleted(): List<DeckEntity>
}

/** Post-condition check for deck hierarchy changes. */
object DeckHierarchyChangeValidator {
    /**
     * Verifies that none of [touchedDeckIds] ends up with a missing parent, as its own parent, or inside a
     * parent cycle. Only the touched decks (and their ancestor chains) are inspected, so unrelated legacy
     * data can never make an otherwise valid undo fail. Returns an error message or null when valid.
     */
    fun validate(touchedDeckIds: Collection<String>, allDecks: List<DeckEntity>): String? {
        if (touchedDeckIds.isEmpty()) return null
        val byId = allDecks.associateBy { it.id }
        for (id in touchedDeckIds.toSet()) {
            val deck = byId[id] ?: return "A deck involved in this action no longer exists"
            val parentId = deck.parentDeckId
            if (parentId != null && parentId !in byId) {
                return "\"${deck.title}\" would be placed under a deck that no longer exists"
            }
            if (parentId == id) return "\"${deck.title}\" cannot be its own parent"
            val visited = HashSet<String>()
            visited.add(id)
            var current = parentId
            while (current != null) {
                if (!visited.add(current)) return "This action would create a deck hierarchy cycle"
                current = byId[current]?.parentDeckId
            }
        }
        return null
    }
}

/**
 * Applies and reverts [UndoableAction]s against an [UndoStore].
 * Call from inside ONE database transaction; any exception then rolls the whole action back.
 */
object UndoActionApplier {

    suspend fun undo(action: UndoableAction, store: UndoStore, nowMs: () -> Long = System::currentTimeMillis) {
        apply(action, isUndo = true, store = store, nowMs = nowMs)
        verifyHierarchy(action, store)
    }

    suspend fun redo(action: UndoableAction, store: UndoStore, nowMs: () -> Long = System::currentTimeMillis) {
        apply(action, isUndo = false, store = store, nowMs = nowMs)
        verifyHierarchy(action, store)
    }

    private suspend fun apply(action: UndoableAction, isUndo: Boolean, store: UndoStore, nowMs: () -> Long) {
        when (action) {
            is UndoableAction.ReviewAction -> if (isUndo) {
                store.upsertCard(action.previousCardState)
                store.setDeckLastStudied(action.previousCardState.deckId, action.previousDeckLastStudied)
                store.setHistoryDeletedAt(action.historyEntry.id, nowMs())
            } else {
                store.upsertCard(action.updatedCardState)
                store.setDeckLastStudied(action.updatedCardState.deckId, action.newDeckLastStudied)
                store.setHistoryDeletedAt(action.historyEntry.id, null)
            }
            is UndoableAction.ToggleDeckFavorite ->
                store.setDeckFavorite(action.deckId, if (isUndo) action.previousFavorite else !action.previousFavorite)
            is UndoableAction.ToggleCardFavorite ->
                store.setCardFavorite(action.cardId, if (isUndo) action.previousFavorite else !action.previousFavorite)
            is UndoableAction.SoftDeleteDeck ->
                if (isUndo) store.restoreDeckTree(action.deckId) else store.softDeleteDeckTree(action.deckId)
            is UndoableAction.SoftDeleteCard ->
                store.setCardDeletedAt(action.cardId, if (isUndo) null else action.deletedAt)
            is UndoableAction.DataChange -> applyDataChange(action, isUndo, store)
            is UndoableAction.Batch -> {
                val ordered = if (isUndo) action.actions.asReversed() else action.actions
                for (child in ordered) apply(child, isUndo, store, nowMs)
            }
        }
    }

    private suspend fun applyDataChange(change: UndoableAction.DataChange, isUndo: Boolean, store: UndoStore) {
        // 1) Compute every new row in memory and validate. Nothing is written yet.
        val newCategories = patchRows(
            ids = change.categoryPatches.map { it.id },
            patches = change.categoryPatches,
            load = store::loadCategories,
            idOf = { it.id },
            fields = CategoryFields.set,
            isUndo = isUndo,
            what = "category"
        )
        val newDecks = patchRows(
            ids = change.deckPatches.map { it.id },
            patches = change.deckPatches,
            load = store::loadDecks,
            idOf = { it.id },
            fields = DeckFields.set,
            isUndo = isUndo,
            what = "deck"
        )
        val newCards = patchRows(
            ids = change.cardPatches.map { it.id },
            patches = change.cardPatches,
            load = store::loadCards,
            idOf = { it.id },
            fields = CardFields.set,
            isUndo = isUndo,
            what = "flashcard"
        )

        // Referenced decks / categories must exist, otherwise the write would violate integrity.
        val referencedDeckIds = newCards.map { it.deckId }.toSet()
        if (referencedDeckIds.isNotEmpty()) {
            val existing = store.loadDecks(referencedDeckIds.toList()).map { it.id }.toSet()
            if (!existing.containsAll(referencedDeckIds)) {
                throw UndoPreconditionException("A destination deck no longer exists")
            }
        }
        val referencedCategoryIds = (newCards.mapNotNull { it.categoryId } + newDecks.mapNotNull { it.categoryId }).toSet()
        if (referencedCategoryIds.isNotEmpty()) {
            val existing = store.loadCategories(referencedCategoryIds.toList()).map { it.id }.toSet()
            if (!existing.containsAll(referencedCategoryIds)) {
                throw UndoPreconditionException("A category involved in this action no longer exists")
            }
        }

        // 2) Write. Parents first (categories -> decks -> cards), then the links.
        if (newCategories.isNotEmpty()) store.saveCategories(newCategories)
        if (newDecks.isNotEmpty()) store.saveDecks(newDecks)
        if (newCards.isNotEmpty()) store.saveCards(newCards)

        change.historyDeckPatches
            .groupBy({ if (isUndo) it.before else it.after }, { it.historyId })
            .forEach { (deckId, historyIds) -> historyIds.chunked(CHUNK).forEach { store.setHistoryDeck(it, deckId) } }

        change.imageSidePatches
            .groupBy({ if (isUndo) it.before else it.after }, { it.imageId })
            .forEach { (side, imageIds) -> imageIds.chunked(CHUNK).forEach { store.setImageSide(it, side) } }
    }

    private suspend fun <E : Any> patchRows(
        ids: List<String>,
        patches: List<EntityPatch>,
        load: suspend (List<String>) -> List<E>,
        idOf: (E) -> String,
        fields: EntityFieldSet<E>,
        isUndo: Boolean,
        what: String
    ): List<E> {
        if (patches.isEmpty()) return emptyList()
        val current = HashMap<String, E>(ids.size * 2)
        ids.distinct().chunked(CHUNK).forEach { chunk -> load(chunk).forEach { current[idOf(it)] = it } }
        return patches.map { patch ->
            val row = current[patch.id]
                ?: throw UndoPreconditionException("A $what involved in this action no longer exists")
            fields.apply(row, patch, toBefore = isUndo)
        }
    }

    private suspend fun verifyHierarchy(action: UndoableAction, store: UndoStore) {
        val touched = LinkedHashSet<String>()
        collectDeckIds(action, touched)
        if (touched.isEmpty()) return
        val problem = DeckHierarchyChangeValidator.validate(touched, store.loadAllDecksIncludingDeleted())
        if (problem != null) throw UndoPreconditionException(problem)
    }

    private fun collectDeckIds(action: UndoableAction, out: MutableSet<String>) {
        when (action) {
            is UndoableAction.DataChange -> action.deckPatches.forEach { out.add(it.id) }
            is UndoableAction.Batch -> action.actions.forEach { collectDeckIds(it, out) }
            else -> Unit
        }
    }

    private const val CHUNK = 500
}
