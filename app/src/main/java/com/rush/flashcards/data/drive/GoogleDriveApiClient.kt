package com.rush.flashcards.data.drive

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

class GoogleDriveApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    companion object {
        private const val DRIVE_API_BASE = "https://www.googleapis.com/drive/v3"
        private const val DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
        private val OCTET_MEDIA_TYPE = "application/octet-stream".toMediaType()
    }

    fun verifyFolder(folderId: String, accessToken: String): DriveFolderInfo {
        val url = "$DRIVE_API_BASE/files/${encode(folderId)}" +
            "?fields=id,name,mimeType,trashed,capabilities(canAddChildren)&supportsAllDrives=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val body = executeForString(request)
        val obj = json.parseToJsonElement(body).jsonObject
        val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull
        val trashed = obj["trashed"]?.jsonPrimitive?.booleanOrNull ?: false
        if (trashed) {
            throw DriveApiException.NotFound("This Google Drive folder is in the Trash.")
        }
        if (mime != FOLDER_MIME) {
            throw DriveApiException.ApiError("The pasted link does not point to a Google Drive folder.")
        }
        val canEdit = obj["capabilities"]?.jsonObject?.get("canAddChildren")?.jsonPrimitive?.booleanOrNull ?: true
        return DriveFolderInfo(
            id = obj["id"]?.jsonPrimitive?.contentOrNull ?: folderId,
            name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "RUSH Backups",
            canEdit = canEdit
        )
    }

    fun listBackupFiles(folderId: String, accessToken: String): List<DriveBackupFile> {
        val query = "'$folderId' in parents and trashed = false"
        val url = "$DRIVE_API_BASE/files" +
            "?q=${encode(query)}" +
            "&fields=${encode("files(id,name,mimeType,size,modifiedTime,md5Checksum)")}" +
            "&orderBy=${encode("modifiedTime desc")}" +
            "&pageSize=100" +
            "&supportsAllDrives=true&includeItemsFromAllDrives=true"

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val body = executeForString(request)
        val root = json.parseToJsonElement(body).jsonObject
        val filesArr = root["files"]?.jsonArray ?: return emptyList()

        val metaFileIdsByName = mutableMapOf<String, String>()
        filesArr.forEach { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            if (name.lowercase().endsWith(RushSyncMetadata.COMPANION_SUFFIX)) {
                metaFileIdsByName[name] = id
            }
        }

        return filesArr.mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (!name.lowercase().endsWith(".apkg")) return@mapNotNull null

            val size = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val modStr = obj["modifiedTime"]?.jsonPrimitive?.contentOrNull
            val modMs = modStr?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
            val md5 = obj["md5Checksum"]?.jsonPrimitive?.contentOrNull
            val companionName = RushSyncMetadata.companionFilenameFor(name)
            DriveBackupFile(
                id = id,
                name = name,
                type = DriveBackupFileType.APKG,
                sizeBytes = size,
                modifiedAtMs = modMs,
                md5Checksum = md5,
                companionMetaFileId = metaFileIdsByName[companionName]
            )
        }
    }

    fun listCompanionMetaFiles(folderId: String, accessToken: String): Map<String, String> {
        val query = "'$folderId' in parents and trashed = false"
        val url = "$DRIVE_API_BASE/files" +
            "?q=${encode(query)}" +
            "&fields=${encode("files(id,name)")}" +
            "&pageSize=100" +
            "&supportsAllDrives=true&includeItemsFromAllDrives=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        val body = executeForString(request)
        val root = json.parseToJsonElement(body).jsonObject
        val filesArr = root["files"]?.jsonArray ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        filesArr.forEach { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            if (name.lowercase().endsWith(RushSyncMetadata.COMPANION_SUFFIX)) {
                map[name] = id
            }
        }
        return map
    }

    fun uploadOrUpdateFile(
        folderId: String,
        existingFileId: String?,
        fileName: String,
        localFile: File,
        accessToken: String,
        mediaType: String = "application/octet-stream"
    ): DriveBackupFile {
        val metadataJson = if (existingFileId == null) {
            buildJsonObject {
                put("name", fileName)
                putJsonArray("parents") { add(kotlinx.serialization.json.JsonPrimitive(folderId)) }
            }.toString()
        } else {
            buildJsonObject {
                put("name", fileName)
            }.toString()
        }

        val bodyMediaType = if (mediaType.contains("json")) JSON_MEDIA_TYPE else OCTET_MEDIA_TYPE
        val multipart = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .addPart(localFile.asRequestBody(bodyMediaType))
            .build()

        val fields = encode("id,name,size,modifiedTime,md5Checksum")
        val reqBuilder = Request.Builder()
            .header("Authorization", "Bearer $accessToken")

        val request = if (existingFileId == null) {
            reqBuilder
                .url("$DRIVE_UPLOAD_BASE/files?uploadType=multipart&fields=$fields&supportsAllDrives=true")
                .post(multipart)
                .build()
        } else {
            reqBuilder
                .url("$DRIVE_UPLOAD_BASE/files/${encode(existingFileId)}?uploadType=multipart&fields=$fields&supportsAllDrives=true")
                .patch(multipart)
                .build()
        }

        val body = executeForString(request)
        val obj = json.parseToJsonElement(body).jsonObject
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: existingFileId.orEmpty()
        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: fileName
        val size = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: localFile.length()
        val modStr = obj["modifiedTime"]?.jsonPrimitive?.contentOrNull
        val modMs = modStr?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: System.currentTimeMillis()
        val md5 = obj["md5Checksum"]?.jsonPrimitive?.contentOrNull
        return DriveBackupFile(
            id = id,
            name = name,
            type = DriveBackupFileType.APKG,
            sizeBytes = size,
            modifiedAtMs = modMs,
            md5Checksum = md5
        )
    }

    fun downloadFile(fileId: String, destFile: File, accessToken: String): File {
        val url = "$DRIVE_API_BASE/files/${encode(fileId)}?alt=media&supportsAllDrives=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val tempFile = File(destFile.parentFile ?: destFile.absoluteFile.parentFile, "${destFile.name}.download.tmp")
        try {
            client.newCall(request).execute().use { response ->
                mapHttpErrorIfNeeded(response.code, response.message)
                val body = response.body ?: throw DriveApiException.ApiError("Empty response body from Google Drive")
                FileOutputStream(tempFile).use { fos ->
                    body.byteStream().use { input ->
                        input.copyTo(fos)
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            return destFile
        } catch (e: DriveApiException) {
            tempFile.delete()
            throw e
        } catch (e: IOException) {
            tempFile.delete()
            throw DriveApiException.Network("Network error during Google Drive download: ${e.localizedMessage}", e)
        }
    }

    private fun executeForString(request: Request): String {
        try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = extractErrorMessage(raw).ifBlank { response.message }
                    mapHttpErrorIfNeeded(response.code, detail)
                }
                return raw
            }
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException.Network("Network error: ${e.localizedMessage}", e)
        }
    }

    private fun mapHttpErrorIfNeeded(code: Int, detail: String) {
        when (code) {
            in 200..299 -> return
            401 -> throw DriveApiException.Unauthorized("Google Drive authorization expired ($detail)")
            403 -> throw DriveApiException.Forbidden("Access denied: $detail")
            404 -> throw DriveApiException.NotFound("Folder or file not found in Google Drive ($detail)")
            else -> throw DriveApiException.ApiError("Google Drive error ($code): $detail")
        }
    }

    private fun extractErrorMessage(rawJson: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
        }.getOrDefault("")
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
