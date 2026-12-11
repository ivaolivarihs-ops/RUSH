package com.rush.flashcards.data.backup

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
        outputStream: OutputStream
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
        }
        return manifest
    }

    fun readArchive(inputStream: InputStream): ApkjInspectResult {
        var manifestBytes: ByteArray? = null
        var payloadBytes: ByteArray? = null

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when (entry.name) {
                    ApkjManifest.MANIFEST_ENTRY -> manifestBytes = zis.readBytes()
                    ApkjManifest.PAYLOAD_ENTRY -> payloadBytes = zis.readBytes()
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
        val categoryIds = selectedDecks.mapNotNull { it.categoryId }.toSet()
        return ApkjPayload(
            categories = fullPayload.categories.filter { it.id in categoryIds },
            decks = selectedDecks,
            cards = fullPayload.cards.filter { it.deckId in deckIdSet },
            reviewHistory = fullPayload.reviewHistory.filter { it.deckId in deckIdSet },
            settings = emptyList()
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
