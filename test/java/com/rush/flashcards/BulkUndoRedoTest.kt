package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.CardFields
import com.rush.flashcards.domain.CategoryFields
import com.rush.flashcards.domain.DeckFields
import com.rush.flashcards.domain.DeckHierarchyChangeValidator
import com.rush.flashcards.domain.UndoActionApplier
import com.rush.flashcards.domain.UndoChangeBuilder
import com.rush.flashcards.domain.UndoPreconditionException
import com.rush.flashcards.domain.UndoRedoManager
import com.rush.flashcards.domain.UndoStore
import com.rush.flashcards.domain.UndoableAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * In-memory [UndoStore] with transaction semantics: an exception inside [inTransaction] restores the
 * state captured at the start, exactly like Room's `withTransaction` rolling back.
 */
private class FakeStore : UndoStore {
    val cards = LinkedHashMap<String, CardEntity>()
    val decks = LinkedHashMap<String, DeckEntity>()
    val categories = LinkedHashMap<String, CategoryEntity>()
    val historyDeck = LinkedHashMap<String, String>()          // historyId -> deckId
    val historyDeletedAt = LinkedHashMap<String, Long?>()
    val imageSide = LinkedHashMap<String, CardSide>()
    var failOnSaveCardsCall: Int = -1
    private var saveCardsCalls = 0

    private class Snap(
        val cards: Map<String, CardEntity>, val decks: Map<String, DeckEntity>, val categories: Map<String, CategoryEntity>,
        val historyDeck: Map<String, String>, val historyDeletedAt: Map<String, Long?>, val imageSide: Map<String, CardSide>
    )

    private fun snap() = Snap(
        LinkedHashMap(cards), LinkedHashMap(decks), LinkedHashMap(categories),
        LinkedHashMap(historyDeck), LinkedHashMap(historyDeletedAt), LinkedHashMap(imageSide)
    )

    private fun restore(s: Snap) {
        cards.clear(); cards.putAll(s.cards)
        decks.clear(); decks.putAll(s.decks)
        categories.clear(); categories.putAll(s.categories)
        historyDeck.clear(); historyDeck.putAll(s.historyDeck)
        historyDeletedAt.clear(); historyDeletedAt.putAll(s.historyDeletedAt)
        imageSide.clear(); imageSide.putAll(s.imageSide)
    }

    suspend fun <T> inTransaction(block: suspend () -> T): T {
        val before = snap()
        return try {
            block()
        } catch (e: Throwable) {
            restore(before)
            throw e
        }
    }

    fun state(): Any = listOf(
        LinkedHashMap(cards), LinkedHashMap(decks), LinkedHashMap(categories),
        LinkedHashMap(historyDeck), LinkedHashMap(historyDeletedAt), LinkedHashMap(imageSide)
    )

    override suspend fun upsertCard(card: CardEntity) { cards[card.id] = card }
    override suspend fun setDeckLastStudied(deckId: String, timestamp: Long?) {
        decks[deckId]?.let { decks[deckId] = it.copy(lastStudiedAt = timestamp) }
    }
    override suspend fun setHistoryDeletedAt(historyId: String, deletedAt: Long?) { historyDeletedAt[historyId] = deletedAt }
    override suspend fun setDeckFavorite(deckId: String, favorite: Boolean) {
        decks[deckId]?.let { decks[deckId] = it.copy(isFavorite = favorite) }
    }
    override suspend fun setCardFavorite(cardId: String, favorite: Boolean) {
        cards[cardId]?.let { cards[cardId] = it.copy(isFavorite = favorite) }
    }
    override suspend fun restoreDeckTree(deckId: String) = setTreeDeleted(deckId, null)
    override suspend fun softDeleteDeckTree(deckId: String) = setTreeDeleted(deckId, 777L)
    private fun setTreeDeleted(root: String, ts: Long?) {
        val ids = LinkedHashSet<String>().apply { add(root) }
        var grew = true
        while (grew) { grew = false; decks.values.filter { it.parentDeckId in ids && it.id !in ids }.forEach { ids.add(it.id); grew = true } }
        ids.forEach { id -> decks[id]?.let { decks[id] = it.copy(deletedAt = ts) } }
        cards.values.filter { it.deckId in ids }.forEach { cards[it.id] = it.copy(deletedAt = ts) }
    }
    override suspend fun setCardDeletedAt(cardId: String, deletedAt: Long?) {
        cards[cardId]?.let { cards[cardId] = it.copy(deletedAt = deletedAt) }
    }
    override suspend fun loadCards(ids: List<String>) = ids.mapNotNull { cards[it] }
    override suspend fun loadDecks(ids: List<String>) = ids.mapNotNull { decks[it] }
    override suspend fun loadCategories(ids: List<String>) = ids.mapNotNull { categories[it] }
    override suspend fun saveCards(cards: List<CardEntity>) {
        saveCardsCalls++
        if (saveCardsCalls == failOnSaveCardsCall) throw IllegalStateException("simulated disk failure")
        cards.forEach { this.cards[it.id] = it }
    }
    override suspend fun saveDecks(decks: List<DeckEntity>) { decks.forEach { this.decks[it.id] = it } }
    override suspend fun saveCategories(categories: List<CategoryEntity>) { categories.forEach { this.categories[it.id] = it } }
    override suspend fun setHistoryDeck(historyIds: List<String>, deckId: String) { historyIds.forEach { historyDeck[it] = deckId } }
    override suspend fun setImageSide(imageIds: List<String>, side: CardSide) { imageIds.forEach { imageSide[it] = side } }
    override suspend fun loadAllDecksIncludingDeleted() = decks.values.toList()
}

class BulkUndoRedoTest {

    // ---------- fixtures ----------
    private fun card(id: String, deck: String = "A", order: Int = 0) = CardEntity(
        id = id, deckId = deck, front = "front-$id", back = "back-$id", notes = "n-$id",
        status = CardStatus.REVIEW, difficulty = 6.5, stability = 11.25, intervalDays = 7.0, lapses = 2,
        reviewCount = 9, correctCount = 7, dueAt = 5_000L, lastReviewedAt = 4_000L, isFavorite = id.hashCode() % 2 == 0,
        cramReviewCount = 3, sortOrder = order, createdAt = 100L, updatedAt = 200L
    )

    private fun deck(id: String, parent: String? = null, order: Int = 0) =
        DeckEntity(id = id, title = "Deck $id", parentDeckId = parent, sortOrder = order, createdAt = 10L, updatedAt = 20L)

    private fun fixture(): FakeStore = FakeStore().apply {
        listOf(deck("A"), deck("B"), deck("C"), deck("A1", "A"), deck("A2", "A")).forEach { decks[it.id] = it }
        (1..5).forEach { cards["c$it"] = card("c$it", "A", it) }
        cards["z1"] = card("z1", "B")
        // history rows: 2 per card, deck link follows the card's deck
        cards.values.forEach { c -> (1..2).forEach { n -> historyDeck["h-${c.id}-$n"] = c.deckId; historyDeletedAt["h-${c.id}-$n"] = null } }
        imageSide["img-c1-front"] = CardSide.FRONT
        imageSide["img-c1-back"] = CardSide.BACK
        categories["cat1"] = CategoryEntity(id = "cat1", name = "Cat 1", createdAt = 1L, updatedAt = 2L)
    }

    /** Mirrors RushRepository.captureUndo for a card move (cards + history links). */
    private fun FakeStore.moveCards(ids: List<String>, target: String, now: Long = 9_999L): UndoableAction? {
        val beforeCards = ids.map { cards.getValue(it) }
        val beforeHistory = historyDeck.filterKeys { k -> ids.any { k.startsWith("h-$it-") } }.toMap()
        ids.forEach { cards[it] = cards.getValue(it).copy(deckId = target, updatedAt = now) }
        beforeHistory.keys.forEach { historyDeck[it] = target }
        return UndoChangeBuilder.build(
            description = "Move ${ids.size} cards",
            cardsBefore = beforeCards, cardsAfter = ids.map { cards.getValue(it) },
            historyDeckBefore = beforeHistory, historyDeckAfter = beforeHistory.keys.associateWith { historyDeck.getValue(it) }
        )
    }

    private fun FakeStore.undo(a: UndoableAction) = runBlocking { inTransaction { UndoActionApplier.undo(a, this@undo, { 123L }) } }
    private fun FakeStore.redo(a: UndoableAction) = runBlocking { inTransaction { UndoActionApplier.redo(a, this@redo, { 123L }) } }

    // ---------- bulk card move ----------
    @Test
    fun bulkCardMove_isOneAction_andUndoRestoresEveryRowAndHistoryLinkExactly() {
        val s = fixture()
        val original = s.state()
        val action = s.moveCards(listOf("c1", "c2", "c3"), "B")!!
        val moved = s.state()
        assertTrue(s.cards.getValue("c1").deckId == "B" && s.historyDeck["h-c1-1"] == "B")

        s.undo(action)
        assertEquals("every card row, history link, image and deck is exactly as before", original, s.state())
        assertEquals(200L, s.cards.getValue("c2").updatedAt)

        s.redo(action)
        assertEquals(moved, s.state())
    }

    @Test
    fun undo_neverTouchesFsrsHistoryImagesFavoritesOrContent() {
        val s = fixture()
        val before = s.cards.getValue("c2")
        val action = s.moveCards(listOf("c2"), "C")!!
        s.undo(action)
        val after = s.cards.getValue("c2")
        assertEquals(before, after)
        assertEquals(6.5, after.difficulty, 0.0); assertEquals(11.25, after.stability, 0.0)
        assertEquals(9, after.reviewCount); assertEquals("front-c2", after.front)
        assertEquals(2, s.historyDeck.keys.count { it.startsWith("h-c2-") })
        assertEquals(CardSide.BACK, s.imageSide["img-c1-back"])
    }

    @Test
    fun undo_preservesUnrelatedChangesMadeSinceTheAction() {
        val s = fixture()
        val action = s.moveCards(listOf("c1"), "B")!!
        // an unrelated, unrecorded change (e.g. cram practice) happens afterwards
        s.cards["c1"] = s.cards.getValue("c1").copy(cramReviewCount = 42, lastCramStudiedAt = 8_888L)
        s.undo(action)
        val c = s.cards.getValue("c1")
        assertEquals("A", c.deckId)
        assertEquals(42, c.cramReviewCount)
        assertEquals(8_888L, c.lastCramStudiedAt)
    }

    @Test
    fun noOpOperation_producesNoUndoStep() {
        val s = fixture()
        val same = listOf(s.cards.getValue("z1"))
        assertNull(UndoChangeBuilder.build("noop", cardsBefore = same, cardsAfter = same))
        assertTrue(UndoableAction.DataChange("empty").isEmpty)
    }

    // ---------- bulk delete ----------
    @Test
    fun bulkDeckDelete_restoresExactDeletedAtOfPreviouslyTrashedItems_andRedoReappliesIt() {
        val s = fixture()
        s.cards["c3"] = s.cards.getValue("c3").copy(deletedAt = 5L) // trashed earlier on its own
        val idsCards = s.cards.values.filter { it.deckId in setOf("A") }.map { it.id }
        val beforeCards = idsCards.map { s.cards.getValue(it) }
        val beforeDecks = listOf("A", "A1", "A2").map { s.decks.getValue(it) }
        val original = s.state()

        listOf("A", "A1", "A2").forEach { s.decks[it] = s.decks.getValue(it).copy(deletedAt = 777L) }
        idsCards.forEach { s.cards[it] = s.cards.getValue(it).copy(deletedAt = 777L) }
        val deleted = s.state()
        val action = UndoChangeBuilder.build(
            "Trash", cardsBefore = beforeCards, cardsAfter = idsCards.map { s.cards.getValue(it) },
            decksBefore = beforeDecks, decksAfter = listOf("A", "A1", "A2").map { s.decks.getValue(it) }
        )!!

        s.undo(action)
        assertEquals(5L, s.cards.getValue("c3").deletedAt)
        assertNull(s.cards.getValue("c1").deletedAt)
        assertEquals(original, s.state())
        s.redo(action)
        assertEquals(deleted, s.state())
    }

    @Test
    fun legacyDeckDeleteUndo_stillRestoresTheTree() {
        val s = fixture()
        runBlocking { s.inTransaction { UndoActionApplier.redo(UndoableAction.SoftDeleteDeck("A", 777L), s) } }
        assertEquals(777L, s.decks.getValue("A1").deletedAt)
        s.undo(UndoableAction.SoftDeleteDeck("A", 777L))
        assertNull(s.decks.getValue("A1").deletedAt)
    }

    // ---------- hierarchy ----------
    @Test
    fun deckAndSubdeckMoves_restoreHierarchyAndOrderExactly() {
        val s = fixture()
        val original = s.state()
        val before = listOf(s.decks.getValue("A1"), s.decks.getValue("A2"))
        s.decks["A1"] = before[0].copy(parentDeckId = "B", sortOrder = 3, updatedAt = 999L)
        s.decks["A2"] = before[1].copy(parentDeckId = null, updatedAt = 999L)
        val action = UndoChangeBuilder.build(
            "Move decks", decksBefore = before, decksAfter = listOf(s.decks.getValue("A1"), s.decks.getValue("A2"))
        )!!
        val moved = s.state()

        s.undo(action)
        assertEquals(original, s.state())
        assertEquals("A", s.decks.getValue("A1").parentDeckId)
        s.redo(action)
        assertEquals(moved, s.state())
    }

    @Test
    fun hierarchyCycle_isRejected_andNothingIsWritten() {
        val s = fixture()
        // action: A -> under A1 (invalid in real life, but a stale/forged action must be rejected, not applied)
        val action = UndoableAction.DataChange(
            "bad",
            deckPatches = DeckFields.diff(listOf(s.decks.getValue("A")), listOf(s.decks.getValue("A").copy(parentDeckId = "A1")))
        )
        val original = s.state()
        try { s.redo(action); fail("expected a cycle to be rejected") } catch (e: UndoPreconditionException) {
            assertTrue(e.message!!.contains("cycle"))
        }
        assertEquals("rolled back, nothing written", original, s.state())
    }

    @Test
    fun hierarchyValidator_detectsMissingParentSelfParentAndCycles_butIgnoresUnrelatedLegacyData() {
        val ok = listOf(deck("r"), deck("a", "r"), deck("b", "a"))
        assertNull(DeckHierarchyChangeValidator.validate(listOf("b"), ok))
        assertNotNull(DeckHierarchyChangeValidator.validate(listOf("x"), ok))                          // missing deck
        assertNotNull(DeckHierarchyChangeValidator.validate(listOf("a"), listOf(deck("a", "gone"))))   // missing parent
        assertNotNull(DeckHierarchyChangeValidator.validate(listOf("a"), listOf(deck("a", "a"))))      // self parent
        assertNotNull(DeckHierarchyChangeValidator.validate(listOf("a"), listOf(deck("a", "b"), deck("b", "a")))) // cycle
        val legacy = ok + deck("orphan", "deleted-long-ago")
        assertNull("untouched legacy orphan must not block a valid undo", DeckHierarchyChangeValidator.validate(listOf("b"), legacy))
    }

    // ---------- all-or-nothing ----------
    @Test
    fun missingDestinationDeck_failsWholeActionWithoutPartialWrites() {
        val s = fixture()
        val action = s.moveCards(listOf("c1", "c2", "c3"), "C")!!
        s.decks.remove("A") // original deck permanently deleted from Trash in the meantime
        val before = s.state()
        try { s.undo(action); fail("expected failure") } catch (e: UndoPreconditionException) { /* expected */ }
        assertEquals(before, s.state())
    }

    @Test
    fun missingCard_failsWholeBatchAndRollsBackEarlierChildren() {
        val s = fixture()
        val move = s.moveCards(listOf("c1"), "C")!!
        val edit = UndoChangeBuilder.build(
            "edit", cardsBefore = listOf(s.cards.getValue("c2")), cardsAfter = listOf(s.cards.getValue("c2").copy(front = "new"))
        )!!
        s.cards["c2"] = s.cards.getValue("c2").copy(front = "new")
        val batch = UndoableAction.group("Bulk", listOf(move, edit))!!
        s.cards.remove("c1") // later child (applied first on undo is `edit`; `move` fails)
        val before = s.state()
        try { s.undo(batch); fail("expected failure") } catch (e: UndoPreconditionException) { /* expected */ }
        assertEquals("edit child was applied before move failed, so it must be rolled back", before, s.state())
        assertEquals("new", s.cards.getValue("c2").front)
    }

    @Test
    fun databaseErrorMidBatch_rollsBackEverything() {
        val s = fixture()
        val a1 = s.moveCards(listOf("c1"), "B")!!
        val a2 = s.moveCards(listOf("c2"), "C")!!
        val batch = UndoableAction.group("Bulk", listOf(a1, a2))!!
        val before = s.state()
        s.failOnSaveCardsCall = 2
        try { s.undo(batch); fail("expected failure") } catch (e: IllegalStateException) { /* expected */ }
        assertEquals(before, s.state())
    }

    @Test
    fun batch_undoesInReverseAndRedoesInOriginalOrder() {
        val s = fixture()
        val original = s.state()
        val first = s.moveCards(listOf("c1"), "B", now = 1_001L)!!   // A -> B
        val second = s.moveCards(listOf("c1"), "C", now = 1_002L)!!  // B -> C
        val end = s.state()
        val batch = UndoableAction.group("two steps", listOf(first, second))!!
        assertTrue(batch is UndoableAction.Batch)

        s.undo(batch)
        assertEquals(original, s.state())
        s.redo(batch)
        assertEquals(end, s.state())
        assertEquals("C", s.cards.getValue("c1").deckId)
    }

    // ---------- other bulk edits ----------
    @Test
    fun bulkSwapFrontBack_restoresTextAndImageSides() {
        val s = fixture()
        val ids = listOf("c1", "c2")
        val beforeCards = ids.map { s.cards.getValue(it) }
        val beforeImages = s.imageSide.toMap()
        val original = s.state()
        ids.forEach { s.cards[it] = s.cards.getValue(it).copy(front = s.cards.getValue(it).back, back = s.cards.getValue(it).front) }
        s.imageSide["img-c1-front"] = CardSide.BACK; s.imageSide["img-c1-back"] = CardSide.FRONT
        val action = UndoChangeBuilder.build(
            "Swap", cardsBefore = beforeCards, cardsAfter = ids.map { s.cards.getValue(it) },
            imageSideBefore = beforeImages, imageSideAfter = s.imageSide.toMap()
        )!!
        val swapped = s.state()
        s.undo(action)
        assertEquals(original, s.state())
        s.redo(action)
        assertEquals(swapped, s.state())
    }

    @Test
    fun bulkCategoryAndTypeChange_isExactlyReversible() {
        val s = fixture()
        s.decks["A"] = s.decks.getValue("A").copy(categoryId = "cat1")
        s.decks["B"] = s.decks.getValue("B").copy(categoryId = "cat1")
        val deckBefore = listOf("A", "B").map { s.decks.getValue(it) }
        val catBefore = listOf(s.categories.getValue("cat1"))
        val cardsBefore = listOf(s.cards.getValue("c1"), s.cards.getValue("c2"))
        val original = s.state()
        // delete category: decks lose it, category soft-deleted; and two cards re-typed to MCQ
        listOf("A", "B").forEach { s.decks[it] = s.decks.getValue(it).copy(categoryId = null, updatedAt = 55L) }
        s.categories["cat1"] = s.categories.getValue("cat1").copy(deletedAt = 55L)
        listOf("c1", "c2").forEach { s.cards[it] = s.cards.getValue(it).copy(cardType = CardType.MULTIPLE_CHOICE, typeMetadataJson = "{\"manualOverride\":true}") }
        val action = UndoChangeBuilder.build(
            "Category + type",
            decksBefore = deckBefore, decksAfter = listOf("A", "B").map { s.decks.getValue(it) },
            categoriesBefore = catBefore, categoriesAfter = listOf(s.categories.getValue("cat1")),
            cardsBefore = cardsBefore, cardsAfter = listOf("c1", "c2").map { s.cards.getValue(it) }
        )!!
        val changed = s.state()
        s.undo(action)
        assertEquals(original, s.state())
        assertNull(s.categories.getValue("cat1").deletedAt)
        assertEquals(CardType.BASIC, s.cards.getValue("c1").cardType)
        s.redo(action)
        assertEquals(changed, s.state())
    }

    @Test
    fun legacyReviewActionUndo_stillRestoresCardAndSoftDeletesHistory_evenForNeverStudiedDeck() {
        val s = fixture()
        val prev = s.cards.getValue("c1")
        val updated = prev.copy(reviewCount = prev.reviewCount + 1, difficulty = 7.0)
        s.cards["c1"] = updated
        val hist = ReviewHistoryEntity("h-new", "c1", "A", ReviewRating.GOOD, 7.0, 9.0, 1L, 7.0, 12.0, 50L, "sess")
        val action = UndoableAction.ReviewAction(prev, updated, null, 50L, hist)
        s.undo(action)
        assertEquals(prev, s.cards.getValue("c1"))
        assertEquals(123L, s.historyDeletedAt["h-new"])
        assertNull(s.decks.getValue("A").lastStudiedAt)
        s.redo(action)
        assertEquals(updated, s.cards.getValue("c1"))
        assertNull(s.historyDeletedAt["h-new"])
    }

    // ---------- grouping / manager ----------
    @Test
    fun group_flattensDropsEmptiesAndKeepsUnrelatedActionsSeparate() {
        val a = UndoableAction.ToggleDeckFavorite("d", false)
        val b = UndoableAction.ToggleCardFavorite("c", false)
        assertNull(UndoableAction.group("none", emptyList()))
        assertNull(UndoableAction.group("empty", listOf(UndoableAction.DataChange("empty"))))
        assertSame(a, UndoableAction.group("one", listOf(a, UndoableAction.DataChange("empty"))))
        val nested = UndoableAction.group("n", listOf(UndoableAction.Batch("inner", listOf(a, b)), UndoableAction.ToggleDeckFavorite("e", true)))
        assertEquals(3, (nested as UndoableAction.Batch).actions.size)

        val mgr = UndoRedoManager()
        mgr.record(UndoableAction.group("bulk", listOf(a, b))!!)   // one entry for the bulk op
        mgr.record(UndoableAction.ToggleDeckFavorite("x", false))   // an unrelated later action stays separate
        assertTrue(mgr.popUndo() is UndoableAction.ToggleDeckFavorite)
        assertTrue(mgr.popUndo() is UndoableAction.Batch)
        assertFalse(mgr.canUndo)
    }

    @Test
    fun peekAndDiscard_keepTheStackConsistent() {
        val mgr = UndoRedoManager()
        val a = UndoableAction.ToggleDeckFavorite("d", false)
        mgr.record(a)
        assertSame(a, mgr.peekUndo()); assertTrue(mgr.canUndo); assertFalse(mgr.canRedo)
        mgr.discardUndo()
        assertFalse(mgr.canUndo); assertFalse(mgr.canRedo); assertNull(mgr.peekUndo())
    }

    private fun edit(front: String, from: String, id: String = "c1", extraDeck: String? = null): UndoableAction.DataChange {
        val c = card(id)
        val before = c.copy(front = from)
        val after = c.copy(front = front, deckId = extraDeck ?: c.deckId)
        return UndoChangeBuilder.build("Edit", cardsBefore = listOf(before), cardsAfter = listOf(after))!!
    }

    @Test
    fun autosaveEdits_ofTheSameCard_coalesceIntoOneUndoStep() {
        var t = 0L
        val mgr = UndoRedoManager(clock = { t })
        mgr.recordCoalescing(edit("ab", "a"), "card:c1"); t += 1_000
        mgr.recordCoalescing(edit("abc", "ab"), "card:c1"); t += 1_000
        mgr.recordCoalescing(edit("abcd", "abc"), "card:c1")
        val top = mgr.popUndo() as UndoableAction.DataChange
        assertFalse("one step only", mgr.canUndo)
        val change = top.cardPatches.single().changes.single { it.field == "front" }
        assertEquals("a", change.before); assertEquals("abcd", change.after)
    }

    @Test
    fun coalescing_neverMergesUnrelatedActions() {
        var t = 0L
        val mgr = UndoRedoManager(clock = { t })
        mgr.recordCoalescing(edit("ab", "a"), "card:c1")
        mgr.record(UndoableAction.ToggleDeckFavorite("d", false)); t += 10     // something else in between
        mgr.recordCoalescing(edit("abc", "ab"), "card:c1")
        assertTrue(mgr.popUndo() is UndoableAction.DataChange)
        assertTrue(mgr.popUndo() is UndoableAction.ToggleDeckFavorite)
        assertTrue(mgr.popUndo() is UndoableAction.DataChange)
        assertFalse(mgr.canUndo)

        val m2 = UndoRedoManager(clock = { t })
        m2.recordCoalescing(edit("ab", "a", "c1"), "card:c1")
        m2.recordCoalescing(edit("xy", "x", "c2"), "card:c2")                   // different card
        t += UndoRedoManager.DEFAULT_COALESCE_WINDOW_MS + 1
        m2.recordCoalescing(edit("xyz", "xy", "c2"), "card:c2")                  // window expired
        var n = 0; while (m2.popUndo() != null) n++
        assertEquals(3, n)
    }

    @Test
    fun coalescing_thatNetsOutToNoChangeRemovesTheStep() {
        val mgr = UndoRedoManager(clock = { 0L })
        mgr.recordCoalescing(edit("ab", "a"), "card:c1")
        mgr.recordCoalescing(edit("a", "ab"), "card:c1")   // user typed it back
        assertFalse(mgr.canUndo)
    }

    @Test
    fun recordingANewAction_clearsRedo() {
        val mgr = UndoRedoManager()
        mgr.record(UndoableAction.ToggleDeckFavorite("d", false))
        mgr.popUndo()
        assertTrue(mgr.canRedo)
        mgr.recordCoalescing(edit("b", "a"), "card:c1")
        assertFalse(mgr.canRedo)
    }

    // ---------- guard against schema drift ----------
    private fun fieldNamesOf(cls: Class<*>) =
        cls.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()

    @Test
    fun fieldSets_coverEveryMutableColumn_soNewColumnsCannotBeSilentlyLostOnUndo() {
        assertEquals(fieldNamesOf(CardEntity::class.java) - setOf("id", "createdAt"), CardFields.set.fieldNames.toSet())
        assertEquals(fieldNamesOf(DeckEntity::class.java) - setOf("id", "createdAt"), DeckFields.set.fieldNames.toSet())
        assertEquals(fieldNamesOf(CategoryEntity::class.java) - setOf("id", "createdAt"), CategoryFields.set.fieldNames.toSet())
    }

    @Test
    fun everyCardFieldRoundTripsThroughDiffAndApply() {
        val base = card("rt")
        val changed = base.copy(
            deckId = "Z", front = "F", back = "B", notes = "N", categoryId = "cat", cardType = CardType.CLOZE,
            typeMetadataJson = "{}", isFavorite = !base.isFavorite, cramDifficulty = CramDifficulty.DIFFICULT, cramReviewCount = 99, lastCramStudiedAt = 3L,
            status = CardStatus.LEARNING, difficulty = 1.5, stability = 2.5, intervalDays = 3.5, previousIntervalDays = 4.5,
            learningStepIndex = 6, reviewCount = 7, correctCount = 8, lapses = 9, lastReviewedAt = 10L, dueAt = 11L,
            sortOrder = 12, updatedAt = 13L, deletedAt = 14L
        )
        val patch = CardFields.set.diff("rt", base, changed)!!
        assertEquals(CardFields.set.fieldNames.size, patch.changes.size)
        assertEquals(changed, CardFields.set.apply(base, patch, toBefore = false))
        assertEquals(base, CardFields.set.apply(changed, patch, toBefore = true))
        assertNull(CardFields.set.diff("rt", base, base))
    }
}
