package com.rush.flashcards.data.drive

import com.rush.flashcards.data.local.entity.ActivityLogEntity
import com.rush.flashcards.data.local.entity.AppSettingsEntity
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramQuestionStateEntity
import com.rush.flashcards.data.local.entity.CramSessionEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import com.rush.flashcards.data.local.entity.DiagnosticAssessmentEntity
import com.rush.flashcards.data.local.entity.DiagnosticQuestionResultEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

@Serializable
data class RushSyncPayload(
    val categories: List<CategoryEntity> = emptyList(),
    val decks: List<DeckEntity> = emptyList(),
    val cards: List<CardEntity> = emptyList(),
    val cardImages: List<CardImageEntity> = emptyList(),
    val reviewHistory: List<ReviewHistoryEntity> = emptyList(),
    val settings: List<AppSettingsEntity> = emptyList(),
    val activityLogs: List<ActivityLogEntity> = emptyList(),
    val diagnosticAssessments: List<DiagnosticAssessmentEntity> = emptyList(),
    val diagnosticQuestionResults: List<DiagnosticQuestionResultEntity> = emptyList(),
    val deckNotes: List<DeckNoteEntity> = emptyList(),
    val cramSessions: List<CramSessionEntity> = emptyList(),
    val cramQuestionStates: List<CramQuestionStateEntity> = emptyList()
)

@Serializable
data class RushSyncMetadata(
    val format: String = FORMAT_ID,
    val formatVersion: Int = CURRENT_VERSION,
    val appName: String = "RUSH",
    val exportedAt: Long = System.currentTimeMillis(),
    val deckCount: Int = 0,
    val cardCount: Int = 0,
    val historyCount: Int = 0,
    val payloadSha256: String = "",
    val apkgSha256: String = "",
    val payload: RushSyncPayload = RushSyncPayload(),
    val noteCount: Int = 0,
    val noteAttachmentCount: Int = 0
) {
    companion object {
        const val FORMAT_ID = "RUSH_APKG_SYNC_META"
        const val CURRENT_VERSION = 1
        const val EMBEDDED_ENTRY_NAME = "rush_sync_meta.json"
        const val COMPANION_SUFFIX = ".rushmeta.json"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun companionFilenameFor(apkgFilename: String): String {
            return if (apkgFilename.lowercase().endsWith(".apkg")) {
                apkgFilename.dropLast(5) + COMPANION_SUFFIX
            } else {
                apkgFilename + COMPANION_SUFFIX
            }
        }

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun sha256Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65_536)
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    md.update(buffer, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun encode(meta: RushSyncMetadata): String = json.encodeToString(meta)

        fun decode(rawJson: String): RushSyncMetadata {
            val parsed = json.decodeFromString<RushSyncMetadata>(rawJson)
            require(parsed.format == FORMAT_ID) {
                "Unsupported RUSH sync metadata format: ${parsed.format}"
            }
            if (parsed.payloadSha256.isNotBlank()) {
                val actualPayloadHash = sha256Hex(json.encodeToString(parsed.payload).toByteArray(Charsets.UTF_8))
                require(actualPayloadHash == parsed.payloadSha256) {
                    "RUSH sync metadata checksum mismatch (backup may be corrupted)."
                }
            }
            return parsed
        }

        fun computePayloadSha256(payload: RushSyncPayload): String {
            return sha256Hex(json.encodeToString(payload).toByteArray(Charsets.UTF_8))
        }
    }
}
