package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.configureAppCheck
import com.example.core.signOutUser
import com.example.data.InferenceEngine
import com.example.data.KolistefreRepository
import com.example.data.LocalPreferences
import com.example.ui.KolistefreViewModel
import com.example.ui.screens.AgentScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ModelsScreen
import com.example.ui.screens.OpsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.KolistefreTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private data class NavTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val APP_TABS = listOf(
    NavTab("Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    NavTab("Chat", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_chat"),
    NavTab("Agent", Icons.Rounded.SmartToy, Icons.Outlined.SmartToy, "nav_agent"),
    NavTab("Studio", Icons.Rounded.Code, Icons.Outlined.Code, "nav_studio"),
    NavTab("Models", Icons.Rounded.Memory, Icons.Outlined.Memory, "nav_models")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure App Check with launch intent before any UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val localPrefs = remember(context) { LocalPreferences(context.applicationContext) }
            val darkMode by localPrefs.darkModeFlow.collectAsStateWithLifecycle(initialValue = true)

            KolistefreTheme(darkTheme = darkMode) {
                KolistefreAppRoot(localPrefs = localPrefs)
            }
        }
    }
}

@Composable
private fun KolistefreAppRoot(localPrefs: LocalPreferences) {
    var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedWorkspace(
                currentUser = user,
                localPrefs = localPrefs
            )
        }
    }
}

@Composable
private fun AuthenticatedWorkspace(
    currentUser: FirebaseUser,
    localPrefs: LocalPreferences
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: KolistefreViewModel = viewModel(
        key = currentUser.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) { "APPLICATION_KEY missing" }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val repository = KolistefreRepository(db = db, auth = Firebase.auth)
                val inference = InferenceEngine(localPrefs = localPrefs)
                KolistefreViewModel(
                    repository = repository,
                    inferenceEngine = inference,
                    localPrefs = localPrefs,
                    currentUserId = currentUser.uid,
                    userDisplayName = currentUser.displayName ?: currentUser.email?.substringBefore("@") ?: "Kolistefre Developer",
                    userEmail = currentUser.email
                )
            }
        }
    )

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var modelsInitialTab by rememberSaveable { mutableIntStateOf(0) }
    var showOpsOverlay by rememberSaveable { mutableStateOf(false) }
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val userDisplayName = currentUser.displayName ?: currentUser.email?.substringBefore("@") ?: "Kolistefre Developer"

    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        APP_TABS.forEachIndexed { idx, tab ->
                            val selected = !showOpsOverlay && selectedTab == idx
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    showOpsOverlay = false
                                    if (idx == 4) modelsInitialTab = 0
                                    selectedTab = idx
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        APP_TABS.forEachIndexed { idx, tab ->
                            val selected = !showOpsOverlay && selectedTab == idx
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    showOpsOverlay = false
                                    if (idx == 4) modelsInitialTab = 0
                                    selectedTab = idx
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                if (showOpsOverlay) {
                    BackHandler { showOpsOverlay = false }
                    Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { showOpsOverlay = false },
                                        modifier = Modifier.testTag("ops_back_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = "Back to dashboard"
                                        )
                                    }
                                    Text(
                                        text = "Account & Settings",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                        OpsScreen(
                            viewModel = viewModel,
                            userName = userDisplayName,
                            userEmail = currentUser.email,
                            onSignOut = {
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    when (selectedTab) {
                        0 -> DashboardScreen(
                            viewModel = viewModel,
                            userName = userDisplayName,
                            onOpenChat = { selectedTab = 1 },
                            onOpenAgent = { selectedTab = 2 },
                            onOpenStudio = { selectedTab = 3 },
                            onOpenProject = { projectId ->
                                viewModel.selectProject(projectId)
                                selectedTab = 3
                            },
                            onOpenModels = {
                                modelsInitialTab = 0
                                selectedTab = 4
                            },
                            onOpenTraining = {
                                modelsInitialTab = 1
                                selectedTab = 4
                            },
                            onOpenOps = { showOpsOverlay = true }
                        )
                        1 -> ChatScreen(
                            viewModel = viewModel,
                            onOpenModelsTab = {
                                modelsInitialTab = 0
                                selectedTab = 4
                            }
                        )
                        2 -> AgentScreen(
                            viewModel = viewModel,
                            onOpenStudio = { selectedTab = 3 }
                        )
                        3 -> StudioScreen(viewModel = viewModel)
                        4 -> ModelsScreen(
                            viewModel = viewModel,
                            initialTab = modelsInitialTab
                        )
                    }
                }
            }
        }
    }
}
