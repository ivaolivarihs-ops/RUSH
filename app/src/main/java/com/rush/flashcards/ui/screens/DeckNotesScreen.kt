package com.rush.flashcards.ui.screens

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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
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
import com.rush.flashcards.ui.components.NoteDocumentAttachmentCard
import com.rush.flashcards.ui.components.NoteImageBlockCard
import com.rush.flashcards.ui.components.NoteTableBlockCard
import com.rush.flashcards.ui.components.RichNoteFormattingToolbar
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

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
    onPasteBitmapImage: suspend (android.graphics.Bitmap) -> NoteBlock?,
    onImportDocumentAsNewNote: (Uri, onImported: (DeckNoteEntity) -> Unit) -> Unit,
    onExtractDocumentBlocksForUri: suspend (Uri) -> Pair<String, List<NoteBlock>>?,
    onOpenDocumentExternally: (fileName: String, mimeType: String) -> Unit
) {
    var selectedNoteId by remember { mutableStateOf<String?>(null) }
    var showCreateNoteDialog by remember { mutableStateOf(false) }
    var renamingNoteTarget by remember { mutableStateOf<DeckNoteEntity?>(null) }
    var deletingNoteTarget by remember { mutableStateOf<DeckNoteEntity?>(null) }
    var isImportingDoc by remember { mutableStateOf(false) }

    val selectedNote = remember(notes, selectedNoteId) {
        notes.firstOrNull { it.id == selectedNoteId }
    }

    LaunchedEffect(notes, selectedNoteId) {
        if (selectedNoteId != null && selectedNote == null) {
            selectedNoteId = null
        }
    }

    val listDocImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isImportingDoc = true
            onImportDocumentAsNewNote(uri) { created ->
                isImportingDoc = false
                selectedNoteId = created.id
            }
        }
    }

    if (selectedNote != null) {
        NoteEditorView(
            note = selectedNote,
            noteFileProvider = noteFileProvider,
            onBackToList = { selectedNoteId = null },
            onSaveNote = onSaveNote,
            onDeleteNote = {
                onDeleteNote(selectedNote.id)
                selectedNoteId = null
            },
            onAddImageFromUri = onAddImageFromUri,
            onPasteBitmapImage = onPasteBitmapImage,
            onExtractDocumentBlocksForUri = onExtractDocumentBlocksForUri,
            onOpenDocumentExternally = onOpenDocumentExternally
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
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Note", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                listDocImportLauncher.launch(NOTE_DOCUMENT_MIME_TYPES)
                            },
                            enabled = !isImportingDoc,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isImportingDoc) "Uploading..." else "Upload PDF / DOC", maxLines = 1)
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
                            text = "Create structured offline study notes with headings, lists, tables, pasted images, or import PDF and Word (.doc / .docx) files.",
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
                    itemsIndexed(notes, key = { _, n -> n.id }) { _, note ->
                        val doc = remember(note.contentJson) { NoteRichCodec.decode(note.contentJson) }
                        val imageCount = doc.blocks.count { it.type == NoteBlockType.IMAGE }
                        val fileCount = doc.blocks.count { it.type == NoteBlockType.DOCUMENT }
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
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { renamingNoteTarget = note }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Rename note", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { deletingNoteTarget = note }, modifier = Modifier.size(32.dp)) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = "Delete note",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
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
                                    if (fileCount > 0) add("$fileCount doc")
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
    onPasteBitmapImage: suspend (android.graphics.Bitmap) -> NoteBlock?,
    onExtractDocumentBlocksForUri: suspend (Uri) -> Pair<String, List<NoteBlock>>?,
    onOpenDocumentExternally: (fileName: String, mimeType: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Read-only by default; Edit enables explicit editing, Save returns to read-only.
    var isEditing by remember(note.id) { mutableStateOf(false) }
    val isPreviewMode = !isEditing

    // Navigation Pane is hidden by default on open.
    var isNavPaneOpen by remember(note.id) { mutableStateOf(false) }

    var savedTitleBaseline by remember(note.id) { mutableStateOf(note.title) }
    var savedDocBaseline by remember(note.id) { mutableStateOf(NoteRichCodec.decode(note.contentJson)) }
    var titleDraft by remember(note.id) { mutableStateOf(note.title) }
    var docDraft by remember(note.id) { mutableStateOf(NoteRichCodec.decode(note.contentJson)) }

    // Keep baseline synced with external updates only when not actively editing.
    LaunchedEffect(note.id, note.title, note.contentJson) {
        if (!isEditing) {
            val decoded = NoteRichCodec.decode(note.contentJson)
            titleDraft = note.title
            docDraft = decoded
            savedTitleBaseline = note.title
            savedDocBaseline = decoded
        }
    }

    var activeBlockId by remember(note.id) { mutableStateOf(docDraft.blocks.firstOrNull()?.id) }
    var textSelections by remember(note.id) { mutableStateOf<Map<String, TextRange>>(emptyMap()) }
    var isSaving by remember(note.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(note.id) { mutableStateOf(false) }
    var showUnsavedChangesDialog by remember(note.id) { mutableStateOf(false) }
    var showTableSizeDialog by remember(note.id) { mutableStateOf(false) }

    val hasUnsavedChanges = remember(isEditing, titleDraft, docDraft, savedTitleBaseline, savedDocBaseline) {
        isEditing && (titleDraft != savedTitleBaseline || docDraft != savedDocBaseline)
    }

    val listState = rememberLazyListState()
    val outlineItems = remember(docDraft.blocks) {
        NoteOutlineManager.extractOutline(docDraft.blocks)
    }

    var clickedHeadingOverride by remember(note.id) { mutableStateOf<String?>(null) }
    var isProgrammaticScroll by remember(note.id) { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress, isProgrammaticScroll) {
        if (listState.isScrollInProgress && !isProgrammaticScroll) {
            clickedHeadingOverride = null
        }
    }

    val scrollActiveHeadingId by remember(docDraft.blocks) {
        derivedStateOf {
            val visibleIndices = listState.layoutInfo.visibleItemsInfo.map { it.index }
            NoteOutlineManager.resolveActiveHeadingId(
                blocks = docDraft.blocks,
                firstVisibleBlockIndex = listState.firstVisibleItemIndex,
                visibleBlockIndices = visibleIndices
            )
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
        val normalizedTitle = titleDraft.trim().ifBlank {
            savedTitleBaseline.ifBlank { "Untitled Note" }
        }
        val savedEntity = onSaveNote(note.id, normalizedTitle, docDraft)
        if (savedEntity != null) {
            val decodedSaved = NoteRichCodec.decode(savedEntity.contentJson)
            titleDraft = savedEntity.title
            docDraft = decodedSaved
            savedTitleBaseline = savedEntity.title
            savedDocBaseline = decodedSaved
        } else {
            titleDraft = normalizedTitle
            savedTitleBaseline = normalizedTitle
            savedDocBaseline = docDraft
        }
        isSaving = false
        if (exitToReadOnly) {
            isEditing = false
        }
        return true
    }

    fun discardUnsavedAndExit() {
        titleDraft = savedTitleBaseline
        docDraft = savedDocBaseline
        isEditing = false
        showUnsavedChangesDialog = false
        onBackToList()
    }

    fun handleAttemptBack() {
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
        val idx = docDraft.blocks.indexOfFirst { it.id == activeBlockId }
        val updated = if (idx >= 0) {
            docDraft.blocks.toMutableList().apply { addAll(idx + 1, newBlocks) }
        } else {
            docDraft.blocks + newBlocks
        }
        docDraft = docDraft.copy(blocks = updated)
        activeBlockId = newBlocks.last().id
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

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && isEditing) {
            scope.launch {
                val extracted = onExtractDocumentBlocksForUri(uri)
                if (extracted != null) {
                    val (_, newBlocks) = extracted
                    if (newBlocks.isNotEmpty()) {
                        insertBlocksAfterActive(newBlocks)
                    }
                }
            }
        }
    }

    val activeBlock = docDraft.blocks.firstOrNull { it.id == activeBlockId }

    fun updateActiveTextBlock(transform: (NoteBlock) -> NoteBlock) {
        if (!isEditing) return
        val targetId = activeBlockId ?: docDraft.blocks.lastOrNull { isEditableTextBlock(it.type) }?.id
        if (targetId == null) {
            val fresh = transform(NoteBlock(type = NoteBlockType.PARAGRAPH, text = ""))
            docDraft = docDraft.copy(blocks = docDraft.blocks + fresh)
            activeBlockId = fresh.id
            return
        }
        docDraft = docDraft.copy(
            blocks = docDraft.blocks.map { block ->
                if (block.id == targetId && isEditableTextBlock(block.type)) transform(block) else block
            }
        )
    }

    fun handlePasteFromClipboard() {
        if (!isEditing) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = clipboard.primaryClip ?: return
        if (clip.itemCount == 0) return
        val item = clip.getItemAt(0)
        val clipUri = item.uri
        if (clipUri != null) {
            val mime = context.contentResolver.getType(clipUri).orEmpty()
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
                        onPasteBitmapImage(decoded).also { decoded.recycle() }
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
        val pastedText = item.coerceToText(context)?.toString().orEmpty()
        if (pastedText.isNotEmpty()) {
            val targetId = activeBlockId
            val targetBlock = docDraft.blocks.firstOrNull { it.id == targetId && isEditableTextBlock(it.type) }
            val align = targetBlock?.align ?: NoteTextAlign.LEFT
            val parsedBlocks = NoteOutlineManager.parsePastedTextIntoBlocks(pastedText, align)
            val containsStructuredBlocks = parsedBlocks.any { it.type == NoteBlockType.HEADING } || parsedBlocks.size > 1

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
                    docDraft = docDraft.copy(blocks = mutable)
                    activeBlockId = replacement.last().id
                }
            } else if (targetBlock != null) {
                val sel = textSelections[targetBlock.id] ?: TextRange(targetBlock.text.length)
                val start = sel.min.coerceIn(0, targetBlock.text.length)
                val end = sel.max.coerceIn(start, targetBlock.text.length)
                val nextText = buildString {
                    append(targetBlock.text.substring(0, start))
                    append(pastedText)
                    append(targetBlock.text.substring(end))
                }
                val inlineHeading = if (targetBlock.type == NoteBlockType.PARAGRAPH) {
                    NoteOutlineManager.parseMarkdownHeadingPrefix(nextText)
                } else {
                    null
                }
                if (inlineHeading != null) {
                    docDraft = docDraft.copy(
                        blocks = docDraft.blocks.map {
                            if (it.id == targetBlock.id) {
                                it.copy(
                                    type = NoteBlockType.HEADING,
                                    headingLevel = inlineHeading.level,
                                    text = inlineHeading.strippedText.trim()
                                )
                            } else {
                                it
                            }
                        }
                    )
                    textSelections = textSelections + (targetBlock.id to TextRange(inlineHeading.strippedText.trim().length))
                } else {
                    docDraft = docDraft.copy(
                        blocks = docDraft.blocks.map { if (it.id == targetBlock.id) it.copy(text = nextText) else it }
                    )
                    textSelections = textSelections + (targetBlock.id to TextRange(start + pastedText.length))
                }
            } else {
                val toInsert = parsedBlocks.ifEmpty {
                    listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = pastedText))
                }
                insertBlocksAfterActive(toInsert)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header bar: Back, Title (read-only Text vs OutlinedTextField), Edit/Save, Right-side Nav Pane toggle, Delete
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
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    placeholder = { Text("Note title") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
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
            } else {
                FilledTonalButton(
                    onClick = { isEditing = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit", maxLines = 1)
                }
            }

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

            IconButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete note",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Text(
                text = when {
                    isSaving -> "Saving..."
                    hasUnsavedChanges -> "Editing • Unsaved changes"
                    isEditing -> "Editing mode"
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
                "${docDraft.blocks.size} block(s) • ${outlineItems.size} heading(s)"
            } else {
                "${docDraft.blocks.size} block(s)"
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
                    updateActiveTextBlock { it.copy(type = NoteBlockType.HEADING, headingLevel = level) }
                },
                onSetParagraph = {
                    updateActiveTextBlock { it.copy(type = NoteBlockType.PARAGRAPH) }
                },
                onSetListType = { listType ->
                    updateActiveTextBlock { block ->
                        if (block.type == listType) block.copy(type = NoteBlockType.PARAGRAPH)
                        else block.copy(type = listType)
                    }
                },
                onSetAlignment = { align ->
                    updateActiveTextBlock { it.copy(align = align) }
                },
                onWrapInlineStyle = { marker ->
                    updateActiveTextBlock { block ->
                        val sel = textSelections[block.id] ?: TextRange(block.text.length)
                        val start = sel.min.coerceIn(0, block.text.length)
                        val end = sel.max.coerceIn(start, block.text.length)
                        val updated = if (start < end) {
                            val inner = block.text.substring(start, end)
                            block.text.substring(0, start) + marker + inner + marker + block.text.substring(end)
                        } else {
                            block.text + marker + "text" + marker
                        }
                        block.copy(text = updated)
                    }
                },
                onAddTable = { showTableSizeDialog = true },
                onPickImage = { imagePicker.launch("image/*") },
                onImportDocument = { docPicker.launch(NOTE_DOCUMENT_MIME_TYPES) },
                onPasteFromClipboard = { handlePasteFromClipboard() }
            )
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

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(docDraft.blocks, key = { _, block -> block.id }) { index, block ->
                    val itemNumber = numberedOrdinals[block.id] ?: 1

                    when (block.type) {
                        NoteBlockType.HEADING,
                        NoteBlockType.PARAGRAPH,
                        NoteBlockType.BULLET_LIST,
                        NoteBlockType.NUMBERED_LIST -> {
                            val textStyle = when (block.type) {
                                NoteBlockType.HEADING -> when (block.headingLevel) {
                                    1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                                    2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                    else -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                }
                                else -> MaterialTheme.typography.bodyMedium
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

                            if (isPreviewMode) {
                                SelectionContainer {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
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
                            } else {
                                RushGlassSubSurface(
                                    highlighted = activeBlockId == block.id,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        if (prefix.isNotEmpty()) {
                                            Text(
                                                text = prefix,
                                                style = textStyle,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(top = 14.dp, end = 4.dp)
                                            )
                                        }
                                        var fieldValue by remember(block.id) {
                                            mutableStateOf(TextFieldValue(block.text, TextRange(block.text.length)))
                                        }
                                        LaunchedEffect(block.text) {
                                            if (fieldValue.text != block.text) {
                                                fieldValue = TextFieldValue(
                                                    text = block.text,
                                                    selection = TextRange(block.text.length)
                                                )
                                            }
                                        }
                                        OutlinedTextField(
                                            value = fieldValue,
                                            onValueChange = { nextVal ->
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
                                                        return@OutlinedTextField
                                                    }

                                                    if (nextVal.text.contains('\n') && nextVal.text.length - block.text.length >= 2) {
                                                        val pastedBlocks = NoteOutlineManager.parsePastedTextIntoBlocks(
                                                            pastedText = nextVal.text,
                                                            align = block.align
                                                        )
                                                        if (pastedBlocks.any { it.type == NoteBlockType.HEADING }) {
                                                            val currentIdx = docDraft.blocks.indexOfFirst { it.id == block.id }
                                                            if (currentIdx >= 0) {
                                                                val mutable = docDraft.blocks.toMutableList()
                                                                mutable.removeAt(currentIdx)
                                                                mutable.addAll(currentIdx, pastedBlocks)
                                                                docDraft = docDraft.copy(blocks = mutable)
                                                                activeBlockId = pastedBlocks.last().id
                                                                return@OutlinedTextField
                                                            }
                                                        }
                                                    }
                                                }

                                                fieldValue = nextVal
                                                textSelections = textSelections + (block.id to nextVal.selection)
                                                docDraft = docDraft.copy(
                                                    blocks = docDraft.blocks.map {
                                                        if (it.id == block.id) it.copy(text = nextVal.text) else it
                                                    }
                                                )
                                            },
                                            placeholder = {
                                                Text(
                                                    when (block.type) {
                                                        NoteBlockType.HEADING -> "Heading ${block.headingLevel}"
                                                        NoteBlockType.BULLET_LIST -> "List item"
                                                        NoteBlockType.NUMBERED_LIST -> "Numbered item"
                                                        else -> "Write study notes..."
                                                    }
                                                )
                                            },
                                            textStyle = textStyle.copy(
                                                textAlign = resolvedAlign,
                                                color = MaterialTheme.colorScheme.onSurface
                                            ),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = Color.Transparent,
                                                unfocusedBorderColor = Color.Transparent
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .onFocusChanged { focusState ->
                                                    if (focusState.isFocused) activeBlockId = block.id
                                                }
                                        )
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            if (index > 0) {
                                                IconButton(onClick = { moveBlock(block.id, -1) }, modifier = Modifier.size(24.dp)) {
                                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move block up", modifier = Modifier.size(15.dp))
                                                }
                                            }
                                            if (index < docDraft.blocks.lastIndex) {
                                                IconButton(onClick = { moveBlock(block.id, 1) }, modifier = Modifier.size(24.dp)) {
                                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move block down", modifier = Modifier.size(15.dp))
                                                }
                                            }
                                            if (docDraft.blocks.size > 1) {
                                                IconButton(
                                                    onClick = {
                                                        val remaining = docDraft.blocks.filterNot { it.id == block.id }
                                                        docDraft = docDraft.copy(blocks = remaining)
                                                        if (activeBlockId == block.id) {
                                                            activeBlockId = remaining.firstOrNull()?.id
                                                        }
                                                    },
                                                    modifier = Modifier.size(26.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Remove block", modifier = Modifier.size(15.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        NoteBlockType.TABLE -> {
                            if (isPreviewMode) {
                                SelectionContainer {
                                    NoteTableBlockCard(
                                        block = block,
                                        onRowsChange = {},
                                        onRemoveBlock = {},
                                        isPreviewMode = true,
                                        canMoveUp = false,
                                        canMoveDown = false
                                    )
                                }
                            } else {
                                NoteTableBlockCard(
                                    block = block,
                                    onRowsChange = { updatedRows ->
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.map {
                                                if (it.id == block.id) it.copy(tableRows = updatedRows) else it
                                            }
                                        )
                                    },
                                    onRemoveBlock = {
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.filterNot { it.id == block.id }
                                        )
                                    },
                                    isPreviewMode = false,
                                    canMoveUp = index > 0,
                                    canMoveDown = index < docDraft.blocks.lastIndex,
                                    onMoveUp = { moveBlock(block.id, -1) },
                                    onMoveDown = { moveBlock(block.id, 1) }
                                )
                            }
                        }

                        NoteBlockType.IMAGE -> {
                            val file = block.attachmentFileName?.let(noteFileProvider)
                            NoteImageBlockCard(
                                block = block,
                                imageFile = file,
                                onCaptionChange = { caption ->
                                    if (isEditing) {
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.map {
                                                if (it.id == block.id) it.copy(text = caption) else it
                                            }
                                        )
                                    }
                                },
                                onRemoveBlock = {
                                    if (isEditing) {
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.filterNot { it.id == block.id }
                                        )
                                    }
                                },
                                isPreviewMode = isPreviewMode,
                                canMoveUp = index > 0,
                                canMoveDown = index < docDraft.blocks.lastIndex,
                                onMoveUp = if (isEditing) ({ moveBlock(block.id, -1) }) else null,
                                onMoveDown = if (isEditing) ({ moveBlock(block.id, 1) }) else null
                            )
                        }

                        NoteBlockType.DOCUMENT -> {
                            val file = block.attachmentFileName?.let(noteFileProvider)
                            NoteDocumentAttachmentCard(
                                block = block,
                                documentFile = file,
                                onOpenExternally = {
                                    block.attachmentFileName?.let { storedName ->
                                        onOpenDocumentExternally(
                                            storedName,
                                            block.attachmentMimeType.orEmpty()
                                        )
                                    }
                                },
                                onRemoveBlock = {
                                    if (isEditing) {
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.filterNot { it.id == block.id }
                                        )
                                    }
                                },
                                isPreviewMode = isPreviewMode,
                                canMoveUp = index > 0,
                                canMoveDown = index < docDraft.blocks.lastIndex,
                                onMoveUp = if (isEditing) ({ moveBlock(block.id, -1) }) else null,
                                onMoveDown = if (isEditing) ({ moveBlock(block.id, 1) }) else null
                            )
                        }
                    }
                }

                if (isPreviewMode && noteAppearsEmpty) {
                    item(key = "read_only_empty_hint") {
                        RushGlassSubSurface(
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp)
                            ) {
                                Text(
                                    text = "This note is currently empty.",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Notes open in read-only mode to prevent accidental changes. Tap Edit above to start writing.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                if (isEditing) {
                    item(key = "add_block_footer") {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        insertBlocksAfterActive(listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")))
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Paragraph", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        insertBlocksAfterActive(listOf(NoteBlock(type = NoteBlockType.HEADING, headingLevel = 2, text = "")))
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Title, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Heading", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = { showTableSizeDialog = true },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Table", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { imagePicker.launch("image/*") },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Image", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            FilledTonalButton(
                                onClick = { docPicker.launch(NOTE_DOCUMENT_MIME_TYPES) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Upload PDF / DOC", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Collapsible Word-style Navigation Pane overlay docked on the right side.
            // Does not permanently occupy screen width when closed.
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
                                    listState.animateScrollToItem(item.blockIndex)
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

private val NOTE_DOCUMENT_MIME_TYPES = arrayOf(
    "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/msword",
    "application/vnd.ms-word",
    "application/octet-stream"
)

private fun isEditableTextBlock(type: NoteBlockType): Boolean =
    type == NoteBlockType.HEADING ||
        type == NoteBlockType.PARAGRAPH ||
        type == NoteBlockType.BULLET_LIST ||
        type == NoteBlockType.NUMBERED_LIST
