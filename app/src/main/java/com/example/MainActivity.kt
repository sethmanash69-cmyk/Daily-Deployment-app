package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.authStateFlow
import com.example.auth.signOutUser
import com.example.data.DeploymentRepository
import com.example.ui.AuthScreen
import com.example.ui.DeploymentEditorSheet
import com.example.ui.DutyBoardScreen
import com.example.ui.DutyDeployViewModel
import com.example.ui.MainTab
import com.example.ui.ScheduleDatesScreen
import com.example.ui.UiState
import com.example.ui.UploadRosterScreen
import com.example.ui.theme.DutyDeployTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DutyDeployTheme {
                AppNavigation()
            }
        }
    }
}

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { /* AuthStateListener drives transition reactively */ })
    } else {
        key(user.uid) {
            DutyDeployWorkspace(
                currentUserId = user.uid,
                userDisplayName = user.displayName ?: user.email ?: ""
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DutyDeployWorkspace(
    currentUserId: String,
    userDisplayName: String
) {
    val viewModel: DutyDeployViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                DutyDeployViewModel(DeploymentRepository(db), currentUserId)
            }
        }
    )

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val boardState by viewModel.boardState.collectAsStateWithLifecycle()
    val filterState by viewModel.filterState.collectAsStateWithLifecycle()
    val uploadInputText by viewModel.uploadInputText.collectAsStateWithLifecycle()
    val parsedUploadPreview by viewModel.parsedUploadPreview.collectAsStateWithLifecycle()
    val isMutating by viewModel.isMutating.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val isEditorOpen by viewModel.isEditorOpen.collectAsStateWithLifecycle()
    val editingEntry by viewModel.editingEntry.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showSignOutDialog by remember { mutableStateOf(false) }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    // Back press on secondary tabs returns cleanly to the Today Board
    BackHandler(enabled = activeTab != MainTab.TODAY_BOARD) {
        viewModel.selectTab(MainTab.TODAY_BOARD)
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text(stringResource(R.string.sign_out_confirm_title)) },
            text = { Text(stringResource(R.string.sign_out_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        signOutUser(credentialManager, scope)
                    },
                    modifier = Modifier.testTag("confirm_sign_out_button")
                ) {
                    Text(stringResource(R.string.sign_out))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (isEditorOpen) {
        DeploymentEditorSheet(
            initialEntry = editingEntry,
            defaultDate = filterState.selectedDate,
            isSaving = isMutating,
            onDismiss = { viewModel.dismissEditor() },
            onSave = { draft -> viewModel.saveEntry(draft) }
        )
    }

    val existingCountsByDate = (boardState as? UiState.Success)?.data?.existingCountsByDate ?: emptyMap()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_subtitle),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        if (userDisplayName.isNotBlank()) {
                            Text(
                                text = userDisplayName.substringBefore("@"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(end = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = { showSignOutDialog = true },
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = stringResource(R.string.sign_out)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = stringResource(tabLabelRes(tab))
                                    )
                                },
                                label = { Text(stringResource(tabLabelRes(tab))) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (activeTab == MainTab.TODAY_BOARD) {
                    ExtendedFloatingActionButton(
                        onClick = { viewModel.openNewEntryEditor() },
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null
                            )
                        },
                        text = { Text(stringResource(R.string.add_duty)) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("add_duty_fab")
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail {
                        MainTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = stringResource(tabLabelRes(tab))
                                    )
                                },
                                label = { Text(stringResource(tabLabelRes(tab))) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                when (activeTab) {
                    MainTab.TODAY_BOARD -> {
                        DutyBoardScreen(
                            boardState = boardState,
                            filterState = filterState,
                            onStepDate = viewModel::stepDate,
                            onSelectDate = viewModel::selectDate,
                            onJumpToToday = viewModel::jumpToToday,
                            onSearchChange = viewModel::updateSearchQuery,
                            onSelectShift = viewModel::selectShiftFilter,
                            onAddClick = viewModel::openNewEntryEditor,
                            onEditClick = viewModel::openEditEntryEditor,
                            onDeleteConfirm = viewModel::deleteEntry,
                            onNavigateUpload = { viewModel.selectTab(MainTab.UPLOAD_ROSTER) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    MainTab.UPLOAD_ROSTER -> {
                        UploadRosterScreen(
                            inputText = uploadInputText,
                            parsedPreview = parsedUploadPreview,
                            existingCountsByDate = existingCountsByDate,
                            isUploading = isMutating,
                            onInputChange = viewModel::updateUploadInputText,
                            onLoadSample = viewModel::loadSampleUploadTemplate,
                            onUploadClick = viewModel::uploadParsedRoster,
                            onImportMessage = viewModel::postMessage,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    MainTab.ALL_DATES -> {
                        ScheduleDatesScreen(
                            boardState = boardState,
                            onSelectDateToView = viewModel::openDateOnBoard,
                            onClearDateConfirm = viewModel::clearDateRoster,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

private fun tabLabelRes(tab: MainTab): Int = when (tab) {
    MainTab.TODAY_BOARD -> R.string.nav_board
    MainTab.UPLOAD_ROSTER -> R.string.nav_upload
    MainTab.ALL_DATES -> R.string.nav_schedule
}

private fun tabIcon(tab: MainTab, selected: Boolean) = when (tab) {
    MainTab.TODAY_BOARD -> if (selected) Icons.Filled.FactCheck else Icons.Outlined.FactCheck
    MainTab.UPLOAD_ROSTER -> if (selected) Icons.Filled.UploadFile else Icons.Outlined.UploadFile
    MainTab.ALL_DATES -> if (selected) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth
}
