package com.rush.flashcards

import com.rush.flashcards.data.export.ApkgPackageManager
import com.rush.flashcards.data.importer.NoteDocumentParser
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.NoteTextAlign
import com.rush.flashcards.domain.McqChoice
import com.rush.flashcards.domain.McqMetadata
import com.rush.flashcards.ui.screens.buildMcqBackRevealSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckNotesAndApkgTest {

    @Test
    fun `mcq back reveal includes distinct back answer details, rationale, and notes while deduplicating repeats`() {
        val mcq = McqMetadata(
            question = "Most common cause of acute infective endocarditis in IVDU?",
            choices = listOf(
                McqChoice("A", "Staphylococcus aureus"),
                McqChoice("B", "Streptococcus pyogenes")
            ),
            correctAnswer = "A",
            rationale = "Coagulase-positive gram-positive cocci in clusters."
        )
        val fullCard = CardEntity(
            id = "c1",
            deckId = "d1",
            front = "Most common cause of acute infective endocarditis in IVDU?",
            back = "Tricuspid valve involvement with Staphylococcus aureus",
            notes = "Often presents with septic pulmonary emboli.",
            cardType = CardType.MULTIPLE_CHOICE
        )

        val fullSections = buildMcqBackRevealSections(fullCard, mcq, "A. Staphylococcus aureus")
        assertEquals(listOf("Answer Details", "Rationale", "Notes"), fullSections.map { it.first })

        val redundantBackCard = fullCard.copy(back = "A", notes = "")
        val minimalSections = buildMcqBackRevealSections(redundantBackCard, mcq, "A. Staphylococcus aureus")
        assertEquals(listOf("Rationale"), minimalSections.map { it.first })

        val formattedBackWithRationale = "A. Staphylococcus aureus\n\n**Rationale:** Coagulase-positive cocci."
        val inlineMcq = mcq.copy(correctAnswer = formattedBackWithRationale, rationale = "")
        val inlineBackCard = fullCard.copy(back = formattedBackWithRationale, notes = "")
        val inlineSections = buildMcqBackRevealSections(inlineBackCard, inlineMcq, "A. Staphylococcus aureus")
        assertEquals(listOf("Answer Details"), inlineSections.map { it.first })
        assertTrue(inlineSections.first().second.contains("**Rationale:**"))
    }

    @Test
    fun `note rich codec round-trips blocks, table column widths, image width fractions, and canonical content hashes`() {
        val docA = NoteRichDocument(
            blocks = listOf(
                NoteBlock(id = "id_1", type = NoteBlockType.HEADING, text = "Renal Physiology", headingLevel = 1),
                NoteBlock(id = "id_2", type = NoteBlockType.PARAGRAPH, text = "**GFR** equals Kf × net filtration pressure", align = NoteTextAlign.CENTER),
                NoteBlock(
                    id = "id_3",
                    type = NoteBlockType.TABLE,
                    tableRows = listOf(listOf("Segment", "Role"), listOf("PCT", "Reabsorption")),
                    tableColumnWidthsDp = listOf(110f, 220f)
                ),
                NoteBlock(
                    id = "id_4",
                    type = NoteBlockType.IMAGE,
                    attachmentFileName = "nephron.webp",
                    displayWidthFraction = 0.65f,
                    align = NoteTextAlign.CENTER
                )
            )
        )
        val docB = docA.copy(
            blocks = docA.blocks.mapIndexed { idx, block -> block.copy(id = "other_$idx") }
        )

        val decoded = NoteRichCodec.decode(NoteRichCodec.encode(docA))
        assertEquals(4, decoded.blocks.size)
        assertEquals(NoteTextAlign.CENTER, decoded.blocks[1].align)
        assertEquals("Reabsorption", decoded.blocks[2].tableRows[1][1])
        assertEquals(listOf(110f, 220f), decoded.blocks[2].tableColumnWidthsDp)
        assertEquals(0.65f, decoded.blocks[3].displayWidthFraction, 0.001f)

        assertEquals(
            NoteRichCodec.computeContentHash("Lecture 1", docA),
            NoteRichCodec.computeContentHash("lecture 1", docB)
        )
        assertNotEquals(
            NoteRichCodec.computeContentHash("Lecture 1", docA),
            NoteRichCodec.computeContentHash("Lecture 2", docA)
        )
    }

    @Test
    fun `docx xml parser extracts headings, formatted runs, alignment, lists, tables, and image refs`() {
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/><w:jc w:val="center"/></w:pPr>
                  <w:r><w:t>Pathology Summary</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:rPr><w:b/></w:rPr><w:t>Bold</w:t></w:r>
                  <w:r><w:t> </w:t></w:r>
                  <w:r><w:rPr><w:i/></w:rPr><w:t>Italic</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:numPr/></w:pPr>
                  <w:r><w:t>Key diagnostic sign</w:t></w:r>
                  <w:r><w:drawing><a:blip r:embed="rId7"/></w:drawing></w:r>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Finding</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Cause</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Caseous</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>TB</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val imageMap = mapOf(
            "rId7" to NoteBlock(
                id = "img_block",
                type = NoteBlockType.IMAGE,
                attachmentFileName = "img_abc.webp",
                attachmentDisplayName = "slide1.png"
            )
        )

        val blocks = NoteDocumentParser.parseWordDocumentXml(documentXml, imageMap)
        assertEquals(5, blocks.size)
        assertEquals(NoteBlockType.HEADING, blocks[0].type)
        assertEquals(NoteTextAlign.CENTER, blocks[0].align)
        assertEquals("**Bold** *Italic*", blocks[1].text)
        assertEquals(NoteBlockType.BULLET_LIST, blocks[2].type)
        assertEquals(NoteBlockType.IMAGE, blocks[3].type)
        assertEquals("img_abc.webp", blocks[3].attachmentFileName)
        assertEquals(NoteBlockType.TABLE, blocks[4].type)
        assertEquals(listOf("Caseous", "TB"), blocks[4].tableRows[1])
    }

    @Test
    fun `apkg notes metadata filters to exported deck scope and round-trips`() {
        val manager = ApkgPackageManager()
        val note1 = DeckNoteEntity(
            id = "n1",
            deckId = "d1",
            title = "Cardio Pearls",
            contentJson = NoteRichCodec.encode(NoteRichCodec.emptyDocument()),
            contentHash = "hash1"
        )
        val noteOtherDeck = DeckNoteEntity(
            id = "n2",
            deckId = "d_excluded",
            title = "Excluded",
            contentJson = NoteRichCodec.encode(NoteRichCodec.emptyDocument()),
            contentHash = "hash2"
        )

        val json = manager.buildNotesMetaJson(
            notes = listOf(note1, noteOtherDeck),
            deckPathById = mapOf("d1" to "Medicine::Cardiology")
        )
        val parsed = manager.parseNotesMetaJson(json)
        assertEquals(1, parsed.size)
        assertEquals("Medicine::Cardiology", parsed.first().deckPath)
        assertEquals("Cardio Pearls", parsed.first().title)
        assertNull(manager.buildNotesMetaJson(listOf(noteOtherDeck), mapOf("d1" to "Medicine::Cardiology")))
    }

    @Test
    fun `docx numbering xml distinguishes numbered lists from bullet lists and preserves line breaks`() {
        val numberingXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:abstractNum w:abstractNumId="10"><w:lvl w:ilvl="0"><w:numFmt w:val="bullet"/></w:lvl></w:abstractNum>
              <w:abstractNum w:abstractNumId="20"><w:lvl w:ilvl="0"><w:numFmt w:val="decimal"/></w:lvl></w:abstractNum>
              <w:num w:numId="1"><w:abstractNumId w:val="10"/></w:num>
              <w:num w:numId="2"><w:abstractNumId w:val="20"/></w:num>
            </w:numbering>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:pPr><w:numPr><w:numId w:val="1"/></w:numPr></w:pPr>
                  <w:r><w:t>Bullet item</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:numPr><w:numId w:val="2"/></w:numPr></w:pPr>
                  <w:r><w:t>First numbered step</w:t><w:cr/><w:t>Line two</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val numberedIds = NoteDocumentParser.parseNumberingXml(numberingXml)
        val blocks = NoteDocumentParser.parseWordDocumentXml(documentXml, numberedNumIds = numberedIds)
        assertEquals(2, blocks.size)
        assertEquals(NoteBlockType.BULLET_LIST, blocks[0].type)
        assertEquals(NoteBlockType.NUMBERED_LIST, blocks[1].type)
        assertTrue(blocks[1].text.contains("\n"))
    }
}
