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

/**
 * Pure outline extraction, Markdown H1-H3 recognition, and scroll-position active section tracking
 * for Deck Notes Navigation Pane.
 */
object NoteOutlineManager {

    private val markdownHeadingRegex = Regex("""^(#{1,3})[ \t]+(.*)$""")
    private val inlineFormattingMarkers = Regex("""\*\*|__|\*""")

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
