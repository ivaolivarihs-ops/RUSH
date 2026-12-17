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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import com.rush.flashcards.ui.components.FormattedNoteText
import com.rush.flashcards.ui.components.NoteDocumentAttachmentCard
import com.rush.flashcards.ui.components.NoteImageBlockCard
import com.rush.flashcards.ui.components.NoteTableBlockCard
import com.rush.flashcards.ui.components.RichNoteFormattingToolbar
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
                            Text("New Note", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                listDocImportLauncher.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "application/msword"
                                    )
                                )
                            },
                            enabled = !isImportingDoc,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isImportingDoc) "Importing..." else "Import PDF/DOC", maxLines = 1)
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
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    var titleDraft by remember(note.id) { mutableStateOf(note.title) }
    var docDraft by remember(note.id) { mutableStateOf(NoteRichCodec.decode(note.contentJson)) }
    var lastSavedTitle by remember(note.id) { mutableStateOf(note.title) }
    var lastSavedDoc by remember(note.id) { mutableStateOf(NoteRichCodec.decode(note.contentJson)) }
    var activeBlockId by remember(note.id) { mutableStateOf(docDraft.blocks.firstOrNull()?.id) }
    var textSelections by remember(note.id) { mutableStateOf<Map<String, TextRange>>(emptyMap()) }
    var isEditMode by remember(note.id) { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val latestTitle by rememberUpdatedState(titleDraft)
    val latestDoc by rememberUpdatedState(docDraft)
    val hasPendingChanges by remember {
        derivedStateOf { titleDraft != lastSavedTitle || docDraft != lastSavedDoc }
    }
    val latestHasChanges by rememberUpdatedState(hasPendingChanges)

    suspend fun flushNow() {
        if (!latestHasChanges) return
        val snapTitle = latestTitle
        val snapDoc = latestDoc
        isSaving = true
        onSaveNote(note.id, snapTitle, snapDoc)
        lastSavedTitle = snapTitle
        lastSavedDoc = snapDoc
        isSaving = false
    }

    LaunchedEffect(note.id, titleDraft, docDraft) {
        if (titleDraft == lastSavedTitle && docDraft == lastSavedDoc) return@LaunchedEffect
        val snapTitle = titleDraft
        val snapDoc = docDraft
        delay(350L)
        isSaving = true
        onSaveNote(note.id, snapTitle, snapDoc)
        lastSavedTitle = snapTitle
        lastSavedDoc = snapDoc
        isSaving = false
    }

    DisposableEffect(note.id) {
        onDispose {
            if (latestHasChanges) {
                scope.launch {
                    onSaveNote(note.id, latestTitle, latestDoc)
                }
            }
        }
    }

    BackHandler {
        scope.launch {
            flushNow()
            onBackToList()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val block = onAddImageFromUri(uri)
                if (block != null) {
                    docDraft = docDraft.copy(blocks = docDraft.blocks + block)
                    activeBlockId = block.id
                }
            }
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val extracted = onExtractDocumentBlocksForUri(uri)
                if (extracted != null) {
                    val (_, newBlocks) = extracted
                    if (newBlocks.isNotEmpty()) {
                        docDraft = docDraft.copy(blocks = docDraft.blocks + newBlocks)
                        activeBlockId = newBlocks.last().id
                    }
                }
            }
        }
    }

    val activeBlock = docDraft.blocks.firstOrNull { it.id == activeBlockId }

    fun updateActiveTextBlock(transform: (NoteBlock) -> NoteBlock) {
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
                        docDraft = docDraft.copy(blocks = docDraft.blocks + block)
                        activeBlockId = block.id
                    }
                }
                return
            }
        }
        val pastedText = item.coerceToText(context)?.toString().orEmpty()
        if (pastedText.isNotEmpty()) {
            val targetId = activeBlockId
            val targetBlock = docDraft.blocks.firstOrNull { it.id == targetId && isEditableTextBlock(it.type) }
            if (targetBlock != null) {
                val sel = textSelections[targetBlock.id] ?: TextRange(targetBlock.text.length)
                val start = sel.min.coerceIn(0, targetBlock.text.length)
                val end = sel.max.coerceIn(start, targetBlock.text.length)
                val nextText = buildString {
                    append(targetBlock.text.substring(0, start))
                    append(pastedText)
                    append(targetBlock.text.substring(end))
                }
                docDraft = docDraft.copy(
                    blocks = docDraft.blocks.map { if (it.id == targetBlock.id) it.copy(text = nextText) else it }
                )
                textSelections = textSelections + (targetBlock.id to TextRange(start + pastedText.length))
            } else {
                val fresh = NoteBlock(type = NoteBlockType.PARAGRAPH, text = pastedText)
                docDraft = docDraft.copy(blocks = docDraft.blocks + fresh)
                activeBlockId = fresh.id
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(
                onClick = {
                    scope.launch {
                        flushNow()
                        onBackToList()
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to notes")
            }
            if (isEditMode) {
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
                    text = titleDraft.ifBlank { note.title },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            if (isEditMode) {
                FilledTonalButton(
                    onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        scope.launch {
                            flushNow()
                            isEditMode = false
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Done", maxLines = 1)
                }
            } else {
                FilledTonalButton(
                    onClick = { isEditMode = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit", maxLines = 1)
                }
            }
            IconButton(onClick = { showDeleteConfirm = true }) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete note",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
        ) {
            Text(
                text = when {
                    isSaving -> "Saving..."
                    isEditMode -> "Editing • Saved offline"
                    else -> "Read mode • Saved offline"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${docDraft.blocks.size} block(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isEditMode) {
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
                onAddTable = {
                    val newTable = NoteBlock(
                        type = NoteBlockType.TABLE,
                        tableRows = listOf(listOf("Term", "Details"), listOf("", ""))
                    )
                    docDraft = docDraft.copy(blocks = docDraft.blocks + newTable)
                    activeBlockId = newTable.id
                },
                onPickImage = { imagePicker.launch("image/*") },
                onImportDocument = {
                    docPicker.launch(
                        arrayOf(
                            "application/pdf",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "application/msword"
                        )
                    )
                },
                onPasteFromClipboard = { handlePasteFromClipboard() }
            )
        }

        val hasReadableContent = docDraft.blocks.any { block ->
            when (block.type) {
                NoteBlockType.TABLE -> block.tableRows.isNotEmpty()
                NoteBlockType.IMAGE, NoteBlockType.DOCUMENT -> !block.attachmentFileName.isNullOrBlank()
                else -> block.text.isNotBlank()
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (!isEditMode && !hasReadableContent) {
                item(key = "empty_read_state") {
                    RushGlassSubSurface(
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(24.dp)
                        ) {
                            Text(
                                text = "This note has no content yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            FilledTonalButton(
                                onClick = { isEditMode = true },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit Note")
                            }
                        }
                    }
                }
            }

            var numberedCounter = 0
            itemsIndexed(docDraft.blocks, key = { _, block -> block.id }) { index, block ->
                if (block.type == NoteBlockType.NUMBERED_LIST) {
                    numberedCounter += 1
                } else {
                    numberedCounter = 0
                }
                val itemNumber = numberedCounter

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

                        if (!isEditMode) {
                            if (block.text.isNotBlank()) {
                                SelectionContainer {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)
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
                        } else {
                            RushGlassSubSurface(
                                highlighted = activeBlockId == block.id,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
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
                                    if (docDraft.blocks.size > 1) {
                                        IconButton(
                                            onClick = {
                                                docDraft = docDraft.copy(
                                                    blocks = docDraft.blocks.filterNot { it.id == block.id }
                                                )
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Remove block", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    NoteBlockType.TABLE -> {
                        NoteTableBlockCard(
                            block = block,
                            isEditMode = isEditMode,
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
                            }
                        )
                    }

                    NoteBlockType.IMAGE -> {
                        val file = block.attachmentFileName?.let(noteFileProvider)
                        NoteImageBlockCard(
                            block = block,
                            imageFile = file,
                            isEditMode = isEditMode,
                            onCaptionChange = { caption ->
                                docDraft = docDraft.copy(
                                    blocks = docDraft.blocks.map {
                                        if (it.id == block.id) it.copy(text = caption) else it
                                    }
                                )
                            },
                            onRemoveBlock = {
                                docDraft = docDraft.copy(
                                    blocks = docDraft.blocks.filterNot { it.id == block.id }
                                )
                            }
                        )
                    }

                    NoteBlockType.DOCUMENT -> {
                        val file = block.attachmentFileName?.let(noteFileProvider)
                        NoteDocumentAttachmentCard(
                            block = block,
                            documentFile = file,
                            isEditMode = isEditMode,
                            onOpenExternally = {
                                block.attachmentFileName?.let { storedName ->
                                    onOpenDocumentExternally(
                                        storedName,
                                        block.attachmentMimeType.orEmpty()
                                    )
                                }
                            },
                            onRemoveBlock = {
                                docDraft = docDraft.copy(
                                    blocks = docDraft.blocks.filterNot { it.id == block.id }
                                )
                            }
                        )
                    }
                }
            }

            if (isEditMode) {
                item(key = "add_block_footer") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val next = NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")
                                docDraft = docDraft.copy(blocks = docDraft.blocks + next)
                                activeBlockId = next.id
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Paragraph", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val next = NoteBlock(type = NoteBlockType.HEADING, headingLevel = 2, text = "")
                                docDraft = docDraft.copy(blocks = docDraft.blocks + next)
                                activeBlockId = next.id
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Title, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Heading", maxLines = 1)
                        }
                    }
                }
            }
        }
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
        type == NoteBlockType.NUMBERED_LIST
