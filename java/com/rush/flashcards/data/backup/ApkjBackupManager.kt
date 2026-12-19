package com.rush.flashcards.data.backup

import com.rush.flashcards.data.local.CardImageStorage
import com.rush.flashcards.data.local.NoteAttachmentStorage
import com.rush.flashcards.data.local.entity.NoteRichCodec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ApkjBackupManager(
    private val json: Json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) {
    fun writeArchive(
        payload: ApkjPayload,
        scope: ExportScope,
        outputStream: OutputStream,
        imageStorage: CardImageStorage? = null,
        noteAttachmentStorage: NoteAttachmentStorage? = null
    ): ApkjManifest {
        val payloadJson = json.encodeToString(payload)
        val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8)
        val checksum = sha256Hex(payloadBytes)

        val manifest = ApkjManifest(
            scope = scope,
            deckCount = payload.decks.size,
            cardCount = payload.cards.size,
            historyCount = payload.reviewHistory.size,
            payloadSha256 = checksum
        )
        val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)

        ZipOutputStream(outputStream).use { zos ->
            zos.putNextEntry(ZipEntry(ApkjManifest.MANIFEST_ENTRY))
            zos.write(manifestBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(ApkjManifest.PAYLOAD_ENTRY))
            zos.write(payloadBytes)
            zos.closeEntry()

            if (imageStorage != null) {
                val exportedNames = mutableSetOf<String>()
                payload.cardImages.forEach { img ->
                    if (exportedNames.add(img.fileName)) {
                        val file = imageStorage.getFile(img.fileName)
                        if (file.exists()) {
                            zos.putNextEntry(ZipEntry("images/${img.fileName}"))
                            file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                }
            }

            if (noteAttachmentStorage != null && payload.deckNotes.isNotEmpty()) {
                val exportedNoteFiles = mutableSetOf<String>()
                payload.deckNotes.forEach { note ->
                    val doc = NoteRichCodec.decode(note.contentJson)
                    NoteRichCodec.extractAttachmentFileNames(doc).forEach { fileName ->
                        if (exportedNoteFiles.add(fileName)) {
                            val file = noteAttachmentStorage.getFile(fileName)
                            if (file.exists()) {
                                zos.putNextEntry(ZipEntry("note_attachments/$fileName"))
                                file.inputStream().use { it.copyTo(zos) }
                                zos.closeEntry()
                            }
                        }
                    }
                }
            }
        }
        return manifest
    }

    fun readArchive(
        inputStream: InputStream,
        imageStorage: CardImageStorage? = null,
        noteAttachmentStorage: NoteAttachmentStorage? = null
    ): ApkjInspectResult {
        var manifestBytes: ByteArray? = null
        var payloadBytes: ByteArray? = null

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when {
                    entry.name == ApkjManifest.MANIFEST_ENTRY -> manifestBytes = zis.readBytes()
                    entry.name == ApkjManifest.PAYLOAD_ENTRY -> payloadBytes = zis.readBytes()
                    entry.name.startsWith("images/") && imageStorage != null -> {
                        val fileName = entry.name.removePrefix("images/")
                        if (fileName.isNotBlank() && !fileName.contains("/") && !fileName.contains("..")) {
                            val target = imageStorage.getFile(fileName)
                            if (!target.exists() || target.length() == 0L) {
                                target.outputStream().use { zis.copyTo(it) }
                            }
                        }
                    }
                    entry.name.startsWith("note_attachments/") && noteAttachmentStorage != null -> {
                        val fileName = entry.name.removePrefix("note_attachments/")
                        if (fileName.isNotBlank() && !fileName.contains("/") && !fileName.contains("\\") && !fileName.contains("..")) {
                            val target = noteAttachmentStorage.getFile(fileName)
                            if (!target.exists() || target.length() == 0L) {
                                target.outputStream().use { zis.copyTo(it) }
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val mBytes = manifestBytes ?: throw IllegalArgumentException("Invalid .apkj archive: missing manifest.json")
        val pBytes = payloadBytes ?: throw IllegalArgumentException("Invalid .apkj archive: missing payload.json")

        val manifest = json.decodeFromString<ApkjManifest>(mBytes.toString(Charsets.UTF_8))
        require(manifest.format == ApkjManifest.FORMAT_ID) {
            "Unsupported archive format: ${manifest.format}"
        }
        if (manifest.payloadSha256.isNotBlank()) {
            val actualHash = sha256Hex(pBytes)
            require(actualHash == manifest.payloadSha256) {
                "Archive integrity check failed (checksum mismatch)."
            }
        }

        val payload = json.decodeFromString<ApkjPayload>(pBytes.toString(Charsets.UTF_8))
        return ApkjInspectResult(manifest = manifest, payload = payload)
    }

    fun filterPayloadForDecks(fullPayload: ApkjPayload, selectedDeckIds: Set<String>): ApkjPayload {
        val selectedDecks = fullPayload.decks.filter { it.id in selectedDeckIds }
        val deckIdSet = selectedDecks.map { it.id }.toSet()
        val scopedCards = fullPayload.cards.filter { it.deckId in deckIdSet }
        val scopedCardIds = scopedCards.map { it.id }.toSet()
        val catById = fullPayload.categories.associateBy { it.id }
        val categoryIds = (
            selectedDecks.mapNotNull { it.categoryId } +
                scopedCards.mapNotNull { it.categoryId }
            ).toMutableSet()
        val catQueue = ArrayDeque(categoryIds)
        while (catQueue.isNotEmpty()) {
            val cid = catQueue.removeFirst()
            val parentId = catById[cid]?.parentCategoryId
            if (parentId != null && categoryIds.add(parentId)) {
                catQueue.add(parentId)
            }
        }
        return ApkjPayload(
            categories = fullPayload.categories.filter { it.id in categoryIds },
            decks = selectedDecks,
            cards = scopedCards,
            cardImages = fullPayload.cardImages.filter { it.cardId in scopedCardIds },
            reviewHistory = fullPayload.reviewHistory.filter { it.deckId in deckIdSet },
            settings = emptyList(),
            diagnosticAssessments = emptyList(),
            diagnosticQuestionResults = emptyList(),
            deckNotes = fullPayload.deckNotes.filter { it.deckId in deckIdSet },
            cramSessions = fullPayload.cramSessions.filter { it.deckId in deckIdSet },
            cramQuestionStates = run {
                val sessionIds = fullPayload.cramSessions.filter { it.deckId in deckIdSet }.map { it.id }.toSet()
                fullPayload.cramQuestionStates.filter { it.sessionId in sessionIds }
            }
        )
    }

    fun writeToByteArray(payload: ApkjPayload, scope: ExportScope): ByteArray {
        val baos = ByteArrayOutputStream()
        writeArchive(payload, scope, baos)
        return baos.toByteArray()
    }

    fun readFromByteArray(bytes: ByteArray): ApkjInspectResult =
        readArchive(ByteArrayInputStream(bytes))

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
