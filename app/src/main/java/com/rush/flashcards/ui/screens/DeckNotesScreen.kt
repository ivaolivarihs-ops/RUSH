package com.rush.flashcards.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.NoteTextAlign
import com.rush.flashcards.domain.NoteOutlineManager
import com.rush.flashcards.ui.components.DeckNotesNavigationPane
import com.rush.flashcards.ui.components.FormattedNoteText
import com.rush.flashcards.ui.components.NoteImageBlockCard
import com.rush.flashcards.ui.components.NoteTableBlockCard
import com.rush.flashcards.ui.components.RichNoteFormattingToolbar
import com.rush.flashcards.ui.components.RichNoteVisualTransformation
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/**
 * In-memory companion cache for copied RUSH note tables so pasting back into any note
 * preserves resized column widths alongside the TSV system clipboard payload.
 */
private object NoteTableClipboardCache {
    var lastTsv: String? = null
    var lastColumnWidthsDp: List<Float> = emptyList()
}

/**
 * In-memory companion cache for full-document Select All copy so pasting back into any RUSH note
 * losslessly preserves headings, paragraphs, lists, tables (with column widths), images, and attachments.
 */
private object NoteDocumentClipboardCache {
    var lastPlainText: String? = null
    var lastBlocks: List<NoteBlock> = emptyList()
}

/**
 * Intercepts the Android system text-selection toolbar's "Select All" action so long-pressing
 * any text block and choosing Select All selects the entire Deck Notes document (headers,
 * paragraphs, lists, tables, images, and attached documents) rather than only the local block.
 */
private class DocumentSelectAllTextToolbar(
    private val delegate: TextToolbar,
    private val onSelectAllDocument: () -> Unit
) : TextToolbar {
    override val status: TextToolbarStatus
        get() = runCatching { delegate.status }.getOrDefault(TextToolbarStatus.Hidden)

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        runCatching {
            delegate.showMenu(
                rect = rect,
                onCopyRequested = onCopyRequested,
                onPasteRequested = onPasteRequested,
                onCutRequested = onCutRequested,
                onSelectAllRequested = {
                    onSelectAllDocument()
                }
            )
        }
    }

    override fun hide() {
        runCatching { delegate.hide() }
    }
}

@Composable
fun DeckNotesScreen(
    deckTitle: String,
    notes: List<DeckNoteEntity>,
    noteFileProvider: (String) -> File?,
    onNavigateBack: () -> Unit,
    onCreateBlankNote: (title: String, onCreated: (DeckNoteEntity) -> Unit) -> Unit,
    onSaveNote: suspend (noteId: String, title: String, document: NoteRichDocument) -> DeckNoteEntity?,
    onRenameNote: (noteId: String, newTitle: String) -> Unit,
    onDeleteNote: (noteId: String) -> Unit,
    onAddImageFromUri: suspend (Uri) -> NoteBlock?,
    onPasteBitmapImage: suspend (android.graphics.Bitmap) -> NoteBlock?
) {
    var selectedNoteId by remember { mutableStateOf<String?>(null) }
    var pendingCreatedNote by remember { mutableStateOf<DeckNoteEntity?>(null) }
    var showCreateNoteDialog by remember { mutableStateOf(false) }
    var renamingNoteTarget by remember { mutableStateOf<DeckNoteEntity?>(null) }
    var deletingNoteTarget by remember { mutableStateOf<DeckNoteEntity?>(null) }

    val selectedNote = remember(notes, selectedNoteId, pendingCreatedNote) {
        notes.firstOrNull { it.id == selectedNoteId }
            ?: pendingCreatedNote?.takeIf { it.id == selectedNoteId }
    }

    LaunchedEffect(notes, selectedNoteId, pendingCreatedNote) {
        val pendingId = pendingCreatedNote?.id
        if (pendingId != null && notes.any { it.id == pendingId }) {
            pendingCreatedNote = null
        }
        if (selectedNoteId != null && selectedNote == null) {
            selectedNoteId = null
        }
    }

    if (selectedNote != null) {
        NoteEditorView(
            note = selectedNote,
            noteFileProvider = noteFileProvider,
            onBackToList = {
                pendingCreatedNote = null
                selectedNoteId = null
            },
            onSaveNote = onSaveNote,
            onDeleteNote = {
                onDeleteNote(selectedNote.id)
                pendingCreatedNote = null
                selectedNoteId = null
            },
            onAddImageFromUri = onAddImageFromUri,
            onPasteBitmapImage = onPasteBitmapImage
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RushModernCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to deck")
                        }
                        Icon(
                            Icons.Rounded.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Deck Notes",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "$deckTitle • ${notes.size} note(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { showCreateNoteDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Note", maxLines = 1)
                        }
                    }
                }
            }

            if (notes.isEmpty()) {
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    ) {
                        Icon(
                            Icons.Rounded.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No notes for $deckTitle yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Create structured offline study notes with headings, lists, tables, and pasted images.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    itemsIndexed(notes, key = { idx, n -> n.id.ifBlank { "note_$idx" } }) { _, note ->
                        val doc = remember(note.contentJson) { NoteRichCodec.decode(note.contentJson) }
                        val imageCount = doc.blocks.count { it.type == NoteBlockType.IMAGE }
                        val tableCount = doc.blocks.count { it.type == NoteBlockType.TABLE }
                        val formattedDate = remember(note.updatedAt) {
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(Date(note.updatedAt))
                        }

                        RushGlassSubSurface(
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedNoteId = note.id }
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = note.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    var showCardMenu by remember(note.id) { mutableStateOf(false) }
                                    Box {
                                        IconButton(
                                            onClick = { showCardMenu = true },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.MoreVert,
                                                contentDescription = "Note options",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showCardMenu,
                                            onDismissRequest = { showCardMenu = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Rename") },
                                                leadingIcon = {
                                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                                },
                                                onClick = {
                                                    showCardMenu = false
                                                    renamingNoteTarget = note
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Rounded.DeleteOutline,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showCardMenu = false
                                                    deletingNoteTarget = note
                                                }
                                            )
                                        }
                                    }
                                }

                                if (note.plainTextPreview.isNotBlank()) {
                                    Text(
                                        text = note.plainTextPreview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                val badges = buildList {
                                    add("Updated $formattedDate")
                                    if (imageCount > 0) add("$imageCount img")
                                    if (tableCount > 0) add("$tableCount table")
                                }
                                Text(
                                    text = badges.joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateNoteDialog) {
        var titleDraft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateNoteDialog = false },
            title = { Text("New Study Note") },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Note Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val finalTitle = titleDraft.trim().ifBlank { "Untitled Note" }
                        showCreateNoteDialog = false
                        onCreateBlankNote(finalTitle) { created ->
                            pendingCreatedNote = created
                            selectedNoteId = created.id
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateNoteDialog = false }) { Text("Cancel") }
            }
        )
    }

    renamingNoteTarget?.let { target ->
        var newTitle by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renamingNoteTarget = null },
            title = { Text("Rename Note") },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newTitle.isNotBlank(),
                    onClick = {
                        onRenameNote(target.id, newTitle.trim())
                        renamingNoteTarget = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingNoteTarget = null }) { Text("Cancel") }
            }
        )
    }

    deletingNoteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingNoteTarget = null },
            title = { Text("Delete Note?") },
            text = { Text("Permanently remove '${target.title}' and its note blocks from this deck?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteNote(target.id)
                        deletingNoteTarget = null
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingNoteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun NoteEditorView(
    note: DeckNoteEntity,
    noteFileProvider: (String) -> File?,
    onBackToList: () -> Unit,
    onSaveNote: suspend (noteId: String, title: String, document: NoteRichDocument) -> DeckNoteEntity?,
    onDeleteNote: () -> Unit,
    onAddImageFromUri: suspend (Uri) -> NoteBlock?,
    onPasteBitmapImage: suspend (android.graphics.Bitmap) -> NoteBlock?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Read-only by default; Edit (from upper-right three-dot menu) enables editing, Save returns to read-only.
    var isEditing by remember(note.id) { mutableStateOf(false) }
    val isPreviewMode = !isEditing

    // Navigation Pane is hidden by default and controlled strictly separately from the three-dot menu.
    var isNavPaneOpen by remember(note.id) { mutableStateOf(false) }
    var showOverflowMenu by remember(note.id) { mutableStateOf(false) }

    val initialDecodedDoc = remember(note.id) { NoteRichCodec.decode(note.contentJson) }
    var lastSyncedTitle by remember(note.id) { mutableStateOf(note.title) }
    var lastSyncedJson by remember(note.id) { mutableStateOf(note.contentJson) }
    var savedTitleBaseline by remember(note.id) { mutableStateOf(note.title) }
    var savedDocBaseline by remember(note.id) { mutableStateOf(initialDecodedDoc) }
    var titleDraft by remember(note.id) { mutableStateOf(note.title) }
    var docDraft by remember(note.id) { mutableStateOf(initialDecodedDoc) }

    // Keep baseline synced with external updates only when not actively editing and payload actually changed.
    LaunchedEffect(note.id, note.title, note.contentJson) {
        if (!isEditing && (note.title != lastSyncedTitle || note.contentJson != lastSyncedJson)) {
            val decoded = NoteRichCodec.decode(note.contentJson)
            titleDraft = note.title
            docDraft = decoded
            savedTitleBaseline = note.title
            savedDocBaseline = decoded
            lastSyncedTitle = note.title
            lastSyncedJson = note.contentJson
        }
    }

    var activeBlockId by remember(note.id) { mutableStateOf(docDraft.blocks.firstOrNull()?.id) }
    var textSelections by remember(note.id) { mutableStateOf<Map<String, TextRange>>(emptyMap()) }
    var selectionSyncVersion by remember(note.id) { mutableIntStateOf(0) }
    var isFullDocumentSelected by remember(note.id) { mutableStateOf(false) }
    var fullDocCopiedFeedback by remember(note.id) { mutableStateOf(false) }
    var isSaving by remember(note.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(note.id) { mutableStateOf(false) }
    var showUnsavedChangesDialog by remember(note.id) { mutableStateOf(false) }
    var showTableSizeDialog by remember(note.id) { mutableStateOf(false) }

    LaunchedEffect(fullDocCopiedFeedback) {
        if (fullDocCopiedFeedback) {
            kotlinx.coroutines.delay(1500)
            fullDocCopiedFeedback = false
        }
    }

    val hasUnsavedChanges = remember(isEditing, titleDraft, docDraft, savedTitleBaseline, savedDocBaseline) {
        isEditing && (titleDraft != savedTitleBaseline || docDraft != savedDocBaseline)
    }

    val listState = rememberLazyListState()
    val previewScrollState = rememberScrollState()
    val previewBlockOffsetsPx = remember(note.id) { HashMap<Int, Int>() }
    val outlineItems = remember(docDraft.blocks) {
        NoteOutlineManager.extractOutline(docDraft.blocks)
    }

    var clickedHeadingOverride by remember(note.id) { mutableStateOf<String?>(null) }
    var isProgrammaticScroll by remember(note.id) { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress, previewScrollState.isScrollInProgress, isProgrammaticScroll) {
        if ((listState.isScrollInProgress || previewScrollState.isScrollInProgress) && !isProgrammaticScroll) {
            clickedHeadingOverride = null
        }
    }

    val scrollActiveHeadingId by remember(docDraft.blocks, isPreviewMode) {
        derivedStateOf {
            if (isPreviewMode) {
                val scrollY = previewScrollState.value
                val sortedOffsets = previewBlockOffsetsPx.entries.sortedBy { it.key }
                val firstIdx = sortedOffsets.lastOrNull { it.value <= scrollY + 24 }?.key ?: 0
                val visibleIndices = sortedOffsets
                    .filter { it.value >= scrollY - 40 }
                    .map { it.key }
                NoteOutlineManager.resolveActiveHeadingId(
                    blocks = docDraft.blocks,
                    firstVisibleBlockIndex = firstIdx,
                    visibleBlockIndices = visibleIndices
                )
            } else {
                val visibleIndices = listState.layoutInfo.visibleItemsInfo.map { it.index }
                NoteOutlineManager.resolveActiveHeadingId(
                    blocks = docDraft.blocks,
                    firstVisibleBlockIndex = listState.firstVisibleItemIndex,
                    visibleBlockIndices = visibleIndices
                )
            }
        }
    }

    val activeHeadingId = remember(clickedHeadingOverride, scrollActiveHeadingId, outlineItems) {
        val overrideId = clickedHeadingOverride
        if (overrideId != null && outlineItems.any { it.blockId == overrideId }) {
            overrideId
        } else {
            scrollActiveHeadingId
        }
    }

    suspend fun saveCurrentNote(exitToReadOnly: Boolean): Boolean {
        if (isSaving) return false
        isSaving = true
        return try {
            val normalizedTitle = titleDraft.trim().ifBlank {
                savedTitleBaseline.ifBlank { "Untitled Note" }
            }
            val sanitizedDraft = NoteRichCodec.sanitizeDocument(docDraft)
            val savedEntity = runCatching {
                onSaveNote(note.id, normalizedTitle, sanitizedDraft)
            }.getOrNull()
            if (savedEntity != null) {
                val decodedSaved = NoteRichCodec.decode(savedEntity.contentJson)
                titleDraft = savedEntity.title
                docDraft = decodedSaved
                savedTitleBaseline = savedEntity.title
                savedDocBaseline = decodedSaved
                lastSyncedTitle = savedEntity.title
                lastSyncedJson = savedEntity.contentJson
                if (exitToReadOnly) {
                    isEditing = false
                }
                true
            } else {
                false
            }
        } finally {
            isSaving = false
        }
    }

    fun discardUnsavedAndExit() {
        titleDraft = savedTitleBaseline
        docDraft = savedDocBaseline
        isEditing = false
        showUnsavedChangesDialog = false
        onBackToList()
    }

    fun handleAttemptBack() {
        if (isFullDocumentSelected) {
            isFullDocumentSelected = false
            return
        }
        if (hasUnsavedChanges) {
            showUnsavedChangesDialog = true
        } else {
            isEditing = false
            onBackToList()
        }
    }

    BackHandler {
        handleAttemptBack()
    }

    fun insertBlocksAfterActive(newBlocks: List<NoteBlock>) {
        if (newBlocks.isEmpty() || !isEditing) return
        val existingIds = docDraft.blocks.mapTo(HashSet()) { it.id }
        val uniqueNewBlocks = newBlocks.map { b ->
            if (b.id.isNotBlank() && existingIds.add(b.id)) b
            else b.copy(id = UUID.randomUUID().toString()).also { existingIds.add(it.id) }
        }
        val idx = docDraft.blocks.indexOfFirst { it.id == activeBlockId }
        val updated = if (idx >= 0) {
            docDraft.blocks.toMutableList().apply { addAll(idx + 1, uniqueNewBlocks) }
        } else {
            docDraft.blocks + uniqueNewBlocks
        }
        docDraft = NoteRichCodec.sanitizeDocument(docDraft.copy(blocks = updated))
        activeBlockId = uniqueNewBlocks.last().id
    }

    fun moveBlock(blockId: String, delta: Int) {
        if (!isEditing) return
        val blocks = docDraft.blocks
        val idx = blocks.indexOfFirst { it.id == blockId }
        val target = idx + delta
        if (idx >= 0 && target in blocks.indices) {
            val mutable = blocks.toMutableList()
            val item = mutable.removeAt(idx)
            mutable.add(target, item)
            docDraft = docDraft.copy(blocks = mutable)
        }
    }

    fun removeBlock(blockId: String) {
        if (!isEditing || docDraft.blocks.size <= 1) return
        val idx = docDraft.blocks.indexOfFirst { it.id == blockId }
        val remaining = docDraft.blocks.filterNot { it.id == blockId }
        if (remaining.isEmpty()) return
        docDraft = docDraft.copy(blocks = remaining)
        if (activeBlockId == blockId) {
            activeBlockId = remaining.getOrNull((idx - 1).coerceAtLeast(0))?.id ?: remaining.firstOrNull()?.id
        }
    }

    fun copyTableToClipboard(rows: List<List<String>>, columnWidthsDp: List<Float>) {
        val tsv = NoteOutlineManager.serializeTableToClipboard(rows)
        if (tsv.isEmpty()) return
        NoteTableClipboardCache.lastTsv = tsv
        NoteTableClipboardCache.lastColumnWidthsDp = columnWidthsDp.map {
            if (it.isFinite() && it > 0f) it.coerceIn(68f, 360f) else 132f
        }
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            clipboard.setPrimaryClip(ClipData.newPlainText("RUSH Table", tsv))
        }
    }

    fun copyEntireDocumentToClipboard(): Boolean {
        val plainText = NoteOutlineManager.serializeDocumentToClipboard(titleDraft, docDraft)
        val html = NoteOutlineManager.serializeDocumentToHtml(titleDraft, docDraft)
        if (plainText.isBlank() && docDraft.blocks.isEmpty()) return false
        NoteDocumentClipboardCache.lastPlainText = plainText
        NoteDocumentClipboardCache.lastBlocks = docDraft.blocks.map { it.copy() }
        val copied = runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            clipboard.setPrimaryClip(ClipData.newHtmlText("RUSH Note", plainText, html))
            true
        }.getOrDefault(false)
        if (copied) {
            fullDocCopiedFeedback = true
        }
        return copied
    }

    fun cutEntireDocument() {
        if (!isEditing) return
        copyEntireDocumentToClipboard()
        val blankParagraph = NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")
        docDraft = docDraft.copy(blocks = listOf(blankParagraph))
        activeBlockId = blankParagraph.id
        textSelections = emptyMap()
        isFullDocumentSelected = false
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null && isEditing) {
            scope.launch {
                val block = onAddImageFromUri(uri)
                if (block != null) {
                    insertBlocksAfterActive(listOf(block))
                }
            }
        }
    }

    val activeBlockIndex = docDraft.blocks.indexOfFirst { it.id == activeBlockId }
    val activeBlock = docDraft.blocks.getOrNull(activeBlockIndex)

    fun applyStyleToActiveSelection(targetType: NoteBlockType, headingLevel: Int = 1) {
        if (!isEditing) return
        val targetBlock = activeBlock?.takeIf { isEditableTextBlock(it.type) }
            ?: docDraft.blocks.lastOrNull { isEditableTextBlock(it.type) }
        if (targetBlock == null) {
            val fresh = NoteBlock(
                type = targetType,
                headingLevel = if (targetType == NoteBlockType.HEADING) headingLevel else 1,
                text = ""
            )
            docDraft = docDraft.copy(blocks = docDraft.blocks + fresh)
            activeBlockId = fresh.id
            return
        }
        val sel = textSelections[targetBlock.id] ?: TextRange(targetBlock.text.length)
        val result = NoteOutlineManager.applyBlockStyleToSelection(
            blocks = docDraft.blocks,
            targetBlockId = targetBlock.id,
            selectionStart = sel.start,
            selectionEnd = sel.end,
            targetType = targetType,
            headingLevel = headingLevel
        )
        docDraft = NoteRichCodec.sanitizeDocument(docDraft.copy(blocks = result.blocks))
        activeBlockId = result.focusedBlockId
        textSelections = textSelections + (
            result.focusedBlockId to TextRange(result.selectionStart, result.selectionEnd)
        )
        selectionSyncVersion++
    }

    fun updateActiveTextBlock(transform: (NoteBlock) -> NoteBlock) {
        if (!isEditing) return
        val targetId = activeBlockId ?: docDraft.blocks.lastOrNull { isEditableTextBlock(it.type) }?.id
        if (targetId == null) {
            val fresh = transform(NoteBlock(type = NoteBlockType.PARAGRAPH, text = ""))
            docDraft = docDraft.copy(blocks = docDraft.blocks + fresh)
            activeBlockId = fresh.id
            selectionSyncVersion++
            return
        }
        docDraft = docDraft.copy(
            blocks = docDraft.blocks.map { block ->
                if (block.id == targetId && isEditableTextBlock(block.type)) transform(block) else block
            }
        )
        selectionSyncVersion++
    }

    fun handlePasteFromClipboard() {
        if (!isEditing) return
        val clipboard = runCatching {
            context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        }.getOrNull() ?: return
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return
        if (clip.itemCount == 0) return
        val item = runCatching { clip.getItemAt(0) }.getOrNull() ?: return
        val clipUri = item.uri
        if (clipUri != null) {
            val mime = runCatching { context.contentResolver.getType(clipUri).orEmpty() }.getOrDefault("")
            if (mime.startsWith("image/", ignoreCase = true)) {
                scope.launch {
                    val decoded = withContext(Dispatchers.IO) {
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                val src = ImageDecoder.createSource(context.contentResolver, clipUri)
                                ImageDecoder.decodeBitmap(src)
                            } else {
                                @Suppress("DEPRECATION")
                                MediaStore.Images.Media.getBitmap(context.contentResolver, clipUri)
                            }
                        }.getOrNull()
                    }
                    val block = if (decoded != null) {
                        try {
                            onPasteBitmapImage(decoded)
                        } finally {
                            runCatching { decoded.recycle() }
                        }
                    } else {
                        onAddImageFromUri(clipUri)
                    }
                    if (block != null) {
                        insertBlocksAfterActive(listOf(block))
                    }
                }
                return
            }
        }
        val pastedText = runCatching { item.coerceToText(context)?.toString().orEmpty() }.getOrDefault("")
        if (pastedText.isEmpty()) return

        // Preserve full-document Select All copy (headings, paragraphs, tables + column widths, images, attachments)
        if (
            NoteDocumentClipboardCache.lastPlainText != null &&
            NoteDocumentClipboardCache.lastPlainText == pastedText &&
            NoteDocumentClipboardCache.lastBlocks.isNotEmpty()
        ) {
            val clonedBlocks = NoteDocumentClipboardCache.lastBlocks.map { block ->
                block.copy(id = UUID.randomUUID().toString())
            }
            if (isFullDocumentSelected) {
                val sanitized = NoteRichCodec.sanitizeDocument(docDraft.copy(blocks = clonedBlocks))
                docDraft = sanitized
                activeBlockId = sanitized.blocks.lastOrNull()?.id
                isFullDocumentSelected = false
            } else {
                insertBlocksAfterActive(clonedBlocks)
            }
            return
        }

        // Preserve structured tables (TSV from RUSH / Google Docs / Sheets or Markdown pipe tables)
        val parsedTableRows = NoteOutlineManager.parseTableFromClipboard(pastedText)
        if (parsedTableRows != null) {
            val normalizedInput = pastedText.replace("\r\n", "\n").replace('\r', '\n').trim('\n')
            val cachedWidths = if (NoteTableClipboardCache.lastTsv == normalizedInput) {
                NoteTableClipboardCache.lastColumnWidthsDp
            } else {
                emptyList()
            }
            val pastedTableBlock = NoteBlock(
                type = NoteBlockType.TABLE,
                tableRows = parsedTableRows,
                tableColumnWidthsDp = cachedWidths
            )
            insertBlocksAfterActive(listOf(pastedTableBlock))
            return
        }

        val targetId = activeBlockId
        val targetBlock = docDraft.blocks.firstOrNull { it.id == targetId && isEditableTextBlock(it.type) }
        val align = targetBlock?.align ?: NoteTextAlign.LEFT
        val parsedBlocks = NoteOutlineManager.parsePastedTextIntoBlocks(pastedText, align)
        val containsStructuredBlocks = parsedBlocks.any { it.type != NoteBlockType.PARAGRAPH } || parsedBlocks.size > 1

        if (isFullDocumentSelected && parsedBlocks.isNotEmpty()) {
            docDraft = docDraft.copy(blocks = parsedBlocks)
            val lastBlock = parsedBlocks.last()
            activeBlockId = lastBlock.id
            if (isEditableTextBlock(lastBlock.type)) {
                textSelections = textSelections + (lastBlock.id to TextRange(lastBlock.text.length))
            }
            isFullDocumentSelected = false
            return
        }

        if (targetBlock != null && containsStructuredBlocks && parsedBlocks.isNotEmpty()) {
            val sel = textSelections[targetBlock.id] ?: TextRange(targetBlock.text.length)
            val start = sel.min.coerceIn(0, targetBlock.text.length)
            val end = sel.max.coerceIn(start, targetBlock.text.length)
            val beforeText = targetBlock.text.substring(0, start).trimEnd()
            val afterText = targetBlock.text.substring(end).trimStart()

            val replacement = buildList {
                if (beforeText.isNotBlank()) {
                    add(targetBlock.copy(text = beforeText))
                }
                addAll(parsedBlocks)
                if (afterText.isNotBlank()) {
                    add(NoteBlock(type = NoteBlockType.PARAGRAPH, text = afterText, align = align))
                }
            }
            val idx = docDraft.blocks.indexOfFirst { it.id == targetBlock.id }
            if (idx >= 0) {
                val mutable = docDraft.blocks.toMutableList()
                mutable.removeAt(idx)
                mutable.addAll(idx, replacement)
                docDraft = NoteRichCodec.sanitizeDocument(docDraft.copy(blocks = mutable))
                val lastInserted = parsedBlocks.last()
                activeBlockId = lastInserted.id
                if (isEditableTextBlock(lastInserted.type)) {
                    textSelections = textSelections + (lastInserted.id to TextRange(lastInserted.text.length))
                }
            }
        } else if (targetBlock != null) {
            val sel = textSelections[targetBlock.id] ?: TextRange(targetBlock.text.length)
            val start = sel.min.coerceIn(0, targetBlock.text.length)
            val end = sel.max.coerceIn(start, targetBlock.text.length)
            val normalizedPaste = NoteOutlineManager.normalizeInlineMarkdown(pastedText)
            val nextText = buildString {
                append(targetBlock.text.substring(0, start))
                append(normalizedPaste)
                append(targetBlock.text.substring(end))
            }
            val inlineHeading = if (targetBlock.type == NoteBlockType.PARAGRAPH) {
                NoteOutlineManager.parseMarkdownHeadingPrefix(nextText)
            } else {
                null
            }
            val inlineList = if (targetBlock.type == NoteBlockType.PARAGRAPH && inlineHeading == null) {
                NoteOutlineManager.parseMarkdownListPrefix(nextText)
            } else {
                null
            }
            if (inlineHeading != null) {
                val cleanedHeading = NoteOutlineManager.normalizeInlineMarkdown(inlineHeading.strippedText.trim())
                docDraft = docDraft.copy(
                    blocks = docDraft.blocks.map {
                        if (it.id == targetBlock.id) {
                            it.copy(
                                type = NoteBlockType.HEADING,
                                headingLevel = inlineHeading.level,
                                text = cleanedHeading
                            )
                        } else {
                            it
                        }
                    }
                )
                textSelections = textSelections + (targetBlock.id to TextRange(cleanedHeading.length))
            } else if (inlineList != null) {
                val cleanedItem = NoteOutlineManager.normalizeInlineMarkdown(inlineList.strippedText.trim())
                docDraft = docDraft.copy(
                    blocks = docDraft.blocks.map {
                        if (it.id == targetBlock.id) {
                            it.copy(type = inlineList.type, text = cleanedItem)
                        } else {
                            it
                        }
                    }
                )
                textSelections = textSelections + (targetBlock.id to TextRange(cleanedItem.length))
            } else {
                docDraft = docDraft.copy(
                    blocks = docDraft.blocks.map { if (it.id == targetBlock.id) it.copy(text = nextText) else it }
                )
                textSelections = textSelections + (targetBlock.id to TextRange(start + normalizedPaste.length))
            }
        } else {
            val toInsert = parsedBlocks.ifEmpty {
                listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = NoteOutlineManager.normalizeInlineMarkdown(pastedText)))
            }
            insertBlocksAfterActive(toInsert)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Clean Top Bar:
        // Left: Back navigation (separate)
        // Center: Document title (clean borderless Docs-style title)
        // Right: Save (only when editing) | Navigation Pane toggle (separate) | Three-dot action menu (Edit & Delete)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(
                onClick = { handleAttemptBack() },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to notes")
            }

            if (isEditing) {
                BasicTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (titleDraft.isEmpty()) {
                                Text(
                                    text = "Untitled Note",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            } else {
                Text(
                    text = titleDraft.ifBlank { "Untitled Note" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )
            }

            if (isEditing) {
                Button(
                    onClick = {
                        scope.launch {
                            saveCurrentNote(exitToReadOnly = true)
                        }
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isSaving) "Saving..." else "Save", maxLines = 1)
                }
            }

            // Navigation Pane toggle — strictly separate from the three-dot action menu
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isNavPaneOpen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                modifier = Modifier.size(38.dp)
            ) {
                IconButton(
                    onClick = { isNavPaneOpen = !isNavPaneOpen },
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        contentDescription = if (isNavPaneOpen) "Close navigation pane" else "Open navigation pane",
                        tint = if (isNavPaneOpen) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Upper-right three-dot action menu containing Edit and Delete (no navigation controls inside)
            Box {
                IconButton(
                    onClick = { showOverflowMenu = true },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Note actions",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    if (!isEditing) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                showOverflowMenu = false
                                isEditing = true
                            }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text(if (isSaving) "Saving..." else "Save & Finish Editing") },
                            enabled = !isSaving,
                            leadingIcon = {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                showOverflowMenu = false
                                scope.launch {
                                    saveCurrentNote(exitToReadOnly = true)
                                }
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Select All") },
                        leadingIcon = {
                            Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            showOverflowMenu = false
                            isFullDocumentSelected = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Copy Entire Note") },
                        leadingIcon = {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            showOverflowMenu = false
                            copyEntireDocumentToClipboard()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            showDeleteConfirm = true
                        }
                    )
                }
            }
        }

        // Subtle document status bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
        ) {
            Text(
                text = when {
                    isSaving -> "Saving..."
                    hasUnsavedChanges -> "Editing • Unsaved changes"
                    isEditing -> "Editing"
                    else -> "Read-only"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (hasUnsavedChanges) FontWeight.SemiBold else FontWeight.Normal,
                color = if (hasUnsavedChanges) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            val outlineSummary = if (outlineItems.isNotEmpty()) {
                "${outlineItems.size} heading(s)"
            } else {
                "${docDraft.blocks.size} section(s)"
            }
            Text(
                text = outlineSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isEditing) {
            RichNoteFormattingToolbar(
                activeBlock = activeBlock,
                onSetHeading = { level ->
                    applyStyleToActiveSelection(NoteBlockType.HEADING, headingLevel = level)
                },
                onSetParagraph = {
                    applyStyleToActiveSelection(NoteBlockType.PARAGRAPH)
                },
                onSetListType = { listType ->
                    applyStyleToActiveSelection(listType)
                },
                onSetAlignment = { align ->
                    val targetId = activeBlockId
                    if (targetId != null) {
                        docDraft = docDraft.copy(
                            blocks = docDraft.blocks.map { block ->
                                if (block.id == targetId && (isEditableTextBlock(block.type) || block.type == NoteBlockType.IMAGE)) {
                                    block.copy(align = align)
                                } else {
                                    block
                                }
                            }
                        )
                    }
                },
                onWrapInlineStyle = { marker ->
                    updateActiveTextBlock { block ->
                        val sel = textSelections[block.id] ?: TextRange(block.text.length)
                        val toggled = NoteOutlineManager.toggleInlineStyle(
                            text = block.text,
                            selectionStart = sel.start,
                            selectionEnd = sel.end,
                            marker = marker
                        )
                        textSelections = textSelections + (
                            block.id to TextRange(toggled.selectionStart, toggled.selectionEnd)
                        )
                        block.copy(text = toggled.text)
                    }
                },
                onAddTable = { showTableSizeDialog = true },
                onPickImage = { imagePicker.launch("image/*") },
                onPasteFromClipboard = { handlePasteFromClipboard() },
                onToggleBlockquote = { applyStyleToActiveSelection(NoteBlockType.BLOCKQUOTE) },
                onToggleCodeBlock = { applyStyleToActiveSelection(NoteBlockType.CODE_BLOCK) },
                onInsertDivider = {
                    insertBlocksAfterActive(
                        listOf(
                            NoteBlock(type = NoteBlockType.DIVIDER),
                            NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")
                        )
                    )
                },
                onSelectAllDocument = { isFullDocumentSelected = true },
                canMoveActiveUp = activeBlockIndex > 0,
                canMoveActiveDown = activeBlockIndex in 0 until docDraft.blocks.lastIndex,
                canRemoveActive = activeBlock != null && docDraft.blocks.size > 1,
                onMoveActiveUp = { activeBlockId?.let { moveBlock(it, -1) } },
                onMoveActiveDown = { activeBlockId?.let { moveBlock(it, 1) } },
                onRemoveActive = { activeBlockId?.let { removeBlock(it) } }
            )
        }

        // Full-document selection action bar shown whenever Select All covers the whole note
        if (isFullDocumentSelected) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SelectAll,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "All selected (${docDraft.blocks.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { copyEntireDocumentToClipboard() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = if (fullDocCopiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy entire note",
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (fullDocCopiedFeedback) "Copied" else "Copy All",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    if (isEditing) {
                        TextButton(
                            onClick = { cutEntireDocument() },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCut, contentDescription = "Cut entire note", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cut", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    IconButton(
                        onClick = { isFullDocumentSelected = false },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear selection",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        val numberedOrdinals = remember(docDraft.blocks) {
            buildMap {
                var counter = 0
                docDraft.blocks.forEach { block ->
                    if (block.type == NoteBlockType.NUMBERED_LIST) {
                        counter += 1
                        put(block.id, counter)
                    } else {
                        counter = 0
                    }
                }
            }
        }

        val noteAppearsEmpty = remember(docDraft.blocks) {
            docDraft.blocks.all { block ->
                isEditableTextBlock(block.type) && block.text.isBlank()
            }
        }

        // Keep cached preview block offsets trimmed to current block count
        LaunchedEffect(docDraft.blocks.size) {
            val maxIdx = docDraft.blocks.lastIndex
            val staleKeys = previewBlockOffsetsPx.keys.filter { it > maxIdx }
            staleKeys.forEach { previewBlockOffsetsPx.remove(it) }
        }

        // Continuous Docs-like document canvas wrapped with document-wide Select All text toolbar
        val baseTextToolbar = LocalTextToolbar.current
        val latestOnSelectAll by rememberUpdatedState(newValue = { isFullDocumentSelected = true })
        val documentTextToolbar = remember(note.id, baseTextToolbar) {
            DocumentSelectAllTextToolbar(
                delegate = baseTextToolbar,
                onSelectAllDocument = { latestOnSelectAll() }
            )
        }
        val docSelectionTint = if (isFullDocumentSelected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            Color.Transparent
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalTextToolbar provides documentTextToolbar) {
                if (isPreviewMode) {
                    // Group consecutive text blocks into SelectionContainer while keeping TABLE
                    // (horizontalScroll) and IMAGE (BoxWithConstraints/SubcomposeLayout) outside
                    // SelectionContainer to prevent Compose 1.7.0 selection/layout crashes.
                    val previewSegments = remember(docDraft.blocks) {
                        buildPreviewSegments(docDraft.blocks)
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(previewScrollState)
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        previewSegments.forEach { segment ->
                            when (segment) {
                                is PreviewSegment.TextGroup -> {
                                    val groupTopY = remember(segment) { IntArray(1) }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onGloballyPositioned { coords ->
                                                if (coords.isAttached) {
                                                    groupTopY[0] = coords.positionInParent().y.toInt()
                                                }
                                            }
                                    ) {
                                        SelectionContainer(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                segment.entries.forEach { (index, block) ->
                                                    val itemNumber = numberedOrdinals[block.id] ?: 1
                                                    val textStyle = when (block.type) {
                                                        NoteBlockType.HEADING -> when (block.headingLevel) {
                                                            1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                                                            2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                                            else -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                                        }
                                                        NoteBlockType.BLOCKQUOTE -> MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic)
                                                        NoteBlockType.CODE_BLOCK -> MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                                                        else -> MaterialTheme.typography.bodyLarge
                                                    }
                                                    val prefix = when (block.type) {
                                                        NoteBlockType.BULLET_LIST -> "• "
                                                        NoteBlockType.NUMBERED_LIST -> "$itemNumber. "
                                                        else -> ""
                                                    }
                                                    val topPadding = when {
                                                        block.type == NoteBlockType.HEADING && block.headingLevel == 1 -> if (index == 0) 2.dp else 14.dp
                                                        block.type == NoteBlockType.HEADING && block.headingLevel == 2 -> if (index == 0) 2.dp else 10.dp
                                                        block.type == NoteBlockType.HEADING -> if (index == 0) 2.dp else 8.dp
                                                        block.type == NoteBlockType.BULLET_LIST || block.type == NoteBlockType.NUMBERED_LIST -> 2.dp
                                                        block.type == NoteBlockType.BLOCKQUOTE || block.type == NoteBlockType.CODE_BLOCK -> 6.dp
                                                        else -> 3.dp
                                                    }
                                                    val bottomPadding = when (block.type) {
                                                        NoteBlockType.HEADING -> 4.dp
                                                        NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST -> 2.dp
                                                        NoteBlockType.BLOCKQUOTE, NoteBlockType.CODE_BLOCK -> 6.dp
                                                        else -> 4.dp
                                                    }
                                                    val listIndent = if (block.type == NoteBlockType.BULLET_LIST || block.type == NoteBlockType.NUMBERED_LIST) {
                                                        10.dp
                                                    } else {
                                                        0.dp
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .onGloballyPositioned { coords ->
                                                                if (coords.isAttached) {
                                                                    previewBlockOffsetsPx[index] = groupTopY[0] + coords.positionInParent().y.toInt()
                                                                }
                                                            }
                                                    ) {
                                                        when (block.type) {
                                                            NoteBlockType.BLOCKQUOTE -> {
                                                                Row(
                                                                    verticalAlignment = Alignment.Top,
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .padding(top = topPadding, bottom = bottomPadding)
                                                                        .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                                                                        .background(
                                                                            if (isFullDocumentSelected) docSelectionTint
                                                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
                                                                        )
                                                                        .height(IntrinsicSize.Min)
                                                                ) {
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .width(3.5.dp)
                                                                            .fillMaxHeight()
                                                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.78f))
                                                                    )
                                                                    FormattedNoteText(
                                                                        text = block.text,
                                                                        style = textStyle,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                        textAlign = block.align,
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                                                    )
                                                                }
                                                            }
                                                            NoteBlockType.CODE_BLOCK -> {
                                                                Surface(
                                                                    shape = RoundedCornerShape(10.dp),
                                                                    color = if (isFullDocumentSelected) docSelectionTint
                                                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.56f),
                                                                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .padding(top = topPadding, bottom = bottomPadding)
                                                                ) {
                                                                    Text(
                                                                        text = block.text,
                                                                        style = textStyle,
                                                                        color = MaterialTheme.colorScheme.onSurface,
                                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                                                    )
                                                                }
                                                            }
                                                            else -> {
                                                                Row(
                                                                    verticalAlignment = Alignment.Top,
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .clip(RoundedCornerShape(4.dp))
                                                                        .background(docSelectionTint)
                                                                        .padding(start = listIndent, top = topPadding, bottom = bottomPadding)
                                                                ) {
                                                                    if (prefix.isNotEmpty()) {
                                                                        Text(
                                                                            text = prefix,
                                                                            style = textStyle,
                                                                            fontWeight = FontWeight.Bold,
                                                                            color = MaterialTheme.colorScheme.primary
                                                                        )
                                                                    }
                                                                    FormattedNoteText(
                                                                        text = block.text,
                                                                        style = textStyle,
                                                                        color = MaterialTheme.colorScheme.onBackground,
                                                                        textAlign = block.align,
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
                                }

                                is PreviewSegment.SingleBlock -> {
                                    val index = segment.index
                                    val block = segment.block
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onGloballyPositioned { coords ->
                                                if (coords.isAttached) {
                                                    previewBlockOffsetsPx[index] = coords.positionInParent().y.toInt()
                                                }
                                            }
                                    ) {
                                        when (block.type) {
                                            NoteBlockType.TABLE -> {
                                                NoteTableBlockCard(
                                                    block = block,
                                                    onRowsChange = {},
                                                    onRemoveBlock = {},
                                                    isPreviewMode = true,
                                                    isActive = false,
                                                    isDocumentSelected = isFullDocumentSelected,
                                                    onCopyTable = { rows, widths -> copyTableToClipboard(rows, widths) }
                                                )
                                            }

                                            NoteBlockType.IMAGE -> {
                                                val file = block.attachmentFileName
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?.let { runCatching { noteFileProvider(it) }.getOrNull() }
                                                NoteImageBlockCard(
                                                    block = block,
                                                    imageFile = file,
                                                    onCaptionChange = {},
                                                    onRemoveBlock = {},
                                                    isPreviewMode = true,
                                                    isSelected = false,
                                                    isDocumentSelected = isFullDocumentSelected
                                                )
                                            }

                                            NoteBlockType.DIVIDER -> {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(docSelectionTint)
                                                        .padding(vertical = 10.dp)
                                                ) {
                                                    HorizontalDivider(
                                                        thickness = 1.dp,
                                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                                                    )
                                                }
                                            }

                                            else -> Unit
                                        }
                                    }
                                }
                            }
                        }

                        if (noteAppearsEmpty) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 32.dp)
                            ) {
                                Text(
                                    text = "This note is currently empty.",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Notes open in read-only mode to prevent accidental changes. Open the menu (⋮) in the upper-right and tap Edit to start writing.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(
                            items = docDraft.blocks,
                            key = { idx, block -> block.id.ifBlank { "note_block_$idx" } }
                        ) { index, block ->
                            val itemNumber = numberedOrdinals[block.id] ?: 1

                            when (block.type) {
                                NoteBlockType.HEADING,
                                NoteBlockType.PARAGRAPH,
                                NoteBlockType.BULLET_LIST,
                                NoteBlockType.NUMBERED_LIST,
                                NoteBlockType.BLOCKQUOTE,
                                NoteBlockType.CODE_BLOCK -> {
                                    val isCodeBlock = block.type == NoteBlockType.CODE_BLOCK
                                    val isBlockquote = block.type == NoteBlockType.BLOCKQUOTE
                                    val textStyle = when (block.type) {
                                        NoteBlockType.HEADING -> when (block.headingLevel) {
                                            1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                                            2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                            else -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                        }
                                        NoteBlockType.BLOCKQUOTE -> MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic)
                                        NoteBlockType.CODE_BLOCK -> MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                                        else -> MaterialTheme.typography.bodyLarge
                                    }
                                    val resolvedAlign = when (block.align) {
                                        NoteTextAlign.LEFT -> TextAlign.Start
                                        NoteTextAlign.CENTER -> TextAlign.Center
                                        NoteTextAlign.RIGHT -> TextAlign.End
                                    }
                                    val prefix = when (block.type) {
                                        NoteBlockType.BULLET_LIST -> "• "
                                        NoteBlockType.NUMBERED_LIST -> "$itemNumber. "
                                        else -> ""
                                    }
                                    val topPadding = when {
                                        block.type == NoteBlockType.HEADING && block.headingLevel == 1 -> if (index == 0) 2.dp else 14.dp
                                        block.type == NoteBlockType.HEADING && block.headingLevel == 2 -> if (index == 0) 2.dp else 10.dp
                                        block.type == NoteBlockType.HEADING -> if (index == 0) 2.dp else 8.dp
                                        block.type == NoteBlockType.BULLET_LIST || block.type == NoteBlockType.NUMBERED_LIST -> 2.dp
                                        isBlockquote || isCodeBlock -> 6.dp
                                        else -> 3.dp
                                    }
                                    val bottomPadding = when {
                                        block.type == NoteBlockType.HEADING -> 4.dp
                                        block.type == NoteBlockType.BULLET_LIST || block.type == NoteBlockType.NUMBERED_LIST -> 2.dp
                                        isBlockquote || isCodeBlock -> 6.dp
                                        else -> 4.dp
                                    }
                                    val listIndent = if (block.type == NoteBlockType.BULLET_LIST || block.type == NoteBlockType.NUMBERED_LIST) {
                                        10.dp
                                    } else {
                                        0.dp
                                    }

                                    val isActiveText = activeBlockId == block.id
                                    var fieldValue by remember(block.id) {
                                        val initialSel = textSelections[block.id]?.let { sel ->
                                            TextRange(
                                                sel.start.coerceIn(0, block.text.length),
                                                sel.end.coerceIn(0, block.text.length)
                                            )
                                        } ?: TextRange(block.text.length)
                                        mutableStateOf(
                                            TextFieldValue(
                                                text = block.text,
                                                selection = initialSel
                                            )
                                        )
                                    }
                                    LaunchedEffect(block.text, selectionSyncVersion) {
                                        val desiredSel = textSelections[block.id]
                                        if (fieldValue.text != block.text) {
                                            val safeSel = desiredSel?.let {
                                                TextRange(
                                                    it.start.coerceIn(0, block.text.length),
                                                    it.end.coerceIn(0, block.text.length)
                                                )
                                            } ?: TextRange(block.text.length)
                                            fieldValue = TextFieldValue(text = block.text, selection = safeSel)
                                        } else if (desiredSel != null && selectionSyncVersion > 0 && fieldValue.selection != desiredSel) {
                                            val safeSel = TextRange(
                                                desiredSel.start.coerceIn(0, block.text.length),
                                                desiredSel.end.coerceIn(0, block.text.length)
                                            )
                                            fieldValue = fieldValue.copy(selection = safeSel)
                                        }
                                    }

                                    // Seamless borderless Docs-style text block (with subtle styling for blockquotes & code blocks)
                                    val blockSurfaceBg = when {
                                        isFullDocumentSelected -> docSelectionTint
                                        isCodeBlock -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.56f)
                                        isBlockquote -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
                                        else -> Color.Transparent
                                    }
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = topPadding, bottom = bottomPadding)
                                            .clip(RoundedCornerShape(if (isCodeBlock) 10.dp else 4.dp))
                                            .background(blockSurfaceBg)
                                            .then(if (isBlockquote || isCodeBlock) Modifier.height(IntrinsicSize.Min) else Modifier)
                                    ) {
                                        // Subtle indicator bar (primary vertical bar for blockquotes or active block marker)
                                        Box(
                                            modifier = Modifier
                                                .width(if (isBlockquote) 3.5.dp else 2.5.dp)
                                                .then(
                                                    if (isBlockquote || isCodeBlock) Modifier.fillMaxHeight()
                                                    else Modifier.height(if (block.type == NoteBlockType.HEADING) 22.dp else 18.dp).padding(top = 2.dp)
                                                )
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(
                                                    when {
                                                        isBlockquote -> MaterialTheme.colorScheme.primary.copy(alpha = if (isActiveText) 0.95f else 0.72f)
                                                        isActiveText -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                                        else -> Color.Transparent
                                                    }
                                                )
                                        )
                                        Spacer(Modifier.width((if (isCodeBlock || isBlockquote) 10.dp else 6.dp) + listIndent))
                                        if (prefix.isNotEmpty()) {
                                            Text(
                                                text = prefix,
                                                style = textStyle,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(end = 2.dp)
                                            )
                                        }
                                        val editorCodeBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                                        val editorLinkColor = MaterialTheme.colorScheme.primary
                                        val editorVisualTransformation: VisualTransformation = remember(isCodeBlock, editorCodeBg, editorLinkColor) {
                                            if (isCodeBlock) {
                                                VisualTransformation.None
                                            } else {
                                                RichNoteVisualTransformation(
                                                    codeBackground = editorCodeBg,
                                                    linkColor = editorLinkColor
                                                )
                                            }
                                        }
                                        BasicTextField(
                                            value = fieldValue,
                                            onValueChange = { nextVal ->
                                                if (isFullDocumentSelected) isFullDocumentSelected = false

                                                // Inside CODE_BLOCK, preserve literal code/Markdown characters verbatim.
                                                if (isCodeBlock) {
                                                    fieldValue = nextVal
                                                    textSelections = textSelections + (block.id to nextVal.selection)
                                                    docDraft = docDraft.copy(
                                                        blocks = docDraft.blocks.map {
                                                            if (it.id == block.id) it.copy(text = nextVal.text) else it
                                                        }
                                                    )
                                                    return@BasicTextField
                                                }

                                                // Marker-safe Backspace: deleting at hidden bold/italic/underline/code boundaries
                                                // removes the visible character cleanly without exposing raw Markdown symbols
                                                if (nextVal.text.length == block.text.length - 1) {
                                                    val safeEdit = NoteOutlineManager.sanitizeMarkerBoundaryBackspace(
                                                        oldText = block.text,
                                                        newText = nextVal.text,
                                                        newCursorOffset = nextVal.selection.start
                                                    )
                                                    if (safeEdit != null) {
                                                        val safeVal = TextFieldValue(
                                                            text = safeEdit.text,
                                                            selection = TextRange(safeEdit.cursorOffset)
                                                        )
                                                        fieldValue = safeVal
                                                        textSelections = textSelections + (block.id to safeVal.selection)
                                                        docDraft = docDraft.copy(
                                                            blocks = docDraft.blocks.map {
                                                                if (it.id == block.id) it.copy(text = safeEdit.text) else it
                                                            }
                                                        )
                                                        return@BasicTextField
                                                    }
                                                }

                                                // Automatic Markdown & Table detection on system/keyboard paste
                                                val pasteSlice = extractInsertedPasteSlice(block.text, nextVal.text)
                                                if (pasteSlice != null && pasteSlice.inserted.length >= 2) {
                                                    val insertedText = pasteSlice.inserted
                                                    val beforeText = pasteSlice.before.trimEnd()
                                                    val afterText = pasteSlice.after.trimStart()

                                                    // 1. Pasted TSV or Markdown pipe table
                                                    val parsedTable = NoteOutlineManager.parseTableFromClipboard(insertedText)
                                                    if (parsedTable != null) {
                                                        val currentIdx = docDraft.blocks.indexOfFirst { it.id == block.id }
                                                        if (currentIdx >= 0) {
                                                            val newTable = NoteBlock(
                                                                type = NoteBlockType.TABLE,
                                                                tableRows = parsedTable
                                                            )
                                                            val replacement = buildList {
                                                                if (beforeText.isNotBlank()) add(block.copy(text = beforeText))
                                                                add(newTable)
                                                                if (afterText.isNotBlank()) {
                                                                    add(NoteBlock(type = NoteBlockType.PARAGRAPH, text = afterText, align = block.align))
                                                                }
                                                            }
                                                            val mutable = docDraft.blocks.toMutableList()
                                                            mutable.removeAt(currentIdx)
                                                            mutable.addAll(currentIdx, replacement)
                                                            docDraft = NoteRichCodec.sanitizeDocument(docDraft.copy(blocks = mutable))
                                                            activeBlockId = newTable.id
                                                            return@BasicTextField
                                                        }
                                                    }

                                                    // 2. Pasted Markdown or multi-paragraph text
                                                    if (insertedText.contains('\n') || NoteOutlineManager.containsMarkdownSyntax(insertedText)) {
                                                        val pastedBlocks = NoteOutlineManager.parsePastedTextIntoBlocks(
                                                            pastedText = insertedText,
                                                            align = block.align
                                                        )
                                                        val isStructuredPaste = pastedBlocks.size > 1 ||
                                                            pastedBlocks.any { it.type != NoteBlockType.PARAGRAPH }

                                                        if (isStructuredPaste && pastedBlocks.isNotEmpty()) {
                                                            val currentIdx = docDraft.blocks.indexOfFirst { it.id == block.id }
                                                            if (currentIdx >= 0) {
                                                                if (beforeText.isBlank() && afterText.isBlank() && pastedBlocks.size == 1 && isEditableTextBlock(pastedBlocks[0].type)) {
                                                                    val converted = pastedBlocks[0]
                                                                    val convertedVal = TextFieldValue(
                                                                        text = converted.text,
                                                                        selection = TextRange(converted.text.length)
                                                                    )
                                                                    fieldValue = convertedVal
                                                                    textSelections = textSelections + (block.id to convertedVal.selection)
                                                                    docDraft = docDraft.copy(
                                                                        blocks = docDraft.blocks.map {
                                                                            if (it.id == block.id) {
                                                                                it.copy(
                                                                                    type = converted.type,
                                                                                    headingLevel = converted.headingLevel,
                                                                                    text = converted.text
                                                                                )
                                                                            } else {
                                                                                it
                                                                            }
                                                                        }
                                                                    )
                                                                    return@BasicTextField
                                                                }
                                                                val replacement = buildList {
                                                                    if (beforeText.isNotBlank()) add(block.copy(text = beforeText))
                                                                    addAll(pastedBlocks)
                                                                    if (afterText.isNotBlank()) {
                                                                        add(NoteBlock(type = NoteBlockType.PARAGRAPH, text = afterText, align = block.align))
                                                                    }
                                                                }
                                                                val mutable = docDraft.blocks.toMutableList()
                                                                mutable.removeAt(currentIdx)
                                                                mutable.addAll(currentIdx, replacement)
                                                                docDraft = NoteRichCodec.sanitizeDocument(docDraft.copy(blocks = mutable))
                                                                val lastInserted = pastedBlocks.last()
                                                                activeBlockId = lastInserted.id
                                                                if (isEditableTextBlock(lastInserted.type)) {
                                                                    textSelections = textSelections + (lastInserted.id to TextRange(lastInserted.text.length))
                                                                }
                                                                return@BasicTextField
                                                            }
                                                        } else {
                                                            val normalizedInline = NoteOutlineManager.normalizeInlineMarkdown(insertedText)
                                                            if (normalizedInline != insertedText) {
                                                                val cleanedFull = pasteSlice.before + normalizedInline + pasteSlice.after
                                                                val nextCursor = (pasteSlice.before.length + normalizedInline.length)
                                                                    .coerceIn(0, cleanedFull.length)
                                                                val cleanedVal = TextFieldValue(
                                                                    text = cleanedFull,
                                                                    selection = TextRange(nextCursor)
                                                                )
                                                                fieldValue = cleanedVal
                                                                textSelections = textSelections + (block.id to cleanedVal.selection)
                                                                docDraft = docDraft.copy(
                                                                    blocks = docDraft.blocks.map {
                                                                        if (it.id == block.id) it.copy(text = cleanedFull) else it
                                                                    }
                                                                )
                                                                return@BasicTextField
                                                            }
                                                        }
                                                    }
                                                }

                                                // Pressing Enter in a Heading seamlessly creates a Paragraph below
                                                if (block.type == NoteBlockType.HEADING &&
                                                    !block.text.contains('\n') &&
                                                    nextVal.text.length == block.text.length + 1 &&
                                                    nextVal.text.contains('\n')
                                                ) {
                                                    val newlineIdx = nextVal.text.indexOf('\n')
                                                    val headingPart = nextVal.text.substring(0, newlineIdx)
                                                    val nextParagraphText = nextVal.text.substring(newlineIdx + 1)
                                                    val newParagraph = NoteBlock(
                                                        type = NoteBlockType.PARAGRAPH,
                                                        text = nextParagraphText,
                                                        align = block.align
                                                    )
                                                    val currentIdx = docDraft.blocks.indexOfFirst { it.id == block.id }
                                                    if (currentIdx >= 0) {
                                                        val mutable = docDraft.blocks.toMutableList()
                                                        mutable[currentIdx] = block.copy(text = headingPart)
                                                        mutable.add(currentIdx + 1, newParagraph)
                                                        docDraft = docDraft.copy(blocks = mutable)
                                                        activeBlockId = newParagraph.id
                                                        textSelections = textSelections + (newParagraph.id to TextRange(0))
                                                        return@BasicTextField
                                                    }
                                                }

                                                if (block.type == NoteBlockType.PARAGRAPH) {
                                                    val parsedHeading = NoteOutlineManager.parseMarkdownHeadingPrefix(nextVal.text)
                                                    if (parsedHeading != null) {
                                                        val removedChars = (nextVal.text.length - parsedHeading.strippedText.length)
                                                            .coerceAtLeast(0)
                                                        val selStart = (nextVal.selection.start - removedChars)
                                                            .coerceIn(0, parsedHeading.strippedText.length)
                                                        val selEnd = (nextVal.selection.end - removedChars)
                                                            .coerceIn(0, parsedHeading.strippedText.length)
                                                        val adjustedVal = TextFieldValue(
                                                            text = parsedHeading.strippedText,
                                                            selection = TextRange(selStart, selEnd)
                                                        )
                                                        fieldValue = adjustedVal
                                                        textSelections = textSelections + (block.id to adjustedVal.selection)
                                                        docDraft = docDraft.copy(
                                                            blocks = docDraft.blocks.map {
                                                                if (it.id == block.id) {
                                                                    it.copy(
                                                                        type = NoteBlockType.HEADING,
                                                                        headingLevel = parsedHeading.level,
                                                                        text = parsedHeading.strippedText
                                                                    )
                                                                } else {
                                                                    it
                                                                }
                                                            }
                                                        )
                                                        return@BasicTextField
                                                    }

                                                    val parsedList = NoteOutlineManager.parseMarkdownListPrefix(nextVal.text)
                                                    if (parsedList != null) {
                                                        val removedChars = (nextVal.text.length - parsedList.strippedText.length)
                                                            .coerceAtLeast(0)
                                                        val selStart = (nextVal.selection.start - removedChars)
                                                            .coerceIn(0, parsedList.strippedText.length)
                                                        val selEnd = (nextVal.selection.end - removedChars)
                                                            .coerceIn(0, parsedList.strippedText.length)
                                                        val adjustedVal = TextFieldValue(
                                                            text = parsedList.strippedText,
                                                            selection = TextRange(selStart, selEnd)
                                                        )
                                                        fieldValue = adjustedVal
                                                        textSelections = textSelections + (block.id to adjustedVal.selection)
                                                        docDraft = docDraft.copy(
                                                            blocks = docDraft.blocks.map {
                                                                if (it.id == block.id) {
                                                                    it.copy(
                                                                        type = parsedList.type,
                                                                        text = parsedList.strippedText
                                                                    )
                                                                } else {
                                                                    it
                                                                }
                                                            }
                                                        )
                                                        return@BasicTextField
                                                    }

                                                    val parsedQuote = NoteOutlineManager.parseMarkdownBlockquotePrefix(nextVal.text)
                                                    if (parsedQuote != null) {
                                                        val removedChars = (nextVal.text.length - parsedQuote.length).coerceAtLeast(0)
                                                        val selStart = (nextVal.selection.start - removedChars).coerceIn(0, parsedQuote.length)
                                                        val selEnd = (nextVal.selection.end - removedChars).coerceIn(0, parsedQuote.length)
                                                        val adjustedVal = TextFieldValue(
                                                            text = parsedQuote,
                                                            selection = TextRange(selStart, selEnd)
                                                        )
                                                        fieldValue = adjustedVal
                                                        textSelections = textSelections + (block.id to adjustedVal.selection)
                                                        docDraft = docDraft.copy(
                                                            blocks = docDraft.blocks.map {
                                                                if (it.id == block.id) it.copy(type = NoteBlockType.BLOCKQUOTE, text = parsedQuote) else it
                                                            }
                                                        )
                                                        return@BasicTextField
                                                    }

                                                    if (NoteOutlineManager.isMarkdownCodeFence(nextVal.text)) {
                                                        val clearedVal = TextFieldValue(text = "", selection = TextRange(0))
                                                        fieldValue = clearedVal
                                                        textSelections = textSelections + (block.id to TextRange(0))
                                                        docDraft = docDraft.copy(
                                                            blocks = docDraft.blocks.map {
                                                                if (it.id == block.id) it.copy(type = NoteBlockType.CODE_BLOCK, text = "", align = NoteTextAlign.LEFT) else it
                                                            }
                                                        )
                                                        return@BasicTextField
                                                    }

                                                    if (NoteOutlineManager.isMarkdownHorizontalRule(nextVal.text)) {
                                                        val currentIdx = docDraft.blocks.indexOfFirst { it.id == block.id }
                                                        if (currentIdx >= 0) {
                                                            val dividerBlock = NoteBlock(type = NoteBlockType.DIVIDER)
                                                            val nextParagraph = NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")
                                                            val mutable = docDraft.blocks.toMutableList()
                                                            mutable[currentIdx] = dividerBlock
                                                            mutable.add(currentIdx + 1, nextParagraph)
                                                            docDraft = NoteRichCodec.sanitizeDocument(docDraft.copy(blocks = mutable))
                                                            activeBlockId = nextParagraph.id
                                                            textSelections = textSelections + (nextParagraph.id to TextRange(0))
                                                            return@BasicTextField
                                                        }
                                                    }
                                                }

                                                // Pressing Enter on an empty list item or blockquote converts back to Paragraph
                                                if ((block.type == NoteBlockType.BULLET_LIST ||
                                                        block.type == NoteBlockType.NUMBERED_LIST ||
                                                        block.type == NoteBlockType.BLOCKQUOTE) &&
                                                    block.text.isEmpty() &&
                                                    nextVal.text == "\n"
                                                ) {
                                                    val clearedVal = TextFieldValue(text = "", selection = TextRange(0))
                                                    fieldValue = clearedVal
                                                    textSelections = textSelections + (block.id to TextRange(0))
                                                    docDraft = docDraft.copy(
                                                        blocks = docDraft.blocks.map {
                                                            if (it.id == block.id) it.copy(type = NoteBlockType.PARAGRAPH, text = "") else it
                                                        }
                                                    )
                                                    return@BasicTextField
                                                }

                                                fieldValue = nextVal
                                                textSelections = textSelections + (block.id to nextVal.selection)
                                                docDraft = docDraft.copy(
                                                    blocks = docDraft.blocks.map {
                                                        if (it.id == block.id) it.copy(text = nextVal.text) else it
                                                    }
                                                )
                                            },
                                            visualTransformation = editorVisualTransformation,
                                            textStyle = textStyle.copy(
                                                textAlign = resolvedAlign,
                                                color = if (isBlockquote) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onBackground
                                            ),
                                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 26.dp)
                                                .then(if (isCodeBlock || isBlockquote) Modifier.padding(end = 10.dp, top = 8.dp, bottom = 8.dp) else Modifier)
                                                .onFocusChanged { focusState ->
                                                    if (focusState.isFocused) activeBlockId = block.id
                                                },
                                            decorationBox = { innerTextField ->
                                                Box(modifier = Modifier.fillMaxWidth()) {
                                                    if (fieldValue.text.isEmpty() && (isActiveText || docDraft.blocks.size == 1)) {
                                                        Text(
                                                            text = when (block.type) {
                                                                NoteBlockType.HEADING -> "Heading ${block.headingLevel}"
                                                                NoteBlockType.BULLET_LIST -> "List item"
                                                                NoteBlockType.NUMBERED_LIST -> "Numbered item"
                                                                NoteBlockType.BLOCKQUOTE -> "Quote..."
                                                                NoteBlockType.CODE_BLOCK -> "Code..."
                                                                else -> "Start writing your note..."
                                                            },
                                                            style = textStyle.copy(textAlign = resolvedAlign),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                                            modifier = Modifier.fillMaxWidth()
                                                        )
                                                    }
                                                    innerTextField()
                                                }
                                            }
                                        )
                                    }
                                }

                                NoteBlockType.TABLE -> {
                                    NoteTableBlockCard(
                                        block = block,
                                        onRowsChange = { updatedRows ->
                                            if (isFullDocumentSelected) isFullDocumentSelected = false
                                            docDraft = docDraft.copy(
                                                blocks = docDraft.blocks.map {
                                                    if (it.id == block.id) it.copy(tableRows = updatedRows) else it
                                                }
                                            )
                                        },
                                        onRemoveBlock = { removeBlock(block.id) },
                                        isPreviewMode = false,
                                        isActive = activeBlockId == block.id,
                                        isDocumentSelected = isFullDocumentSelected,
                                        onSelectBlock = {
                                            if (isFullDocumentSelected) isFullDocumentSelected = false
                                            activeBlockId = block.id
                                        },
                                        onColumnWidthsChange = { updatedWidths ->
                                            docDraft = docDraft.copy(
                                                blocks = docDraft.blocks.map {
                                                    if (it.id == block.id) it.copy(tableColumnWidthsDp = updatedWidths) else it
                                                }
                                            )
                                        },
                                        onCopyTable = { rows, widths -> copyTableToClipboard(rows, widths) },
                                        canMoveUp = index > 0,
                                        canMoveDown = index < docDraft.blocks.lastIndex,
                                        onMoveUp = { moveBlock(block.id, -1) },
                                        onMoveDown = { moveBlock(block.id, 1) }
                                    )
                                }

                                NoteBlockType.IMAGE -> {
                                    val file = block.attachmentFileName
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { runCatching { noteFileProvider(it) }.getOrNull() }
                                    NoteImageBlockCard(
                                        block = block,
                                        imageFile = file,
                                        onCaptionChange = { caption ->
                                            if (isFullDocumentSelected) isFullDocumentSelected = false
                                            docDraft = docDraft.copy(
                                                blocks = docDraft.blocks.map {
                                                    if (it.id == block.id) it.copy(text = caption) else it
                                                }
                                            )
                                        },
                                        onRemoveBlock = { removeBlock(block.id) },
                                        isPreviewMode = false,
                                        isSelected = activeBlockId == block.id,
                                        isDocumentSelected = isFullDocumentSelected,
                                        onSelectBlock = {
                                            if (isFullDocumentSelected) isFullDocumentSelected = false
                                            activeBlockId = block.id
                                        },
                                        onWidthFractionChange = { updatedFraction ->
                                            val safeFraction = if (updatedFraction.isFinite() && updatedFraction > 0f) {
                                                updatedFraction.coerceIn(0.28f, 1.0f)
                                            } else {
                                                1.0f
                                            }
                                            docDraft = docDraft.copy(
                                                blocks = docDraft.blocks.map {
                                                    if (it.id == block.id) {
                                                        it.copy(displayWidthFraction = safeFraction)
                                                    } else {
                                                        it
                                                    }
                                                }
                                            )
                                        },
                                        onAlignmentChange = { align ->
                                            docDraft = docDraft.copy(
                                                blocks = docDraft.blocks.map {
                                                    if (it.id == block.id) it.copy(align = align) else it
                                                }
                                            )
                                        },
                                        canMoveUp = index > 0,
                                        canMoveDown = index < docDraft.blocks.lastIndex,
                                        onMoveUp = { moveBlock(block.id, -1) },
                                        onMoveDown = { moveBlock(block.id, 1) }
                                    )
                                }

                                NoteBlockType.DIVIDER -> {
                                    val isSelectedDivider = activeBlockId == block.id
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                when {
                                                    isFullDocumentSelected -> docSelectionTint
                                                    isSelectedDivider -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                                    else -> Color.Transparent
                                                }
                                            )
                                            .clickable {
                                                if (isFullDocumentSelected) isFullDocumentSelected = false
                                                activeBlockId = block.id
                                            }
                                            .padding(vertical = 12.dp, horizontal = 6.dp)
                                    ) {
                                        HorizontalDivider(
                                            thickness = if (isSelectedDivider) 2.dp else 1.dp,
                                            color = if (isSelectedDivider) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                                            }
                                        )
                                    }
                                }

                                NoteBlockType.DOCUMENT -> Unit
                            }
                        }

                        // Natural Docs-like clickable page tail to continue writing without boxed footer buttons
                        item(key = "docs_canvas_tail") {
                            Box(
                                contentAlignment = Alignment.TopStart,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (isFullDocumentSelected) isFullDocumentSelected = false
                                        val last = docDraft.blocks.lastOrNull()
                                        if (last != null && last.type == NoteBlockType.PARAGRAPH && last.text.isEmpty()) {
                                            activeBlockId = last.id
                                        } else {
                                            val nextParagraph = NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")
                                            docDraft = docDraft.copy(blocks = docDraft.blocks + nextParagraph)
                                            activeBlockId = nextParagraph.id
                                        }
                                    }
                                    .padding(top = 12.dp, start = 8.dp)
                            ) {
                                Text(
                                    text = "Tap to add a paragraph...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                )
                            }
                        }
                    }
                }
                }

                // Collapsible Word-style Navigation Pane overlay docked on the right side.
                // Explicitly qualified so Kotlin resolves top-level AnimatedVisibility inside Box.
                androidx.compose.animation.AnimatedVisibility(
                    visible = isNavPaneOpen,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.matchParentSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.22f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                isNavPaneOpen = false
                            }
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = isNavPaneOpen,
                    enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    DeckNotesNavigationPane(
                        outlineItems = outlineItems,
                        activeHeadingId = activeHeadingId,
                        onSelectHeading = { item ->
                            clickedHeadingOverride = item.blockId
                            activeBlockId = item.blockId
                            scope.launch {
                                if (item.blockIndex in docDraft.blocks.indices) {
                                    isProgrammaticScroll = true
                                    try {
                                        if (isPreviewMode) {
                                            val targetY = previewBlockOffsetsPx[item.blockIndex] ?: 0
                                            previewScrollState.animateScrollTo(targetY.coerceAtLeast(0))
                                        } else {
                                            listState.animateScrollToItem(item.blockIndex)
                                        }
                                    } finally {
                                        isProgrammaticScroll = false
                                    }
                                }
                            }
                        },
                        onClose = { isNavPaneOpen = false },
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(min = 220.dp, max = 280.dp)
                            .fillMaxWidth(0.72f)
                    )
                }
            }
        }
    }

    if (showUnsavedChangesDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedChangesDialog = false },
            title = { Text("Unsaved Changes") },
            text = { Text("You have unsaved edits in '${titleDraft.ifBlank { note.title }}'. What would you like to do?") },
            confirmButton = {
                Button(
                    enabled = !isSaving,
                    onClick = {
                        scope.launch {
                            val saved = saveCurrentNote(exitToReadOnly = true)
                            if (saved) {
                                showUnsavedChangesDialog = false
                                onBackToList()
                            }
                        }
                    }
                ) {
                    Text(if (isSaving) "Saving..." else "Save")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { showUnsavedChangesDialog = false }
                    ) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = { discardUnsavedAndExit() }
                    ) {
                        Text("Discard", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        )
    }

    if (showTableSizeDialog) {
        var rowCount by remember { mutableIntStateOf(2) }
        var colCount by remember { mutableIntStateOf(2) }
        AlertDialog(
            onDismissRequest = { showTableSizeDialog = false },
            title = { Text("Insert Table") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Rows", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { if (rowCount > 1) rowCount-- },
                                enabled = rowCount > 1,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("-") }
                            Text("$rowCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = { if (rowCount < 12) rowCount++ },
                                enabled = rowCount < 12,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("+") }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Columns", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { if (colCount > 1) colCount-- },
                                enabled = colCount > 1,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("-") }
                            Text("$colCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = { if (colCount < 8) colCount++ },
                                enabled = colCount < 8,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("+") }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val header = List(colCount) { idx -> "Column ${idx + 1}" }
                        val bodyRows = List((rowCount - 1).coerceAtLeast(0)) { List(colCount) { "" } }
                        insertBlocksAfterActive(
                            listOf(
                                NoteBlock(
                                    type = NoteBlockType.TABLE,
                                    tableRows = listOf(header) + bodyRows
                                )
                            )
                        )
                        showTableSizeDialog = false
                    }
                ) { Text("Add Table") }
            },
            dismissButton = {
                TextButton(onClick = { showTableSizeDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Note?") },
            text = { Text("Permanently remove '${titleDraft.ifBlank { note.title }}' from this deck?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteNote()
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

private fun isEditableTextBlock(type: NoteBlockType): Boolean =
    type == NoteBlockType.HEADING ||
        type == NoteBlockType.PARAGRAPH ||
        type == NoteBlockType.BULLET_LIST ||
        type == NoteBlockType.NUMBERED_LIST ||
        type == NoteBlockType.BLOCKQUOTE ||
        type == NoteBlockType.CODE_BLOCK

private sealed interface PreviewSegment {
    data class TextGroup(val entries: List<Pair<Int, NoteBlock>>) : PreviewSegment
    data class SingleBlock(val index: Int, val block: NoteBlock) : PreviewSegment
}

private fun buildPreviewSegments(blocks: List<NoteBlock>): List<PreviewSegment> {
    val segments = mutableListOf<PreviewSegment>()
    val currentTextRun = mutableListOf<Pair<Int, NoteBlock>>()
    fun flushTextRun() {
        if (currentTextRun.isNotEmpty()) {
            segments.add(PreviewSegment.TextGroup(currentTextRun.toList()))
            currentTextRun.clear()
        }
    }
    blocks.forEachIndexed { index, block ->
        when {
            isEditableTextBlock(block.type) -> currentTextRun.add(index to block)
            block.type == NoteBlockType.DOCUMENT -> Unit
            else -> {
                flushTextRun()
                segments.add(PreviewSegment.SingleBlock(index, block))
            }
        }
    }
    flushTextRun()
    return segments
}

private data class InsertedPasteSlice(
    val before: String,
    val inserted: String,
    val after: String
)

private fun extractInsertedPasteSlice(oldText: String, newText: String): InsertedPasteSlice? {
    if (oldText == newText || newText.isEmpty()) return null
    var prefix = 0
    val minLen = minOf(oldText.length, newText.length)
    while (prefix < minLen && oldText[prefix] == newText[prefix]) {
        prefix++
    }
    var suffix = 0
    while (suffix < (minLen - prefix) &&
        oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
    ) {
        suffix++
    }
    val insertedEnd = newText.length - suffix
    if (insertedEnd <= prefix) return null
    val inserted = newText.substring(prefix, insertedEnd)
    return InsertedPasteSlice(
        before = newText.substring(0, prefix),
        inserted = inserted,
        after = newText.substring(insertedEnd)
    )
}
