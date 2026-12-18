package com.rush.flashcards.data.local

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max

data class StoredNoteAttachment(
    val fileName: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0
)

/**
 * Offline, SHA-256 content-addressed storage for Deck Notes attachments (images, PDF, DOC, DOCX).
 * Content-addressed filenames eliminate duplicate media/document copies on repeated imports or re-attachments.
 */
class NoteAttachmentStorage(private val context: Context) {
    private val attachmentDir: File by lazy {
        File(context.filesDir, "note_attachments").apply { mkdirs() }
    }

    fun getFile(fileName: String): File {
        val safeName = File(fileName.trim()).name
        if (safeName.isBlank() || safeName == "." || safeName == "..") {
            return File(attachmentDir, "__invalid_note_attachment__")
        }
        return File(attachmentDir, safeName)
    }

    fun saveImageFromUri(uri: Uri, displayNameHint: String? = null): StoredNoteAttachment {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Unable to read selected image")
        val resolvedName = displayNameHint ?: queryDisplayName(uri) ?: "note_image.webp"
        return saveImageBytes(rawBytes, resolvedName)
    }

    fun saveBitmap(bitmap: Bitmap, displayNameHint: String = "pasted_image.webp"): StoredNoteAttachment {
        val scaled = scaleDownIfNeeded(bitmap, maxDimension = 2048)
        val out = ByteArrayOutputStream()
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        scaled.compress(format, 90, out)
        val encodedBytes = out.toByteArray()
        val w = scaled.width
        val h = scaled.height
        if (scaled !== bitmap) scaled.recycle()

        val sha = sha256Hex(encodedBytes)
        val storedFileName = "img_${sha.take(32)}.webp"
        val destFile = getFile(storedFileName)
        if (!destFile.exists() || destFile.length() == 0L) {
            destFile.writeBytes(encodedBytes)
        }
        return StoredNoteAttachment(
            fileName = storedFileName,
            displayName = displayNameHint,
            mimeType = "image/webp",
            sizeBytes = encodedBytes.size.toLong(),
            sha256 = sha,
            imageWidth = w,
            imageHeight = h
        )
    }

    fun saveImageBytes(rawBytes: ByteArray, displayNameHint: String = "image.webp"): StoredNoteAttachment {
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: throw IllegalArgumentException("Unsupported image format")
        return try {
            saveBitmap(decoded, displayNameHint)
        } finally {
            decoded.recycle()
        }
    }

    fun getImageDimensions(fileName: String): Pair<Int, Int> {
        val file = getFile(fileName)
        if (!file.exists()) return 0 to 0
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0)
    }

    fun saveDocumentFromUri(
        uri: Uri,
        fallbackDisplayName: String = "document",
        mimeTypeHint: String? = null
    ): StoredNoteAttachment {
        val displayName = (queryDisplayName(uri) ?: fallbackDisplayName).trim().ifBlank { fallbackDisplayName }
        val rawMime = context.contentResolver.getType(uri)
        val nameInferredMime = inferMimeTypeFromName(displayName)
        val resolvedMime = when {
            !rawMime.isNullOrBlank() && !rawMime.equals("application/octet-stream", ignoreCase = true) -> rawMime
            nameInferredMime != "application/octet-stream" -> nameInferredMime
            !mimeTypeHint.isNullOrBlank() -> mimeTypeHint
            else -> nameInferredMime
        }
        val ext = inferExtension(displayName, resolvedMime)

        val tempFile = File.createTempFile("note_doc_", ".tmp", context.cacheDir)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { fos ->
                    val buffer = ByteArray(65_536)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        md.update(buffer, 0, read)
                        fos.write(buffer, 0, read)
                        totalBytes += read
                    }
                }
            } ?: throw IllegalArgumentException("Unable to open document URI")

            val sha = md.digest().joinToString("") { "%02x".format(it) }
            val storedFileName = "doc_${sha.take(32)}.$ext"
            val destFile = getFile(storedFileName)
            if (!destFile.exists() || destFile.length() == 0L) {
                tempFile.copyTo(destFile, overwrite = true)
            }
            return StoredNoteAttachment(
                fileName = storedFileName,
                displayName = displayName,
                mimeType = resolvedMime,
                sizeBytes = totalBytes,
                sha256 = sha
            )
        } finally {
            tempFile.delete()
        }
    }

    fun findExistingFileBySha256(sha256: String, preferredExtension: String? = null): File? {
        val normalizedSha = sha256.trim().lowercase()
        if (normalizedSha.length < 16) return null
        val shortHash = normalizedSha.take(32)
        val ext = preferredExtension?.trim()?.lowercase()?.filter { it.isLetterOrDigit() }.orEmpty()
        if (ext.isNotBlank()) {
            val fastCandidates = listOf(
                getFile("doc_$shortHash.$ext"),
                getFile("img_$shortHash.$ext")
            )
            for (candidate in fastCandidates) {
                if (candidate.exists() && candidate.length() > 0L) {
                    val actual = runCatching { sha256Hex(candidate.readBytes()) }.getOrNull()
                    if (actual.equals(normalizedSha, ignoreCase = true)) {
                        return candidate
                    }
                }
            }
        }
        val matchingByName = attachmentDir.listFiles()?.firstOrNull { file ->
            file.isFile && file.length() > 0L && file.name.contains(shortHash, ignoreCase = true)
        }
        if (matchingByName != null) {
            val actual = runCatching { sha256Hex(matchingByName.readBytes()) }.getOrNull()
            if (actual.equals(normalizedSha, ignoreCase = true)) {
                return matchingByName
            }
        }
        return null
    }

    /**
     * Validates attachment integrity against [expectedSha256] (if provided) and deduplicates against
     * existing content-addressed files on disk so repeated APKG imports or Drive syncs never create
     * duplicate attachment copies. Returns `null` if bytes are empty or fail checksum validation.
     */
    fun saveValidatedAttachmentBytes(
        bytes: ByteArray,
        preferredFileName: String,
        displayName: String = preferredFileName,
        mimeType: String = "",
        expectedSha256: String? = null
    ): StoredNoteAttachment? {
        if (bytes.isEmpty()) return null
        val actualSha = sha256Hex(bytes)
        if (!expectedSha256.isNullOrBlank() && !actualSha.equals(expectedSha256.trim(), ignoreCase = true)) {
            return null
        }

        val safePreferred = File(preferredFileName).name
        val resolvedMime = mimeType.ifBlank { inferMimeTypeFromName(displayName.ifBlank { safePreferred }) }
        val ext = safePreferred.substringAfterLast('.', inferExtension(displayName, resolvedMime))
            .lowercase()
            .filter { it.isLetterOrDigit() }
            .ifBlank { inferExtension(displayName, resolvedMime) }

        val existing = findExistingFileBySha256(actualSha, ext)
        val resolvedName = if (existing != null) {
            existing.name
        } else {
            val prefix = if (resolvedMime.startsWith("image/", ignoreCase = true)) "img" else "doc"
            val candidateName = if (safePreferred.isNotBlank() && !safePreferred.contains("/")) {
                safePreferred
            } else {
                "${prefix}_${actualSha.take(32)}.$ext"
            }
            val candidateFile = getFile(candidateName)
            if (candidateFile.exists() && candidateFile.length() > 0L) {
                val existingHash = runCatching { sha256Hex(candidateFile.readBytes()) }.getOrNull()
                if (existingHash.equals(actualSha, ignoreCase = true)) {
                    candidateName
                } else {
                    "${prefix}_${actualSha.take(32)}.$ext"
                }
            } else {
                candidateName
            }
        }

        val destFile = getFile(resolvedName)
        if (!destFile.exists() || destFile.length() == 0L) {
            destFile.writeBytes(bytes)
        }
        val (w, h) = if (resolvedMime.startsWith("image/", ignoreCase = true)) {
            getImageDimensions(resolvedName)
        } else {
            0 to 0
        }
        return StoredNoteAttachment(
            fileName = resolvedName,
            displayName = displayName.ifBlank { resolvedName },
            mimeType = resolvedMime,
            sizeBytes = bytes.size.toLong(),
            sha256 = actualSha,
            imageWidth = w,
            imageHeight = h
        )
    }

    fun saveRawBytes(
        bytes: ByteArray,
        preferredFileName: String,
        displayName: String,
        mimeType: String
    ): StoredNoteAttachment {
        val sha = sha256Hex(bytes)
        val safePreferred = File(preferredFileName).name
        val ext = safePreferred.substringAfterLast('.', inferExtension(displayName, mimeType))
            .lowercase()
            .ifBlank { "bin" }
        val resolvedName = if (safePreferred.isNotBlank() && !safePreferred.contains("/")) {
            safePreferred
        } else {
            val prefix = if (mimeType.startsWith("image/")) "img" else "doc"
            "${prefix}_${sha.take(32)}.$ext"
        }
        val destFile = getFile(resolvedName)
        if (!destFile.exists() || destFile.length() == 0L) {
            destFile.writeBytes(bytes)
        }
        val (w, h) = if (mimeType.startsWith("image/")) getImageDimensions(resolvedName) else (0 to 0)
        return StoredNoteAttachment(
            fileName = resolvedName,
            displayName = displayName,
            mimeType = mimeType,
            sizeBytes = bytes.size.toLong(),
            sha256 = sha,
            imageWidth = w,
            imageHeight = h
        )
    }

    fun openExternally(fileName: String, mimeType: String): Boolean {
        val file = getFile(fileName)
        if (!file.isFile || !file.exists()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { inferMimeTypeFromName(file.name) })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun cleanupUnreferenced(referencedFileNames: Set<String>) {
        runCatching {
            attachmentDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name !in referencedFileNames) {
                    file.delete()
                }
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = max(w, h)
        if (longest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / longest.toFloat()
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    companion object {
        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun inferMimeTypeFromName(name: String): String {
            return when (name.substringAfterLast('.', "").lowercase()) {
                "pdf" -> "application/pdf"
                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "doc" -> "application/msword"
                "txt" -> "text/plain"
                "md", "markdown" -> "text/markdown"
                "csv" -> "text/csv"
                "rtf" -> "application/rtf"
                "webp" -> "image/webp"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                else -> "application/octet-stream"
            }
        }

        fun inferExtension(displayName: String, mimeType: String): String {
            val fromName = displayName.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }
            if (fromName.isNotBlank()) return fromName
            return when (mimeType.lowercase()) {
                "application/pdf" -> "pdf"
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
                "application/msword", "application/vnd.ms-word" -> "doc"
                "text/plain" -> "txt"
                "text/markdown", "text/x-markdown" -> "md"
                "text/csv", "text/comma-separated-values" -> "csv"
                "application/rtf", "text/rtf" -> "rtf"
                "image/webp" -> "webp"
                "image/png" -> "png"
                "image/jpeg" -> "jpg"
                else -> "bin"
            }
        }
    }
}
