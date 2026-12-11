package com.rush.flashcards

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
            RushTheme(themeMode = themeMode) { RushAppShell(vm) }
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
    val favoriteDecks by vm.favoriteDecks.collectAsState()
    val recentDecks by vm.recentlyStudied.collectAsState()
    val categories by vm.categories.collectAsState()
    val history by vm.recentHistory.collectAsState()
    val totalReviews by vm.totalReviews.collectAsState()
    val knownReviews by vm.knownReviews.collectAsState()
    val deletedDecks by vm.deletedDecks.collectAsState()
    val deletedCards by vm.deletedCards.collectAsState()
    val deletedCategories by vm.deletedCategories.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val statusMessage by vm.statusMessage.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val searchResults by vm.searchResults.collectAsState()
    val inspectedBackup by vm.inspectedBackup.collectAsState()
    val isImporting by vm.isImporting.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val canRedo by vm.canRedo.collectAsState()

    var pendingExportDeckId by remember { mutableStateOf<String?>(null) }

    val exportAllLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> uri?.let { vm.exportAllBackup(it) } }

    val exportSingleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val deckId = pendingExportDeckId
        if (uri != null && deckId != null) vm.exportSingleDeckBackup(deckId, uri)
    }

    val importApkjLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { vm.inspectBackupUri(it) } }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearStatusMessage()
        }
    }

    val drawerItems = listOf(
        Triple(RushRoutes.HOME, "Home", Icons.Filled.Home),
        Triple(RushRoutes.ALL_DECKS, "All Decks", Icons.Filled.Style),
        Triple(RushRoutes.CATEGORIES, "Categories", Icons.Filled.Folder),
        Triple(RushRoutes.FAVORITES, "Favorites", Icons.Filled.Star),
        Triple(RushRoutes.RECENTLY_STUDIED, "Recently Studied", Icons.Filled.History),
        Triple(RushRoutes.HISTORY, "Statistics", Icons.Filled.Insights),
        Triple(RushRoutes.IMPORT, "IMPORT", Icons.Filled.Download),
        Triple(RushRoutes.TRASH, "Trash Bin", Icons.Filled.Delete),
        Triple(RushRoutes.SETTINGS, "Settings", Icons.Filled.Settings)
    )

    val currentBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStack?.destination?.route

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
                        allDecks = allDecks,
                        favoriteDecks = favoriteDecks,
                        recentDecks = recentDecks,
                        totalReviews = totalReviews,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
                        onToggleFavorite = vm::toggleDeckFavorite,
                        onNavigateImport = { navController.navigate(RushRoutes.IMPORT) },
                        onNavigateAllDecks = { navController.navigate(RushRoutes.ALL_DECKS) }
                    )
                }
                composable(RushRoutes.ALL_DECKS) {
                    AllDecksScreen(
                        decks = allDecks,
                        categories = categories,
                        onCreateDeck = vm::createDeck,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
                        onToggleFavorite = vm::toggleDeckFavorite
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
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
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
                        onToggleFavorite = vm::toggleDeckFavorite
                    )
                }
                composable(RushRoutes.HISTORY) {
                    LearningHistoryScreen(history = history, totalReviews = totalReviews, knownReviews = knownReviews)
                }
                composable(RushRoutes.IMPORT) {
                    ImportScreen(
                        isImporting = isImporting,
                        inspectedBackup = inspectedBackup,
                        onImportQuizletUrl = { url, customTitle ->
                            vm.importQuizletUrl(url, customTitle) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onImportManualText = { title, text ->
                            vm.importManualText(title, text) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onPickApkjFile = { importApkjLauncher.launch(arrayOf("*/*")) },
                        onConfirmRestore = vm::restoreBackup,
                        onCancelRestore = vm::clearInspectedBackup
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
                        onPermanentDeleteCategory = vm::permanentlyDeleteCategory
                    )
                }
                composable(RushRoutes.SETTINGS) {
                    SettingsScreen(
                        themeMode = themeMode,
                        onSetThemeMode = vm::setThemeMode,
                        onExportAllBackup = { exportAllLauncher.launch("rush-backup.apkj") }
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
                    val cards by vm.observeCards(deckId).collectAsState(initial = emptyList())
                    DeckDetailScreen(
                        deck = deck,
                        cards = cards,
                        categories = categories,
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(deckId)) },
                        onAddCard = { f, b -> vm.addCard(deckId, f, b) },
                        onToggleCardFavorite = vm::toggleCardFavorite,
                        onDeleteCard = vm::deleteCard,
                        onRenameDeck = { vm.renameDeck(deckId, it) },
                        onAssignCategory = { vm.assignDeckCategory(deckId, it) },
                        onExportDeck = {
                            pendingExportDeckId = deckId
                            val safeName = (deck?.title ?: "deck").replace(Regex("[^a-zA-Z0-9_-]"), "_")
                            exportSingleLauncher.launch("$safeName.apkj")
                        },
                        onDeleteDeck = {
                            vm.deleteDeck(deckId)
                            navController.popBackStack()
                        }
                    )
                }
                composable(RushRoutes.REVIEWER) { entry ->
                    val deckId = entry.arguments?.getString("deckId") ?: return@composable
                    val rawCards by vm.observeCards(deckId).collectAsState(initial = emptyList())
                    val queue = remember(rawCards.size) { vm.buildQueue(rawCards) }
                    ReviewerScreen(
                        cards = queue,
                        previewProvider = vm::previewIntervals,
                        onRecordReview = vm::recordReview,
                        onToggleFavorite = vm::toggleCardFavorite,
                        onFinish = { navController.popBackStack() }
                    )
                }
                composable(RushRoutes.REVIEW_FAVORITES) {
                    val favHits by vm.observeFavoriteCards("").collectAsState(initial = emptyList())
                    val favCards = remember(favHits.size) { favHits.map { it.card } }
                    ReviewerScreen(
                        cards = favCards,
                        previewProvider = vm::previewIntervals,
                        onRecordReview = vm::recordReview,
                        onToggleFavorite = vm::toggleCardFavorite,
                        onFinish = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
