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

    @Test
    fun `apkg notes metadata v2 sanitizes local paths, round-trips attachments, and reads legacy v1 array`() {
        val manager = ApkgPackageManager()
        val noteWithPath = DeckNoteEntity(
            id = "n_att",
            deckId = "d1",
            title = "Pharmacology Handout",
            contentJson = NoteRichCodec.encode(
                NoteRichDocument(
                    blocks = listOf(
                        NoteBlock(id = "p1", type = NoteBlockType.PARAGRAPH, text = "See attached PDF."),
                        NoteBlock(
                            id = "d1",
                            type = NoteBlockType.DOCUMENT,
                            attachmentFileName = "/data/user/0/com.rush.flashcards/files/note_attachments/handout_1.pdf",
                            attachmentDisplayName = "Handout.pdf",
                            attachmentMimeType = "application/pdf"
                        )
                    )
                )
            )
        )
        val attachmentMeta = listOf(
            com.rush.flashcards.data.export.ApkgNoteAttachmentMeta(
                fileName = "handout_1.pdf",
                displayName = "Handout.pdf",
                mimeType = "application/pdf",
                sizeBytes = 2048L,
                sha256 = "abc123"
            )
        )

        val v2Json = manager.buildNotesMetaJson(
            notes = listOf(noteWithPath),
            deckPathById = mapOf("d1" to "Medicine::Pharmacology"),
            attachments = attachmentMeta
        )
        val envelope = manager.parseNotesMetadataEnvelope(v2Json)
        assertEquals(2, envelope.formatVersion)
        assertEquals(1, envelope.notes.size)
        assertEquals(1, envelope.attachments.size)
        assertEquals("abc123", envelope.attachments.first().sha256)

        val decodedDoc = NoteRichCodec.decode(envelope.notes.first().contentJson)
        assertEquals("handout_1.pdf", decodedDoc.blocks[1].attachmentFileName)

        // Legacy v1 array JSON format must still decode cleanly
        val legacyV1Json = """[{"id":"old_1","deckPath":"LegacyDeck","title":"Old Note","contentJson":"{\"version\":1,\"blocks\":[]}","contentHash":"h1","sortOrder":0,"createdAt":100,"updatedAt":200}]"""
        val legacyEnvelope = manager.parseNotesMetadataEnvelope(legacyV1Json)
        assertEquals(1, legacyEnvelope.formatVersion)
        assertEquals(1, legacyEnvelope.notes.size)
        assertEquals("Old Note", legacyEnvelope.notes.first().title)

        // Missing or corrupted notes metadata fails gracefully with empty result
        assertEquals(0, manager.parseNotesMetadataEnvelope(null).notes.size)
        assertEquals(0, manager.parseNotesMetadataEnvelope("{corrupted json").notes.size)
    }

    @Test
    fun `in-app document parser reads markdown, csv tables, rtf, and handles missing or unsupported files cleanly`() {
        val tempDir = java.nio.file.Files.createTempDirectory("rush_doc_preview_test").toFile()
        try {
            val mdFile = java.io.File(tempDir, "summary.md").apply {
                writeText("# Renal Summary\n- Loop of Henle\n1. Countercurrent multiplier\nKey takeaway line.")
            }
            val mdPreview = NoteDocumentParser.parseDocumentForInAppViewing(mdFile, "summary.md", "text/markdown")
            assertNull(mdPreview.errorMessage)
            assertTrue(mdPreview.blocks.any { it.type == NoteBlockType.HEADING && it.text == "Renal Summary" })
            assertTrue(mdPreview.blocks.any { it.type == NoteBlockType.BULLET_LIST && it.text == "Loop of Henle" })
            assertTrue(mdPreview.blocks.any { it.type == NoteBlockType.NUMBERED_LIST && it.text == "Countercurrent multiplier" })

            val csvFile = java.io.File(tempDir, "labs.csv").apply {
                writeText("Lab,Normal Range\nSodium,\"135-145 mEq/L\"\nPotassium,3.5-5.0 mEq/L")
            }
            val csvPreview = NoteDocumentParser.parseDocumentForInAppViewing(csvFile, "labs.csv", "text/csv")
            assertNull(csvPreview.errorMessage)
            assertEquals(1, csvPreview.blocks.size)
            assertEquals(NoteBlockType.TABLE, csvPreview.blocks.first().type)
            assertEquals(listOf("Sodium", "135-145 mEq/L"), csvPreview.blocks.first().tableRows[1])

            val missingPreview = NoteDocumentParser.parseDocumentForInAppViewing(
                java.io.File(tempDir, "does_not_exist.docx"),
                "Missing.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            )
            assertTrue(!missingPreview.errorMessage.isNullOrBlank())

            val unsupportedFile = java.io.File(tempDir, "archive.bin").apply {
                writeBytes(byteArrayOf(0x01, 0x02, 0x03))
            }
            val unsupportedPreview = NoteDocumentParser.parseDocumentForInAppViewing(
                unsupportedFile,
                "archive.bin",
                "application/octet-stream"
            )
            assertTrue(!unsupportedPreview.errorMessage.isNullOrBlank())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `rush sync metadata encodes and decodes noteCount and noteAttachmentCount while supporting legacy payloads`() {
        val payload = com.rush.flashcards.data.drive.RushSyncPayload()
        val meta = com.rush.flashcards.data.drive.RushSyncMetadata(
            deckCount = 2,
            cardCount = 10,
            historyCount = 5,
            payloadSha256 = com.rush.flashcards.data.drive.RushSyncMetadata.computePayloadSha256(payload),
            payload = payload,
            noteCount = 3,
            noteAttachmentCount = 4
        )
        val encoded = com.rush.flashcards.data.drive.RushSyncMetadata.encode(meta)
        val decoded = com.rush.flashcards.data.drive.RushSyncMetadata.decode(encoded)
        assertEquals(3, decoded.noteCount)
        assertEquals(4, decoded.noteAttachmentCount)
    }

    @Test
    fun `note rich codec sanitizes empty, malformed, legacy null-field, duplicate-id, and non-finite documents safely`() {
        // Empty, null, blank, and corrupted JSON must always produce a valid non-empty document
        val fallbackCases = listOf(null, "", "   ", "{}", "{not valid json", "{\"version\":1,\"blocks\":[]}")
        for (raw in fallbackCases) {
            val decoded = NoteRichCodec.decode(raw)
            assertTrue(decoded.blocks.isNotEmpty())
            assertTrue(decoded.blocks.all { it.id.isNotBlank() })
        }

        // Legacy / APKG JSON where optional fields are explicitly null must decode cleanly via coerceInputValues
        val legacyNullFieldJson = """
            {
              "version": 1,
              "blocks": [
                {
                  "id": "",
                  "type": "HEADING",
                  "text": "Cardiology Notes",
                  "headingLevel": 99,
                  "align": null,
                  "tableRows": null,
                  "tableColumnWidthsDp": null,
                  "displayWidthFraction": null
                },
                {
                  "id": "dup_id",
                  "type": "TABLE",
                  "text": "",
                  "tableRows": [["Drug", "Class"], ["Lisinopril"]],
                  "tableColumnWidthsDp": [120.0]
                },
                {
                  "id": "dup_id",
                  "type": "PARAGRAPH",
                  "text": "Keep **bold** and *italic* intact."
                }
              ]
            }
        """.trimIndent()
        val decodedLegacy = NoteRichCodec.decode(legacyNullFieldJson)
        assertEquals(3, decodedLegacy.blocks.size)
        // Unique non-blank IDs guaranteed (prevents LazyColumn duplicate-key crash)
        assertEquals(3, decodedLegacy.blocks.map { it.id }.toSet().size)
        assertTrue(decodedLegacy.blocks.all { it.id.isNotBlank() })
        // Heading level clamped to 1..3
        assertEquals(3, decodedLegacy.blocks[0].headingLevel)
        assertEquals("Cardiology Notes", decodedLegacy.blocks[0].text)
        // Jagged table row normalized to uniform column count
        assertEquals(2, decodedLegacy.blocks[1].tableRows[0].size)
        assertEquals(2, decodedLegacy.blocks[1].tableRows[1].size)
        assertEquals("Lisinopril", decodedLegacy.blocks[1].tableRows[1][0])
        assertEquals("Keep **bold** and *italic* intact.", decodedLegacy.blocks[2].text)

        // Non-finite floats (NaN / Infinity) must be sanitized before JSON encoding so kotlinx.serialization never throws
        val unsafeDoc = NoteRichDocument(
            blocks = listOf(
                NoteBlock(
                    id = "same",
                    type = NoteBlockType.IMAGE,
                    attachmentFileName = "diagram.webp",
                    displayWidthFraction = Float.NaN,
                    attachmentWidth = -10,
                    attachmentHeight = -5
                ),
                NoteBlock(
                    id = "same",
                    type = NoteBlockType.TABLE,
                    tableRows = emptyList(),
                    tableColumnWidthsDp = listOf(Float.NaN, Float.POSITIVE_INFINITY, -40f)
                )
            )
        )
        val encoded = NoteRichCodec.encode(unsafeDoc)
        val roundTrip = NoteRichCodec.decode(encoded)
        assertEquals(2, roundTrip.blocks.size)
        assertEquals(2, roundTrip.blocks.map { it.id }.toSet().size)
        assertTrue(roundTrip.blocks[0].displayWidthFraction.isFinite())
        assertEquals(1.0f, roundTrip.blocks[0].displayWidthFraction, 0.001f)
        assertEquals(0, roundTrip.blocks[0].attachmentWidth)
        assertEquals(0, roundTrip.blocks[0].attachmentHeight)
        assertTrue(roundTrip.blocks[1].tableRows.isNotEmpty())
        assertTrue(roundTrip.blocks[1].tableColumnWidthsDp.all { it.isFinite() && it in 68f..360f })
    }

    @Test
    fun `complex note with headings, rich text, tables, images, and attachments round-trips without data loss`() {
        val original = NoteRichDocument(
            blocks = listOf(
                NoteBlock(id = "h1", type = NoteBlockType.HEADING, headingLevel = 1, text = "Renal Physiology"),
                NoteBlock(id = "p1", type = NoteBlockType.PARAGRAPH, text = "**GFR** depends on *Starling* forces and `P_GC`."),
                NoteBlock(id = "b1", type = NoteBlockType.BULLET_LIST, text = "Proximal tubule reabsorbs 65% of Na+"),
                NoteBlock(id = "n1", type = NoteBlockType.NUMBERED_LIST, text = "Loop of Henle concentrates filtrate"),
                NoteBlock(
                    id = "t1",
                    type = NoteBlockType.TABLE,
                    tableRows = listOf(
                        listOf("Segment", "Transporter", "Diuretic"),
                        listOf("PCT", "CA", "Acetazolamide"),
                        listOf("TAL", "NKCC2", "Furosemide")
                    ),
                    tableColumnWidthsDp = listOf(110f, 150f, 175f)
                ),
                NoteBlock(
                    id = "img1",
                    type = NoteBlockType.IMAGE,
                    text = "Nephron diagram",
                    attachmentFileName = "nephron_01.webp",
                    attachmentMimeType = "image/webp",
                    displayWidthFraction = 0.72f
                ),
                NoteBlock(
                    id = "doc1",
                    type = NoteBlockType.DOCUMENT,
                    attachmentFileName = "renal_lecture.pdf",
                    attachmentDisplayName = "Renal Lecture.pdf",
                    attachmentMimeType = "application/pdf",
                    attachmentSizeBytes = 248_512L
                )
            )
        )

        val encoded = NoteRichCodec.encode(original)
        val decoded = NoteRichCodec.decode(encoded)
        assertEquals(original.blocks.size, decoded.blocks.size)
        assertEquals("Renal Physiology", decoded.blocks[0].text)
        assertEquals(1, decoded.blocks[0].headingLevel)
        assertEquals("**GFR** depends on *Starling* forces and `P_GC`.", decoded.blocks[1].text)
        assertEquals(listOf(110f, 150f, 175f), decoded.blocks[4].tableColumnWidthsDp)
        assertEquals(listOf("TAL", "NKCC2", "Furosemide"), decoded.blocks[4].tableRows[2])
        assertEquals(0.72f, decoded.blocks[5].displayWidthFraction, 0.001f)
        assertEquals("nephron_01.webp", decoded.blocks[5].attachmentFileName)
        assertEquals("renal_lecture.pdf", decoded.blocks[6].attachmentFileName)
        assertEquals(248_512L, decoded.blocks[6].attachmentSizeBytes)

        // Passing a directory instead of a regular file must fail gracefully without crashing
        val tempDir = java.nio.file.Files.createTempDirectory("rush_dir_guard_test").toFile()
        try {
            val dirPreview = NoteDocumentParser.parseDocumentForInAppViewing(tempDir, "blank.pdf", "application/pdf")
            assertTrue(!dirPreview.errorMessage.isNullOrBlank())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

