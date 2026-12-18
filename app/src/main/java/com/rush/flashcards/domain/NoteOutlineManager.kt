package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.NoteTextAlign

data class NoteOutlineItem(
    val blockId: String,
    val blockIndex: Int,
    val level: Int,
    val title: String
)

data class ParsedHeadingPrefix(
    val level: Int,
    val strippedText: String
)

data class BlockStyleUpdateResult(
    val blocks: List<NoteBlock>,
    val focusedBlockId: String,
    val selectionStart: Int,
    val selectionEnd: Int
)

/**
 * Pure outline extraction, Markdown H1-H3 recognition, selection-aware block formatting,
 * structured table clipboard serialization/parsing, and scroll-position active section tracking
 * for Deck Notes.
 */
object NoteOutlineManager {

    private val markdownHeadingRegex = Regex("""^(#{1,3})[ \t]+(.*)$""")
    private val inlineFormattingMarkers = Regex("""\*\*|__|\*""")
    private val markdownTableSeparatorCellRegex = Regex("""^:?-{2,}:?$""")

    /**
     * Extracts Heading 1, 2, and 3 items in document order.
     * Each item carries its underlying [NoteBlock.id] as a stable identifier so duplicate
     * heading titles remain individually addressable.
     * Ordinary paragraphs, lists, tables, images, and attachments are never classified as headings.
     */
    fun extractOutline(blocks: List<NoteBlock>): List<NoteOutlineItem> {
        return blocks.mapIndexedNotNull { index, block ->
            if (block.type != NoteBlockType.HEADING) return@mapIndexedNotNull null
            val safeLevel = block.headingLevel.coerceIn(1, 3)
            val cleanedTitle = stripInlineMarkup(block.text)
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                ?: "Untitled Heading"
            NoteOutlineItem(
                blockId = block.id,
                blockIndex = index,
                level = safeLevel,
                title = cleanedTitle
            )
        }
    }

    /**
     * Recognizes strict Markdown H1/H2/H3 syntax (`# Title`, `## Title`, `### Title`).
     * Requires whitespace after 1-3 `#` characters so hashtags (`#tag`), H4+ (`#### ...`),
     * and ordinary paragraphs are never misclassified as headings.
     */
    fun parseMarkdownHeadingPrefix(text: String): ParsedHeadingPrefix? {
        if (text.contains('\n') || text.contains('\r')) return null
        val trimmedLeading = text.trimStart()
        val match = markdownHeadingRegex.matchEntire(trimmedLeading) ?: return null
        val hashes = match.groupValues[1]
        val content = match.groupValues[2]
        return ParsedHeadingPrefix(
            level = hashes.length.coerceIn(1, 3),
            strippedText = content
        )
    }

    /**
     * Applies a target block style ([NoteBlockType.HEADING], [NoteBlockType.PARAGRAPH],
     * [NoteBlockType.BULLET_LIST], or [NoteBlockType.NUMBERED_LIST]) to either:
     * - The highlighted substring inside a block (splitting cleanly into continuous before / styled / after blocks), OR
     * - The entire block when the cursor is collapsed or covers the whole block.
     */
    fun applyBlockStyleToSelection(
        blocks: List<NoteBlock>,
        targetBlockId: String,
        selectionStart: Int,
        selectionEnd: Int,
        targetType: NoteBlockType,
        headingLevel: Int = 1
    ): BlockStyleUpdateResult {
        val idx = blocks.indexOfFirst { it.id == targetBlockId }
        if (idx < 0) {
            return BlockStyleUpdateResult(
                blocks = blocks,
                focusedBlockId = targetBlockId,
                selectionStart = selectionStart,
                selectionEnd = selectionEnd
            )
        }
        val block = blocks[idx]
        val safeLevel = headingLevel.coerceIn(1, 3)
        val rawStart = minOf(selectionStart, selectionEnd).coerceIn(0, block.text.length)
        val rawEnd = maxOf(selectionStart, selectionEnd).coerceIn(rawStart, block.text.length)

        val selectedSlice = if (rawStart < rawEnd) block.text.substring(rawStart, rawEnd) else ""
        val beforeSlice = block.text.substring(0, rawStart).trimEnd('\n', '\r')
        val afterSlice = block.text.substring(rawEnd).trimStart('\n', '\r')
        val isPartialSelection = rawStart < rawEnd &&
            selectedSlice.isNotBlank() &&
            (beforeSlice.isNotBlank() || afterSlice.isNotBlank())

        if (!isPartialSelection) {
            val updatedBlock = when (targetType) {
                NoteBlockType.HEADING -> block.copy(type = NoteBlockType.HEADING, headingLevel = safeLevel)
                NoteBlockType.PARAGRAPH -> block.copy(type = NoteBlockType.PARAGRAPH)
                NoteBlockType.BULLET_LIST -> {
                    if (block.type == NoteBlockType.BULLET_LIST) block.copy(type = NoteBlockType.PARAGRAPH)
                    else block.copy(type = NoteBlockType.BULLET_LIST)
                }
                NoteBlockType.NUMBERED_LIST -> {
                    if (block.type == NoteBlockType.NUMBERED_LIST) block.copy(type = NoteBlockType.PARAGRAPH)
                    else block.copy(type = NoteBlockType.NUMBERED_LIST)
                }
                else -> block
            }
            val updatedList = blocks.toMutableList().apply { set(idx, updatedBlock) }
            return BlockStyleUpdateResult(
                blocks = updatedList,
                focusedBlockId = updatedBlock.id,
                selectionStart = rawStart,
                selectionEnd = rawEnd
            )
        }

        val styledText = selectedSlice.trim('\n', '\r')
        val styledBlock = NoteBlock(
            type = targetType,
            headingLevel = if (targetType == NoteBlockType.HEADING) safeLevel else 1,
            text = styledText,
            align = block.align
        )

        val replacement = buildList {
            if (beforeSlice.isNotBlank()) {
                add(block.copy(text = beforeSlice))
            }
            add(styledBlock)
            if (afterSlice.isNotBlank()) {
                add(
                    NoteBlock(
                        type = if (block.type == NoteBlockType.HEADING) NoteBlockType.PARAGRAPH else block.type,
                        headingLevel = block.headingLevel,
                        text = afterSlice,
                        align = block.align
                    )
                )
            }
        }

        val mutable = blocks.toMutableList()
        mutable.removeAt(idx)
        mutable.addAll(idx, replacement)

        return BlockStyleUpdateResult(
            blocks = mutable,
            focusedBlockId = styledBlock.id,
            selectionStart = 0,
            selectionEnd = styledText.length
        )
    }

    /**
     * Serializes a note table to tab-separated values (TSV) so copying preserves rows, columns,
     * multi-line cells, and inline formatting (`**bold**`, `*italic*`, `__underline__`),
     * while remaining compatible with Google Docs, Sheets, and spreadsheets.
     */
    fun serializeTableToClipboard(rows: List<List<String>>): String {
        if (rows.isEmpty()) return ""
        val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        return rows.joinToString("\n") { row ->
            val padded = if (row.size < colCount) row + List(colCount - row.size) { "" } else row
            padded.joinToString("\t") { cell ->
                cell.replace("\r\n", "\n")
                    .replace('\r', '\n')
                    .replace("\t", "    ")
                    .replace("\n", "\\n")
            }
        }
    }

    /**
     * Parses structured table data from clipboard text — supporting both TSV tables
     * (RUSH Copy Table, Google Docs, Sheets, Excel) and Markdown pipe tables (`| A | B |`) —
     * preserving cell structure and inline formatting markers (`**bold**`, `*italic*`, `__underline__`).
     * Returns `null` if the text is not a recognizable table.
     */
    fun parseTableFromClipboard(pastedText: String): List<List<String>>? {
        val normalized = pastedText.replace("\r\n", "\n").replace('\r', '\n').trim('\n')
        if (normalized.isBlank()) return null

        val nonEmptyLines = normalized.split('\n').filter { it.isNotBlank() }
        if (nonEmptyLines.isEmpty()) return null

        // 1. Tab-separated table (TSV) from RUSH / Google Docs / Google Sheets / Excel
        val tabbedLines = nonEmptyLines.count { it.contains('\t') }
        val isTsvTable = (nonEmptyLines.size >= 2 && tabbedLines >= 2 && tabbedLines * 2 >= nonEmptyLines.size) ||
            (nonEmptyLines.size == 1 && nonEmptyLines[0].count { it == '\t' } >= 1)
        if (isTsvTable) {
            val rawRows = nonEmptyLines.map { line ->
                line.split('\t').map { rawCell ->
                    rawCell.replace("\\n", "\n")
                }
            }
            val colCount = rawRows.maxOfOrNull { it.size }?.coerceAtLeast(2) ?: return null
            return rawRows.map { row ->
                if (row.size < colCount) row + List(colCount - row.size) { "" } else row
            }
        }

        // 2. Markdown pipe table (`| Header 1 | Header 2 |\n| --- | --- |\n| Val 1 | Val 2 |`)
        if (nonEmptyLines.size >= 2 && nonEmptyLines.all { it.trim().contains('|') }) {
            val parsedPipeRows = mutableListOf<List<String>>()
            for (line in nonEmptyLines) {
                val trimmed = line.trim().removePrefix("|").removeSuffix("|")
                val cells = trimmed.split('|').map { it.trim().replace("\\n", "\n") }
                if (cells.size < 2) return null
                val isSeparatorRow = cells.all { it.isNotEmpty() && markdownTableSeparatorCellRegex.matches(it) }
                if (!isSeparatorRow) {
                    parsedPipeRows.add(cells)
                }
            }
            if (parsedPipeRows.size >= 2) {
                val colCount = parsedPipeRows.maxOfOrNull { it.size }?.coerceAtLeast(2) ?: return null
                return parsedPipeRows.map { row ->
                    if (row.size < colCount) row + List(colCount - row.size) { "" } else row
                }
            }
        }

        return null
    }

    /**
     * Parses pasted text into structured [NoteBlock]s, recognizing Markdown `# `, `## `, and `### `
     * lines as H1-H3 headings while keeping ordinary lines and multi-line prose as PARAGRAPH blocks.
     */
    fun parsePastedTextIntoBlocks(
        pastedText: String,
        align: NoteTextAlign = NoteTextAlign.LEFT
    ): List<NoteBlock> {
        val normalized = pastedText.replace("\r\n", "\n").replace('\r', '\n')
        if (normalized.isBlank()) return emptyList()

        val lines = normalized.split('\n')
        val result = mutableListOf<NoteBlock>()
        val paragraphBuffer = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphBuffer.isEmpty()) return
            val joined = paragraphBuffer.joinToString("\n").trim()
            if (joined.isNotEmpty()) {
                result.add(
                    NoteBlock(
                        type = NoteBlockType.PARAGRAPH,
                        text = joined,
                        align = align
                    )
                )
            }
            paragraphBuffer.clear()
        }

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                flushParagraph()
                continue
            }
            val parsedHeading = parseMarkdownHeadingPrefix(trimmed)
            if (parsedHeading != null) {
                flushParagraph()
                result.add(
                    NoteBlock(
                        type = NoteBlockType.HEADING,
                        headingLevel = parsedHeading.level,
                        text = parsedHeading.strippedText.trim(),
                        align = align
                    )
                )
            } else {
                paragraphBuffer.add(rawLine)
            }
        }
        flushParagraph()

        return result
    }

    /**
     * Determines which heading corresponds to the currently viewed section based on the visible scroll range.
     * Prefers the nearest H1-H3 heading at or above [firstVisibleBlockIndex]; if the viewport sits above
     * the first heading in the note, falls back to the first visible H1-H3 heading in [visibleBlockIndices].
     */
    fun resolveActiveHeadingId(
        blocks: List<NoteBlock>,
        firstVisibleBlockIndex: Int,
        visibleBlockIndices: List<Int>
    ): String? {
        if (blocks.isEmpty()) return null
        val clampedFirst = firstVisibleBlockIndex.coerceIn(0, blocks.lastIndex)

        for (i in clampedFirst downTo 0) {
            val block = blocks[i]
            if (block.type == NoteBlockType.HEADING && block.headingLevel in 1..3) {
                return block.id
            }
        }

        for (visIdx in visibleBlockIndices) {
            val block = blocks.getOrNull(visIdx) ?: continue
            if (block.type == NoteBlockType.HEADING && block.headingLevel in 1..3) {
                return block.id
            }
        }

        return null
    }

    /**
     * Serializes the entire Deck Notes document (title, headings, paragraphs, bullet/numbered lists,
     * full tables, images, and attached documents) into structured plain text suitable for system clipboard copy.
     */
    fun serializeDocumentToClipboard(title: String, doc: NoteRichDocument): String {
        val sections = mutableListOf<String>()
        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) {
            sections.add(cleanTitle)
        }
        var numberedOrdinal = 0
        for (block in doc.blocks) {
            if (block.type == NoteBlockType.NUMBERED_LIST) {
                numberedOrdinal += 1
            } else {
                numberedOrdinal = 0
            }
            val rendered = when (block.type) {
                NoteBlockType.HEADING -> {
                    val content = block.text.trim()
                    if (content.isEmpty()) "" else "${"#".repeat(block.headingLevel.coerceIn(1, 3))} $content"
                }
                NoteBlockType.PARAGRAPH -> block.text.trimEnd()
                NoteBlockType.BULLET_LIST -> {
                    val content = block.text.trim()
                    if (content.isEmpty()) "" else "- $content"
                }
                NoteBlockType.NUMBERED_LIST -> {
                    val content = block.text.trim()
                    if (content.isEmpty()) "" else "$numberedOrdinal. $content"
                }
                NoteBlockType.TABLE -> serializeTableToClipboard(block.tableRows)
                NoteBlockType.IMAGE -> {
                    val label = block.text.trim()
                        .ifBlank { block.attachmentDisplayName?.trim().orEmpty() }
                        .ifBlank { block.attachmentFileName?.trim().orEmpty() }
                        .ifBlank { "Image" }
                    "[Image: $label]"
                }
                NoteBlockType.DOCUMENT -> {
                    val label = block.attachmentDisplayName?.trim().orEmpty()
                        .ifBlank { block.attachmentFileName?.trim().orEmpty() }
                        .ifBlank { "Document" }
                    "[Document: $label]"
                }
            }
            if (rendered.isNotBlank()) {
                sections.add(rendered)
            }
        }
        return sections.joinToString("\n\n")
    }

    /**
     * Serializes the entire Deck Notes document into clean semantic HTML (headings, inline bold/italic/underline,
     * grouped lists, full HTML tables with column widths, image captions, and document labels) so pasting into
     * rich editors such as Google Docs, Gmail, or Word preserves formatting and structure.
     */
    fun serializeDocumentToHtml(title: String, doc: NoteRichDocument): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html><body>")
        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) {
            sb.append("<h1>").append(escapeHtml(cleanTitle)).append("</h1>")
        }

        var openListTag: String? = null
        fun closeListIfOpen() {
            if (openListTag != null) {
                sb.append("</").append(openListTag).append(">")
                openListTag = null
            }
        }

        for (block in doc.blocks) {
            val alignAttr = when (block.align) {
                NoteTextAlign.LEFT -> ""
                NoteTextAlign.CENTER -> " style=\"text-align:center;\""
                NoteTextAlign.RIGHT -> " style=\"text-align:right;\""
            }
            when (block.type) {
                NoteBlockType.HEADING -> {
                    closeListIfOpen()
                    val level = block.headingLevel.coerceIn(1, 3)
                    sb.append("<h").append(level).append(alignAttr).append(">")
                        .append(inlineMarkupToHtml(block.text))
                        .append("</h").append(level).append(">")
                }
                NoteBlockType.PARAGRAPH -> {
                    closeListIfOpen()
                    if (block.text.isNotBlank()) {
                        sb.append("<p").append(alignAttr).append(">")
                            .append(inlineMarkupToHtml(block.text).replace("\n", "<br/>"))
                            .append("</p>")
                    }
                }
                NoteBlockType.BULLET_LIST -> {
                    if (openListTag != "ul") {
                        closeListIfOpen()
                        sb.append("<ul>")
                        openListTag = "ul"
                    }
                    sb.append("<li>").append(inlineMarkupToHtml(block.text)).append("</li>")
                }
                NoteBlockType.NUMBERED_LIST -> {
                    if (openListTag != "ol") {
                        closeListIfOpen()
                        sb.append("<ol>")
                        openListTag = "ol"
                    }
                    sb.append("<li>").append(inlineMarkupToHtml(block.text)).append("</li>")
                }
                NoteBlockType.TABLE -> {
                    closeListIfOpen()
                    if (block.tableRows.isNotEmpty()) {
                        val colCount = block.tableRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                        sb.append("<table border=\"1\" cellspacing=\"0\" cellpadding=\"6\" style=\"border-collapse:collapse;\">")
                        block.tableRows.forEachIndexed { rIdx, row ->
                            val padded = if (row.size < colCount) row + List(colCount - row.size) { "" } else row
                            sb.append("<tr>")
                            padded.forEachIndexed { cIdx, cell ->
                                val tag = if (rIdx == 0) "th" else "td"
                                val widthAttr = block.tableColumnWidthsDp.getOrNull(cIdx)?.let { w ->
                                    " style=\"min-width:${w.toInt()}px;\""
                                }.orEmpty()
                                sb.append("<").append(tag).append(widthAttr).append(">")
                                    .append(inlineMarkupToHtml(cell).replace("\n", "<br/>"))
                                    .append("</").append(tag).append(">")
                            }
                            sb.append("</tr>")
                        }
                        sb.append("</table>")
                    }
                }
                NoteBlockType.IMAGE -> {
                    closeListIfOpen()
                    val label = block.text.trim()
                        .ifBlank { block.attachmentDisplayName?.trim().orEmpty() }
                        .ifBlank { block.attachmentFileName?.trim().orEmpty() }
                        .ifBlank { "Image" }
                    sb.append("<figure").append(alignAttr).append("><figcaption>[Image: ")
                        .append(escapeHtml(label))
                        .append("]</figcaption></figure>")
                }
                NoteBlockType.DOCUMENT -> {
                    closeListIfOpen()
                    val label = block.attachmentDisplayName?.trim().orEmpty()
                        .ifBlank { block.attachmentFileName?.trim().orEmpty() }
                        .ifBlank { "Document" }
                    sb.append("<p><strong>[Document: ").append(escapeHtml(label)).append("]</strong></p>")
                }
            }
        }
        closeListIfOpen()
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun inlineMarkupToHtml(raw: String): String {
        val escaped = escapeHtml(raw)
        return escaped
            .replace(Regex("""\*\*(.+?)\*\*"""), "<strong>$1</strong>")
            .replace(Regex("""__(.+?)__"""), "<u>$1</u>")
            .replace(Regex("""\*(.+?)\*"""), "<em>$1</em>")
    }

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    fun stripInlineMarkup(text: String): String {
        return text.replace(inlineFormattingMarkers, "")
    }
}
