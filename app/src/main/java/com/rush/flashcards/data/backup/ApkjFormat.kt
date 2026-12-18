package com.rush.flashcards.data.backup

import com.rush.flashcards.data.local.entity.*
import kotlinx.serialization.Serializable

@Serializable
data class ApkjManifest(
    val format: String = FORMAT_ID,
    val formatVersion: Int = CURRENT_VERSION,
    val appName: String = "RUSH",
    val exportedAt: Long = System.currentTimeMillis(),
    val scope: ExportScope = ExportScope.FULL,
    val deckCount: Int = 0,
    val cardCount: Int = 0,
    val historyCount: Int = 0,
    val payloadSha256: String = ""
) {
    companion object {
        const val FORMAT_ID = "RUSH_APKJ_ARCHIVE"
        const val CURRENT_VERSION = 2
        const val MANIFEST_ENTRY = "manifest.json"
        const val PAYLOAD_ENTRY = "payload.json"
    }
}

enum class ExportScope { FULL, SELECTED_DECKS }

@Serializable
data class ApkjPayload(
    val categories: List<CategoryEntity> = emptyList(),
    val decks: List<DeckEntity> = emptyList(),
    val cards: List<CardEntity> = emptyList(),
    val cardImages: List<CardImageEntity> = emptyList(),
    val reviewHistory: List<ReviewHistoryEntity> = emptyList(),
    val settings: List<AppSettingsEntity> = emptyList(),
    val diagnosticAssessments: List<DiagnosticAssessmentEntity> = emptyList(),
    val diagnosticQuestionResults: List<DiagnosticQuestionResultEntity> = emptyList(),
    val deckNotes: List<DeckNoteEntity> = emptyList(),
    val cramSessions: List<CramSessionEntity> = emptyList(),
    val cramQuestionStates: List<CramQuestionStateEntity> = emptyList()
)

data class ApkjInspectResult(
    val manifest: ApkjManifest,
    val payload: ApkjPayload
)

data class ApkjRestoreSummary(
    val decksAdded: Int,
    val decksSkippedDuplicate: Int,
    val cardsAdded: Int,
    val historyEntriesRestored: Int,
    val categoriesAdded: Int,
    val notesRestored: Int = 0
)
