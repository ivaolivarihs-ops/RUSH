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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteTextAlign
import com.rush.flashcards.domain.NoteOutlineItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Renders inline lightweight markup (`**bold**`, `*italic*`, `__underline__`) inside Note blocks
 * while honoring the active light/dark theme text color and paragraph alignment.
 */
@Composable
fun FormattedNoteText(
    text: String,
    style: TextStyle,
    color: Color,
    textAlign: NoteTextAlign = NoteTextAlign.LEFT,
    modifier: Modifier = Modifier
) {
    val annotated = remember(text) { parseNoteInlineFormatting(text) }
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

internal fun parseNoteInlineFormatting(input: String): AnnotatedString {
    if (input.isEmpty()) return AnnotatedString("")
    return buildAnnotatedString {
        var i = 0
        while (i < input.length) {
            when {
                input.startsWith("**", i) -> {
                    val close = input.indexOf("**", i + 2)
                    if (close > i + 2) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(parseNoteInlineFormatting(input.substring(i + 2, close)))
                        pop()
                        i = close + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                input.startsWith("__", i) -> {
                    val close = input.indexOf("__", i + 2)
                    if (close > i + 2) {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                        append(parseNoteInlineFormatting(input.substring(i + 2, close)))
                        pop()
                        i = close + 2
                    } else {
                        append("__")
                        i += 2
                    }
                }
                input[i] == '*' -> {
                    val close = input.indexOf('*', i + 1)
                    if (close > i + 1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(parseNoteInlineFormatting(input.substring(i + 1, close)))
                        pop()
                        i = close + 1
                    } else {
                        append('*')
                        i += 1
                    }
                }
                else -> {
                    append(input[i])
                    i += 1
                }
            }
        }
    }
}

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
    modifier: Modifier = Modifier
) {
    RushGlassSubSurface(
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            val isHeading1 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 1
            val isHeading2 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 2
            val isHeading3 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 3
            val isParagraph = activeBlock?.type == NoteBlockType.PARAGRAPH
            val isBullet = activeBlock?.type == NoteBlockType.BULLET_LIST
            val isNumbered = activeBlock?.type == NoteBlockType.NUMBERED_LIST

            ToolbarChipButton("H1", selected = isHeading1, onClick = { onSetHeading(1) })
            ToolbarChipButton("H2", selected = isHeading2, onClick = { onSetHeading(2) })
            ToolbarChipButton("H3", selected = isHeading3, onClick = { onSetHeading(3) })
            ToolbarChipButton("P", selected = isParagraph, onClick = onSetParagraph)

            VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 4.dp))

            IconButton(onClick = { onWrapInlineStyle("**") }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.FormatBold, contentDescription = "Bold", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onWrapInlineStyle("*") }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.FormatItalic, contentDescription = "Italic", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onWrapInlineStyle("__") }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.FormatUnderlined, contentDescription = "Underline", modifier = Modifier.size(18.dp))
            }

            VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 4.dp))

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

            VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 4.dp))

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

            VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 4.dp))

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
                Icon(Icons.Rounded.AttachFile, contentDescription = "Attach PDF or Word", modifier = Modifier.size(18.dp))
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
            fontWeight = FontWeight.Bold,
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

@Composable
fun NoteTableBlockCard(
    block: NoteBlock,
    onRowsChange: (List<List<String>>) -> Unit,
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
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

    RushGlassSubSurface(
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isPreviewMode) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            Icons.Rounded.TableChart,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            "Table (${rows.size} × $colCount)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(
                            onClick = { onRowsChange(rows + listOf(List(colCount) { "" })) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("+Row", style = MaterialTheme.typography.labelSmall) }
                        TextButton(
                            onClick = { onRowsChange(rows.map { r -> r + "" }) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("+Col", style = MaterialTheme.typography.labelSmall) }
                        if (rows.size > 1) {
                            TextButton(
                                onClick = { onRowsChange(rows.dropLast(1)) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) { Text("-Row", style = MaterialTheme.typography.labelSmall) }
                        }
                        if (colCount > 1) {
                            TextButton(
                                onClick = { onRowsChange(rows.map { r -> if (r.size > 1) r.dropLast(1) else r }) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) { Text("-Col", style = MaterialTheme.typography.labelSmall) }
                        }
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
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove table", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clip(RoundedCornerShape(10.dp))
            ) {
                rows.forEachIndexed { rIdx, row ->
                    val normalizedRow = if (row.size < colCount) row + List(colCount - row.size) { "" } else row
                    Row(
                        modifier = Modifier
                            .background(
                                if (rIdx == 0) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                else Color.Transparent
                            )
                            .then(
                                if (isPreviewMode && rIdx < rows.lastIndex) {
                                    Modifier.border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        normalizedRow.forEachIndexed { cIdx, cellValue ->
                            if (isPreviewMode) {
                                Box(
                                    modifier = Modifier
                                        .width(140.dp)
                                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    FormattedNoteText(
                                        text = cellValue.ifBlank { " " },
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            } else {
                                OutlinedTextField(
                                    value = cellValue,
                                    onValueChange = { updatedText ->
                                        val updated = rows.mapIndexed { ri, r ->
                                            val padded = if (r.size < colCount) r + List(colCount - r.size) { "" } else r
                                            if (ri == rIdx) {
                                                padded.mapIndexed { ci, oldVal -> if (ci == cIdx) updatedText else oldVal }
                                            } else {
                                                padded
                                            }
                                        }
                                        onRowsChange(updated)
                                    },
                                    textStyle = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    singleLine = false,
                                    maxLines = 4,
                                    modifier = Modifier
                                        .width(132.dp)
                                        .padding(2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NoteImageBlockCard(
    block: NoteBlock,
    imageFile: File?,
    onCaptionChange: (String) -> Unit,
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showZoomDialog by remember { mutableStateOf(false) }
    val loadedBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imageFile?.absolutePath) {
        value = withContext(Dispatchers.IO) {
            if (imageFile == null || !imageFile.exists()) return@withContext null
            runCatching { decodeSampledBitmap(imageFile, maxDim = 1600)?.asImageBitmap() }.getOrNull()
        }
    }

    val aspectRatio = remember(block.imageWidth, block.imageHeight, loadedBitmap) {
        when {
            block.imageWidth > 0 && block.imageHeight > 0 ->
                (block.imageWidth.toFloat() / block.imageHeight.toFloat()).coerceIn(0.4f, 3.0f)
            loadedBitmap != null && loadedBitmap!!.height > 0 ->
                (loadedBitmap!!.width.toFloat() / loadedBitmap!!.height.toFloat()).coerceIn(0.4f, 3.0f)
            else -> 1.5f
        }
    }

    RushGlassSubSurface(
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Rounded.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = block.attachmentDisplayName?.takeIf { it.isNotBlank() } ?: "Image",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                    }
                    if (loadedBitmap != null) {
                        IconButton(onClick = { showZoomDialog = true }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Expand image", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (!isPreviewMode) {
                        IconButton(onClick = onRemoveBlock, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove image", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (loadedBitmap != null) {
                Image(
                    bitmap = loadedBitmap!!,
                    contentDescription = block.text.ifBlank { block.attachmentDisplayName ?: "Note image" },
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showZoomDialog = true }
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth().height(120.dp)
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

            if (isPreviewMode) {
                if (block.text.isNotBlank()) {
                    Text(
                        text = block.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            } else {
                OutlinedTextField(
                    value = block.text,
                    onValueChange = onCaptionChange,
                    placeholder = { Text("Caption (optional)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showZoomDialog && loadedBitmap != null) {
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
                        bitmap = loadedBitmap!!,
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
fun NoteDocumentAttachmentCard(
    block: NoteBlock,
    documentFile: File?,
    onOpenExternally: () -> Unit,
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val fileName = block.attachmentDisplayName?.takeIf { it.isNotBlank() } ?: block.attachmentFileName.orEmpty()
    val isPdf = block.attachmentMimeType?.contains("pdf", ignoreCase = true) == true ||
        fileName.endsWith(".pdf", ignoreCase = true)
    var showInlinePdf by remember(block.id) { mutableStateOf(false) }

    RushGlassSubSurface(
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPdf) Icons.Rounded.PictureAsPdf else Icons.Rounded.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = fileName.ifBlank { "Attached Document" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sizeText = formatAttachmentSize(block.attachmentSizeBytes)
                    val kindLabel = if (isPdf) "PDF" else fileName.substringAfterLast('.', "DOC").uppercase()
                    Text(
                        text = "$kindLabel • $sizeText • Original layout preserved",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove attachment", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isPdf && documentFile != null && documentFile.exists()) {
                    FilledTonalButton(
                        onClick = { showInlinePdf = !showInlinePdf },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (showInlinePdf) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (showInlinePdf) "Hide PDF" else "Preview PDF")
                    }
                }
                OutlinedButton(
                    onClick = onOpenExternally,
                    enabled = documentFile != null && documentFile.exists(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = if (isPdf && documentFile != null && documentFile.exists()) Modifier.weight(1f) else Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open")
                }
            }

            if (isPdf && showInlinePdf && documentFile != null && documentFile.exists()) {
                LazyPdfDocumentViewer(
                    pdfFile = documentFile,
                    onOpenExternally = onOpenExternally
                )
            }
        }
    }
}

/**
 * Lazy page-by-page PDF renderer backed by Android's built-in PdfRenderer and a bounded LRU bitmap cache
 * so multi-page PDFs stay responsive offline without large memory spikes.
 */
@Composable
fun LazyPdfDocumentViewer(
    pdfFile: File,
    onOpenExternally: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showFullscreenPdf by remember { mutableStateOf(false) }
    val session = remember(pdfFile.absolutePath) {
        PdfRendererHolder.open(pdfFile)
    }
    DisposableEffect(session) {
        onDispose {
            session?.close()
        }
    }

    if (session == null || session.pageCount <= 0) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = modifier.fillMaxWidth()
        ) {
            Text(
                text = "Could not render PDF inline. Tap Open to view with your PDF reader.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }
        return
    }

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
            Text(
                text = "${session.pageCount} page(s)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = { showFullscreenPdf = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Rounded.Fullscreen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Full Screen", style = MaterialTheme.typography.labelMedium)
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 430.dp)
        ) {
            items(session.pageCount, key = { it }) { pageIndex ->
                PdfRenderedPageCard(session = session, pageIndex = pageIndex)
            }
        }
    }

    if (showFullscreenPdf) {
        Dialog(
            onDismissRequest = { showFullscreenPdf = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${pdfFile.name} (${session.pageCount} pages)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Row {
                            IconButton(onClick = onOpenExternally) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = "Open externally")
                            }
                            IconButton(onClick = { showFullscreenPdf = false }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close full screen PDF")
                            }
                        }
                    }
                    HorizontalDivider()
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(session.pageCount, key = { it }) { pageIndex ->
                            PdfRenderedPageCard(session = session, pageIndex = pageIndex)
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
    pageIndex: Int
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val targetWidthPx = remember(maxWidth, density) {
            val rawPx = with(density) { maxWidth.toPx() }
            rawPx.toInt().coerceIn(720, 1800)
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
            if (bmp != null && bmp.height > 0) {
                val ratio = (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.4f, 2.2f)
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
    private val mutex = Mutex()
    private val pageCache = LruCache<Int, Bitmap>(6)
    @Volatile
    private var isClosed = false

    val pageCount: Int = renderer.pageCount

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (isClosed) return@withContext null
        pageCache.get(pageIndex)?.let { return@withContext it }
        mutex.withLock {
            if (isClosed) return@withLock null
            pageCache.get(pageIndex)?.let { return@withLock it }
            runCatching {
                val page = renderer.openPage(pageIndex)
                try {
                    val safeWidth = page.width.coerceAtLeast(1)
                    val safeHeight = page.height.coerceAtLeast(1)
                    val width = targetWidthPx.coerceIn(540, 1800)
                    val height = ((safeHeight.toFloat() / safeWidth.toFloat()) * width).toInt().coerceIn(320, 2200)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(pageIndex, bitmap)
                    bitmap
                } finally {
                    page.close()
                }
            }.getOrNull()
        }
    }

    fun close() {
        isClosed = true
        runCatching { pageCache.evictAll() }
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }

    companion object {
        fun open(file: File): PdfRendererHolder? {
            if (!file.exists()) return null
            return runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                PdfRendererHolder(pfd, renderer)
            }.getOrNull()
        }
    }
}

private fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val longest = max(bounds.outWidth, bounds.outHeight)
    var sampleSize = 1
    while (longest / sampleSize > maxDim * 2) {
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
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
                        key = { _, item -> item.blockId }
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
