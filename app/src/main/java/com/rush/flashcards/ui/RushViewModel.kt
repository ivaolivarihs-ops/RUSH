package com.rush.flashcards.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rush.flashcards.RushApplication
import com.rush.flashcards.data.backup.ApkjInspectResult
import com.rush.flashcards.data.backup.ApkjPayload
import com.rush.flashcards.data.backup.ApkjRestoreSummary
import com.rush.flashcards.data.importer.ImportResult
import com.rush.flashcards.data.importer.QuizletImporter
import com.rush.flashcards.data.local.dao.CardSearchHit
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewResult
import com.rush.flashcards.data.repository.GlobalSearchResults
import com.rush.flashcards.domain.DeckOrganizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RushViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = (application as RushApplication).repository
    private val quizletImporter = QuizletImporter()

    val allDecks: StateFlow<List<DeckWithStats>> = repo.observeAllDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteDecks: StateFlow<List<DeckWithStats>> = repo.observeFavoriteDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyStudied: StateFlow<List<DeckWithStats>> = repo.observeRecentlyStudied()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val categories: StateFlow<List<CategoryEntity>> = repo.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentHistory: StateFlow<List<ReviewHistoryItem>> = repo.observeRecentHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalReviews: StateFlow<Int> = repo.observeTotalReviews()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val knownReviews: StateFlow<Int> = repo.observeKnownReviews()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val themeMode: StateFlow<String> = repo.observeSettings()
        .map { list -> list.firstOrNull { it.key == "theme_mode" }?.value ?: "system" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "system")

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow(GlobalSearchResults())
    val searchResults: StateFlow<GlobalSearchResults> = _searchResults.asStateFlow()

    private val _inspectedBackup = MutableStateFlow<ApkjInspectResult?>(null)
    val inspectedBackup: StateFlow<ApkjInspectResult?> = _inspectedBackup.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    fun clearStatusMessage() { _statusMessage.value = null }

    fun observeDeck(deckId: String): Flow<DeckEntity?> = repo.observeDeck(deckId)
    fun observeCards(deckId: String): Flow<List<CardEntity>> = repo.observeCards(deckId)
    fun observeDecksByCategory(categoryId: String): Flow<List<DeckWithStats>> = repo.observeDecksByCategory(categoryId)
    fun observeFavoriteCards(query: String): Flow<List<CardSearchHit>> = repo.observeFavoriteCards(query)

    fun createDeck(title: String, description: String = "", categoryId: String? = null) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repo.createDeck(title, description, categoryId)
            _statusMessage.value = "Created deck "$title""
        }
    }

    fun renameDeck(deckId: String, newTitle: String) {
        viewModelScope.launch { repo.renameDeck(deckId, newTitle) }
    }

    fun toggleDeckFavorite(deckId: String, current: Boolean) {
        viewModelScope.launch { repo.toggleDeckFavorite(deckId, !current) }
    }

    fun assignDeckCategory(deckId: String, categoryId: String?) {
        viewModelScope.launch { repo.assignDeckCategory(deckId, categoryId) }
    }

    fun deleteDeck(deckId: String) {
        viewModelScope.launch {
            repo.deleteDeck(deckId)
            _statusMessage.value = "Deck deleted"
        }
    }

    fun addCard(deckId: String, front: String, back: String, notes: String = "") {
        if (front.isBlank() || back.isBlank()) return
        viewModelScope.launch { repo.addCard(deckId, front, back, notes) }
    }

    fun toggleCardFavorite(cardId: String, current: Boolean) {
        viewModelScope.launch { repo.toggleCardFavorite(cardId, !current) }
    }

    fun deleteCard(cardId: String) {
        viewModelScope.launch { repo.deleteCard(cardId) }
    }

    fun recordReview(card: CardEntity, result: ReviewResult, sessionId: String) {
        viewModelScope.launch { repo.recordReview(card, result, sessionId) }
    }

    fun createCategory(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repo.createCategory(name)
            _statusMessage.value = "Created category "$name""
        }
    }

    fun renameCategory(categoryId: String, newName: String) {
        viewModelScope.launch { repo.renameCategory(categoryId, newName) }
    }

    fun deleteCategory(category: CategoryEntity) {
        viewModelScope.launch { repo.deleteCategory(category) }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        viewModelScope.launch {
            _searchResults.value = repo.searchAll(query)
        }
    }

    fun importQuizletUrl(url: String, customTitle: String?, onSuccess: (String) -> Unit) {
        viewModelScope.launch {
            _isImporting.value = true
            when (val res = quizletImporter.importFromUrl(url)) {
                is ImportResult.Success -> {
                    val deck = repo.saveImportedStudySet(res.studySet, customTitle)
                    _statusMessage.value = "Imported "${deck.title}" (${res.studySet.cards.size} cards)"
                    onSuccess(deck.id)
                }
                is ImportResult.Error -> {
                    _statusMessage.value = res.message
                }
            }
            _isImporting.value = false
        }
    }

    fun importManualText(title: String, rawText: String, onSuccess: (String) -> Unit) {
        viewModelScope.launch {
            when (val res = quizletImporter.parseManualText(title, rawText)) {
                is ImportResult.Success -> {
                    val deck = repo.saveImportedStudySet(res.studySet, title)
                    _statusMessage.value = "Imported "${deck.title}" (${res.studySet.cards.size} cards)"
                    onSuccess(deck.id)
                }
                is ImportResult.Error -> {
                    _statusMessage.value = res.message
                }
            }
        }
    }

    fun exportAllBackup(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        repo.exportAllToApkj(out)
                    } ?: error("Cannot open output stream")
                }
            }.onSuccess { manifest ->
                _statusMessage.value = "Exported ${manifest.deckCount} decks (${manifest.cardCount} cards) to .apkj"
            }.onFailure { err ->
                _statusMessage.value = "Backup export failed: ${err.localizedMessage}"
            }
        }
    }

    fun exportSingleDeckBackup(deckId: String, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        repo.exportDecksToApkj(setOf(deckId), out)
                    } ?: error("Cannot open output stream")
                }
            }.onSuccess { manifest ->
                _statusMessage.value = "Exported deck (${manifest.cardCount} cards) to .apkj"
            }.onFailure { err ->
                _statusMessage.value = "Deck export failed: ${err.localizedMessage}"
            }
        }
    }

    fun inspectBackupUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        repo.inspectApkj(input)
                    } ?: error("Cannot read .apkj file")
                }
            }.onSuccess { result ->
                _inspectedBackup.value = result
            }.onFailure { err ->
                _statusMessage.value = "Invalid .apkj backup: ${err.localizedMessage}"
            }
        }
    }

    fun restoreBackup(payload: ApkjPayload, selectedDeckIds: Set<String>?) {
        viewModelScope.launch {
            val summary = repo.restoreFromPayload(payload, selectedDeckIds)
            _inspectedBackup.value = null
            _statusMessage.value = buildRestoreMessage(summary)
        }
    }

    fun clearInspectedBackup() { _inspectedBackup.value = null }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { repo.setSetting("theme_mode", mode) }
    }

    fun buildQueue(cards: List<CardEntity>): List<CardEntity> = DeckOrganizer.buildStudyQueue(cards)

    private fun buildRestoreMessage(s: ApkjRestoreSummary): String {
        return "Restored ${s.decksAdded} deck(s), ${s.cardsAdded} card(s), ${s.historyEntriesRestored} review logs" +
            if (s.decksSkippedDuplicate > 0) " (${s.decksSkippedDuplicate} duplicate deck(s) skipped)" else ""
    }
}
