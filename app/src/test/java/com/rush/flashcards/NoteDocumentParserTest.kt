package com.rush.flashcards

import com.rush.flashcards.data.importer.NoteDocumentParser
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteDocumentParserTest {
    @Test
    fun `DOCX content is parsed into spaced rich blocks and survives note persistence`() {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:rPr><w:b/></w:rPr><w:t>Study title</w:t></w:r></w:p>
                <w:p><w:pPr><w:numPr><w:numId w:val="1"/></w:numPr></w:pPr><w:r><w:t>First item</w:t></w:r></w:p>
                <w:p><w:r><w:rPr><w:i/></w:rPr><w:t>Second paragraph</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Term</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Meaning</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val blocks = NoteDocumentParser.parseWordDocumentXml(xml.toByteArray())

        assertEquals(NoteBlockType.HEADING, blocks[0].type)
        assertEquals(1, blocks[0].headingLevel)
        assertEquals("**Study title**", blocks[0].text)
        assertEquals(NoteBlockType.BULLET_LIST, blocks[1].type)
        assertEquals("First item", blocks[1].text)
        assertEquals("*Second paragraph*", blocks[2].text)
        assertEquals(NoteBlockType.TABLE, blocks[3].type)
        assertEquals(listOf("Term", "Meaning"), blocks[3].tableRows.single())

        val persisted = NoteRichCodec.decode(NoteRichCodec.encode(com.rush.flashcards.data.local.entity.NoteRichDocument(blocks = blocks)))
        assertEquals(blocks.map { it.type }, persisted.blocks.map { it.type })
        assertEquals(blocks.map { it.text }, persisted.blocks.map { it.text })
        assertTrue(persisted.blocks.last().tableRows.single().contains("Meaning"))
    }
}
