package com.rush.flashcards.data.export

import android.database.sqlite.SQLiteDatabase
import com.rush.flashcards.data.local.CardImageStorage
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.DeckEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class DetectedPackageType {
    APKG,
    APKJ,
    TEXT_OR_OTHER
}

data class ApkgExportSummary(
    val deckCount: Int,
    val cardCount: Int,
    val imageCount: Int
)

data class ImportedApkgCard(
    val front: String,
    val back: String,
    val frontImageFiles: List<String> = emptyList(),
    val backImageFiles: List<String> = emptyList()
)

data class ImportedApkgDeck(
    val fullPathName: String,
    val mainDeckTitle: String?,
    val title: String,
    val cards: List<ImportedApkgCard>,
    val pathSegments: List<String> = emptyList()
)

class ApkgPackageManager(
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    /**
     * Inspects ZIP entries by content so .apkg files are recognized even if the file name
     * or content URI lacks an extension or was picked from a generic picker.
     */
    fun detectPackageType(inputStream: InputStream): DetectedPackageType {
        return runCatching {
            val zis = ZipInputStream(inputStream)
            var entry = zis.nextEntry
            var hasAnkiDb = false
            var hasApkjManifest = false
            while (entry != null) {
                when (entry.name) {
                    "collection.anki2", "collection.anki21", "collection.anki21b" -> hasAnkiDb = true
                    "manifest.json", "payload.json" -> hasApkjManifest = true
                }
                if (hasAnkiDb) return@runCatching DetectedPackageType.APKG
                zis.closeEntry()
                entry = zis.nextEntry
            }
            when {
                hasAnkiDb -> DetectedPackageType.APKG
                hasApkjManifest -> DetectedPackageType.APKJ
                else -> DetectedPackageType.TEXT_OR_OTHER
            }
        }.getOrDefault(DetectedPackageType.TEXT_OR_OTHER)
    }

    fun exportToApkg(
        decks: List<DeckEntity>,
        cardsByDeck: Map<String, List<CardEntity>>,
        imagesByCard: Map<String, List<CardImageEntity>>,
        imageStorage: CardImageStorage?,
        cacheDir: File,
        outputStream: OutputStream
    ): ApkgExportSummary {
        val tempDbFile = File.createTempFile("rush_apkg_", ".anki2", cacheDir)
        val nowMs = System.currentTimeMillis()
        val nowSec = nowMs / 1000L
        val modelId = 1700000000001L
        val mediaEntries = mutableListOf<Pair<String, File>>()
        val mediaNameSeen = mutableSetOf<String>()
        var totalCards = 0

        try {
            val db = SQLiteDatabase.openOrCreateDatabase(tempDbFile, null)
            try {
                createAnkiSchema(db)

                val decksById = decks.associateBy { it.id }
                val decksJson = buildJsonObject {
                    put("1", buildDeckJson(1L, "Default", "", nowSec))
                    decks.forEachIndexed { idx, deck ->
                        val did = 1700000100000L + idx
                        val crumbs = DeckOrganizer.buildBreadcrumbs(deck.id, decks)
                        val fullAnkiName = if (crumbs.isNotEmpty()) crumbs.joinToString("::") { it.title } else deck.title
                        put(did.toString(), buildDeckJson(did, fullAnkiName, deck.description, nowSec))
                    }
                }

                val modelsJson = buildModelsJson(modelId, nowSec)
                val confJson = buildConfJson()
                val dconfJson = buildDconfJson(nowSec)

                db.execSQL(
                    "INSERT INTO col (id, crt, mod, scm, ver, dty, usn, ls, conf, models, decks, dconf, tags) VALUES (1, ?, ?, ?, 11, 0, 0, 0, ?, ?, ?, ?, '{}')",
                    arrayOf<Any>(
                        nowSec,
                        nowMs,
                        nowMs,
                        confJson.toString(),
                        modelsJson.toString(),
                        decksJson.toString(),
                        dconfJson.toString()
                    )
                )

                var noteSeq = 0L
                db.beginTransaction()
                try {
                    decks.forEachIndexed { deckIdx, deck ->
                        val did = 1700000100000L + deckIdx
                        val deckCards = cardsByDeck[deck.id].orEmpty()
                        deckCards.forEach { card ->
                            noteSeq++
                            val nid = nowMs + noteSeq
                            val cid = nowMs + 100_000L + noteSeq

                            val cardImages = imagesByCard[card.id].orEmpty()
                            val frontImgs = cardImages.filter { it.side == CardSide.FRONT }
                            val backImgs = cardImages.filter { it.side == CardSide.BACK }

                            if (imageStorage != null) {
                                (frontImgs + backImgs).forEach { img ->
                                    val f = imageStorage.getFile(img.fileName)
                                    if (f.exists() && mediaNameSeen.add(img.fileName)) {
                                        mediaEntries.add(img.fileName to f)
                                    }
                                }
                            }

                            val frontHtml = buildAnkiFieldHtml(card.front, frontImgs)
                            val backBase = if (card.notes.isNotBlank()) {
                                "${card.back}\n\n${card.notes}"
                            } else {
                                card.back
                            }
                            val backHtml = buildAnkiFieldHtml(backBase, backImgs)
                            val flds = "$frontHtml\u001f$backHtml"
                            val sfld = stripFormattingForSortField(card.front)
                            val csum = fieldChecksum(sfld)
                            val guid = card.id.replace("-", "").take(10).ifBlank {
                                UUID.randomUUID().toString().replace("-", "").take(10)
                            }

                            db.execSQL(
                                "INSERT INTO notes (id, guid, mid, mod, usn, tags, flds, sfld, csum, flags, data) VALUES (?, ?, ?, ?, -1, '', ?, ?, ?, 0, '')",
                                arrayOf<Any>(nid, guid, modelId, nowSec, flds, sfld, csum)
                            )

                            val (ankiType, ankiQueue) = when (card.status) {
                                CardStatus.NEW -> 0 to 0
                                CardStatus.LEARNING, CardStatus.RELEARNING -> 1 to 1
                                CardStatus.REVIEW -> 2 to 2
                            }
                            val ivl = card.intervalDays.toInt().coerceAtLeast(0)
                            val due = if (ankiType == 0) noteSeq else 1L

                            db.execSQL(
                                "INSERT INTO cards (id, nid, did, ord, mod, usn, type, queue, due, ivl, factor, reps, lapses, left, odue, odid, flags, data) VALUES (?, ?, ?, 0, ?, -1, ?, ?, ?, ?, 2500, ?, ?, 0, 0, 0, 0, '')",
                                arrayOf<Any>(cid, nid, did, nowSec, ankiType, ankiQueue, due, ivl, card.reviewCount, card.lapses)
                            )
                            totalCards++
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } finally {
                db.close()
            }

            val mediaMapJson = buildJsonObject {
                mediaEntries.forEachIndexed { idx, (name, _) ->
                    put(idx.toString(), name)
                }
            }.toString()

            ZipOutputStream(outputStream).use { zos ->
                zos.putNextEntry(ZipEntry("collection.anki2"))
                tempDbFile.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("media"))
                zos.write(mediaMapJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                mediaEntries.forEachIndexed { idx, (_, file) ->
                    zos.putNextEntry(ZipEntry(idx.toString()))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }

            return ApkgExportSummary(
                deckCount = decks.size,
                cardCount = totalCards,
                imageCount = mediaEntries.size
            )
        } finally {
            tempDbFile.delete()
        }
    }

    fun importFromApkg(
        inputStream: InputStream,
        imageStorage: CardImageStorage?,
        cacheDir: File
    ): List<ImportedApkgDeck> {
        val tempDir = File(cacheDir, "rush_apkg_import_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            var db2File: File? = null
            var db21File: File? = null
            var has21b = false
            var mediaJsonStr = "{}"
            val numberedMediaFiles = mutableMapOf<String, File>()

            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    when {
                        name == "collection.anki21" -> {
                            val out = File(tempDir, "collection.anki21")
                            out.outputStream().use { zis.copyTo(it) }
                            db21File = out
                        }
                        name == "collection.anki2" -> {
                            val out = File(tempDir, "collection.anki2")
                            out.outputStream().use { zis.copyTo(it) }
                            db2File = out
                        }
                        name == "collection.anki21b" -> {
                            has21b = true
                        }
                        name == "media" -> {
                            mediaJsonStr = zis.readBytes().toString(Charsets.UTF_8)
                        }
                        name.all { it.isDigit() } && name.isNotEmpty() -> {
                            val out = File(tempDir, "media_$name")
                            out.outputStream().use { zis.copyTo(it) }
                            numberedMediaFiles[name] = out
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val chosenDb = listOfNotNull(db21File, db2File).firstOrNull { it.exists() && it.length() > 16_384L }
                ?: db21File?.takeIf { it.exists() && it.length() > 0L }
                ?: db2File?.takeIf { it.exists() && it.length() > 0L }
                ?: if (has21b) {
                    throw IllegalArgumentException(
                        "This .apkg uses Anki's newer compressed collection.anki21b format. In Anki Desktop or AnkiDroid, export with 'Support older Anki versions' enabled."
                    )
                } else {
                    throw IllegalArgumentException("Invalid .apkg package: missing Anki collection database.")
                }

            val mediaIndexToOriginalName = runCatching {
                json.parseToJsonElement(mediaJsonStr).jsonObject.mapValues { it.value.jsonPrimitive.content }
            }.getOrDefault(emptyMap())

            val originalNameToStoredFile = mutableMapOf<String, String>()
            if (imageStorage != null) {
                mediaIndexToOriginalName.forEach { (idxKey, origName) ->
                    val mediaFile = numberedMediaFiles[idxKey]
                    if (mediaFile != null && mediaFile.exists()) {
                        runCatching {
                            val uri = android.net.Uri.fromFile(mediaFile)
                            val savedName = imageStorage.saveFromUri(uri)
                            originalNameToStoredFile[origName] = savedName
                        }
                    }
                }
            }

            val deckNames = mutableMapOf<Long, String>()
            val cardsByDeckPath = linkedMapOf<String, MutableList<ImportedApkgCard>>()
            val seenNotePerDeck = mutableSetOf<Pair<String, Long>>()

            val db = SQLiteDatabase.openDatabase(chosenDb.path, null, SQLiteDatabase.OPEN_READONLY)
            try {
                // Support both Anki 2.0/2.1 (`col.decks` JSON) and newer `decks` table if present
                runCatching {
                    db.rawQuery("SELECT decks FROM col LIMIT 1", null).use { c ->
                        if (c.moveToFirst()) {
                            val decksStr = c.getString(0)
                            val obj = json.parseToJsonElement(decksStr).jsonObject
                            obj.forEach { (k, v) ->
                                val did = k.toLongOrNull() ?: return@forEach
                                val dName = (v as? JsonObject)?.get("name")?.jsonPrimitive?.content ?: "Imported Deck"
                                deckNames[did] = dName
                            }
                        }
                    }
                }
                if (deckNames.isEmpty()) {
                    runCatching {
                        db.rawQuery("SELECT id, name FROM decks", null).use { c ->
                            while (c.moveToNext()) {
                                deckNames[c.getLong(0)] = c.getString(1).replace("\u001f", "::")
                            }
                        }
                    }
                }

                db.rawQuery(
                    "SELECT n.id, n.flds, c.did FROM cards c INNER JOIN notes n ON n.id = c.nid ORDER BY c.id ASC",
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val nid = cursor.getLong(0)
                        val flds = cursor.getString(1).orEmpty()
                        val did = cursor.getLong(2)
                        val deckPath = deckNames[did]?.takeIf { it.isNotBlank() } ?: "Imported Anki Deck"
                        if (!seenNotePerDeck.add(deckPath to nid)) continue

                        val parts = flds.split("\u001f")
                        val rawFront = parts.getOrNull(0).orEmpty()
                        val rawBack = parts.getOrNull(1).orEmpty()

                        // Detect Anki's built-in upgrade stub when only anki21b had real cards
                        if (has21b && rawFront.contains("Please update to the latest Anki version", ignoreCase = true)) {
                            throw IllegalArgumentException(
                                "This .apkg uses Anki's newer compressed collection.anki21b format. Re-export from Anki with 'Support older Anki versions' enabled."
                            )
                        }

                        val frontImgs = extractImgTags(rawFront).mapNotNull { originalNameToStoredFile[it] }
                        val backImgs = extractImgTags(rawBack).mapNotNull { originalNameToStoredFile[it] }

                        val frontText = htmlToRushText(rawFront).ifBlank { if (frontImgs.isNotEmpty()) "[Image]" else "" }
                        val backText = htmlToRushText(rawBack).ifBlank { if (backImgs.isNotEmpty()) "[Image]" else "" }

                        if (frontText.isNotBlank() && backText.isNotBlank()) {
                            cardsByDeckPath.getOrPut(deckPath) { mutableListOf() }.add(
                                ImportedApkgCard(
                                    front = frontText,
                                    back = backText,
                                    frontImageFiles = frontImgs,
                                    backImageFiles = backImgs
                                )
                            )
                        }
                    }
                }
            } finally {
                db.close()
            }

            return cardsByDeckPath.entries
                .filter { it.value.isNotEmpty() }
                .map { (fullPath, cards) ->
                    val segments = fullPath.split("::").map { it.trim() }.filter { it.isNotBlank() }
                    val mainTitle = if (segments.size >= 2) segments.first() else null
                    val leafTitle = segments.lastOrNull() ?: fullPath
                    ImportedApkgDeck(
                        fullPathName = fullPath,
                        mainDeckTitle = mainTitle,
                        title = leafTitle,
                        cards = cards,
                        pathSegments = if (segments.isNotEmpty()) segments else listOf(fullPath)
                    )
                }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun createAnkiSchema(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE col (
                id integer primary key, crt integer not null, mod integer not null,
                scm integer not null, ver integer not null, dty integer not null,
                usn integer not null, ls integer not null, conf text not null,
                models text not null, decks text not null, dconf text not null, tags text not null
            )"""
        )
        db.execSQL(
            """CREATE TABLE notes (
                id integer primary key, guid text not null, mid integer not null,
                mod integer not null, usn integer not null, tags text not null,
                flds text not null, sfld integer not null, csum integer not null,
                flags integer not null, data text not null
            )"""
        )
        db.execSQL(
            """CREATE TABLE cards (
                id integer primary key, nid integer not null, did integer not null,
                ord integer not null, mod integer not null, usn integer not null,
                type integer not null, queue integer not null, due integer not null,
                ivl integer not null, factor integer not null, reps integer not null,
                lapses integer not null, left integer not null, odue integer not null,
                odid integer not null, flags integer not null, data text not null
            )"""
        )
        db.execSQL(
            """CREATE TABLE revlog (
                id integer primary key, cid integer not null, usn integer not null,
                ease integer not null, ivl integer not null, lastIvl integer not null,
                factor integer not null, time integer not null, type integer not null
            )"""
        )
        db.execSQL("CREATE TABLE graves (usn integer not null, oid integer not null, type integer not null)")
        db.execSQL("CREATE INDEX ix_notes_usn ON notes (usn)")
        db.execSQL("CREATE INDEX ix_cards_usn ON cards (usn)")
        db.execSQL("CREATE INDEX ix_revlog_usn ON revlog (usn)")
        db.execSQL("CREATE INDEX ix_cards_nid ON cards (nid)")
        db.execSQL("CREATE INDEX ix_cards_sched ON cards (did, queue, due)")
        db.execSQL("CREATE INDEX ix_revlog_cid ON revlog (cid)")
        db.execSQL("CREATE INDEX ix_notes_csum ON notes (csum)")
    }

    private fun buildDeckJson(did: Long, name: String, desc: String, modSec: Long): JsonObject {
        return buildJsonObject {
            put("id", did)
            put("name", name)
            put("desc", desc)
            put("mod", modSec)
            put("usn", -1)
            put("lrnToday", buildJsonArray { add(JsonPrimitive(0)); add(JsonPrimitive(0)) })
            put("revToday", buildJsonArray { add(JsonPrimitive(0)); add(JsonPrimitive(0)) })
            put("newToday", buildJsonArray { add(JsonPrimitive(0)); add(JsonPrimitive(0)) })
            put("timeToday", buildJsonArray { add(JsonPrimitive(0)); add(JsonPrimitive(0)) })
            put("collapsed", false)
            put("browserCollapsed", false)
            put("dyn", 0)
            put("extendNew", 10)
            put("extendRev", 50)
            put("conf", 1)
        }
    }

    private fun buildModelsJson(modelId: Long, modSec: Long): JsonObject {
        val model = buildJsonObject {
            put("id", modelId)
            put("name", "RUSH Basic")
            put("type", 0)
            put("mod", modSec)
            put("usn", -1)
            put("sortf", 0)
            put("did", 1L)
            put("css", ".card { font-family: arial; font-size: 20px; text-align: center; color: black; background-color: white; }")
            put("flds", buildJsonArray {
                add(buildJsonObject { put("name", "Front"); put("ord", 0); put("sticky", false); put("rtl", false); put("font", "Arial"); put("size", 20) })
                add(buildJsonObject { put("name", "Back"); put("ord", 1); put("sticky", false); put("rtl", false); put("font", "Arial"); put("size", 20) })
            })
            put("tmpls", buildJsonArray {
                add(buildJsonObject {
                    put("name", "Card 1")
                    put("ord", 0)
                    put("qfmt", "{{Front}}")
                    put("afmt", "{{FrontSide}}\n\n<hr id=answer>\n\n{{Back}}")
                    put("bqfmt", "")
                    put("bafmt", "")
                    put("did", null as String?)
                })
            })
            put("tags", buildJsonArray {})
            put("vers", buildJsonArray {})
            put("req", buildJsonArray {
                add(buildJsonArray {
                    add(JsonPrimitive(0))
                    add(JsonPrimitive("all"))
                    add(buildJsonArray { add(JsonPrimitive(0)) })
                })
            })
        }
        return buildJsonObject {
            put(modelId.toString(), model)
        }
    }

    private fun buildConfJson(): JsonObject = buildJsonObject {
        put("nextPos", 1)
        put("estTimes", true)
        put("activeDecks", buildJsonArray { add(JsonPrimitive(1)) })
        put("sortType", "noteFld")
        put("timeLim", 0)
        put("sortBackwards", false)
        put("addToCur", true)
        put("curDeck", 1)
        put("newBury", true)
        put("newSpread", 0)
        put("dueCounts", true)
        put("curModel", "1700000000001")
        put("collapseTime", 1200)
    }

    private fun buildDconfJson(modSec: Long): JsonObject {
        val dconf1 = buildJsonObject {
            put("id", 1)
            put("name", "Default")
            put("mod", modSec)
            put("usn", 0)
            put("maxTaken", 60)
            put("autoplay", true)
            put("timer", 0)
            put("replayq", true)
            put("new", buildJsonObject {
                put("bury", true)
                put("delays", buildJsonArray { add(JsonPrimitive(1)); add(JsonPrimitive(10)) })
                put("initialFactor", 2500)
                put("ints", buildJsonArray { add(JsonPrimitive(1)); add(JsonPrimitive(4)); add(JsonPrimitive(7)) })
                put("order", 1)
                put("perDay", 20)
            })
            put("rev", buildJsonObject {
                put("bury", true)
                put("ease4", 1.3)
                put("fuzz", 0.05)
                put("ivlFct", 1.0)
                put("maxIvl", 36500)
                put("minSpace", 1)
                put("perDay", 200)
            })
            put("lapse", buildJsonObject {
                put("delays", buildJsonArray { add(JsonPrimitive(10)) })
                put("leechAction", 0)
                put("leechFails", 8)
                put("minInt", 1)
                put("mult", 0.0)
            })
        }
        return buildJsonObject { put("1", dconf1) }
    }

    fun buildAnkiFieldHtml(rawText: String, images: List<CardImageEntity>): String {
        val escaped = rawText
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace(Regex("\\*\\*(.+?)\\*\\*"), "<b>$1</b>")
            .replace(Regex("\\*(.+?)\\*"), "<i>$1</i>")
            .replace(Regex("__(.+?)__"), "<u>$1</u>")
            .replace(Regex("`(.+?)`"), "<code>$1</code>")
            .replace("\n", "<br>")

        if (images.isEmpty()) return escaped
        val imgTags = images.joinToString("") { "<br><img src=\"${it.fileName}\">" }
        return "$escaped$imgTags"
    }

    private fun extractImgTags(html: String): List<String> {
        return Regex("""<img[^>]*src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf { s -> s.isNotBlank() } }
            .toList()
    }

    fun htmlToRushText(html: String): String {
        return html
            .replace(Regex("""\[sound:[^\]]+\]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<img[^>]*>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""</div>|</p>|</li>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<(b|strong)>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "**$2**")
            .replace(Regex("""<(i|em)>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "*$2*")
            .replace(Regex("""<u>(.*?)</u>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "__$1__")
            .replace(Regex("""<code>(.*?)</code>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "`$1`")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun stripFormattingForSortField(text: String): String {
        return text
            .replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
            .replace(Regex("\\*(.+?)\\*"), "$1")
            .replace(Regex("__(.+?)__"), "$1")
            .replace(Regex("`(.+?)`"), "$1")
            .trim()
    }

    private fun fieldChecksum(plain: String): Long {
        val digest = MessageDigest.getInstance("SHA-1").digest(plain.toByteArray(Charsets.UTF_8))
        val hex8 = digest.take(4).joinToString("") { "%02x".format(it) }
        return hex8.toLong(16)
    }
}
