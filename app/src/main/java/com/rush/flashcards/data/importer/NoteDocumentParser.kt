package com.rush.flashcards.data.importer

import com.rush.flashcards.data.local.NoteAttachmentStorage
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.NoteTextAlign
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

data class ImportedNoteDocumentResult(
    val suggestedTitle: String,
    val document: NoteRichDocument
)

/**
 * Pure Kotlin/Android parser for DOCX, DOC, and PDF note uploads.
 * Always preserves the original uploaded file as a DOCUMENT attachment block and, for DOCX/DOC,
 * extracts structured headings, paragraphs, bold/italic/underline runs, alignment, lists, tables,
 * and embedded images into editable NoteBlocks.
 */
object NoteDocumentParser {

    fun parseImportedDocument(
        attachmentFile: File,
        displayName: String,
        mimeType: String,
        sizeBytes: Long,
        sha256: String,
        storedFileName: String,
        imageSaver: (bytes: ByteArray, entryName: String) -> NoteBlock?
    ): ImportedNoteDocumentResult {
        val baseTitle = displayName.substringBeforeLast('.').trim().ifBlank { "Imported Note" }
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val blocks = mutableListOf<NoteBlock>()

        // Always keep original document as an accessible attachment block
        blocks.add(
            NoteBlock(
                type = NoteBlockType.DOCUMENT,
                text = when {
                    ext == "pdf" || mimeType.contains("pdf", ignoreCase = true) ->
                        "PDF document preserved in original layout"
                    ext == "docx" || mimeType.contains("wordprocessingml", ignoreCase = true) ->
                        "DOCX document preserved & extracted below"
                    else -> "Document attachment preserved"
                },
                attachmentFileName = storedFileName,
                attachmentDisplayName = displayName,
                attachmentMimeType = mimeType,
                attachmentSizeBytes = sizeBytes,
                attachmentSha256 = sha256
            )
        )

        if (ext == "docx" || mimeType.contains("wordprocessingml", ignoreCase = true)) {
            val extracted = runCatching {
                attachmentFile.inputStream().buffered(65_536).use { input ->
                    parseDocxStream(input, imageSaver)
                }
            }.getOrDefault(emptyList())
            blocks.addAll(extracted)
        } else if (ext == "doc" || mimeType == "application/msword") {
            val extracted = runCatching {
                extractReadableRunsFromLegacyDoc(attachmentFile.readBytes())
            }.getOrDefault(emptyList())
            blocks.addAll(extracted)
        }

        if (blocks.size == 1 && ext != "pdf" && !mimeType.contains("pdf", ignoreCase = true)) {
            blocks.add(
                NoteBlock(
                    type = NoteBlockType.PARAGRAPH,
                    text = "Original file attached above. Tap Open to view in full fidelity or add your study notes below."
                )
            )
        }

        return ImportedNoteDocumentResult(
            suggestedTitle = baseTitle,
            document = NoteRichDocument(version = 1, blocks = blocks)
        )
    }

    /**
     * Parses a `.docx` ZIP archive (`word/document.xml`, `word/_rels/document.xml.rels`, and `word/media/`).
     */
    fun parseDocxStream(
        inputStream: InputStream,
        imageSaver: (bytes: ByteArray, entryName: String) -> NoteBlock?
    ): List<NoteBlock> {
        var documentXmlBytes: ByteArray? = null
        var relsXmlBytes: ByteArray? = null
        var numberingXmlBytes: ByteArray? = null
        val mediaBytesByPath = mutableMapOf<String, ByteArray>()

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val normName = entry.name.replace('\\', '/')
                    when {
                        normName == "word/document.xml" -> documentXmlBytes = zis.readBytes()
                        normName == "word/_rels/document.xml.rels" -> relsXmlBytes = zis.readBytes()
                        normName == "word/numbering.xml" -> numberingXmlBytes = zis.readBytes()
                        normName.startsWith("word/media/") -> {
                            mediaBytesByPath[normName.removePrefix("word/")] = zis.readBytes()
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val docBytes = documentXmlBytes ?: return emptyList()
        val relTargetById = relsXmlBytes?.let { parseRelationshipsXml(it) }.orEmpty()
        val imageBlockByRelId = mutableMapOf<String, NoteBlock>()
        relTargetById.forEach { (rId, target) ->
            val normalizedTarget = target.removePrefix("/").removePrefix("word/")
            val imgBytes = mediaBytesByPath[normalizedTarget] ?: mediaBytesByPath[target]
            if (imgBytes != null) {
                imageSaver(imgBytes, File(normalizedTarget).name)?.let { block ->
                    imageBlockByRelId[rId] = block
                }
            }
        }

        val numberedNumIds = numberingXmlBytes?.let { parseNumberingXml(it) }.orEmpty()
        return parseWordDocumentXml(docBytes, imageBlockByRelId, numberedNumIds)
    }

    internal fun parseRelationshipsXml(bytes: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.localXmlName() == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    map[id] = target
                }
            }
            event = parser.next()
        }
        return map
    }

    internal fun parseNumberingXml(bytes: ByteArray): Set<String> {
        val abstractOrderedById = mutableMapOf<String, Boolean>()
        val numIdToAbstractId = mutableMapOf<String, String>()
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var currentAbstractId: String? = null
        var currentNumId: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.localXmlName()) {
                    "abstractNum" -> currentAbstractId = parser.attrByLocalName("abstractNumId")
                    "numFmt" -> {
                        val fmt = parser.attrByLocalName("val")?.lowercase().orEmpty()
                        val aid = currentAbstractId
                        if (!aid.isNullOrBlank() && aid !in abstractOrderedById) {
                            abstractOrderedById[aid] = fmt != "bullet" && fmt != "none" && fmt.isNotBlank()
                        }
                    }
                    "num" -> currentNumId = parser.attrByLocalName("numId")
                    "abstractNumId" -> {
                        val nid = currentNumId
                        val aid = parser.attrByLocalName("val")
                        if (!nid.isNullOrBlank() && !aid.isNullOrBlank()) {
                            numIdToAbstractId[nid] = aid
                        }
                    }
                }
                XmlPullParser.END_TAG -> when (parser.name.localXmlName()) {
                    "abstractNum" -> currentAbstractId = null
                    "num" -> currentNumId = null
                }
            }
            event = parser.next()
        }
        return numIdToAbstractId
            .filter { (_, aid) -> abstractOrderedById[aid] == true }
            .keys
    }

    internal fun parseWordDocumentXml(
        bytes: ByteArray,
        imageBlockByRelId: Map<String, NoteBlock> = emptyMap(),
        numberedNumIds: Set<String> = emptySet()
    ): List<NoteBlock> {
        val blocks = mutableListOf<NoteBlock>()
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")

        var inBody = false
        var tableDepth = 0
        var inTableRow = false
        var inTableCell = false
        var currentTableRows = mutableListOf<MutableList<String>>()
        var currentRowCells = mutableListOf<String>()
        var currentCellBuilder = StringBuilder()

        var inParagraph = false
        var inNumPr = false
        var isParagraphListItem = false
        var paragraphNumId: String? = null
        var headingLevel = 0
        var paragraphAlign = NoteTextAlign.LEFT
        val paragraphBuilder = StringBuilder()
        val paragraphImageRelIds = mutableListOf<String>()

        var inRun = false
        var runBold = false
        var runItalic = false
        var runUnderline = false
        val runTextBuilder = StringBuilder()

        fun flushRunInto(target: StringBuilder) {
            if (runTextBuilder.isEmpty()) return
            val raw = runTextBuilder.toString()
            runTextBuilder.setLength(0)
            if (raw.isBlank() && target.isNotEmpty()) {
                target.append(raw)
                return
            }
            var wrapped = raw
            if (runUnderline) wrapped = "__${wrapped}__"
            if (runItalic) wrapped = "*${wrapped}*"
            if (runBold) wrapped = "**${wrapped}**"
            target.append(wrapped)
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.localXmlName()
                    when (name) {
                        "body" -> inBody = true
                        "tbl" -> if (inBody) {
                            tableDepth++
                            if (tableDepth == 1) {
                                currentTableRows = mutableListOf()
                            }
                        }
                        "tr" -> if (tableDepth == 1) {
                            inTableRow = true
                            currentRowCells = mutableListOf()
                        }
                        "tc" -> if (tableDepth == 1 && inTableRow) {
                            inTableCell = true
                            currentCellBuilder = StringBuilder()
                        }
                        "p" -> if (inBody && (!inParagraph || tableDepth == 1)) {
                            inParagraph = true
                            inNumPr = false
                            isParagraphListItem = false
                            paragraphNumId = null
                            headingLevel = 0
                            paragraphAlign = NoteTextAlign.LEFT
                            paragraphBuilder.setLength(0)
                            paragraphImageRelIds.clear()
                        }
                        "pStyle" -> if (inParagraph) {
                            val styleVal = parser.attrByLocalName("val").orEmpty()
                            headingLevel = when {
                                styleVal.equals("Title", ignoreCase = true) ||
                                    styleVal.equals("Heading1", ignoreCase = true) ||
                                    styleVal.equals("1", ignoreCase = true) -> 1
                                styleVal.equals("Heading2", ignoreCase = true) ||
                                    styleVal.equals("Subtitle", ignoreCase = true) ||
                                    styleVal.equals("2", ignoreCase = true) -> 2
                                styleVal.startsWith("Heading", ignoreCase = true) -> 3
                                else -> headingLevel
                            }
                        }
                        "numPr" -> if (inParagraph) {
                            inNumPr = true
                            isParagraphListItem = true
                        }
                        "numId" -> if (inParagraph && inNumPr) {
                            paragraphNumId = parser.attrByLocalName("val")
                        }
                        "jc" -> if (inParagraph) {
                            paragraphAlign = when (parser.attrByLocalName("val")?.lowercase()) {
                                "center" -> NoteTextAlign.CENTER
                                "right", "end" -> NoteTextAlign.RIGHT
                                else -> NoteTextAlign.LEFT
                            }
                        }
                        "r" -> if (inParagraph) {
                            inRun = true
                            runBold = false
                            runItalic = false
                            runUnderline = false
                            runTextBuilder.setLength(0)
                        }
                        "b" -> if (inRun) {
                            val v = parser.attrByLocalName("val")
                            runBold = v == null || (!v.equals("0", true) && !v.equals("false", true))
                        }
                        "i" -> if (inRun) {
                            val v = parser.attrByLocalName("val")
                            runItalic = v == null || (!v.equals("0", true) && !v.equals("false", true))
                        }
                        "u" -> if (inRun) {
                            val v = parser.attrByLocalName("val")
                            runUnderline = v == null || !v.equals("none", ignoreCase = true)
                        }
                        "t", "delText" -> if (inRun) {
                            runTextBuilder.append(parser.nextText())
                        }
                        "tab" -> if (inRun) {
                            runTextBuilder.append("    ")
                        }
                        "br", "cr" -> if (inRun) {
                            runTextBuilder.append("\n")
                        }
                        "blip" -> {
                            val rId = parser.attrByLocalName("embed") ?: parser.attrByLocalName("link")
                            if (!rId.isNullOrBlank()) {
                                paragraphImageRelIds.add(rId)
                            }
                        }
                        "imagedata" -> {
                            val rId = parser.attrByLocalName("id")
                            if (!rId.isNullOrBlank()) {
                                paragraphImageRelIds.add(rId)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.localXmlName()
                    when (name) {
                        "r" -> if (inRun) {
                            flushRunInto(paragraphBuilder)
                            inRun = false
                        }
                        "numPr" -> inNumPr = false
                        "p" -> if (inParagraph) {
                            val text = paragraphBuilder.toString().trim()
                            if (inTableCell) {
                                if (text.isNotEmpty()) {
                                    if (currentCellBuilder.isNotEmpty()) currentCellBuilder.append('\n')
                                    currentCellBuilder.append(text.replace("**", "").replace("*", "").replace("__", ""))
                                }
                                paragraphImageRelIds.forEach { relId ->
                                    imageBlockByRelId[relId]?.let { blocks.add(it.copy()) }
                                }
                            } else {
                                if (text.isNotEmpty()) {
                                    val blockType = when {
                                        headingLevel in 1..3 -> NoteBlockType.HEADING
                                        isParagraphListItem && paragraphNumId in numberedNumIds -> NoteBlockType.NUMBERED_LIST
                                        isParagraphListItem -> NoteBlockType.BULLET_LIST
                                        else -> NoteBlockType.PARAGRAPH
                                    }
                                    blocks.add(
                                        NoteBlock(
                                            type = blockType,
                                            text = text,
                                            headingLevel = headingLevel.coerceIn(1, 3),
                                            align = paragraphAlign
                                        )
                                    )
                                }
                                paragraphImageRelIds.forEach { relId ->
                                    imageBlockByRelId[relId]?.let { blocks.add(it.copy()) }
                                }
                            }
                            inParagraph = false
                        }
                        "tc" -> if (tableDepth == 1 && inTableCell) {
                            currentRowCells.add(currentCellBuilder.toString().trim())
                            inTableCell = false
                        }
                        "tr" -> if (tableDepth == 1 && inTableRow) {
                            if (currentRowCells.any { it.isNotBlank() } || currentRowCells.isNotEmpty()) {
                                currentTableRows.add(currentRowCells.toMutableList())
                            }
                            inTableRow = false
                        }
                        "tbl" -> if (tableDepth > 0) {
                            if (tableDepth == 1 && currentTableRows.isNotEmpty()) {
                                val maxCols = currentTableRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                                val normalizedRows = currentTableRows.map { row ->
                                    if (row.size < maxCols) row + List(maxCols - row.size) { "" } else row.toList()
                                }
                                blocks.add(
                                    NoteBlock(
                                        type = NoteBlockType.TABLE,
                                        tableRows = normalizedRows
                                    )
                                )
                            }
                            tableDepth--
                        }
                        "body" -> inBody = false
                    }
                }
            }
            event = parser.next()
        }

        return blocks
    }

    /**
     * Safely scans legacy binary `.doc` files for contiguous printable ASCII/UTF-8 runs
     * when OLE2 Word streams are present; always paired with preserving the original `.doc` attachment.
     */
    internal fun extractReadableRunsFromLegacyDoc(bytes: ByteArray): List<NoteBlock> {
        if (bytes.isEmpty()) return emptyList()
        val sample = if (bytes.size > 512_000) bytes.copyOf(512_000) else bytes
        val candidates = mutableListOf<String>()
        val cur = StringBuilder()
        for (b in sample) {
            val code = b.toInt() and 0xFF
            if (code in 32..126 || code == 9 || code == 10 || code == 13) {
                cur.append(code.toChar())
            } else {
                val flushed = cur.toString().trim()
                if (flushed.length >= 24 && flushed.count { it.isLetterOrDigit() } >= 12) {
                    candidates.add(flushed.replace(Regex("\\s+"), " "))
                }
                cur.setLength(0)
            }
        }
        val tail = cur.toString().trim()
        if (tail.length >= 24 && tail.count { it.isLetterOrDigit() } >= 12) {
            candidates.add(tail.replace(Regex("\\s+"), " "))
        }
        val filtered = candidates
            .filterNot { line ->
                line.contains("Microsoft", ignoreCase = true) && line.contains("Word", ignoreCase = true) ||
                    line.startsWith("Root Entry", ignoreCase = true) ||
                    line.startsWith("WordDocument", ignoreCase = true)
            }
            .distinct()
            .take(40)
        return filtered.map { line -> NoteBlock(type = NoteBlockType.PARAGRAPH, text = line) }
    }

    private fun String.localXmlName(): String = substringAfter(':')

    private fun XmlPullParser.attrByLocalName(localName: String): String? {
        for (i in 0 until attributeCount) {
            val attrName = getAttributeName(i)
            if (attrName == localName || attrName.substringAfter(':') == localName) {
                return getAttributeValue(i)
            }
        }
        return null
    }
}
