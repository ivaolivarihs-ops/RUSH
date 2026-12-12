package com.rush.flashcards

import com.rush.flashcards.data.importer.ImportResult
import com.rush.flashcards.data.importer.QuizletImporter
import org.junit.Assert.*
import org.junit.Test

class QuizletImporterTest {
    private val importer = QuizletImporter()

    @Test
    fun `extracts set id from regional quizlet url with query params`() {
        val sampleUrl = "https://quizlet.com/ph/1242110989/familiarize-all-flash-cards/?i=5i1dgu&x=1jqt"
        assertTrue(importer.isValidQuizletUrl(sampleUrl))
        assertEquals("1242110989", importer.extractSetId(sampleUrl))
        assertEquals("Familiarize All", importer.extractFallbackTitle(sampleUrl))
    }

    @Test
    fun `parses webview payload with webapi cardSides items`() {
        val sampleUrl = "https://quizlet.com/ph/1242110989/familiarize-all-flash-cards/?i=5i1dgu&x=1jqt"
        val payload = """
            {
              "title": "Familiarize All Flashcards | Quizlet",
              "apiItems": [
                {
                  "id": 1,
                  "cardSides": [
                    { "sideId": 0, "label": "word", "media": [{ "plainText": "Mitosis" }] },
                    { "sideId": 1, "label": "definition", "media": [{ "plainText": "Cell division producing two identical daughter cells" }] }
                  ]
                },
                {
                  "id": 2,
                  "cardSides": [
                    { "sideId": 0, "label": "word", "media": [{ "plainText": "Osmosis" }] },
                    { "sideId": 1, "label": "definition", "media": [{ "plainText": "Diffusion of water across a semipermeable membrane" }] }
                  ]
                }
              ],
              "nextData": "",
              "domPairs": []
            }
        """.trimIndent()

        val result = importer.parseWebViewPayload(payload, sampleUrl, "Familiarize All")
        assertTrue(result is ImportResult.Success)
        val set = (result as ImportResult.Success).studySet
        assertEquals("Familiarize All", set.title)
        assertEquals(2, set.cards.size)
        assertEquals("Mitosis", set.cards[0].front)
        assertEquals("Cell division producing two identical daughter cells", set.cards[0].back)
    }

    @Test
    fun `parses next data embedded html`() {
        val html = """
            <html>
              <head><title>Biology 101 | Quizlet</title></head>
              <body>
                <script id="__NEXT_DATA__" type="application/json">
                  {"props":{"pageProps":{"terms":[{"word":"ATP","definition":"Cellular energy currency"},{"word":"DNA","definition":"Genetic blueprint"}]}}}
                </script>
              </body>
            </html>
        """.trimIndent()

        val res = importer.parseQuizletHtml(html, "https://quizlet.com/123456/biology-101-flash-cards/")
        assertTrue(res is ImportResult.Success)
        val set = (res as ImportResult.Success).studySet
        assertEquals("Biology 101", set.title)
        assertEquals(2, set.cards.size)
    }

    @Test
    fun `parses manual text fallback`() {
        val res = importer.parseManualText("My Deck", "Alpha :: First letter\nBeta :: Second letter")
        assertTrue(res is ImportResult.Success)
        val set = (res as ImportResult.Success).studySet
        assertEquals(2, set.cards.size)
        assertEquals("Alpha", set.cards[0].front)
        assertEquals("First letter", set.cards[0].back)
    }
}
