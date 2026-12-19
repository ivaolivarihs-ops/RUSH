package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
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

    fun stripInlineMarkup(text: String): String {
        return text.replace(inlineFormattingMarkers, "")
    }
}
