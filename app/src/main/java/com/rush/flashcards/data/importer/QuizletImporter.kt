package com.rush.flashcards.data.importer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class ImportedCardPair(
    val front: String,
    val back: String
)

data class ImportedStudySet(
    val title: String,
    val sourceUrl: String?,
    val cards: List<ImportedCardPair>
)

sealed class ImportResult {
    data class Success(val studySet: ImportedStudySet) : ImportResult()
    data class Error(val message: String, val isAccessRestricted: Boolean = false) : ImportResult()
}

class QuizletImporter(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun isValidQuizletUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase()
        return (trimmed.startsWith("https://") || trimmed.startsWith("http://")) &&
            trimmed.contains("quizlet.com/")
    }

    suspend fun importFromUrl(rawUrl: String): ImportResult = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        if (!isValidQuizletUrl(url)) {
            return@withContext ImportResult.Error(
                "Please enter a valid Quizlet study set URL (e.g., https://quizlet.com/123456789/set-name-flash-cards/)."
            )
        }

        try {
            val request = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            client.newCall(request).execute().use { response ->
                when (response.code) {
                    403, 429 -> return@withContext ImportResult.Error(
                        "Quizlet blocked automated access (HTTP ${response.code}). You can copy-paste the terms below using Manual Text Import.",
                        isAccessRestricted = true
                    )
                    404 -> return@withContext ImportResult.Error(
                        "This Quizlet set was not found (404). Check that the link is correct and public."
                    )
                    !in 200..299 -> return@withContext ImportResult.Error(
                        "Unable to fetch Quizlet set (HTTP ${response.code})."
                    )
                }

                val html = response.body?.string().orEmpty()
                if (html.isBlank()) {
                    return@withContext ImportResult.Error("Received an empty response from Quizlet.")
                }

                parseQuizletHtml(html, url)
            }
        } catch (e: Exception) {
            ImportResult.Error("Network error while importing Quizlet set: ${e.localizedMessage ?: "Unknown error"}")
        }
    }

    fun parseQuizletHtml(html: String, sourceUrl: String): ImportResult {
        if (html.contains("cf-browser-verification", ignoreCase = true) ||
            html.contains("Just a moment...", ignoreCase = true)
        ) {
            return ImportResult.Error(
                "Quizlet is protected by anti-bot verification on this link. Use Manual Text Import below to paste your terms.",
                isAccessRestricted = true
            )
        }

        val title = extractTitle(html) ?: "Imported Quizlet Set"

        val nextDataRegex = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
        val nextDataMatch = nextDataRegex.find(html)
        if (nextDataMatch != null) {
            val cards = extractCardsFromNextData(nextDataMatch.groupValues[1])
            if (cards.isNotEmpty()) {
                return ImportResult.Success(ImportedStudySet(title = title, sourceUrl = sourceUrl, cards = cards))
            }
        }

        val termRegex = Regex(
            """SetPageTerm-wordText[^>]*>.*?<span[^>]*>(.*?)</span>.*?SetPageTerm-definitionText[^>]*>.*?<span[^>]*>(.*?)</span>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val htmlPairs = termRegex.findAll(html).mapNotNull { m ->
            val q = cleanHtmlText(m.groupValues[1])
            val a = cleanHtmlText(m.groupValues[2])
            if (q.isNotBlank() && a.isNotBlank()) ImportedCardPair(q, a) else null
        }.toList()

        if (htmlPairs.isNotEmpty()) {
            return ImportResult.Success(ImportedStudySet(title = title, sourceUrl = sourceUrl, cards = htmlPairs))
        }

        return ImportResult.Error(
            "Could not extract flashcards from this Quizlet page. The set may be private or use a restricted layout. Try Manual Text Import.",
            isAccessRestricted = true
        )
    }

    fun parseManualText(title: String, rawText: String): ImportResult {
        val cleanTitle = title.trim().ifBlank { "Imported Study Set" }
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val pairs = mutableListOf<ImportedCardPair>()

        for (line in lines) {
            val parts = when {
                line.contains("\t") -> line.split("\t", limit = 2)
                line.contains(" - ") -> line.split(" - ", limit = 2)
                line.contains(" :: ") -> line.split(" :: ", limit = 2)
                line.contains(",") -> line.split(",", limit = 2)
                else -> emptyList()
            }
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                pairs.add(ImportedCardPair(parts[0].trim(), parts[1].trim()))
            }
        }

        if (pairs.isEmpty()) {
            return ImportResult.Error(
                "No valid term/definition pairs found. Separate each question and answer with a Tab, comma, ' - ', or ' :: '."
            )
        }
        return ImportResult.Success(ImportedStudySet(title = cleanTitle, sourceUrl = null, cards = pairs))
    }

    private fun extractTitle(html: String): String? {
        val ogTitle = Regex("<meta[^>]*property=\"og:title\"[^>]*content=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
        val tagTitle = Regex("""<title>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(html)?.groupValues?.getOrNull(1)
        val raw = (ogTitle ?: tagTitle)?.let { cleanHtmlText(it) } ?: return null
        return raw.removeSuffix("| Quizlet").removeSuffix("Flashcards | Quizlet").trim().ifBlank { null }
    }

    private fun extractCardsFromNextData(jsonStr: String): List<ImportedCardPair> {
        val results = mutableListOf<ImportedCardPair>()
        runCatching {
            val root = json.parseToJsonElement(jsonStr)
            collectTermPairs(root, results)
        }
        return results.distinctBy { it.front to it.back }
    }

    private fun collectTermPairs(element: JsonElement, out: MutableList<ImportedCardPair>) {
        when (element) {
            is JsonObject -> {
                val word = element["word"]?.jsonPrimitive?.contentOrNull
                val def = element["definition"]?.jsonPrimitive?.contentOrNull
                if (!word.isNullOrBlank() && !def.isNullOrBlank()) {
                    out.add(ImportedCardPair(word.trim(), def.trim()))
                }
                element.values.forEach { collectTermPairs(it, out) }
            }
            is JsonArray -> element.forEach { collectTermPairs(it, out) }
            else -> Unit
        }
    }

    private fun cleanHtmlText(raw: String): String {
        return raw
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
