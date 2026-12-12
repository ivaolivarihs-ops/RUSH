package com.rush.flashcards.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.domain.ClozeParser
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun CardEditorDialog(
    existingCard: CardEntity?,
    currentDeckId: String,
    allDecks: List<DeckWithStats>,
    cardImages: List<CardImageEntity>,
    imageFileProvider: (String) -> File?,
    onSaveNew: (front: String, back: String, notes: String, frontImgUris: List<android.net.Uri>, backImgUris: List<android.net.Uri>) -> Unit,
    onAutoSaveExisting: (card: CardEntity, front: String, back: String, notes: String, deckId: String, resetScheduling: Boolean) -> Unit,
    onAttachImageToExisting: (cardId: String, side: CardSide, uri: android.net.Uri) -> Unit,
    onRemoveExistingImage: (CardImageEntity) -> Unit,
    onSwapExistingImages: (cardId: String) -> Unit = {},
    onDismiss: () -> Unit
) {
    var front by remember(existingCard?.id) { mutableStateOf(existingCard?.front ?: "") }
    var back by remember(existingCard?.id) { mutableStateOf(existingCard?.back ?: "") }
    var notes by remember(existingCard?.id) { mutableStateOf(existingCard?.notes ?: "") }
    var selectedDeckId by remember(existingCard?.id) { mutableStateOf(existingCard?.deckId ?: currentDeckId) }
    var resetScheduling by remember { mutableStateOf(false) }
    var activeField by remember { mutableStateOf(CardSide.FRONT) }
    var pendingFrontUris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var pendingBackUris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var saveStatus by remember { mutableStateOf(if (existingCard != null) "Saved" else "") }
    var showDeckDropdown by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var imagesSwapped by remember(existingCard?.id) { mutableStateOf(false) }

    val frontImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            if (existingCard != null) {
                onAttachImageToExisting(existingCard.id, CardSide.FRONT, uri)
            } else {
                pendingFrontUris = pendingFrontUris + uri
            }
        }
    }

    val backImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            if (existingCard != null) {
                onAttachImageToExisting(existingCard.id, CardSide.BACK, uri)
            } else {
                pendingBackUris = pendingBackUris + uri
            }
        }
    }

    // Debounced auto-save when editing an existing card (does NOT reset FSRS scheduling)
    if (existingCard != null) {
        LaunchedEffect(front, back, notes, selectedDeckId) {
            val changed = front.trim() != existingCard.front ||
                back.trim() != existingCard.back ||
                notes.trim() != existingCard.notes ||
                selectedDeckId != existingCard.deckId
            if (changed && front.isNotBlank() && back.isNotBlank()) {
                saveStatus = "Saving..."
                delay(700L)
                onAutoSaveExisting(existingCard, front, back, notes, selectedDeckId, false)
                saveStatus = "Saved"
            }
        }
    }

    fun applyFormatting(prefix: String, suffix: String = prefix) {
        if (activeField == CardSide.FRONT) {
            front = if (front.isBlank()) "${prefix}text$suffix" else "$front ${prefix}text$suffix"
        } else {
            back = if (back.isBlank()) "${prefix}text$suffix" else "$back ${prefix}text$suffix"
        }
    }

    fun insertCloze() {
        val nextIdx = ClozeParser.nextClozeIndex(front)
        val snippet = "{{c$nextIdx::term}}"
        front = if (front.isBlank()) snippet else "$front $snippet"
        if (back.isBlank()) {
            back = "Cloze deletion card"
        }
        activeField = CardSide.FRONT
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            shape = MaterialTheme.shapes.large,
            tonalElevation = 4.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (existingCard == null) "New Card" else "Edit Card",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        if (saveStatus.isNotBlank()) {
                            Text(
                                saveStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = showPreview,
                            onClick = { showPreview = !showPreview },
                            leadingIcon = { Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Preview") }
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Close")
                        }
                    }
                }

                HorizontalDivider()

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    // Formatting + Cloze + Swap toolbar
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        AssistChip(onClick = { applyFormatting("**") }, label = { Text("B", fontWeight = FontWeight.Bold) })
                        AssistChip(onClick = { applyFormatting("*") }, label = { Text("I") })
                        AssistChip(onClick = { applyFormatting("__") }, label = { Text("U") })
                        AssistChip(onClick = { applyFormatting("`") }, label = { Text("Code") })
                        AssistChip(onClick = { insertCloze() }, label = { Text("+ Cloze") })
                        AssistChip(
                            onClick = {
                                if (activeField == CardSide.FRONT) front = "$front\n• " else back = "$back\n• "
                            },
                            label = { Text("• List") }
                        )
                        FilledTonalButton(
                            onClick = {
                                val oldFront = front
                                front = back
                                back = oldFront
                                val oldUris = pendingFrontUris
                                pendingFrontUris = pendingBackUris
                                pendingBackUris = oldUris
                                if (existingCard != null) {
                                    imagesSwapped = !imagesSwapped
                                    onSwapExistingImages(existingCard.id)
                                }
                                showPreview = true
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Swap Front/Back")
                        }
                    }

                    if (showPreview) {
                        val clozeIndices = remember(front) { ClozeParser.extractClozeIndices(front) }
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Text(
                                    if (clozeIndices.isNotEmpty()) "Review Preview (Cloze c${clozeIndices.first()} of ${clozeIndices.size})" else "Review Preview",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                val previewFront = if (clozeIndices.isNotEmpty()) {
                                    ClozeParser.renderPrompt(front, clozeIndices.first())
                                } else {
                                    front.ifBlank { "(Front empty)" }
                                }
                                Text("Question:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FormattedCardText(text = previewFront, style = MaterialTheme.typography.titleMedium)
                                HorizontalDivider()
                                Text("Answer:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (clozeIndices.isNotEmpty()) {
                                    FormattedCardText(
                                        text = ClozeParser.renderRevealed(front, clozeIndices.first()),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (back.isNotBlank()) {
                                    FormattedCardText(text = back, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = front,
                        onValueChange = { activeField = CardSide.FRONT; front = it },
                        label = { Text("Front (Question or {{c1::cloze}})") },
                        minLines = 3,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = { frontImagePicker.launch("image/*") }) {
                            Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Front Image")
                        }
                        if (existingCard == null && pendingFrontUris.isNotEmpty()) {
                            Text("${pendingFrontUris.size} attached", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    val existingFrontImgs = cardImages.filter {
                        if (imagesSwapped) it.side == CardSide.BACK else it.side == CardSide.FRONT
                    }
                    if (existingFrontImgs.isNotEmpty()) {
                        existingFrontImgs.forEach { img ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val file = imageFileProvider(img.fileName)
                                if (file != null && file.exists()) {
                                    LocalBitmapImage(
                                        file = file,
                                        contentDescription = "Front image",
                                        modifier = Modifier.size(64.dp)
                                    )
                                }
                                Text("Front image", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                IconButton(onClick = { onRemoveExistingImage(img) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove")
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = back,
                        onValueChange = { activeField = CardSide.BACK; back = it },
                        label = { Text("Back (Answer)") },
                        minLines = 4,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = { backImagePicker.launch("image/*") }) {
                            Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Back Image")
                        }
                        if (existingCard == null && pendingBackUris.isNotEmpty()) {
                            Text("${pendingBackUris.size} attached", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    val existingBackImgs = cardImages.filter {
                        if (imagesSwapped) it.side == CardSide.FRONT else it.side == CardSide.BACK
                    }
                    if (existingBackImgs.isNotEmpty()) {
                        existingBackImgs.forEach { img ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val file = imageFileProvider(img.fileName)
                                if (file != null && file.exists()) {
                                    LocalBitmapImage(
                                        file = file,
                                        contentDescription = "Back image",
                                        modifier = Modifier.size(64.dp)
                                    )
                                }
                                Text("Back image", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                IconButton(onClick = { onRemoveExistingImage(img) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove")
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (optional)") },
                        minLines = 2,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (existingCard != null && allDecks.size > 1) {
                        Box {
                            val selectedTitle = allDecks.firstOrNull { it.deck.id == selectedDeckId }?.deck?.title ?: "Current Deck"
                            OutlinedButton(onClick = { showDeckDropdown = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Deck: $selectedTitle")
                            }
                            DropdownMenu(expanded = showDeckDropdown, onDismissRequest = { showDeckDropdown = false }) {
                                allDecks.forEach { d ->
                                    DropdownMenuItem(
                                        text = { Text(d.deck.title) },
                                        onClick = {
                                            selectedDeckId = d.deck.id
                                            showDeckDropdown = false
                                        }
                                    )
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = resetScheduling, onCheckedChange = { resetScheduling = it })
                            Text("Reset scheduling progress on save", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                ) {
                    if (existingCard == null) {
                        OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                        Button(
                            onClick = {
                                onSaveNew(front, back, notes, pendingFrontUris, pendingBackUris)
                                onDismiss()
                            },
                            enabled = front.isNotBlank() && back.isNotBlank()
                        ) { Text("Create Card") }
                    } else {
                        Button(
                            onClick = {
                                onAutoSaveExisting(existingCard, front, back, notes, selectedDeckId, resetScheduling)
                                onDismiss()
                            },
                            enabled = front.isNotBlank() && back.isNotBlank()
                        ) { Text("Done") }
                    }
                }
            }
        }
    }
}
