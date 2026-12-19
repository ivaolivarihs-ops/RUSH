package com.rush.flashcards.data.importer

import com.rush.flashcards.data.local.NoteAttachmentStorage
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.NoteTextAlign
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

data class ImportedNoteDocumentResult(
    val suggestedTitle: String,
    val document: NoteRichDocument
)

data class InAppDocumentPreviewContent(
    val title: String,
    val formatLabel: String,
    val blocks: List<NoteBlock>,
    val errorMessage: String? = null
)

/**
 * Pure Kotlin/Android parser for PDF, DOCX, DOC, TXT, Markdown, CSV, and RTF note uploads and in-app viewing.
 * Always preserves the original uploaded file as a DOCUMENT attachment block and extracts structured
 * headings, paragraphs, bold/italic/underline runs, alignment, lists, tables, and embedded images.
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
                    ext == "doc" || mimeType == "application/msword" ->
                        "Word document preserved"
                    ext == "md" || ext == "markdown" || mimeType.contains("markdown", ignoreCase = true) ->
                        "Markdown document preserved & extracted below"
                    ext == "csv" || mimeType.contains("csv", ignoreCase = true) ->
                        "CSV spreadsheet preserved & extracted below"
                    ext == "rtf" || mimeType.contains("rtf", ignoreCase = true) ->
                        "RTF document preserved & extracted below"
                    ext == "txt" || mimeType.startsWith("text/plain", ignoreCase = true) ->
                        "Text document preserved & extracted below"
                    else -> "Document attachment preserved"
                },
                attachmentFileName = storedFileName,
                attachmentDisplayName = displayName,
                attachmentMimeType = mimeType,
                attachmentSizeBytes = sizeBytes,
                attachmentSha256 = sha256
            )
        )

        val extracted = when {
            ext == "docx" || mimeType.contains("wordprocessingml", ignoreCase = true) -> {
                runCatching {
                    attachmentFile.inputStream().buffered(65_536).use { input ->
                        parseDocxStream(input, imageSaver)
                    }
                }.getOrDefault(emptyList())
            }
            ext == "doc" || mimeType == "application/msword" || mimeType == "application/vnd.ms-word" -> {
                runCatching {
                    extractReadableRunsFromLegacyDoc(attachmentFile.readBytes())
                }.getOrDefault(emptyList())
            }
            ext == "md" || ext == "markdown" || mimeType.contains("markdown", ignoreCase = true) -> {
                runCatching {
                    parsePlainOrMarkdownText(readUtf8Bounded(attachmentFile), isMarkdown = true)
                }.getOrDefault(emptyList())
            }
            ext == "csv" || mimeType.contains("csv", ignoreCase = true) -> {
                runCatching {
                    val rows = parseCsvToTableRows(readUtf8Bounded(attachmentFile))
                    if (rows.isNotEmpty()) listOf(NoteBlock(type = NoteBlockType.TABLE, tableRows = rows))
                    else emptyList()
                }.getOrDefault(emptyList())
            }
            ext == "rtf" || mimeType.contains("rtf", ignoreCase = true) -> {
                runCatching {
                    extractReadableBlocksFromRtf(readUtf8Bounded(attachmentFile))
                }.getOrDefault(emptyList())
            }
            ext == "txt" || mimeType.startsWith("text/plain", ignoreCase = true) -> {
                runCatching {
                    parsePlainOrMarkdownText(readUtf8Bounded(attachmentFile), isMarkdown = false)
                }.getOrDefault(emptyList())
            }
            else -> emptyList()
        }
        blocks.addAll(extracted)

        if (blocks.size == 1 && ext != "pdf" && !mimeType.contains("pdf", ignoreCase = true)) {
            blocks.add(
                NoteBlock(
                    type = NoteBlockType.PARAGRAPH,
                    text = "Original file attached above. Tap View to read inside RUSH or add your study notes below."
                )
            )
        }

        return ImportedNoteDocumentResult(
            suggestedTitle = baseTitle,
            document = NoteRichDocument(version = 1, blocks = blocks)
        )
    }

    /**
     * Parses a stored non-PDF document file for RUSH's built-in in-app document viewer
     * without requiring any external app. Gracefully handles missing, corrupted, or unsupported files.
     */
    fun parseDocumentForInAppViewing(
        file: File?,
        displayName: String,
        mimeType: String
    ): InAppDocumentPreviewContent {
        val cleanTitle = displayName.ifBlank { file?.name ?: "Document" }
        val ext = cleanTitle.substringAfterLast('.', file?.extension.orEmpty()).lowercase()
        val formatLabel = when {
            ext == "docx" || mimeType.contains("wordprocessingml", ignoreCase = true) -> "DOCX"
            ext == "doc" || mimeType == "application/msword" || mimeType == "application/vnd.ms-word" -> "DOC"
            ext == "md" || ext == "markdown" || mimeType.contains("markdown", ignoreCase = true) -> "Markdown"
            ext == "csv" || mimeType.contains("csv", ignoreCase = true) -> "CSV"
            ext == "rtf" || mimeType.contains("rtf", ignoreCase = true) -> "RTF"
            ext == "txt" || mimeType.startsWith("text/plain", ignoreCase = true) -> "Text"
            ext.isNotBlank() -> ext.uppercase()
            else -> "Document"
        }

        if (file == null || !file.isFile || !file.exists()) {
            return InAppDocumentPreviewContent(
                title = cleanTitle,
                formatLabel = formatLabel,
                blocks = emptyList(),
                errorMessage = "This attachment file is missing from local storage. Re-import the APKG or re-sync from Google Drive to restore it."
            )
        }
        if (file.length() <= 0L) {
            return InAppDocumentPreviewContent(
                title = cleanTitle,
                formatLabel = formatLabel,
                blocks = emptyList(),
                errorMessage = "This document file appears to be empty (0 bytes)."
            )
        }

        return runCatching {
            val blocks: List<NoteBlock> = when {
                ext == "docx" || mimeType.contains("wordprocessingml", ignoreCase = true) -> {
                    file.inputStream().buffered(65_536).use { input ->
                        parseDocxStream(input) { _, _ -> null }
                    }
                }
                ext == "doc" || mimeType == "application/msword" || mimeType == "application/vnd.ms-word" -> {
                    extractReadableRunsFromLegacyDoc(file.readBytes())
                }
                ext == "md" || ext == "markdown" || mimeType.contains("markdown", ignoreCase = true) -> {
                    parsePlainOrMarkdownText(readUtf8Bounded(file), isMarkdown = true)
                }
                ext == "csv" || mimeType.contains("csv", ignoreCase = true) -> {
                    val rows = parseCsvToTableRows(readUtf8Bounded(file))
                    if (rows.isNotEmpty()) listOf(NoteBlock(type = NoteBlockType.TABLE, tableRows = rows))
                    else emptyList()
                }
                ext == "rtf" || mimeType.contains("rtf", ignoreCase = true) -> {
                    extractReadableBlocksFromRtf(readUtf8Bounded(file))
                }
                ext == "txt" || mimeType.startsWith("text/", ignoreCase = true) -> {
                    parsePlainOrMarkdownText(readUtf8Bounded(file), isMarkdown = false)
                }
                else -> {
                    val raw = file.readBytes()
                    if (isMostlyReadableText(raw)) {
                        parsePlainOrMarkdownText(raw.toString(Charsets.UTF_8), isMarkdown = false)
                    } else {
                        return InAppDocumentPreviewContent(
                            title = cleanTitle,
                            formatLabel = formatLabel,
                            blocks = emptyList(),
                            errorMessage = "Inline viewing is not supported for .$ext files yet. You can still open it with an external app if available."
                        )
                    }
                }
            }

            if (blocks.isEmpty()) {
                InAppDocumentPreviewContent(
                    title = cleanTitle,
                    formatLabel = formatLabel,
                    blocks = emptyList(),
                    errorMessage = "No readable text or tables could be extracted from this $formatLabel file. It may be scanned, encrypted, or damaged."
                )
            } else {
                InAppDocumentPreviewContent(
                    title = cleanTitle,
                    formatLabel = formatLabel,
                    blocks = blocks
                )
            }
        }.getOrElse {
            InAppDocumentPreviewContent(
                title = cleanTitle,
                formatLabel = formatLabel,
                blocks = emptyList(),
                errorMessage = "Unable to open this $formatLabel file inline because the file appears corrupted or uses an unsupported variant."
            )
        }
    }

    internal fun parsePlainOrMarkdownText(rawText: String, isMarkdown: Boolean): List<NoteBlock> {
        val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isBlank()) return emptyList()

        val lines = normalized.split('\n')
        val blocks = mutableListOf<NoteBlock>()
        val paragraphBuf = mutableListOf<String>()
        val tableBuf = mutableListOf<String>()
        val headingRegex = Regex("""^(#{1,3})\s+(.+)$""")
        val bulletRegex = Regex("""^[-*+]\s+(.+)$""")
        val numberedRegex = Regex("""^\d+[.)]\s+(.+)$""")
        val tableSepRegex = Regex("""^:?-{2,}:?$""")

        fun flushParagraph() {
            if (paragraphBuf.isEmpty()) return
            val joined = paragraphBuf.joinToString("\n").trim()
            if (joined.isNotEmpty()) {
                blocks.add(NoteBlock(type = NoteBlockType.PARAGRAPH, text = joined))
            }
            paragraphBuf.clear()
        }

        fun flushTable() {
            if (tableBuf.isEmpty()) return
            val parsedRows = mutableListOf<List<String>>()
            for (line in tableBuf) {
                val trimmed = line.trim().removePrefix("|").removeSuffix("|")
                val cells = trimmed.split('|').map { it.trim() }
                val isSep = cells.isNotEmpty() && cells.all { it.isNotEmpty() && tableSepRegex.matches(it) }
                if (!isSep && cells.isNotEmpty()) {
                    parsedRows.add(cells)
                }
            }
            if (parsedRows.size >= 2) {
                val maxCols = parsedRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                val normalizedRows = parsedRows.map { row ->
                    if (row.size < maxCols) row + List(maxCols - row.size) { "" } else row
                }
                blocks.add(NoteBlock(type = NoteBlockType.TABLE, tableRows = normalizedRows))
            } else {
                paragraphBuf.addAll(tableBuf)
                flushParagraph()
            }
            tableBuf.clear()
        }

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                flushTable()
                flushParagraph()
                continue
            }
            if (isMarkdown && trimmed.contains('|') && trimmed.count { it == '|' } >= 2) {
                flushParagraph()
                tableBuf.add(trimmed)
                continue
            } else if (tableBuf.isNotEmpty()) {
                flushTable()
            }

            if (isMarkdown) {
                val headingMatch = headingRegex.matchEntire(trimmed)
                if (headingMatch != null) {
                    flushParagraph()
                    blocks.add(
                        NoteBlock(
                            type = NoteBlockType.HEADING,
                            headingLevel = headingMatch.groupValues[1].length.coerceIn(1, 3),
                            text = headingMatch.groupValues[2].trim()
                        )
                    )
                    continue
                }
                val bulletMatch = bulletRegex.matchEntire(trimmed)
                if (bulletMatch != null) {
                    flushParagraph()
                    blocks.add(
                        NoteBlock(
                            type = NoteBlockType.BULLET_LIST,
                            text = bulletMatch.groupValues[1].trim()
                        )
                    )
                    continue
                }
                val numMatch = numberedRegex.matchEntire(trimmed)
                if (numMatch != null) {
                    flushParagraph()
                    blocks.add(
                        NoteBlock(
                            type = NoteBlockType.NUMBERED_LIST,
                            text = numMatch.groupValues[1].trim()
                        )
                    )
                    continue
                }
            }
            paragraphBuf.add(rawLine.trimEnd())
        }
        flushTable()
        flushParagraph()
        return blocks
    }

    internal fun parseCsvToTableRows(rawCsv: String, maxRows: Int = 250): List<List<String>> {
        val normalized = rawCsv.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isBlank()) return emptyList()

        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < normalized.length && rows.size < maxRows) {
            val ch = normalized[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < normalized.length && normalized[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(cell.toString().trim())
                    cell.setLength(0)
                }
                ch == '\n' -> {
                    currentRow.add(cell.toString().trim())
                    cell.setLength(0)
                    if (currentRow.any { it.isNotBlank() }) {
                        rows.add(currentRow.toList())
                    }
                    currentRow.clear()
                }
                else -> cell.append(ch)
            }
            i++
        }
        if ((cell.isNotEmpty() || currentRow.isNotEmpty()) && rows.size < maxRows) {
            currentRow.add(cell.toString().trim())
            if (currentRow.any { it.isNotBlank() }) {
                rows.add(currentRow.toList())
            }
        }
        if (rows.isEmpty()) return emptyList()
        val maxCols = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        return rows.map { row ->
            if (row.size < maxCols) row + List(maxCols - row.size) { "" } else row
        }
    }

    internal fun extractReadableBlocksFromRtf(rawRtf: String): List<NoteBlock> {
        if (rawRtf.isBlank()) return emptyList()
        val cleaned = rawRtf
            .replace(Regex("""\{\\\*[^{}]*\}"""), "")
            .replace(Regex("""\\(par|line)\b\s?"""), "\n")
            .replace(Regex("""\\tab\b\s?"""), "    ")
            .replace(Regex("""\\'([0-9a-fA-F]{2})""")) { match ->
                match.groupValues[1].toIntOrNull(16)?.toChar()?.toString().orEmpty()
            }
            .replace(Regex("""\\[a-zA-Z]+-?\d*\s?"""), "")
            .replace("{", "")
            .replace("}", "")
        return parsePlainOrMarkdownText(cleaned, isMarkdown = false)
    }

    private fun readUtf8Bounded(file: File, maxBytes: Int = 1_500_000): String {
        val bytes = file.inputStream().use { input ->
            val buf = ByteArray(minOf(file.length().coerceAtMost(maxBytes.toLong()).toInt(), maxBytes))
            var offset = 0
            while (offset < buf.size) {
                val read = input.read(buf, offset, buf.size - offset)
                if (read <= 0) break
                offset += read
            }
            if (offset == buf.size) buf else buf.copyOf(offset)
        }
        val clean = stripLeadingUtf8BomAndWhitespace(bytes)
        return clean.toString(Charsets.UTF_8)
    }

    private fun isMostlyReadableText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val sampleLen = minOf(bytes.size, 4096)
        var printable = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b in 32..126 || b == 9 || b == 10 || b == 13 || b >= 128) {
                printable++
            }
        }
        return printable.toFloat() / sampleLen.toFloat() >= 0.85f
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
        parseXmlWithSax(
            bytes = bytes,
            handler = object : DefaultHandler() {
                override fun startElement(
                    uri: String?,
                    localName: String?,
                    qName: String?,
                    attributes: Attributes?
                ) {
                    if (resolveTagName(localName, qName) == "Relationship") {
                        val id = attributes?.attrByLocalName("Id")
                        val target = attributes?.attrByLocalName("Target")
                        if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                            map[id] = target
                        }
                    }
                }
            }
        )
        return map
    }

    internal fun parseNumberingXml(bytes: ByteArray): Set<String> {
        val abstractOrderedById = mutableMapOf<String, Boolean>()
        val numIdToAbstractId = mutableMapOf<String, String>()
        var currentAbstractId: String? = null
        var currentNumId: String? = null

        parseXmlWithSax(
            bytes = bytes,
            handler = object : DefaultHandler() {
                override fun startElement(
                    uri: String?,
                    localName: String?,
                    qName: String?,
                    attributes: Attributes?
                ) {
                    when (resolveTagName(localName, qName)) {
                        "abstractNum" -> currentAbstractId = attributes?.attrByLocalName("abstractNumId")
                        "numFmt" -> {
                            val fmt = attributes?.attrByLocalName("val")?.lowercase().orEmpty()
                            val aid = currentAbstractId
                            if (!aid.isNullOrBlank() && aid !in abstractOrderedById) {
                                abstractOrderedById[aid] = fmt != "bullet" && fmt != "none" && fmt.isNotBlank()
                            }
                        }
                        "num" -> currentNumId = attributes?.attrByLocalName("numId")
                        "abstractNumId" -> {
                            val nid = currentNumId
                            val aid = attributes?.attrByLocalName("val")
                            if (!nid.isNullOrBlank() && !aid.isNullOrBlank()) {
                                numIdToAbstractId[nid] = aid
                            }
                        }
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    when (resolveTagName(localName, qName)) {
                        "abstractNum" -> currentAbstractId = null
                        "num" -> currentNumId = null
                    }
                }
            }
        )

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
        var inRunTextTag = false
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

        parseXmlWithSax(
            bytes = bytes,
            handler = object : DefaultHandler() {
                override fun startElement(
                    uri: String?,
                    localName: String?,
                    qName: String?,
                    attributes: Attributes?
                ) {
                    val name = resolveTagName(localName, qName)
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
                            val styleVal = attributes?.attrByLocalName("val").orEmpty()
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
                            paragraphNumId = attributes?.attrByLocalName("val")
                        }
                        "jc" -> if (inParagraph) {
                            paragraphAlign = when (attributes?.attrByLocalName("val")?.lowercase()) {
                                "center" -> NoteTextAlign.CENTER
                                "right", "end" -> NoteTextAlign.RIGHT
                                else -> NoteTextAlign.LEFT
                            }
                        }
                        "r" -> if (inParagraph) {
                            inRun = true
                            inRunTextTag = false
                            runBold = false
                            runItalic = false
                            runUnderline = false
                            runTextBuilder.setLength(0)
                        }
                        "b" -> if (inRun) {
                            val v = attributes?.attrByLocalName("val")
                            runBold = v == null || (!v.equals("0", true) && !v.equals("false", true))
                        }
                        "i" -> if (inRun) {
                            val v = attributes?.attrByLocalName("val")
                            runItalic = v == null || (!v.equals("0", true) && !v.equals("false", true))
                        }
                        "u" -> if (inRun) {
                            val v = attributes?.attrByLocalName("val")
                            runUnderline = v == null || !v.equals("none", ignoreCase = true)
                        }
                        "t", "delText" -> if (inRun) {
                            inRunTextTag = true
                        }
                        "tab" -> if (inRun) {
                            runTextBuilder.append("    ")
                        }
                        "br", "cr" -> if (inRun) {
                            runTextBuilder.append("\n")
                        }
                        "blip" -> {
                            val rId = attributes?.attrByLocalName("embed") ?: attributes?.attrByLocalName("link")
                            if (!rId.isNullOrBlank()) {
                                paragraphImageRelIds.add(rId)
                            }
                        }
                        "imagedata" -> {
                            val rId = attributes?.attrByLocalName("id")
                            if (!rId.isNullOrBlank()) {
                                paragraphImageRelIds.add(rId)
                            }
                        }
                    }
                }

                override fun characters(ch: CharArray?, start: Int, length: Int) {
                    if (inRun && inRunTextTag && ch != null && length > 0) {
                        runTextBuilder.append(ch, start, length)
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    when (resolveTagName(localName, qName)) {
                        "t", "delText" -> inRunTextTag = false
                        "r" -> if (inRun) {
                            inRunTextTag = false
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
        )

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

    private fun parseXmlWithSax(bytes: ByteArray, handler: DefaultHandler) {
        val cleanBytes = stripLeadingUtf8BomAndWhitespace(bytes)
        if (cleanBytes.isEmpty()) return
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newSAXParser()
        parser.parse(ByteArrayInputStream(cleanBytes), handler)
    }

    private fun stripLeadingUtf8BomAndWhitespace(bytes: ByteArray): ByteArray {
        var offset = 0
        if (
            bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            offset = 3
        }
        while (offset < bytes.size) {
            val b = bytes[offset].toInt() and 0xFF
            if (b == 0x20 || b == 0x09 || b == 0x0A || b == 0x0D) {
                offset++
            } else {
                break
            }
        }
        return if (offset == 0) bytes else bytes.copyOfRange(offset, bytes.size)
    }

    private fun resolveTagName(localName: String?, qName: String?): String {
        val raw = if (!qName.isNullOrBlank()) qName else localName.orEmpty()
        return raw.localXmlName()
    }

    private fun String.localXmlName(): String = substringAfter(':')

    private fun Attributes.attrByLocalName(localName: String): String? {
        for (i in 0 until length) {
            val attrQName = getQName(i)
            val attrLocal = getLocalName(i)
            if (
                attrQName == localName ||
                attrQName?.substringAfter(':') == localName ||
                attrLocal == localName ||
                attrLocal?.substringAfter(':') == localName
            ) {
                return getValue(i)
            }
        }
        return null
    }
}
