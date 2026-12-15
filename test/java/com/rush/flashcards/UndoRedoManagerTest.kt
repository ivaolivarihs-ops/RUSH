package com.rush.flashcards

import com.rush.flashcards.data.local.entity.*
import com.rush.flashcards.domain.UndoRedoManager
import com.rush.flashcards.domain.UndoableAction
import org.junit.Assert.*
import org.junit.Test

class UndoRedoManagerTest {

    private fun sampleDeck(
        id: String = "deck-1",
        title: String = "Anatomy",
        parentDeckId: String? = null,
        isMainDeck: Boolean = false,
        categoryId: String? = "cat-1",
        isFavorite: Boolean = false,
        sortOrder: Int = 0,
        deletedAt: Long? = null
    ) = DeckEntity(
        id = id,
        title = title,
        description = "Core deck",
        categoryId = categoryId,
        parentDeckId = parentDeckId,
        isMainDeck = isMainDeck,
        isFavorite = isFavorite,
        sortOrder = sortOrder,
        createdAt = 1000L,
        updatedAt = 1000L,
        deletedAt = deletedAt
    )

    private fun sampleCard(
        id: String = "card-1",
        deckId: String = "deck-1",
        front: String = "What is the pacemaker of the heart?",
        back: String = "B. SA node",
        notes: String = "Generates sinus rhythm",
        categoryId: String? = "cat-1",
        cardType: CardType = CardType.MULTIPLE_CHOICE,
        typeMetadataJson: String? = """{"question":"What is the pacemaker of the heart?","choices":[{"label":"A","text":"AV node"},{"label":"B","text":"SA node"}],"correctAnswer":"B. SA node"}""",
        isFavorite: Boolean = true,
        status: CardStatus = CardStatus.REVIEW,
        difficulty: Double = 4.2,
        stability: Double = 12.5,
        intervalDays: Double = 10.0,
        dueAt: Long? = 90000L,
        deletedAt: Long? = null
    ) = CardEntity(
        id = id,
        deckId = deckId,
        front = front,
        back = back,
        notes = notes,
        categoryId = categoryId,
        cardType = cardType,
        typeMetadataJson = typeMetadataJson,
        isFavorite = isFavorite,
        status = status,
        difficulty = difficulty,
        stability = stability,
        intervalDays = intervalDays,
        previousIntervalDays = 4.0,
        learningStepIndex = 2,
        reviewCount = 5,
        correctCount = 4,
        lapses = 1,
        lastReviewedAt = 50000L,
        dueAt = dueAt,
        sortOrder = 0,
        createdAt = 1000L,
        updatedAt = 50000L,
        deletedAt = deletedAt
    )

    private fun sampleImage(
        id: String = "img-1",
        cardId: String = "card-1",
        side: CardSide = CardSide.FRONT,
        fileName: String = "heart_diagram.webp"
    ) = CardImageEntity(
        id = id,
        cardId = cardId,
        side = side,
        fileName = fileName,
        sortOrder = 0,
        createdAt = 1000L
    )

    @Test
    fun `undo and redo preserve exact action order and clear redo on new action`() {
        val mgr = UndoRedoManager()
        val a1 = UndoableAction.ToggleDeckFavorite("d1", false)
        val a2 = UndoableAction.ToggleCardFavorite("c1", false)

        mgr.record(a1)
        mgr.record(a2)
        assertTrue(mgr.canUndo)
        assertEquals(a2, mgr.popUndo())
        assertTrue(mgr.canRedo)
        assertEquals(a2, mgr.popRedo())
        assertEquals(a2, mgr.popUndo())

        mgr.record(UndoableAction.SoftDeleteCard("c2", 1234L))
        assertFalse(mgr.canRedo)
    }

    @Test
    fun `createCard preserves exact card entity metadata and attached images`() {
        val mgr = UndoRedoManager()
        val card = sampleCard()
        val images = listOf(
            sampleImage("img-front", card.id, CardSide.FRONT, "front.webp"),
            sampleImage("img-back", card.id, CardSide.BACK, "back.webp")
        )
        val action = UndoableAction.CreateCard(card = card, images = images)

        mgr.record(action)
        val undone = mgr.popUndo() as UndoableAction.CreateCard
        assertEquals(card, undone.card)
        assertEquals(CardType.MULTIPLE_CHOICE, undone.card.cardType)
        assertEquals(card.typeMetadataJson, undone.card.typeMetadataJson)
        assertEquals(images, undone.images)

        val redone = mgr.popRedo() as UndoableAction.CreateCard
        assertEquals(action, redone)
    }

    @Test
    fun `updateCards preserves before and after snapshots including images and scheduling`() {
        val mgr = UndoRedoManager()
        val before = sampleCard(front = "Old front", back = "Old back", stability = 8.5, dueAt = 70000L)
        val after = before.copy(front = "New front", back = "New back", updatedAt = 80000L)
        val beforeImgs = listOf(sampleImage("img-1", before.id, CardSide.FRONT))
        val afterImgs = listOf(sampleImage("img-1", before.id, CardSide.BACK))

        val action = UndoableAction.UpdateCards(
            description = "Swap front & back",
            beforeCards = listOf(before),
            afterCards = listOf(after),
            beforeImages = beforeImgs,
            afterImages = afterImgs,
            includeImages = true
        )
        mgr.record(action)

        val popped = mgr.popUndo() as UndoableAction.UpdateCards
        assertEquals("Old front", popped.beforeCards.single().front)
        assertEquals(8.5, popped.beforeCards.single().stability, 0.0001)
        assertEquals(70000L, popped.beforeCards.single().dueAt)
        assertEquals(CardSide.FRONT, popped.beforeImages.single().side)
        assertEquals(CardSide.BACK, popped.afterImages.single().side)
        assertTrue(popped.includeImages)
    }

    @Test
    fun `moveCards preserves card states and review history deck associations as one step`() {
        val mgr = UndoRedoManager()
        val c1Before = sampleCard(id = "c1", deckId = "deck-src")
        val c2Before = sampleCard(id = "c2", deckId = "deck-src")
        val c1After = c1Before.copy(deckId = "deck-dst", updatedAt = 9999L)
        val c2After = c2Before.copy(deckId = "deck-dst", updatedAt = 9999L)

        val hBefore = listOf(
            ReviewHistoryEntity(
                id = "hist-1",
                cardId = "c1",
                deckId = "deck-src",
                rating = ReviewRating.GOOD,
                previousIntervalDays = 1.0,
                newIntervalDays = 3.0,
                dueAt = 50000L,
                difficultyAfter = 4.5,
                stabilityAfter = 3.2,
                reviewedAt = 20000L,
                sessionId = "sess-1"
            )
        )
        val hAfter = hBefore.map { it.copy(deckId = "deck-dst") }

        val action = UndoableAction.MoveCards(
            beforeCards = listOf(c1Before, c2Before),
            afterCards = listOf(c1After, c2After),
            beforeHistory = hBefore,
            afterHistory = hAfter
        )
        mgr.record(action)

        assertEquals(1, mgr.undoCount)
        assertEquals("Move 2 cards", mgr.peekUndo()?.description)
        val popped = mgr.popUndo() as UndoableAction.MoveCards
        assertEquals(listOf("deck-src", "deck-src"), popped.beforeCards.map { it.deckId })
        assertEquals(listOf("deck-dst", "deck-dst"), popped.afterCards.map { it.deckId })
        assertEquals("deck-src", popped.beforeHistory.single().deckId)
        assertEquals("deck-dst", popped.afterHistory.single().deckId)
    }

    @Test
    fun `createDeck and updateDecks preserve hierarchy parentDeckId and sortOrder`() {
        val mgr = UndoRedoManager()
        val root = sampleDeck(id = "main-1", title = "Medicine", isMainDeck = true)
        val sub = sampleDeck(id = "sub-1", title = "Cardiology", parentDeckId = "main-1", sortOrder = 2)

        mgr.record(UndoableAction.CreateDeck(root))
        mgr.record(
            UndoableAction.UpdateDecks(
                description = "Move deck",
                beforeDecks = listOf(sub),
                afterDecks = listOf(sub.copy(parentDeckId = "main-2", sortOrder = 0))
            )
        )

        val moveAction = mgr.popUndo() as UndoableAction.UpdateDecks
        assertEquals("main-1", moveAction.beforeDecks.single().parentDeckId)
        assertEquals("main-2", moveAction.afterDecks.single().parentDeckId)

        val createAction = mgr.popUndo() as UndoableAction.CreateDeck
        assertEquals(root, createAction.deck)
        assertTrue(createAction.deck.isMainDeck)
    }

    @Test
    fun `softDeleteDecksBatch and softDeleteCardsBatch represent bulk deletes as single undo steps`() {
        val mgr = UndoRedoManager()
        val parentDeck = sampleDeck(id = "d-parent")
        val childDeck = sampleDeck(id = "d-child", parentDeckId = "d-parent")
        val cardInChild = sampleCard(id = "c-child", deckId = "d-child")
        val deletedAt = 123456L

        val batchDecksAction = UndoableAction.SoftDeleteDecksBatch(
            beforeDecks = listOf(parentDeck, childDeck),
            afterDecks = listOf(parentDeck.copy(deletedAt = deletedAt), childDeck.copy(deletedAt = deletedAt)),
            beforeCards = listOf(cardInChild),
            afterCards = listOf(cardInChild.copy(deletedAt = deletedAt))
        )
        val batchCardsAction = UndoableAction.SoftDeleteCardsBatch(
            beforeCards = listOf(sampleCard(id = "c-10"), sampleCard(id = "c-11")),
            afterCards = listOf(sampleCard(id = "c-10", deletedAt = deletedAt), sampleCard(id = "c-11", deletedAt = deletedAt))
        )

        mgr.record(batchDecksAction)
        mgr.record(batchCardsAction)
        assertEquals(2, mgr.undoCount)

        val undoneCards = mgr.popUndo() as UndoableAction.SoftDeleteCardsBatch
        assertEquals(2, undoneCards.beforeCards.size)
        assertTrue(undoneCards.beforeCards.all { it.deletedAt == null })
        assertTrue(undoneCards.afterCards.all { it.deletedAt == deletedAt })

        val undoneDecks = mgr.popUndo() as UndoableAction.SoftDeleteDecksBatch
        assertEquals(2, undoneDecks.beforeDecks.size)
        assertEquals(1, undoneDecks.beforeCards.size)
        assertNull(undoneDecks.beforeCards.single().deletedAt)
        assertEquals(deletedAt, undoneDecks.afterCards.single().deletedAt)
    }

    @Test
    fun `categoryMutation captures category and affected deck assignments`() {
        val mgr = UndoRedoManager()
        val cat = CategoryEntity(id = "cat-bio", name = "Biology", createdAt = 100L, updatedAt = 100L)
        val affectedDeckBefore = sampleDeck(id = "d-bio", categoryId = "cat-bio")
        val affectedDeckAfter = affectedDeckBefore.copy(categoryId = null, updatedAt = 500L)

        val action = UndoableAction.CategoryMutation(
            description = "Delete category 'Biology'",
            beforeCategory = cat,
            afterCategory = cat.copy(deletedAt = 500L, updatedAt = 500L),
            beforeAffectedDecks = listOf(affectedDeckBefore),
            afterAffectedDecks = listOf(affectedDeckAfter)
        )
        mgr.record(action)

        val popped = mgr.popUndo() as UndoableAction.CategoryMutation
        assertNull(popped.beforeCategory?.deletedAt)
        assertEquals(500L, popped.afterCategory?.deletedAt)
        assertEquals("cat-bio", popped.beforeAffectedDecks.single().categoryId)
        assertNull(popped.afterAffectedDecks.single().categoryId)
    }

    @Test
    fun `recordGrouped merges rapid consecutive edits within 1500ms but separates unrelated or delayed edits`() {
        val mgr = UndoRedoManager()
        val c1v0 = sampleCard(id = "c1", front = "Draft 0")
        val c1v1 = c1v0.copy(front = "Draft 1")
        val c1v2 = c1v0.copy(front = "Draft 2")
        val c1v3 = c1v0.copy(front = "Draft 3")
        val c2v0 = sampleCard(id = "c2", front = "Other card 0")
        val c2v1 = c2v0.copy(front = "Other card 1")

        // Two rapid edits to c1 within 800ms -> grouped into 1 action (Draft 0 -> Draft 2)
        mgr.recordGrouped(
            UndoableAction.UpdateCards("Edit card", listOf(c1v0), listOf(c1v1)),
            groupKey = "update_card:c1",
            windowMs = 1500L,
            nowMs = 1000L
        )
        mgr.recordGrouped(
            UndoableAction.UpdateCards("Edit card", listOf(c1v1), listOf(c1v2)),
            groupKey = "update_card:c1",
            windowMs = 1500L,
            nowMs = 1800L
        )
        assertEquals(1, mgr.undoCount)
        val merged = mgr.peekUndo() as UndoableAction.UpdateCards
        assertEquals("Draft 0", merged.beforeCards.single().front)
        assertEquals("Draft 2", merged.afterCards.single().front)

        // Edit after 2000ms (> 1500ms) -> new separate undo step
        mgr.recordGrouped(
            UndoableAction.UpdateCards("Edit card", listOf(c1v2), listOf(c1v3)),
            groupKey = "update_card:c1",
            windowMs = 1500L,
            nowMs = 3900L
        )
        assertEquals(2, mgr.undoCount)

        // Rapid edit to a different card c2 -> never grouped with c1
        mgr.recordGrouped(
            UndoableAction.UpdateCards("Edit card", listOf(c2v0), listOf(c2v1)),
            groupKey = "update_card:c2",
            windowMs = 1500L,
            nowMs = 4000L
        )
        assertEquals(3, mgr.undoCount)
    }

    @Test
    fun `suppression guards prevent recursive recording during undo and redo`() {
        val mgr = UndoRedoManager()
        val a1 = UndoableAction.CreateDeck(sampleDeck(id = "d1"))
        val a2 = UndoableAction.CreateDeck(sampleDeck(id = "d2"))

        mgr.record(a1)
        mgr.record(a2)

        val undone = mgr.popUndo()
        assertEquals(a2, undone)
        assertTrue(mgr.canRedo)

        mgr.withoutRecording {
            assertTrue(mgr.isSuppressed)
            mgr.record(UndoableAction.ToggleDeckFavorite("d1", false))
            mgr.recordGrouped(
                UndoableAction.UpdateDecks("Rename", listOf(sampleDeck()), listOf(sampleDeck(title = "New"))),
                groupKey = "rename_deck:d1"
            )
        }

        assertFalse(mgr.isSuppressed)
        assertEquals(1, mgr.undoCount)
        assertTrue(mgr.canRedo)
        assertEquals(a2, mgr.peekRedo())
    }

    @Test
    fun `serialization round-trip preserves all action types and stacks`() {
        val mgr = UndoRedoManager()
        val cat = CategoryEntity(id = "cat-1", name = "Physiology", createdAt = 10L, updatedAt = 10L)
        val deck = sampleDeck()
        val card = sampleCard()
        val img = sampleImage()

        mgr.record(createCategoryActionHelper(cat))
        mgr.record(UndoableAction.CreateDeck(deck))
        mgr.record(UndoableAction.CreateCard(card, listOf(img)))
        mgr.record(
            UndoableAction.SoftDeleteCardsBatch(
                beforeCards = listOf(card),
                afterCards = listOf(card.copy(deletedAt = 5000L))
            )
        )
        // Pop one onto redo stack so both stacks are non-empty
        mgr.popUndo()

        val serialized = mgr.serializeState()
        val restored = UndoRedoManager()
        restored.restoreSerializedState(serialized)

        assertEquals(mgr.undoCount, restored.undoCount)
        assertEquals(mgr.redoCount, restored.redoCount)
        assertEquals(mgr.peekUndo(), restored.peekUndo())
        assertEquals(mgr.peekRedo(), restored.peekRedo())
    }
}

private fun createCategoryActionHelper(cat: CategoryEntity) =
    UndoableAction.CategoryMutation(
        description = "Create category '${cat.name}'",
        beforeCategory = null,
        afterCategory = cat
    )
