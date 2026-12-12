package com.rush.flashcards

import android.accounts.AccountManager
import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.rotate
import com.rush.flashcards.data.drive.SyncState
import com.rush.flashcards.data.export.ExportFormat
import java.text.DateFormat
import java.util.Date
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.ui.RushViewModel
import com.rush.flashcards.ui.navigation.RushRoutes
import com.rush.flashcards.ui.screens.*
import com.rush.flashcards.ui.theme.RushTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: RushViewModel = viewModel()
            val themeMode by vm.themeMode.collectAsState()
    val textScale by vm.textScale.collectAsState()
            val textScale by vm.textScale.collectAsState()
            RushTheme(themeMode = themeMode, textScale = textScale) { RushAppShell(vm) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RushAppShell(vm: RushViewModel) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val allDecks by vm.allDecks.collectAsState()
    val allCards by vm.allCards.collectAsState()
    val topLevelDecks by vm.topLevelDecks.collectAsState()
    val favoriteDecks by vm.favoriteDecks.collectAsState()
    val favoriteCardHits by remember { vm.observeFavoriteCards("") }.collectAsState(initial = emptyList())
    val recentDecks by vm.recentlyStudied.collectAsState()
    val categories by vm.categories.collectAsState()
    val imagesByCard by vm.allCardImages.collectAsState()
    val history by vm.recentHistory.collectAsState()
    val allHistory by vm.allHistory.collectAsState()
    val recentlyAddedCards by vm.recentlyAddedCards.collectAsState()
    val quizletBulkState by vm.quizletBulkState.collectAsState()
    val heatmapCounts by vm.heatmapCounts.collectAsState()
    val totalReviews by vm.totalReviews.collectAsState()
    val knownReviews by vm.knownReviews.collectAsState()
    val deletedDecks by vm.deletedDecks.collectAsState()
    val deletedCards by vm.deletedCards.collectAsState()
    val deletedCategories by vm.deletedCategories.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val textScale by vm.textScale.collectAsState()
    val timerEnabled by vm.timerEnabled.collectAsState()
    val timerDurationSec by vm.timerDurationSec.collectAsState()
    val statusMessage by vm.statusMessage.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val searchResults by vm.searchResults.collectAsState()
    val isImporting by vm.isImporting.collectAsState()
    val quizletWebViewRequest by vm.quizletWebViewRequest.collectAsState()
    val quizletFolderWebViewRequest by vm.quizletFolderWebViewRequest.collectAsState()
    val quizletFolderState by vm.quizletFolderState.collectAsState()
    val bulkRawText by vm.bulkRawText.collectAsState()
    val bulkParseResult by vm.bulkParseResult.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val canRedo by vm.canRedo.collectAsState()
    val driveStatus by vm.driveBackupStatus.collectAsState()

    val googleAccountLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val accountName = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            if (!accountName.isNullOrBlank()) {
                vm.onGoogleAccountSelected(accountName)
            }
        }
    }

    val googleConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            vm.onGoogleConsentCompleted()
        }
    }

    LaunchedEffect(driveStatus.needsAccountSelection) {
        if (driveStatus.needsAccountSelection) {
            vm.consumeGoogleAccountSelectionRequest()
            googleAccountLauncher.launch(vm.createGoogleAccountChooserIntent())
        }
    }

    LaunchedEffect(driveStatus.pendingConsentIntent) {
        val intent = driveStatus.pendingConsentIntent
        if (intent != null) {
            vm.consumeGoogleConsentIntent()
            googleConsentLauncher.launch(intent)
        }
    }

    var pendingExportFormat by remember { mutableStateOf(ExportFormat.CSV) }
    var pendingExportDeckIds by remember { mutableStateOf<Set<String>?>(null) }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) {
            vm.exportDecksToUri(pendingExportFormat, pendingExportDeckIds, uri)
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.handlePickedImportFile(uri) {
                navController.navigate(RushRoutes.HOME) { launchSingleTop = true }
            }
        }
    }



    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearStatusMessage()
        }
    }

    val drawerItems = listOf(
        Triple(RushRoutes.HOME, "Home", Icons.Filled.Home),
        Triple(RushRoutes.ALL_DECKS, "Decks", Icons.Filled.Style),
        Triple(RushRoutes.CATEGORIES, "Categories", Icons.Filled.Folder),
        Triple(RushRoutes.FAVORITES, "Favorites", Icons.Filled.Star),
        Triple(RushRoutes.RECENTLY_STUDIED, "Recent Activity", Icons.Filled.History),
        Triple(RushRoutes.HISTORY, "Stats", Icons.Filled.Insights),
        Triple(RushRoutes.IMPORT, "Import", Icons.Filled.Download),
        Triple(RushRoutes.CREATE, "Create", Icons.Filled.AddCircleOutline),
        Triple(RushRoutes.EXPORT, "Export", Icons.Filled.Upload),
        Triple(RushRoutes.TRASH, "Trash", Icons.Filled.Delete),
        Triple(RushRoutes.SETTINGS, "Settings", Icons.Filled.Settings)
    )

    val currentBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStack?.destination?.route
    var showSyncStatusDialog by remember { mutableStateOf(false) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_rush_logo),
                        contentDescription = "RUSH Logo",
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("RUSH", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                drawerItems.forEach { (route, label, icon) ->
                    NavigationDrawerItem(
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(label) },
                        selected = currentRoute == route,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(route) { launchSingleTop = true }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
            }
        }
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            drawerItems.firstOrNull { it.first == currentRoute }?.second
                                ?: if (currentRoute == RushRoutes.SEARCH) "Search" else "RUSH"
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu")
                        }
                    },
                    actions = {
                        SyncStatusTopBarButton(
                            syncState = driveStatus.syncState,
                            onClick = { showSyncStatusDialog = true }
                        )
                        IconButton(onClick = vm::undo, enabled = canUndo) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                        }
                        IconButton(onClick = vm::redo, enabled = canRedo) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                        }
                        IconButton(onClick = { navController.navigate(RushRoutes.SEARCH) }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                    }
                )
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = RushRoutes.HOME,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(RushRoutes.HOME) {
                    HomeScreen(
                        topLevelDecks = topLevelDecks,
                        favoriteDecks = favoriteDecks,
                        favoriteCardsCount = favoriteCardHits.size,
                        heatmapCounts = heatmapCounts,
                        totalCardsCount = allCards.size,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { item ->
                            navController.navigate(RushRoutes.reviewMainDeck(item.deck.id))
                        },
                        onToggleDeckFavorite = vm::toggleDeckFavorite,
                        onRenameDeck = vm::renameDeck,
                        onDeleteDeck = vm::deleteDeck,
                        onNavigateFavorites = { navController.navigate(RushRoutes.FAVORITES) },
                        onStudyFavoriteCards = { navController.navigate(RushRoutes.REVIEW_FAVORITES) },
                        onNavigateImport = { navController.navigate(RushRoutes.IMPORT) },
                        onNavigateCreate = { navController.navigate(RushRoutes.CREATE) },
                        onNavigateExport = { navController.navigate(RushRoutes.EXPORT) },
                        onReorderDecks = vm::reorderDecks
                    )
                }
                composable(RushRoutes.ALL_DECKS) {
                    AllDecksScreen(
                        decks = allDecks,
                        categories = categories,
                        recentlyAddedCards = recentlyAddedCards,
                        onCreateDeck = { title, desc, catId -> vm.createDeck(title, desc, catId) },
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { id ->
                            val item = allDecks.firstOrNull { it.deck.id == id }
                            if (item?.deck?.isMainDeck == true) {
                                navController.navigate(RushRoutes.reviewMainDeck(id))
                            } else {
                                navController.navigate(RushRoutes.reviewer(id))
                            }
                        },
                        onToggleFavorite = vm::toggleDeckFavorite,
                        onMoveCardsToDeck = vm::moveCardsToDeck,
                        onDeleteCards = vm::softDeleteCards
                    )
                }
                composable(RushRoutes.CATEGORIES) {
                    var selectedCatId by remember { mutableStateOf<String?>(null) }
                    val catDecks by remember(selectedCatId) {
                        selectedCatId?.let { vm.observeDecksByCategory(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
                    }.collectAsState(initial = emptyList())
                    CategoriesScreen(
                        categories = categories,
                        selectedCategoryDecks = catDecks,
                        selectedCategoryId = selectedCatId,
                        onSelectCategory = { selectedCatId = it },
                        onCreateCategory = vm::createCategory,
                        onRenameCategory = vm::renameCategory,
                        onDeleteCategory = vm::deleteCategory,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
                        onToggleFavorite = vm::toggleDeckFavorite
                    )
                }
                composable(RushRoutes.FAVORITES) {
                    var cardQuery by remember { mutableStateOf("") }
                    val favCards by remember(cardQuery) { vm.observeFavoriteCards(cardQuery) }
                        .collectAsState(initial = emptyList())
                    FavoritesScreen(
                        favoriteDecks = favoriteDecks,
                        favoriteCards = favCards,
                        cardQuery = cardQuery,
                        onCardQueryChange = { cardQuery = it },
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { id ->
                            val item = allDecks.firstOrNull { it.deck.id == id }
                            if (item?.deck?.isMainDeck == true) {
                                navController.navigate(RushRoutes.reviewMainDeck(id))
                            } else {
                                navController.navigate(RushRoutes.reviewer(id))
                            }
                        },
                        onStudyFavoriteCards = { navController.navigate(RushRoutes.REVIEW_FAVORITES) },
                        onToggleDeckFavorite = vm::toggleDeckFavorite,
                        onToggleCardFavorite = vm::toggleCardFavorite
                    )
                }
                composable(RushRoutes.RECENTLY_STUDIED) {
                    RecentlyStudiedScreen(
                        recentDecks = recentDecks,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
                        onToggleFavorite = vm::toggleDeckFavorite,
                        onClearActivity = vm::clearStudyActivity
                    )
                }
                composable(RushRoutes.HISTORY) {
                    LearningHistoryScreen(
                        history = history,
                        allHistory = allHistory,
                        allDecks = allDecks,
                        allCards = allCards,
                        heatmapCounts = heatmapCounts,
                        totalCardsCount = allCards.size,
                        totalReviews = totalReviews,
                        knownReviews = knownReviews,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) }
                    )
                }
                composable(RushRoutes.IMPORT) {
                    ImportScreen(
                        isImporting = isImporting,
                        allDecks = allDecks,
                        categories = categories,
                        quizletWebViewRequest = quizletWebViewRequest,
                        quizletFolderWebViewRequest = quizletFolderWebViewRequest,
                        quizletFolderState = quizletFolderState,
                        quizletBulkState = quizletBulkState,
                        bulkRawText = bulkRawText,
                        bulkParseResult = bulkParseResult,
                        onImportQuizletUrl = { url, customTitle ->
                            vm.importQuizletUrl(url, customTitle) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onQuizletWebViewExtracted = { payload, customTitle ->
                            vm.onQuizletWebViewExtracted(payload, customTitle) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onDismissQuizletWebView = vm::dismissQuizletWebView,
                        onValidateQuizletLinks = vm::validateQuizletLinks,
                        onToggleQuizletDraftSelected = vm::toggleQuizletDraftSelected,
                        onRenameQuizletDraft = vm::renameQuizletDraft,
                        onSetQuizletBulkDestination = vm::setQuizletBulkDestination,
                        onStartQuizletBulkImport = vm::startQuizletBulkImport,
                        onClearQuizletBulk = vm::clearQuizletBulkState,
                        onOpenQuizletWebViewForBlockedLink = vm::openQuizletWebViewForBlockedLink,
                        onOpenDeck = { deckId -> navController.navigate(RushRoutes.deckDetail(deckId)) },
                        onPickAnyFile = { importFileLauncher.launch(arrayOf("*/*")) },
                        onParseBulkText = { text, fmt, sep, fCol, bCol, nCol, header ->
                            vm.parseBulkText(text, null, fmt, sep, fCol, bCol, nCol, header)
                        },
                        onConfirmBulkImport = { targetId, newTitle, catId, skipDup ->
                            vm.confirmBulkImport(targetId, newTitle, catId, skipDup) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onClearBulkPreview = vm::clearBulkPreview,
                        onLoadQuizletFolder = vm::loadQuizletFolder,
                        onQuizletFolderWebViewExtracted = vm::onQuizletFolderWebViewExtracted,
                        onDismissQuizletFolderWebView = vm::dismissQuizletFolderWebView,
                        onUpdateQuizletFolderTitle = vm::updateQuizletFolderTitle,
                        onToggleQuizletFolderSetSelected = vm::toggleQuizletFolderSetSelected,
                        onSelectAllQuizletFolderSets = vm::selectAllQuizletFolderSets,
                        onStartQuizletFolderImport = vm::startQuizletFolderImport,
                        onClearQuizletFolder = vm::clearQuizletFolderState
                    )
                }
                composable(RushRoutes.CREATE) {
                    CreateScreen(
                        allDecks = allDecks,
                        categories = categories,
                        onCreateDeck = { title, desc, catId, parentId, isMain ->
                            vm.createDeckAndOpen(title, desc, catId, parentId, isMain) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onCreateCategory = vm::createCategory,
                        onAddCardToDeck = { deckId, f, b, n -> vm.addCard(deckId, f, b, n) },
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) }
                    )
                }
                composable(RushRoutes.EXPORT) {
                    ExportScreen(
                        allDecks = topLevelDecks,
                        onTriggerExport = { format, deckIds, fileName ->
                            pendingExportFormat = format
                            pendingExportDeckIds = deckIds
                            exportDocumentLauncher.launch(fileName)
                        }
                    )
                }
                composable(RushRoutes.TRASH) {
                    TrashScreen(
                        deletedDecks = deletedDecks,
                        deletedCards = deletedCards,
                        deletedCategories = deletedCategories,
                        onRestoreDeck = vm::restoreDeck,
                        onRestoreCard = vm::restoreCard,
                        onRestoreCategory = vm::restoreCategory,
                        onPermanentDeleteDeck = vm::permanentlyDeleteDeck,
                        onPermanentDeleteCard = vm::permanentlyDeleteCard,
                        onPermanentDeleteCategory = vm::permanentlyDeleteCategory,
                        onEmptyTrash = vm::emptyTrash
                    )
                }
                composable(RushRoutes.SETTINGS) {
                    SettingsScreen(
                        themeMode = themeMode,
                        onSetThemeMode = vm::setThemeMode,
                        textScale = textScale,
                        onSetTextScale = vm::setTextScale,
                        driveStatus = driveStatus,
                        onConnectDriveFolder = vm::connectGoogleDriveFolder,
                        onDisconnectDriveFolder = vm::disconnectGoogleDriveFolder,
                        onBackupNow = vm::backupToGoogleDriveNow,
                        onRefreshDriveBackups = vm::refreshGoogleDriveBackups,
                        onToggleAutoSync = vm::setGoogleDriveAutoSync,
                        onRestoreDriveFile = vm::prepareGoogleDriveRestore,
                        onConfirmRestoreConflict = vm::confirmGoogleDriveRestore,
                        onCancelRestoreConflict = vm::cancelGoogleDriveRestore
                    )
                }
                composable(RushRoutes.SEARCH) {
                    SearchScreen(
                        query = searchQuery,
                        results = searchResults,
                        onQueryChange = vm::updateSearchQuery,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
                        onToggleDeckFavorite = vm::toggleDeckFavorite
                    )
                }
                composable(RushRoutes.DECK_DETAIL) { entry ->
                    val deckId = entry.arguments?.getString("deckId") ?: return@composable
                    val deck by vm.observeDeck(deckId).collectAsState(initial = null)
                    val subdecks by remember(deckId) { vm.observeSubdecks(deckId) }.collectAsState(initial = emptyList())
                    val cards by vm.observeCards(deckId).collectAsState(initial = emptyList())
                    DeckDetailScreen(
                        deck = deck,
                        subdecks = subdecks,
                        cards = cards,
                        allDecks = allDecks,
                        allCards = allCards,
                        categories = categories,
                        imagesByCard = imagesByCard,
                        imageFileProvider = vm::getImageFile,
                        onNavigateHome = {
                            navController.popBackStack(RushRoutes.HOME, inclusive = false)
                        },
                        onStudyRecall = { navController.navigate(RushRoutes.reviewMainDeck(deckId)) },
                        onStudyCram = { filter ->
                            navController.navigate(RushRoutes.reviewCram(deckId, filter?.name ?: "ALL"))
                        },
                        onOpenSubdeck = { subId -> navController.navigate(RushRoutes.deckDetail(subId)) },
                        onStudySubdeck = { subId -> navController.navigate(RushRoutes.reviewMainDeck(subId)) },
                        onCreateSubdeck = { subTitle, subDesc ->
                            vm.createDeck(
                                title = subTitle,
                                description = subDesc,
                                categoryId = deck?.categoryId,
                                parentDeckId = deckId,
                                isMainDeck = false
                            )
                        },
                        onMoveSubdeck = vm::moveSubdeck,
                        onToggleDeckFavorite = vm::toggleDeckFavorite,
                        onAddCardWithImages = { f, b, n, fUris, bUris ->
                            vm.addCardWithImages(deckId, f, b, n, fUris, bUris)
                        },
                        onAutoSaveCard = vm::updateCardContent,
                        onAttachImageToCard = vm::attachImageToCard,
                        onRemoveCardImage = vm::removeCardImage,
                        onDuplicateCard = vm::duplicateCard,
                        onToggleCardFavorite = vm::toggleCardFavorite,
                        onDeleteCard = vm::deleteCard,
                        onRenameDeck = vm::renameDeck,
                        onAssignCategory = { vm.assignDeckCategory(deckId, it) },
                        onExportDeckFormat = { fmt, suggestedName ->
                            pendingExportFormat = fmt
                            pendingExportDeckIds = setOf(deckId)
                            exportDocumentLauncher.launch(suggestedName)
                        },
                        onDeleteDeck = { targetId, isCurrent ->
                            vm.deleteDeck(targetId)
                            if (isCurrent) navController.popBackStack()
                        },
                        onReorderSubdecks = vm::reorderDecks,
                        onSwapCardImages = vm::swapCardImages,
                        onBulkSwapCards = vm::swapCardsFrontAndBack,
                        onBulkSwapDeckTree = vm::swapDeckTreeFrontAndBack
                    )
                }
                composable(RushRoutes.REVIEWER) { entry ->
                    val deckId = entry.arguments?.getString("deckId") ?: return@composable
                    val rawCards by vm.observeCards(deckId).collectAsState(initial = emptyList())
                    var refreshTick by remember { mutableIntStateOf(0) }
                    val queue = remember(rawCards, refreshTick) { vm.buildQueue(rawCards) }
                    val nextDueAtMs = remember(rawCards, refreshTick) { vm.nextDueTimestamp(rawCards) }
                    ReviewerScreen(
                        cards = queue,
                        mode = StudyMode.RECALL,
                        nextDueAtMs = nextDueAtMs,
                        onRefreshDue = { refreshTick++ },
                        imagesByCard = imagesByCard,
                        imageFileProvider = vm::getImageFile,
                        previewProvider = vm::previewIntervals,
                        timerEnabled = timerEnabled,
                        timerDurationSec = timerDurationSec,
                        onToggleTimer = vm::setTimerEnabled,
                        onSelectTimerDuration = vm::setTimerDurationSec,
                        onRecordReview = vm::recordReview,
                        onRecordCramPractice = { c -> vm.recordCramPractice(c.id) },
                        onToggleFavorite = vm::toggleCardFavorite,
                        onFinish = { navController.popBackStack() }
                    )
                }
                composable(RushRoutes.REVIEW_MAIN_DECK) { entry ->
                    val mainDeckId = entry.arguments?.getString("deckId") ?: return@composable
                    var refreshTick by remember { mutableIntStateOf(0) }
                    val queueResult by produceState<Pair<List<CardEntity>, Long?>?>(
                        initialValue = null,
                        key1 = mainDeckId,
                        key2 = refreshTick
                    ) {
                        value = vm.loadCombinedMainDeckQueueWithNextDue(mainDeckId)
                    }
                    if (queueResult == null) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            CircularProgressIndicator()
                        }
                    } else {
                        ReviewerScreen(
                            cards = queueResult!!.first,
                            mode = StudyMode.RECALL,
                            nextDueAtMs = queueResult!!.second,
                            onRefreshDue = { refreshTick++ },
                            imagesByCard = imagesByCard,
                            imageFileProvider = vm::getImageFile,
                            previewProvider = vm::previewIntervals,
                            timerEnabled = timerEnabled,
                            timerDurationSec = timerDurationSec,
                            onToggleTimer = vm::setTimerEnabled,
                            onSelectTimerDuration = vm::setTimerDurationSec,
                            onRecordReview = vm::recordReview,
                            onRecordCramPractice = { c -> vm.recordCramPractice(c.id) },
                            onToggleFavorite = vm::toggleCardFavorite,
                            onFinish = { navController.popBackStack() }
                        )
                    }
                }
                composable(RushRoutes.REVIEW_CRAM) { entry ->
                    val deckId = entry.arguments?.getString("deckId") ?: return@composable
                    val filterStr = entry.arguments?.getString("filter") ?: "ALL"
                    val filter = if (filterStr == "ALL") null else runCatching { CramDifficulty.valueOf(filterStr) }.getOrNull()
                    val queue by produceState<List<CardEntity>?>(initialValue = null, key1 = deckId, key2 = filterStr) {
                        value = vm.loadCombinedCramQueue(deckId, filter)
                    }
                    if (queue == null) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            CircularProgressIndicator()
                        }
                    } else {
                        ReviewerScreen(
                            cards = queue!!,
                            mode = StudyMode.CRAM,
                            imagesByCard = imagesByCard,
                            imageFileProvider = vm::getImageFile,
                            previewProvider = vm::previewIntervals,
                            timerEnabled = timerEnabled,
                            timerDurationSec = timerDurationSec,
                            onToggleTimer = vm::setTimerEnabled,
                            onSelectTimerDuration = vm::setTimerDurationSec,
                            onRecordReview = vm::recordReview,
                            onRecordCramPractice = { c -> vm.recordCramPractice(c.id) },
                            onToggleFavorite = vm::toggleCardFavorite,
                            onFinish = { navController.popBackStack() }
                        )
                    }
                }
                composable(RushRoutes.REVIEW_FAVORITES) {
                    val favHits by vm.observeFavoriteCards("").collectAsState(initial = emptyList())
                    var refreshTick by remember { mutableIntStateOf(0) }
                    val allFavCards = remember(favHits) { favHits.map { it.card } }
                    val favCards = remember(allFavCards, refreshTick) { vm.buildQueue(allFavCards) }
                    val nextDueAtMs = remember(allFavCards, refreshTick) { vm.nextDueTimestamp(allFavCards) }
                    ReviewerScreen(
                        cards = favCards,
                        mode = StudyMode.RECALL,
                        nextDueAtMs = nextDueAtMs,
                        onRefreshDue = { refreshTick++ },
                        imagesByCard = imagesByCard,
                        imageFileProvider = vm::getImageFile,
                        previewProvider = vm::previewIntervals,
                        timerEnabled = timerEnabled,
                        timerDurationSec = timerDurationSec,
                        onToggleTimer = vm::setTimerEnabled,
                        onSelectTimerDuration = vm::setTimerDurationSec,
                        onRecordReview = vm::recordReview,
                        onRecordCramPractice = { c -> vm.recordCramPractice(c.id) },
                        onToggleFavorite = vm::toggleCardFavorite,
                        onFinish = { navController.popBackStack() }
                    )
                }
            }
        }
    }

    if (showSyncStatusDialog) {
        val lastSyncText = driveStatus.lastSyncedAt?.let {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
        } ?: "Never"
        val lastBackupText = driveStatus.lastSuccessfulBackupAt?.let {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
        } ?: "Never"
        AlertDialog(
            onDismissRequest = { showSyncStatusDialog = false },
            title = { Text("Sync Status: ${driveStatus.syncState.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(driveStatus.statusText, style = MaterialTheme.typography.bodyMedium)
                    Text("Last Google Drive sync: $lastSyncText", style = MaterialTheme.typography.bodySmall)
                    Text("Last dated backup: $lastBackupText", style = MaterialTheme.typography.bodySmall)
                    if (!driveStatus.isConnected) {
                        Text(
                            "Changes are safely stored locally. Connect a Google Drive folder in Settings to enable automatic cloud sync.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    driveStatus.lastSyncError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                if (driveStatus.isConnected) {
                    TextButton(
                        onClick = {
                            vm.backupToGoogleDriveNow()
                            showSyncStatusDialog = false
                        },
                        enabled = !driveStatus.isSyncing && !driveStatus.isRestoring
                    ) { Text("Backup Now") }
                } else {
                    TextButton(
                        onClick = {
                            showSyncStatusDialog = false
                            navController.navigate(RushRoutes.SETTINGS) { launchSingleTop = true }
                        }
                    ) { Text("Settings") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showSyncStatusDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun SyncStatusTopBarButton(
    syncState: SyncState,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "sync_spin")
    val angle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sync_angle"
    )
    val (icon, tint) = when (syncState) {
        SyncState.SAVED -> Icons.Filled.CloudQueue to MaterialTheme.colorScheme.onSurfaceVariant
        SyncState.SYNCING -> Icons.Filled.Sync to MaterialTheme.colorScheme.primary
        SyncState.SYNCED -> Icons.Filled.CloudDone to MaterialTheme.colorScheme.primary
        SyncState.PENDING -> Icons.Filled.CloudOff to MaterialTheme.colorScheme.tertiary
        SyncState.ERROR -> Icons.Filled.ErrorOutline to MaterialTheme.colorScheme.error
    }
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = "Sync status: ${syncState.label}",
            tint = tint,
            modifier = if (syncState == SyncState.SYNCING) Modifier.rotate(angle) else Modifier
        )
    }
}
