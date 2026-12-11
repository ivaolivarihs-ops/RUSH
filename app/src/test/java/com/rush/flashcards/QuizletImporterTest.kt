package com.rush.flashcards

import com.rush.flashcards.data.importer.ImportResult
import com.rush.flashcards.data.importer.QuizletImporter
import org.junit.Assert.*
import org.junit.Test

class QuizletImporterTest {

    private val importer = QuizletImporter()

    @Test
    fun `validates quizlet urls`() {
        assertTrue(importer.isValidQuizletUrl("https://quizlet.com/123456/biology-flash-cards/"))
        assertFalse(importer.isValidQuizletUrl("https://example.com/cards"))
    }

    @Test
    fun `parses NEXT_DATA json into independent study set`() {
        val html = """
            <html>
              <head><meta property="og:title" content="Cell Biology | Quizlet"></head>
              <body>
                <script id="__NEXT_DATA__" type="application/json">
                  {"props":{"pageProps":{"studiableData":{"studiableItems":[
                    {"word":"Mitochondria","definition":"Powerhouse of the cell"},
                    {"word":"Ribosome","definition":"Protein synthesis"}
                  ]}}}}
                </script>
              </body>
            </html>
        """.trimIndent()

        val result = importer.parseQuizletHtml(html, "https://quizlet.com/123/cell-bio/")
        assertTrue(result is ImportResult.Success)
        val success = result as ImportResult.Success
        assertEquals("Cell Biology", success.studySet.title)
        assertEquals(2, success.studySet.cards.size)
        assertEquals("Mitochondria", success.studySet.cards[0].front)
    }

    @Test
    fun `detects anti-bot challenge and returns access restricted error`() {
        val html = "<html><title>Just a moment...</title><body>cf-browser-verification</body></html>"
        val result = importer.parseQuizletHtml(html, "https://quizlet.com/123/blocked/")
        assertTrue(result is ImportResult.Error)
        assertTrue((result as ImportResult.Error).isAccessRestricted)
    }
}
