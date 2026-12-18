package com.rush.flashcards.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.rush.flashcards.data.importer.InAppDocumentPreviewContent
import com.rush.flashcards.data.importer.NoteDocumentParser
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteTextAlign
import com.rush.flashcards.domain.NoteOutlineItem
import com.rush.flashcards.domain.NoteOutlineManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders rich inline formatting (`***bold italic***`, `**bold**`, `*italic*`, `_italic_`,
 * `__underline__`, `~~strikethrough~~`, `` `code` ``) inside Note blocks with all Markdown
 * symbols hidden, honoring the active light/dark theme text color and paragraph alignment.
 */
@Composable
fun FormattedNoteText(
    text: String,
    style: TextStyle,
    color: Color,
    textAlign: NoteTextAlign = NoteTextAlign.LEFT,
    modifier: Modifier = Modifier
) {
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val annotated = remember(text, codeBackground) { parseNoteInlineFormatting(text, codeBackground) }
    val resolvedAlign = when (textAlign) {
        NoteTextAlign.LEFT -> TextAlign.Start
        NoteTextAlign.CENTER -> TextAlign.Center
        NoteTextAlign.RIGHT -> TextAlign.End
    }
    Text(
        text = annotated,
        style = style,
        color = color,
        textAlign = resolvedAlign,
        modifier = modifier
    )
}

/**
 * VisualTransformation for the Deck Notes editor (`BasicTextField`) and table cells so inline
 * Markdown symbols (`**`, `*`, `_`, `__`, `~~`, `` ` ``) are hidden and rendered live as rich text
 * (bold, italic, underline, strikethrough, inline code) just like Google Docs, with exact monotonic
 * cursor and selection offset mapping.
 */
data class RichNoteVisualTransformation(
    private val codeBackground: Color = Color.Unspecified
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        return runCatching {
            buildRichNoteInlineTransform(text.text, codeBackground)
        }.getOrElse {
            TransformedText(text, OffsetMapping.Identity)
        }
    }
}

internal fun parseNoteInlineFormatting(
    input: String,
    codeBackground: Color = Color.Unspecified
): AnnotatedString {
    if (input.isEmpty()) return AnnotatedString("")
    return runCatching {
        buildRichNoteInlineTransform(input, codeBackground).text
    }.getOrElse {
        AnnotatedString(input)
    }
}

internal fun buildRichNoteInlineTransform(
    input: String,
    codeBackground: Color = Color.Unspecified
): TransformedText {
    if (input.isEmpty()) {
        return TransformedText(AnnotatedString(""), OffsetMapping.Identity)
    }

    val visibleMask = BooleanArray(input.length)

    fun AnnotatedString.Builder.appendFormattedRange(start: Int, end: Int) {
        var i = start
        while (i < end) {
            when {
                // ***bold italic***
                i + 2 < end && input.startsWith("***", i) -> {
                    val close = findClosingMarker(input, i + 3, end, "***")
                    if (close > i + 3) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
                        appendFormattedRange(i + 3, close)
                        pop()
                        i = close + 3
                    } else {
                        visibleMask[i] = true
                        append(input[i])
                        i += 1
                    }
                }
                // **bold**
                i + 1 < end && input.startsWith("**", i) -> {
                    val close = findClosingMarker(input, i + 2, end, "**")
                    if (close > i + 2) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        appendFormattedRange(i + 2, close)
                        pop()
                        i = close + 2
                    } else {
                        visibleMask[i] = true
                        append(input[i])
                        i += 1
                    }
                }
                // __underline__
                i + 1 < end && input.startsWith("__", i) -> {
                    val close = findClosingMarker(input, i + 2, end, "__")
                    if (close > i + 2) {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                        appendFormattedRange(i + 2, close)
                        pop()
                        i = close + 2
                    } else {
                        visibleMask[i] = true
                        append(input[i])
                        i += 1
                    }
                }
                // ~~strikethrough~~
                i + 1 < end && input.startsWith("~~", i) -> {
                    val close = findClosingMarker(input, i + 2, end, "~~")
                    if (close > i + 2) {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                        appendFormattedRange(i + 2, close)
                        pop()
                        i = close + 2
                    } else {
                        visibleMask[i] = true
                        append(input[i])
                        i += 1
                    }
                }
                // `inline code`
                input[i] == '`' -> {
                    val close = input.indexOf('`', i + 1)
                    if (close > i + 1 && close < end && !input.substring(i + 1, close).contains('\n')) {
                        pushStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBackground
                            )
                        )
                        for (k in (i + 1) until close) {
                            visibleMask[k] = true
                            append(input[k])
                        }
                        pop()
                        i = close + 1
                    } else {
                        visibleMask[i] = true
                        append('`')
                        i += 1
                    }
                }
                // *italic* (only when delimiters hug text, preserving math like `2 * 3 * 4`)
                input[i] == '*' -> {
                    val close = findClosingSingleItalic(input, i + 1, end, '*')
                    if (close > i + 1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        appendFormattedRange(i + 1, close)
                        pop()
                        i = close + 1
                    } else {
                        visibleMask[i] = true
                        append('*')
                        i += 1
                    }
                }
                // _italic_ (strict word-boundary check so snake_case_identifiers stay untouched)
                input[i] == '_' && isWordBoundaryBefore(input, i) -> {
                    val close = findClosingUnderscoreItalic(input, i + 1, end)
                    if (close > i + 1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        appendFormattedRange(i + 1, close)
                        pop()
                        i = close + 1
                    } else {
                        visibleMask[i] = true
                        append('_')
                        i += 1
                    }
                }
                else -> {
                    visibleMask[i] = true
                    append(input[i])
                    i += 1
                }
            }
        }
    }

    val annotated = buildAnnotatedString {
        appendFormattedRange(0, input.length)
    }

    val visibleCount = annotated.length
    if (visibleCount == input.length) {
        return TransformedText(annotated, OffsetMapping.Identity)
    }

    val origToTrans = IntArray(input.length + 1)
    val transToOrig = IntArray(visibleCount + 1)
    var tPos = 0
    for (origIdx in 0 until input.length) {
        origToTrans[origIdx] = tPos
        if (visibleMask[origIdx] && tPos < visibleCount) {
            transToOrig[tPos] = origIdx
            tPos += 1
        }
    }
    origToTrans[input.length] = visibleCount
    transToOrig[visibleCount] = input.length

    val mapping = object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            return origToTrans[offset.coerceIn(0, input.length)]
        }

        override fun transformedToOriginal(offset: Int): Int {
            return transToOrig[offset.coerceIn(0, visibleCount)]
        }
    }
    return TransformedText(annotated, mapping)
}

private fun findClosingMarker(input: String, contentStart: Int, limitEnd: Int, marker: String): Int {
    if (contentStart >= limitEnd) return -1
    if (input[contentStart].isWhitespace()) return -1
    var search = contentStart
    while (search < limitEnd) {
        val idx = input.indexOf(marker, search)
        if (idx < 0 || idx + marker.length > limitEnd) return -1
        if (idx > contentStart && !input[idx - 1].isWhitespace()) {
            val slice = input.substring(contentStart, idx)
            if (!slice.contains('\n')) return idx
        }
        search = idx + 1
    }
    return -1
}

private fun findClosingSingleItalic(input: String, contentStart: Int, limitEnd: Int, ch: Char): Int {
    if (contentStart >= limitEnd) return -1
    if (input[contentStart].isWhitespace() || input[contentStart] == ch) return -1
    var search = contentStart
    while (search < limitEnd) {
        val idx = input.indexOf(ch, search)
        if (idx < 0 || idx >= limitEnd) return -1
        if (idx > contentStart && !input[idx - 1].isWhitespace()) {
            val slice = input.substring(contentStart, idx)
            if (!slice.contains('\n')) return idx
        }
        search = idx + 1
    }
    return -1
}

private fun findClosingUnderscoreItalic(input: String, contentStart: Int, limitEnd: Int): Int {
    if (contentStart >= limitEnd) return -1
    if (input[contentStart].isWhitespace() || input[contentStart] == '_') return -1
    var search = contentStart
    while (search < limitEnd) {
        val idx = input.indexOf('_', search)
        if (idx < 0 || idx >= limitEnd) return -1
        if (idx > contentStart && !input[idx - 1].isWhitespace() && isWordBoundaryAfter(input, idx)) {
            val slice = input.substring(contentStart, idx)
            if (!slice.contains('\n')) return idx
        }
        search = idx + 1
    }
    return -1
}

private fun isWordBoundaryBefore(input: String, index: Int): Boolean {
    if (index <= 0) return true
    val prev = input[index - 1]
    return !prev.isLetterOrDigit() && prev != '_'
}

private fun isWordBoundaryAfter(input: String, index: Int): Boolean {
    if (index + 1 >= input.length) return true
    val next = input[index + 1]
    return !next.isLetterOrDigit() && next != '_'
}

/**
 * Clean Google Docs-style formatting toolbar docked above the continuous note editor canvas.
 * Controls paragraph/heading styles (Normal, H1, H2, H3), inline emphasis, lists, alignment,
 * paste/table/image/document insertion, and optional block reordering/removal.
 */
@Composable
fun RichNoteFormattingToolbar(
    activeBlock: NoteBlock?,
    onSetHeading: (Int) -> Unit,
    onSetParagraph: () -> Unit,
    onSetListType: (NoteBlockType) -> Unit,
    onSetAlignment: (NoteTextAlign) -> Unit,
    onWrapInlineStyle: (marker: String) -> Unit,
    onAddTable: () -> Unit,
    onPickImage: () -> Unit,
    onImportDocument: () -> Unit,
    onPasteFromClipboard: () -> Unit,
    onSelectAllDocument: (() -> Unit)? = null,
    canMoveActiveUp: Boolean = false,
    canMoveActiveDown: Boolean = false,
    canRemoveActive: Boolean = false,
    onMoveActiveUp: (() -> Unit)? = null,
    onMoveActiveDown: (() -> Unit)? = null,
    onRemoveActive: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            val isParagraph = activeBlock?.type == NoteBlockType.PARAGRAPH
            val isHeading1 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 1
            val isHeading2 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 2
            val isHeading3 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 3
            val isBullet = activeBlock?.type == NoteBlockType.BULLET_LIST
            val isNumbered = activeBlock?.type == NoteBlockType.NUMBERED_LIST

            ToolbarChipButton("Normal", selected = isParagraph, onClick = onSetParagraph)
            ToolbarChipButton("H1", selected = isHeading1, onClick = { onSetHeading(1) })
            ToolbarChipButton("H2", selected = isHeading2, onClick = { onSetHeading(2) })
            ToolbarChipButton("H3", selected = isHeading3, onClick = { onSetHeading(3) })

            VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 4.dp))

            IconButton(onClick = { onWrapInlineStyle("**") }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.FormatBold, contentDescription = "Bold", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onWrapInlineStyle("*") }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.FormatItalic, contentDescription = "Italic", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onWrapInlineStyle("__") }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.FormatUnderlined, contentDescription = "Underline", modifier = Modifier.size(18.dp))
            }

            VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 4.dp))

            ToolbarIconToggle(
                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                contentDescription = "Bulleted list",
                selected = isBullet,
                onClick = { onSetListType(NoteBlockType.BULLET_LIST) }
            )
            ToolbarIconToggle(
                icon = Icons.Rounded.FormatListNumbered,
                contentDescription = "Numbered list",
                selected = isNumbered,
                onClick = { onSetListType(NoteBlockType.NUMBERED_LIST) }
            )

            VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 4.dp))

            ToolbarIconToggle(
                icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                contentDescription = "Align left",
                selected = activeBlock?.align == NoteTextAlign.LEFT,
                onClick = { onSetAlignment(NoteTextAlign.LEFT) }
            )
            ToolbarIconToggle(
                icon = Icons.Rounded.FormatAlignCenter,
                contentDescription = "Align center",
                selected = activeBlock?.align == NoteTextAlign.CENTER,
                onClick = { onSetAlignment(NoteTextAlign.CENTER) }
            )
            ToolbarIconToggle(
                icon = Icons.AutoMirrored.Rounded.FormatAlignRight,
                contentDescription = "Align right",
                selected = activeBlock?.align == NoteTextAlign.RIGHT,
                onClick = { onSetAlignment(NoteTextAlign.RIGHT) }
            )

            VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 4.dp))

            if (onSelectAllDocument != null) {
                IconButton(onClick = onSelectAllDocument, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.SelectAll, contentDescription = "Select all document", modifier = Modifier.size(18.dp))
                }
            }
            IconButton(onClick = onPasteFromClipboard, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onAddTable, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.TableChart, contentDescription = "Insert table", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onPickImage, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Image, contentDescription = "Insert image", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onImportDocument, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.AttachFile, contentDescription = "Attach PDF or document", modifier = Modifier.size(18.dp))
            }

            if (onMoveActiveUp != null || onMoveActiveDown != null || onRemoveActive != null) {
                VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 4.dp))
                if (onMoveActiveUp != null) {
                    IconButton(
                        onClick = onMoveActiveUp,
                        enabled = canMoveActiveUp,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move section up", modifier = Modifier.size(18.dp))
                    }
                }
                if (onMoveActiveDown != null) {
                    IconButton(
                        onClick = onMoveActiveDown,
                        enabled = canMoveActiveDown,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move section down", modifier = Modifier.size(18.dp))
                    }
                }
                if (onRemoveActive != null) {
                    IconButton(
                        onClick = onRemoveActive,
                        enabled = canRemoveActive,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove selected block",
                            tint = if (canRemoveActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun ToolbarIconToggle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private const val DEFAULT_TABLE_COL_WIDTH_DP = 132f
private const val MIN_TABLE_COL_WIDTH_DP = 68f
private const val MAX_TABLE_COL_WIDTH_DP = 360f

/**
 * Docs-like inline table component embedded directly within the document flow (no outer card box).
 * Supports borderless inline cell editing, visible mobile-friendly touch resize handles along column
 * boundaries with scroll-isolated dragging, structured table copy/paste preserving formatting,
 * and full-document Select All highlighting.
 */
@Composable
fun NoteTableBlockCard(
    block: NoteBlock,
    onRowsChange: (List<List<String>>) -> Unit,
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
    isActive: Boolean = false,
    isDocumentSelected: Boolean = false,
    onSelectBlock: () -> Unit = {},
    onColumnWidthsChange: (List<Float>) -> Unit = {},
    onCopyTable: ((rows: List<List<String>>, columnWidthsDp: List<Float>) -> Unit)? = null,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val rows = if (block.tableRows.isEmpty()) {
        listOf(listOf("Column 1", "Column 2"), listOf("", ""))
    } else {
        block.tableRows
    }
    val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1

    val resolvedWidths = remember(block.tableColumnWidthsDp, colCount) {
        List(colCount) { idx ->
            block.tableColumnWidthsDp.getOrNull(idx)
                ?.takeIf { it.isFinite() && it > 0f }
                ?.coerceIn(MIN_TABLE_COL_WIDTH_DP, MAX_TABLE_COL_WIDTH_DP)
                ?: DEFAULT_TABLE_COL_WIDTH_DP
        }
    }

    var liveWidths by remember(block.id, colCount) { mutableStateOf(resolvedWidths) }
    LaunchedEffect(resolvedWidths) {
        liveWidths = resolvedWidths
    }
    val currentWidths by rememberUpdatedState(liveWidths)
    val latestOnColumnWidthsChange by rememberUpdatedState(onColumnWidthsChange)
    var draggingColIndex by remember(block.id) { mutableIntStateOf(-1) }
    var tableGridHeightPx by remember(block.id) { mutableIntStateOf(0) }
    var showCopiedBadge by remember(block.id) { mutableStateOf(false) }
    var showPreviewCopyBar by remember(block.id) { mutableStateOf(false) }
    val tableScrollState = rememberScrollState()

    LaunchedEffect(showCopiedBadge) {
        if (showCopiedBadge) {
            kotlinx.coroutines.delay(1400)
            showCopiedBadge = false
        }
    }

    val density = LocalDensity.current
    val gridBorderColor = when {
        isDocumentSelected -> MaterialTheme.colorScheme.primary
        isActive && !isPreviewMode -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    }
    val selectionFillColor = if (isDocumentSelected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else {
        Color.Transparent
    }

    val columnBoundaryOffsetsDp = remember(liveWidths) {
        val result = ArrayList<Float>(liveWidths.size)
        var acc = 0f
        liveWidths.forEachIndexed { idx, w ->
            if (idx > 0) acc += 1f // 1.dp visual divider between columns
            acc += w
            result.add(acc)
        }
        result
    }
    val totalTableWidthDp = remember(columnBoundaryOffsetsDp) {
        (columnBoundaryOffsetsDp.lastOrNull() ?: DEFAULT_TABLE_COL_WIDTH_DP) + 2f
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(selectionFillColor)
            .padding(vertical = 6.dp)
            .clickable(enabled = !isActive || isPreviewMode) {
                if (isPreviewMode) {
                    showPreviewCopyBar = !showPreviewCopyBar
                } else {
                    onSelectBlock()
                }
            }
    ) {
        // Minimal contextual action bar shown only when active in Edit mode, or toggled in Preview to copy
        if (!isPreviewMode && isActive) {
            DisableSelection {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        TextButton(
                            onClick = { onRowsChange(rows + listOf(List(colCount) { "" })) },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                        ) { Text("+Row", style = MaterialTheme.typography.labelSmall) }
                        if (rows.size > 1) {
                            TextButton(
                                onClick = { onRowsChange(rows.dropLast(1)) },
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                            ) { Text("-Row", style = MaterialTheme.typography.labelSmall) }
                        }
                        TextButton(
                            onClick = {
                                onRowsChange(rows.map { r -> r + "" })
                                onColumnWidthsChange(liveWidths + DEFAULT_TABLE_COL_WIDTH_DP)
                            },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                        ) { Text("+Col", style = MaterialTheme.typography.labelSmall) }
                        if (colCount > 1) {
                            TextButton(
                                onClick = {
                                    onRowsChange(rows.map { r -> if (r.size > 1) r.dropLast(1) else r })
                                    onColumnWidthsChange(liveWidths.dropLast(1))
                                },
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                            ) { Text("-Col", style = MaterialTheme.typography.labelSmall) }
                        }
                        if (onCopyTable != null) {
                            VerticalDivider(modifier = Modifier.height(16.dp).padding(horizontal = 3.dp))
                            TextButton(
                                onClick = {
                                    onCopyTable(rows, liveWidths)
                                    showCopiedBadge = true
                                },
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = if (showCopiedBadge) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy table",
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (showCopiedBadge) "Copied" else "Copy", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        VerticalDivider(modifier = Modifier.height(16.dp).padding(horizontal = 3.dp))
                        if (onMoveUp != null) {
                            IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up", modifier = Modifier.size(15.dp))
                            }
                        }
                        if (onMoveDown != null) {
                            IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down", modifier = Modifier.size(15.dp))
                            }
                        }
                        IconButton(onClick = onRemoveBlock, modifier = Modifier.size(26.dp)) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove table",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        } else if (isPreviewMode && showPreviewCopyBar && onCopyTable != null) {
            DisableSelection {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                onCopyTable(rows, liveWidths)
                                showCopiedBadge = true
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = if (showCopiedBadge) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Copy table",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (showCopiedBadge) "Table copied" else "Copy table",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Seamless Docs-like inline table grid with scroll-isolated, touch-friendly column resize handles
        val handleStripHeightDp = if (!isPreviewMode) 28.dp else 0.dp
        val gridHeightDp = with(density) { tableGridHeightPx.toDp() }

        val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
        val activeDragDividerColor = MaterialTheme.colorScheme.primary

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(tableScrollState, enabled = draggingColIndex == -1)
        ) {
            Box(
                modifier = Modifier
                    .width((totalTableWidthDp + if (!isPreviewMode) 24f else 0f).dp)
            ) {
                Column(modifier = Modifier.padding(top = handleStripHeightDp)) {
                    Column(
                        modifier = Modifier
                            .width(totalTableWidthDp.dp)
                            .onSizeChanged { size ->
                                if (tableGridHeightPx != size.height) {
                                    tableGridHeightPx = size.height
                                }
                            }
                            .border(
                                width = if (isDocumentSelected) 1.5.dp else 1.dp,
                                color = gridBorderColor,
                                shape = RoundedCornerShape(4.dp)
                            )
                            .clip(RoundedCornerShape(4.dp))
                    ) {
                        rows.forEachIndexed { rIdx, row ->
                            val normalizedRow = when {
                                row.size < colCount -> row + List(colCount - row.size) { "" }
                                row.size > colCount -> row.take(colCount)
                                else -> row
                            }
                            if (rIdx > 0) {
                                HorizontalDivider(
                                    thickness = 0.75.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                                )
                            }
                            // Draw full-height column dividers directly on the row canvas instead of using
                            // IntrinsicSize.Min with BasicTextField / SelectionContainer (which causes Compose layout crashes).
                            Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (rIdx == 0) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                                        else Color.Transparent
                                    )
                                    .drawBehind {
                                        val strokePx = 1.dp.toPx()
                                        for (cIdx in 0 until (colCount - 1)) {
                                            val boundaryDp = columnBoundaryOffsetsDp.getOrNull(cIdx) ?: continue
                                            val xPx = boundaryDp.dp.toPx() + strokePx / 2f
                                            drawLine(
                                                color = if (draggingColIndex == cIdx) activeDragDividerColor else dividerColor,
                                                start = Offset(xPx, 0f),
                                                end = Offset(xPx, size.height),
                                                strokeWidth = strokePx
                                            )
                                        }
                                    }
                            ) {
                                normalizedRow.forEachIndexed { cIdx, cellValue ->
                                    if (cIdx > 0) {
                                        Spacer(modifier = Modifier.width(1.dp))
                                    }
                                    val safeColWidth = (liveWidths.getOrNull(cIdx) ?: DEFAULT_TABLE_COL_WIDTH_DP)
                                        .takeIf { it.isFinite() && it > 0f }
                                        ?.coerceIn(MIN_TABLE_COL_WIDTH_DP, MAX_TABLE_COL_WIDTH_DP)
                                        ?: DEFAULT_TABLE_COL_WIDTH_DP
                                    val colWidthDp = safeColWidth.dp
                                    val isHeaderRow = rIdx == 0
                                    val cellTextStyle = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (isHeaderRow) FontWeight.SemiBold else FontWeight.Normal,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )

                                    Box(
                                        contentAlignment = Alignment.TopStart,
                                        modifier = Modifier
                                            .width(colWidthDp)
                                            .defaultMinSize(minHeight = 34.dp)
                                            .padding(horizontal = 9.dp, vertical = 7.dp)
                                    ) {
                                        if (isPreviewMode) {
                                            FormattedNoteText(
                                                text = cellValue.ifBlank { " " },
                                                style = cellTextStyle,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        } else {
                                            val cellCodeBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                                            val cellVisualTransform = remember(cellCodeBg) {
                                                RichNoteVisualTransformation(codeBackground = cellCodeBg)
                                            }
                                            BasicTextField(
                                                value = cellValue,
                                                onValueChange = { rawUpdatedText ->
                                                    val normalizedCellText = if (rawUpdatedText.length - cellValue.length >= 2) {
                                                        NoteOutlineManager.normalizeInlineMarkdown(rawUpdatedText)
                                                    } else if (rawUpdatedText.length == cellValue.length - 1) {
                                                        NoteOutlineManager.sanitizeMarkerBoundaryBackspace(
                                                            oldText = cellValue,
                                                            newText = rawUpdatedText,
                                                            newCursorOffset = rawUpdatedText.length
                                                        )?.text ?: rawUpdatedText
                                                    } else {
                                                        rawUpdatedText
                                                    }
                                                    val updated = rows.mapIndexed { ri, r ->
                                                        val padded = when {
                                                            r.size < colCount -> r + List(colCount - r.size) { "" }
                                                            r.size > colCount -> r.take(colCount)
                                                            else -> r
                                                        }
                                                        if (ri == rIdx) {
                                                            padded.mapIndexed { ci, oldVal -> if (ci == cIdx) normalizedCellText else oldVal }
                                                        } else {
                                                            padded
                                                        }
                                                    }
                                                    onRowsChange(updated)
                                                },
                                                visualTransformation = cellVisualTransform,
                                                textStyle = cellTextStyle,
                                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .defaultMinSize(minHeight = 20.dp)
                                                    .onFocusChanged { focus ->
                                                        if (focus.isFocused) onSelectBlock()
                                                    },
                                                decorationBox = { innerTextField ->
                                                    Box(modifier = Modifier.fillMaxWidth()) {
                                                        if (cellValue.isEmpty() && isHeaderRow) {
                                                            Text(
                                                                text = "Col ${cIdx + 1}",
                                                                style = cellTextStyle,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                            )
                                                        }
                                                        innerTextField()
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Touch-friendly column resize handles (top pill grip + full-height column boundary hit zone)
                if (!isPreviewMode) {
                    val totalOverlayHeight = handleStripHeightDp + gridHeightDp
                    columnBoundaryOffsetsDp.forEachIndexed { cIdx, boundaryXDp ->
                        val isDraggingThisCol = draggingColIndex == cIdx
                        val touchZoneWidthDp = 36f
                        val startOffsetDp = (boundaryXDp + 1f - touchZoneWidthDp / 2f)
                            .takeIf { it.isFinite() }
                            ?.coerceAtLeast(0f)
                            ?: 0f

                        Box(
                            contentAlignment = Alignment.TopCenter,
                            modifier = Modifier
                                .offset(x = startOffsetDp.dp)
                                .width(touchZoneWidthDp.dp)
                                .height(totalOverlayHeight.coerceAtLeast(handleStripHeightDp))
                                .zIndex(if (isDraggingThisCol) 4f else 2f)
                                .pointerInput(block.id, cIdx, colCount) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        onSelectBlock()
                                        draggingColIndex = cIdx
                                        try {
                                            horizontalDrag(down.id) { change ->
                                                val deltaPx = change.positionChange().x
                                                if (deltaPx.isFinite() && deltaPx != 0f) {
                                                    change.consume()
                                                    val deltaDp = with(density) { deltaPx.toDp().value }
                                                    if (deltaDp.isFinite()) {
                                                        val updated = currentWidths.toMutableList()
                                                        if (cIdx in updated.indices) {
                                                            updated[cIdx] = (updated[cIdx] + deltaDp)
                                                                .coerceIn(MIN_TABLE_COL_WIDTH_DP, MAX_TABLE_COL_WIDTH_DP)
                                                            liveWidths = updated
                                                        }
                                                    }
                                                }
                                            }
                                        } finally {
                                            draggingColIndex = -1
                                            latestOnColumnWidthsChange(currentWidths)
                                        }
                                    }
                                }
                        ) {
                            // Crisp full-height guide line while actively resizing this column
                            if (isDraggingThisCol && gridHeightDp > 0.dp) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = handleStripHeightDp)
                                        .width(2.5.dp)
                                        .height(gridHeightDp)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }

                            // Clearly visible, compact Docs-style resize handle positioned directly over the column boundary
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(handleStripHeightDp)
                            ) {
                                if (isDraggingThisCol) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        shadowElevation = 2.dp
                                    ) {
                                        Text(
                                            text = "${(liveWidths.getOrNull(cIdx) ?: DEFAULT_TABLE_COL_WIDTH_DP).roundToInt()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                                        },
                                        border = BorderStroke(
                                            width = 0.75.dp,
                                            color = if (isActive) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        ),
                                        modifier = Modifier
                                            .width(16.dp)
                                            .height(20.dp)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .width(1.5.dp)
                                                    .height(10.dp)
                                                    .clip(RoundedCornerShape(1.dp))
                                                    .background(
                                                        if (isActive) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                                    )
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .width(1.5.dp)
                                                    .height(10.dp)
                                                    .clip(RoundedCornerShape(1.dp))
                                                    .background(
                                                        if (isActive) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                                    )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val MIN_IMAGE_WIDTH_FRACTION = 0.28f
private const val MAX_IMAGE_WIDTH_FRACTION = 1.0f

/**
 * Docs-like inline image displayed directly inside the document flow without boxed card wrappers.
 * In Edit mode, tapping selects the image to reveal corner and side-edge drag handles for resizing
 * (preserving aspect ratio) plus alignment (Left / Center / Right) and fullscreen zoom controls.
 */
@Composable
fun NoteImageBlockCard(
    block: NoteBlock,
    imageFile: File?,
    onCaptionChange: (String) -> Unit,
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
    isSelected: Boolean = false,
    isDocumentSelected: Boolean = false,
    onSelectBlock: () -> Unit = {},
    onWidthFractionChange: (Float) -> Unit = {},
    onAlignmentChange: (NoteTextAlign) -> Unit = {},
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showZoomDialog by remember { mutableStateOf(false) }
    val loadedBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imageFile?.absolutePath) {
        value = withContext(Dispatchers.IO) {
            if (imageFile == null || !imageFile.isFile || !imageFile.exists() || imageFile.length() <= 0L) {
                return@withContext null
            }
            try {
                decodeSampledBitmap(imageFile, maxDim = 1600)
                    ?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
                    ?.asImageBitmap()
            } catch (_: Throwable) {
                null
            }
        }
    }

    val aspectRatio = remember(block.imageWidth, block.imageHeight, loadedBitmap) {
        val bmp = loadedBitmap
        val raw = when {
            block.imageWidth > 0 && block.imageHeight > 0 ->
                block.imageWidth.toFloat() / block.imageHeight.toFloat()
            bmp != null && bmp.height > 0 ->
                bmp.width.toFloat() / bmp.height.toFloat()
            else -> 1.5f
        }
        if (raw.isFinite() && raw > 0f) raw.coerceIn(0.4f, 3.0f) else 1.5f
    }

    val persistedFraction = if (block.displayWidthFraction.isFinite() && block.displayWidthFraction > 0f) {
        block.displayWidthFraction.coerceIn(MIN_IMAGE_WIDTH_FRACTION, MAX_IMAGE_WIDTH_FRACTION)
    } else {
        MAX_IMAGE_WIDTH_FRACTION
    }
    var liveFraction by remember(block.id) { mutableFloatStateOf(persistedFraction) }
    LaunchedEffect(persistedFraction) {
        liveFraction = persistedFraction
    }
    val currentFraction by rememberUpdatedState(liveFraction)
    val currentAlign by rememberUpdatedState(block.align)
    val latestOnWidthFractionChange by rememberUpdatedState(onWidthFractionChange)

    val horizontalAlignment = when (block.align) {
        NoteTextAlign.LEFT -> Alignment.Start
        NoteTextAlign.CENTER -> Alignment.CenterHorizontally
        NoteTextAlign.RIGHT -> Alignment.End
    }
    val captionTextAlign = when (block.align) {
        NoteTextAlign.LEFT -> TextAlign.Start
        NoteTextAlign.CENTER -> TextAlign.Center
        NoteTextAlign.RIGHT -> TextAlign.End
    }

    Column(
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isDocumentSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .padding(vertical = 8.dp)
    ) {
        // Floating minimal image toolbar shown only when selected in Edit mode
        if (!isPreviewMode && isSelected) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    ToolbarIconToggle(
                        icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                        contentDescription = "Align image left",
                        selected = block.align == NoteTextAlign.LEFT,
                        onClick = { onAlignmentChange(NoteTextAlign.LEFT) }
                    )
                    ToolbarIconToggle(
                        icon = Icons.Rounded.FormatAlignCenter,
                        contentDescription = "Align image center",
                        selected = block.align == NoteTextAlign.CENTER,
                        onClick = { onAlignmentChange(NoteTextAlign.CENTER) }
                    )
                    ToolbarIconToggle(
                        icon = Icons.AutoMirrored.Rounded.FormatAlignRight,
                        contentDescription = "Align image right",
                        selected = block.align == NoteTextAlign.RIGHT,
                        onClick = { onAlignmentChange(NoteTextAlign.RIGHT) }
                    )
                    Text(
                        text = "${(liveFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    if (loadedBitmap != null) {
                        IconButton(onClick = { showZoomDialog = true }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Expand image", modifier = Modifier.size(17.dp))
                        }
                    }
                    if (onMoveUp != null) {
                        IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                        }
                    }
                    if (onMoveDown != null) {
                        IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                        }
                    }
                    IconButton(onClick = onRemoveBlock, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove image",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        DisableSelection {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val density = LocalDensity.current
                val safeMaxWidth = if (maxWidth != Dp.Unspecified && maxWidth != Dp.Infinity && maxWidth.value.isFinite() && maxWidth > 0.dp) {
                    maxWidth
                } else {
                    320.dp
                }
                val availableWidthPx = with(density) { safeMaxWidth.toPx() }
                    .takeIf { it.isFinite() && it > 1f }
                    ?: 1f
                val safeFraction = liveFraction
                    .takeIf { it.isFinite() && it > 0f }
                    ?.coerceIn(MIN_IMAGE_WIDTH_FRACTION, MAX_IMAGE_WIDTH_FRACTION)
                    ?: MAX_IMAGE_WIDTH_FRACTION
                val targetWidth = (safeMaxWidth * safeFraction).coerceAtLeast(96.dp)
                val boxAlignment = when (block.align) {
                    NoteTextAlign.LEFT -> Alignment.CenterStart
                    NoteTextAlign.CENTER -> Alignment.Center
                    NoteTextAlign.RIGHT -> Alignment.CenterEnd
                }

                fun applySignedDelta(signedDeltaPx: Float) {
                    if (!signedDeltaPx.isFinite()) return
                    val multiplier = if (currentAlign == NoteTextAlign.CENTER) 1.5f else 1.0f
                    val fractionDelta = (signedDeltaPx * multiplier) / availableWidthPx
                    if (fractionDelta.isFinite()) {
                        liveFraction = (currentFraction + fractionDelta)
                            .coerceIn(MIN_IMAGE_WIDTH_FRACTION, MAX_IMAGE_WIDTH_FRACTION)
                    }
                }

                Box(
                    contentAlignment = boxAlignment,
                    modifier = Modifier.fillMaxWidth()
                ) {
                Box(
                    modifier = Modifier
                        .width(targetWidth)
                        .then(
                            if ((!isPreviewMode && isSelected) || isDocumentSelected) {
                                Modifier.border(
                                    width = 1.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(6.dp)
                                )
                            } else {
                                Modifier
                            }
                        )
                ) {
                    val currentBitmap = loadedBitmap
                    if (currentBitmap != null) {
                        Image(
                            bitmap = currentBitmap,
                            contentDescription = block.text.ifBlank { block.attachmentDisplayName ?: "Note image" },
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspectRatio)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    if (isPreviewMode) {
                                        showZoomDialog = true
                                    } else {
                                        onSelectBlock()
                                    }
                                }
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(112.dp)
                                .clickable { if (!isPreviewMode) onSelectBlock() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    "Image unavailable offline",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Interactive corner & side-edge resize handles when selected in Edit mode
                    if (!isPreviewMode && isSelected) {
                        ImageResizeHandle(
                            alignment = Alignment.TopStart,
                            horizontalSign = -1f,
                            verticalSign = -1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageResizeHandle(
                            alignment = Alignment.TopEnd,
                            horizontalSign = 1f,
                            verticalSign = -1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageResizeHandle(
                            alignment = Alignment.BottomStart,
                            horizontalSign = -1f,
                            verticalSign = 1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageResizeHandle(
                            alignment = Alignment.BottomEnd,
                            horizontalSign = 1f,
                            verticalSign = 1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageEdgeResizeHandle(
                            alignment = Alignment.CenterStart,
                            horizontalSign = -1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageEdgeResizeHandle(
                            alignment = Alignment.CenterEnd,
                            horizontalSign = 1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                    }
                }
            }
        }
        }

        // Clean borderless caption inline under the image
        if (isPreviewMode) {
            if (block.text.isNotBlank()) {
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = captionTextAlign,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                )
            }
        } else if (isSelected || block.text.isNotBlank()) {
            BasicTextField(
                value = block.text,
                onValueChange = onCaptionChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = captionTextAlign
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .onFocusChanged { if (it.isFocused) onSelectBlock() },
                decorationBox = { innerTextField ->
                    Box(
                        contentAlignment = when (block.align) {
                            NoteTextAlign.LEFT -> Alignment.CenterStart
                            NoteTextAlign.CENTER -> Alignment.Center
                            NoteTextAlign.RIGHT -> Alignment.CenterEnd
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (block.text.isEmpty()) {
                            Text(
                                text = "Add a caption...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
    }

    val zoomBitmap = loadedBitmap
    if (showZoomDialog && zoomBitmap != null) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }
        Dialog(
            onDismissRequest = { showZoomDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.94f),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        bitmap = zoomBitmap,
                        contentDescription = block.attachmentDisplayName ?: "Zoomed note image",
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newScale = (scale * zoom).coerceIn(1f, 4f)
                                    scale = newScale
                                    if (newScale > 1f) {
                                        offsetX += pan.x
                                        offsetY += pan.y
                                    } else {
                                        offsetX = 0f
                                        offsetY = 0f
                                    }
                                }
                            }
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offsetX
                                translationY = offsetY
                            }
                            .padding(16.dp)
                    )
                    IconButton(
                        onClick = { showZoomDialog = false },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(16.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.ImageResizeHandle(
    alignment: Alignment,
    horizontalSign: Float,
    verticalSign: Float,
    onSignedDrag: (Float) -> Unit,
    onDragFinished: () -> Unit
) {
    val latestOnSignedDrag by rememberUpdatedState(onSignedDrag)
    val latestOnDragFinished by rememberUpdatedState(onDragFinished)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(alignment)
            .size(26.dp)
            .pointerInput(alignment, horizontalSign, verticalSign) {
                detectDragGestures(
                    onDragEnd = { latestOnDragFinished() },
                    onDragCancel = { latestOnDragFinished() }
                ) { change, dragAmount ->
                    change.consume()
                    val signedDelta = if (kotlin.math.abs(dragAmount.x) >= kotlin.math.abs(dragAmount.y)) {
                        dragAmount.x * horizontalSign
                    } else {
                        dragAmount.y * verticalSign
                    }
                    latestOnSignedDrag(signedDelta)
                }
            }
    ) {
        Box(
            modifier = Modifier
                .size(11.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .border(1.5.dp, MaterialTheme.colorScheme.onPrimary, CircleShape)
        )
    }
}

@Composable
private fun BoxScope.ImageEdgeResizeHandle(
    alignment: Alignment,
    horizontalSign: Float,
    onSignedDrag: (Float) -> Unit,
    onDragFinished: () -> Unit
) {
    val latestOnSignedDrag by rememberUpdatedState(onSignedDrag)
    val latestOnDragFinished by rememberUpdatedState(onDragFinished)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(alignment)
            .width(20.dp)
            .height(38.dp)
            .pointerInput(alignment, horizontalSign) {
                detectHorizontalDragGestures(
                    onDragEnd = { latestOnDragFinished() },
                    onDragCancel = { latestOnDragFinished() }
                ) { change, dragAmount ->
                    change.consume()
                    latestOnSignedDrag(dragAmount * horizontalSign)
                }
            }
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
                .border(0.75.dp, MaterialTheme.colorScheme.onPrimary, RoundedCornerShape(2.dp))
        )
    }
}

/**
 * Lightweight inline document attachment strip embedded directly in the document flow.
 * Opens PDFs and supported documents (DOCX, DOC, TXT, Markdown, CSV, RTF) directly inside RUSH
 * without requiring an external app, while keeping external open available as a secondary option.
 */
@Composable
fun NoteDocumentAttachmentCard(
    block: NoteBlock,
    documentFile: File?,
    onOpenExternally: () -> Unit,
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
    isDocumentSelected: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val fileName = block.attachmentDisplayName?.takeIf { it.isNotBlank() } ?: block.attachmentFileName.orEmpty()
    val mimeType = block.attachmentMimeType.orEmpty()
    val isPdf = mimeType.contains("pdf", ignoreCase = true) ||
        fileName.endsWith(".pdf", ignoreCase = true)
    val fileExists = documentFile != null && documentFile.isFile && documentFile.exists() && documentFile.length() > 0L

    var showInlinePdf by remember(block.id) { mutableStateOf(false) }
    var showInAppViewer by remember(block.id) { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isDocumentSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .padding(vertical = 6.dp)
    ) {
        // Keep the entire clickable attachment strip out of SelectionContainer so single-line
        // ellipsized filenames never trigger Compose 1.7 text-selection layout bounds crashes.
        DisableSelection {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isDocumentSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                },
                border = BorderStroke(
                    width = if (isDocumentSelected) 1.5.dp else 0.75.dp,
                    color = if (isDocumentSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showInAppViewer = true }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = if (isPdf) Icons.Rounded.PictureAsPdf else Icons.Rounded.Description,
                        contentDescription = null,
                        tint = if (fileExists) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = fileName.ifBlank { "Attached Document" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sizeText = if (fileExists) {
                            formatAttachmentSize(block.attachmentSizeBytes.takeIf { it > 0L } ?: (documentFile?.length() ?: 0L))
                        } else {
                            "Missing locally"
                        }
                        val kindLabel = if (isPdf) "PDF" else fileName.substringAfterLast('.', "DOC").uppercase()
                        Text(
                            text = "$kindLabel • $sizeText",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (fileExists) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(
                            onClick = { showInAppViewer = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("View", style = MaterialTheme.typography.labelMedium)
                        }
                        if (isPdf && fileExists) {
                            TextButton(
                                onClick = { showInlinePdf = !showInlinePdf },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(if (showInlinePdf) "Hide" else "Inline", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (!isPreviewMode) {
                            if (onMoveUp != null) {
                                IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                                }
                            }
                            if (onMoveDown != null) {
                                IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                                }
                            }
                            IconButton(onClick = onRemoveBlock, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove attachment",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isPdf && showInlinePdf && documentFile != null && fileExists) {
            DisableSelection {
                LazyPdfDocumentViewer(
                    pdfFile = documentFile,
                    displayTitle = fileName,
                    onOpenFullViewer = { showInAppViewer = true },
                    onOpenExternally = onOpenExternally
                )
            }
        }
    }

    if (showInAppViewer) {
        if (isPdf) {
            InAppPdfViewerDialog(
                pdfFile = documentFile,
                displayTitle = fileName.ifBlank { "PDF Document" },
                onDismiss = { showInAppViewer = false },
                onOpenExternally = onOpenExternally
            )
        } else {
            InAppDocumentViewerDialog(
                documentFile = documentFile,
                displayTitle = fileName.ifBlank { "Document" },
                mimeType = mimeType,
                onDismiss = { showInAppViewer = false },
                onOpenExternally = onOpenExternally
            )
        }
    }
}

/**
 * Safe inline page-by-page PDF preview backed by Android's built-in PdfRenderer and a bounded LRU cache.
 * Uses non-nested page navigation (Prev/Next + Open Reader) so it never nests a vertically scrollable
 * LazyColumn inside the parent Deck Notes scroll container or LazyColumn.
 */
@Composable
fun LazyPdfDocumentViewer(
    pdfFile: File,
    displayTitle: String = pdfFile.name,
    onOpenFullViewer: (() -> Unit)? = null,
    onOpenExternally: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showLocalFullViewer by remember { mutableStateOf(false) }
    var currentPage by remember(pdfFile.absolutePath) { mutableIntStateOf(0) }
    var isLoadingSession by remember(pdfFile.absolutePath) { mutableStateOf(true) }
    var session by remember(pdfFile.absolutePath) { mutableStateOf<PdfRendererHolder?>(null) }

    LaunchedEffect(pdfFile.absolutePath) {
        isLoadingSession = true
        var opened: PdfRendererHolder? = null
        try {
            opened = withContext(Dispatchers.IO) {
                val candidate = PdfRendererHolder.open(pdfFile)
                if (!isActive) {
                    candidate?.close()
                    null
                } else {
                    candidate
                }
            }
            if (!isActive) {
                withContext(NonCancellable + Dispatchers.IO) { opened?.close() }
                opened = null
                return@LaunchedEffect
            }
            val previous = session
            session = opened
            opened = null
            if (previous != null && previous !== session) {
                withContext(Dispatchers.IO) { previous.close() }
            }
            currentPage = 0
            isLoadingSession = false
        } finally {
            val leaked = opened
            if (leaked != null) {
                withContext(NonCancellable + Dispatchers.IO) { leaked.close() }
            }
        }
    }
    DisposableEffect(pdfFile.absolutePath) {
        onDispose {
            val toClose = session
            session = null
            toClose?.close()
        }
    }

    if (isLoadingSession) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = modifier.fillMaxWidth().height(120.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
            }
        }
        return
    }

    val activeSession = session
    if (activeSession == null || activeSession.pageCount <= 0) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = modifier.fillMaxWidth()
        ) {
            Text(
                text = "Could not render this PDF inline. The file may be encrypted or damaged.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }
        return
    }

    val clampedPage = currentPage.coerceIn(0, activeSession.pageCount - 1)

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .padding(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (activeSession.pageCount > 1) {
                    IconButton(
                        onClick = { if (clampedPage > 0) currentPage = clampedPage - 1 },
                        enabled = clampedPage > 0,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous page", modifier = Modifier.size(18.dp))
                    }
                }
                Text(
                    text = "Page ${clampedPage + 1} / ${activeSession.pageCount}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (activeSession.pageCount > 1) {
                    IconButton(
                        onClick = { if (clampedPage < activeSession.pageCount - 1) currentPage = clampedPage + 1 },
                        enabled = clampedPage < activeSession.pageCount - 1,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next page", modifier = Modifier.size(18.dp))
                    }
                }
            }
            TextButton(
                onClick = {
                    if (onOpenFullViewer != null) onOpenFullViewer()
                    else showLocalFullViewer = true
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Rounded.Fullscreen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Open Reader", style = MaterialTheme.typography.labelMedium)
            }
        }

        PdfRenderedPageCard(
            session = activeSession,
            pageIndex = clampedPage,
            zoomScale = 1f
        )
    }

    if (showLocalFullViewer) {
        InAppPdfViewerDialog(
            pdfFile = pdfFile,
            displayTitle = displayTitle,
            onDismiss = { showLocalFullViewer = false },
            onOpenExternally = onOpenExternally
        )
    }
}

/**
 * Full in-app PDF reader inside RUSH with pinch/button zooming, double-tap zoom, pan when zoomed,
 * smooth page scrolling, and Prev/Next/Jump-to-Page navigation — requiring zero external apps.
 */
@Composable
fun InAppPdfViewerDialog(
    pdfFile: File?,
    displayTitle: String,
    onDismiss: () -> Unit,
    onOpenExternally: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var isLoadingSession by remember(pdfFile?.absolutePath) { mutableStateOf(true) }
    var session by remember(pdfFile?.absolutePath) { mutableStateOf<PdfRendererHolder?>(null) }

    LaunchedEffect(pdfFile?.absolutePath) {
        isLoadingSession = true
        val opened = withContext(Dispatchers.IO) {
            pdfFile?.let { PdfRendererHolder.open(it) }
        }
        session?.close()
        session = opened
        isLoadingSession = false
    }
    DisposableEffect(pdfFile?.absolutePath) {
        onDispose {
            session?.close()
            session = null
        }
    }

    val listState = rememberLazyListState()
    var zoomScale by remember(pdfFile?.absolutePath) { mutableFloatStateOf(1f) }
    var panX by remember(pdfFile?.absolutePath) { mutableFloatStateOf(0f) }
    var panY by remember(pdfFile?.absolutePath) { mutableFloatStateOf(0f) }
    var showJumpDialog by remember { mutableStateOf(false) }

    val currentPageIndex by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex }
    }

    fun updateZoom(next: Float) {
        val clamped = next.coerceIn(1f, 4f)
        zoomScale = clamped
        if (clamped <= 1.02f) {
            panX = 0f
            panY = 0f
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header bar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close PDF viewer")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                val activeSession = session
                Text(
                    text = if (activeSession != null && activeSession.pageCount > 0) {
                        "PDF Reader • Page ${(currentPageIndex + 1).coerceAtMost(activeSession.pageCount)} of ${activeSession.pageCount}"
                    } else if (isLoadingSession) {
                        "Loading PDF..."
                    } else {
                        "PDF Reader"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                    }
                    if (pdfFile != null && pdfFile.isFile && pdfFile.exists()) {
                        IconButton(onClick = onOpenExternally) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = "Open in external app")
                        }
                    }
                }

                HorizontalDivider()

                val activePdf = session
                if (isLoadingSession) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    }
                } else if (activePdf == null || activePdf.pageCount <= 0) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = if (pdfFile == null || !pdfFile.isFile || !pdfFile.exists()) {
                                    "PDF attachment is missing from local storage."
                                } else {
                                    "Unable to render this PDF inline. It may be password-protected or corrupted."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (pdfFile != null && pdfFile.isFile && pdfFile.exists()) {
                                OutlinedButton(onClick = onOpenExternally) {
                                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Try External App")
                                }
                            }
                        }
                    }
                } else {
                    // Navigation + Zoom control strip
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val prev = (currentPageIndex - 1).coerceAtLeast(0)
                                        scope.launch { listState.animateScrollToItem(prev) }
                                    },
                                    enabled = currentPageIndex > 0,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous page")
                                }
                                TextButton(
                                    onClick = { showJumpDialog = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${(currentPageIndex + 1).coerceAtMost(activePdf.pageCount)} / ${activePdf.pageCount}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val next = (currentPageIndex + 1).coerceAtMost(activePdf.pageCount - 1)
                                        scope.launch { listState.animateScrollToItem(next) }
                                    },
                                    enabled = currentPageIndex < activePdf.pageCount - 1,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next page")
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { updateZoom(zoomScale - 0.35f) },
                                    enabled = zoomScale > 1.01f,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out", modifier = Modifier.size(19.dp))
                                }
                                TextButton(
                                    onClick = { updateZoom(1f) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${(zoomScale * 100f).roundToInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                IconButton(
                                    onClick = { updateZoom(zoomScale + 0.35f) },
                                    enabled = zoomScale < 3.95f,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in", modifier = Modifier.size(19.dp))
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Interactive zoomable + scrollable PDF page surface
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(0.dp))
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (zoomScale > 1.2f) updateZoom(1f) else updateZoom(2.1f)
                                    }
                                )
                            }
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val nextScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                    zoomScale = nextScale
                                    if (nextScale > 1.02f) {
                                        val maxPanX = size.width * (nextScale - 1f) * 0.55f
                                        val maxPanY = size.height * (nextScale - 1f) * 0.55f
                                        panX = (panX + pan.x).coerceIn(-maxPanX, maxPanX)
                                        panY = (panY + pan.y).coerceIn(-maxPanY, maxPanY)
                                    } else {
                                        panX = 0f
                                        panY = 0f
                                    }
                                }
                            }
                    ) {
                        LazyColumn(
                            state = listState,
                            userScrollEnabled = zoomScale <= 1.02f,
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = panX
                                    translationY = panY
                                }
                        ) {
                            items(activePdf.pageCount, key = { it }) { pageIndex ->
                                PdfRenderedPageCard(
                                    session = activePdf,
                                    pageIndex = pageIndex,
                                    zoomScale = zoomScale
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val jumpSession = session
    if (showJumpDialog && jumpSession != null && jumpSession.pageCount > 1) {
        var pageInput by remember(currentPageIndex) { mutableStateOf("${currentPageIndex + 1}") }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Jump to Page") },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { pageInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Page (1 - ${jumpSession.pageCount})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = (pageInput.toIntOrNull() ?: 1).coerceIn(1, jumpSession.pageCount) - 1
                        showJumpDialog = false
                        updateZoom(1f)
                        scope.launch { listState.scrollToItem(target) }
                    }
                ) { Text("Go") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Built-in in-app document reader for DOCX, DOC, Markdown, TXT, CSV, and RTF attachments.
 * Supports smooth scrolling, zoom (text scale buttons + pinch), selectable text, formatted tables,
 * and graceful error recovery for missing or corrupted files — with no external app required.
 */
@Composable
fun InAppDocumentViewerDialog(
    documentFile: File?,
    displayTitle: String,
    mimeType: String,
    onDismiss: () -> Unit,
    onOpenExternally: () -> Unit
) {
    val parsedState by produceState<InAppDocumentPreviewContent?>(
        initialValue = null,
        key1 = documentFile?.absolutePath,
        key2 = displayTitle,
        key3 = mimeType
    ) {
        value = withContext(Dispatchers.IO) {
            NoteDocumentParser.parseDocumentForInAppViewing(
                file = documentFile,
                displayName = displayTitle,
                mimeType = mimeType
            )
        }
    }

    var textScale by remember(documentFile?.absolutePath) { mutableFloatStateOf(1f) }
    val scrollState = rememberScrollState()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close document viewer")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = parsedState?.let { "${it.formatLabel} Viewer • ${it.blocks.size} section(s)" }
                            ?: "Loading document..."
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { textScale = (textScale - 0.15f).coerceIn(0.75f, 2.25f) },
                        enabled = textScale > 0.76f,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.ZoomOut, contentDescription = "Decrease text size", modifier = Modifier.size(19.dp))
                    }
                    Text(
                        text = "${(textScale * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { textScale = 1f }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    IconButton(
                        onClick = { textScale = (textScale + 0.15f).coerceIn(0.75f, 2.25f) },
                        enabled = textScale < 2.24f,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Increase text size", modifier = Modifier.size(19.dp))
                    }
                    if (documentFile != null && documentFile.exists()) {
                        IconButton(onClick = onOpenExternally, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = "Open in external app", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                HorizontalDivider()

                val content = parsedState
                when {
                    content == null -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        }
                    }
                    content.errorMessage != null -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(24.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = content.errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (documentFile != null && documentFile.exists()) {
                                    OutlinedButton(onClick = onOpenExternally) {
                                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Try External App")
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                        ) {
                            SelectionContainer(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                ) {
                                    var numberedOrdinal = 0
                                    content.blocks.forEach { block ->
                                        if (block.type == NoteBlockType.NUMBERED_LIST) {
                                            numberedOrdinal += 1
                                        } else {
                                            numberedOrdinal = 0
                                        }
                                        when (block.type) {
                                            NoteBlockType.HEADING -> {
                                                val baseStyle = when (block.headingLevel) {
                                                    1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                                                    2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                                    else -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                                }
                                                val scaledStyle = if (baseStyle.fontSize != TextUnit.Unspecified) {
                                                    baseStyle.copy(fontSize = baseStyle.fontSize * textScale)
                                                } else {
                                                    baseStyle
                                                }
                                                FormattedNoteText(
                                                    text = block.text,
                                                    style = scaledStyle,
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    textAlign = block.align,
                                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                                                )
                                            }
                                            NoteBlockType.PARAGRAPH -> {
                                                val baseStyle = MaterialTheme.typography.bodyLarge
                                                val scaledStyle = if (baseStyle.fontSize != TextUnit.Unspecified) {
                                                    baseStyle.copy(fontSize = baseStyle.fontSize * textScale)
                                                } else {
                                                    baseStyle
                                                }
                                                FormattedNoteText(
                                                    text = block.text,
                                                    style = scaledStyle,
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    textAlign = block.align,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                            NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST -> {
                                                val baseStyle = MaterialTheme.typography.bodyLarge
                                                val scaled = if (baseStyle.fontSize != TextUnit.Unspecified) {
                                                    baseStyle.copy(fontSize = baseStyle.fontSize * textScale)
                                                } else {
                                                    baseStyle
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.Top,
                                                    modifier = Modifier.fillMaxWidth().padding(start = 10.dp)
                                                ) {
                                                    Text(
                                                        text = if (block.type == NoteBlockType.BULLET_LIST) "• " else "$numberedOrdinal. ",
                                                        style = scaled,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    FormattedNoteText(
                                                        text = block.text,
                                                        style = scaled,
                                                        color = MaterialTheme.colorScheme.onBackground,
                                                        textAlign = block.align,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                            NoteBlockType.TABLE -> {
                                                NoteTableBlockCard(
                                                    block = block,
                                                    onRowsChange = {},
                                                    onRemoveBlock = {},
                                                    isPreviewMode = true
                                                )
                                            }
                                            else -> Unit
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfRenderedPageCard(
    session: PdfRendererHolder,
    pageIndex: Int,
    zoomScale: Float = 1f
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val zoomBucket = remember(zoomScale) {
            when {
                zoomScale >= 2.2f -> 2.0f
                zoomScale >= 1.4f -> 1.5f
                else -> 1.0f
            }
        }
        val safeMaxWidth = if (maxWidth != Dp.Unspecified && maxWidth != Dp.Infinity && maxWidth.value.isFinite() && maxWidth > 0.dp) {
            maxWidth
        } else {
            360.dp
        }
        val targetWidthPx = remember(safeMaxWidth, density, zoomBucket) {
            val rawPx = with(density) { safeMaxWidth.toPx() } * zoomBucket
            if (rawPx.isFinite()) rawPx.toInt().coerceIn(720, 2200) else 1080
        }
        val pageBitmap by produceState<Bitmap?>(initialValue = null, key1 = session, key2 = pageIndex, key3 = targetWidthPx) {
            value = session.renderPage(pageIndex, targetWidthPx)
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Page ${pageIndex + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val bmp = pageBitmap
            if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
                val ratio = (bmp.width.toFloat() / bmp.height.toFloat())
                    .takeIf { it.isFinite() && it > 0f }
                    ?.coerceIn(0.4f, 2.2f)
                    ?: 0.77f
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PDF page ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio)
                        .background(Color.White, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    }
                }
            }
        }
    }
}

private class PdfRendererHolder private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    private val renderLock = Any()
    private val pageCache = LruCache<String, Bitmap>(6)
    @Volatile
    private var isClosed = false

    val pageCount: Int = runCatching { renderer.pageCount }.getOrDefault(0).coerceAtLeast(0)

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (isClosed || pageIndex !in 0 until pageCount) return@withContext null
        val clampedWidth = targetWidthPx.coerceIn(540, 2200)
        val cacheKey = "${pageIndex}_$clampedWidth"
        synchronized(renderLock) {
            if (isClosed) return@synchronized null
            pageCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@synchronized it }
            try {
                val page = renderer.openPage(pageIndex)
                try {
                    val safeWidth = page.width.coerceAtLeast(1)
                    val safeHeight = page.height.coerceAtLeast(1)
                    val width = clampedWidth
                    val height = ((safeHeight.toFloat() / safeWidth.toFloat()) * width).toInt().coerceIn(320, 3000)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(cacheKey, bitmap)
                    bitmap
                } finally {
                    runCatching { page.close() }
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun close() {
        synchronized(renderLock) {
            if (isClosed) return
            isClosed = true
            runCatching { pageCache.evictAll() }
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
    }

    companion object {
        fun open(file: File): PdfRendererHolder? {
            if (!file.isFile || !file.exists() || file.length() <= 0L) return null
            var pfd: ParcelFileDescriptor? = null
            return try {
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                PdfRendererHolder(pfd, renderer)
            } catch (_: Throwable) {
                runCatching { pfd?.close() }
                null
            }
        }
    }
}

private fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? {
    if (!file.isFile || !file.exists() || file.length() <= 0L) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val longest = max(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (longest / sampleSize > maxDim * 2) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    } catch (_: Throwable) {
        null
    }
}

private fun formatAttachmentSize(bytes: Long): String {
    if (bytes <= 0L) return "Offline"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${kb.toInt().coerceAtLeast(1)} KB"
    return String.format(java.util.Locale.US, "%.1f MB", kb / 1024.0)
}

/**
 * Word-style hierarchical Navigation Pane displaying Heading 1, 2, and 3 sections.
 * Supports duplicate heading names via stable [NoteOutlineItem.blockId] keys and highlights
 * whichever heading matches the currently viewed section.
 */
@Composable
fun DeckNotesNavigationPane(
    outlineItems: List<NoteOutlineItem>,
    activeHeadingId: String?,
    onSelectHeading: (NoteOutlineItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Navigation",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (outlineItems.isEmpty()) "Document outline"
                        else "${outlineItems.size} heading(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close navigation pane",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

            if (outlineItems.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = "No headings yet.\n\nFormat text as Heading 1, 2, or 3 (or start a line with #, ##, or ###) to build an interactive outline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    itemsIndexed(
                        items = outlineItems,
                        key = { idx, item -> "${item.blockId}_$idx" }
                    ) { _, item ->
                        val isActive = item.blockId == activeHeadingId
                        val indentDp = when (item.level) {
                            1 -> 8.dp
                            2 -> 20.dp
                            else -> 32.dp
                        }
                        val levelBadge = when (item.level) {
                            1 -> "H1"
                            2 -> "H2"
                            else -> "H3"
                        }
                        val titleStyle = when (item.level) {
                            1 -> MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                            2 -> MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                            else -> MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Normal)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                            } else {
                                Color.Transparent
                            },
                            border = if (isActive) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectHeading(item) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = indentDp,
                                        end = 8.dp,
                                        top = 8.dp,
                                        bottom = 8.dp
                                    )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(if (item.level == 1) 18.dp else 14.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(
                                            if (isActive) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                        )
                                )
                                Text(
                                    text = levelBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                    }
                                )
                                Text(
                                    text = item.title,
                                    style = titleStyle,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
