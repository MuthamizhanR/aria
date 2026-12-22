package com.solstice.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.solstice.app.ui.screens.BodyScaleScreen
import com.solstice.app.ui.screens.CompanionScreen
import com.solstice.app.ui.screens.HomeDestination
import com.solstice.app.ui.screens.HomeScreen
import com.solstice.app.ui.screens.NutritionFitnessScreen
import com.solstice.app.ui.screens.PerficeInsightsScreen
import com.solstice.app.ui.screens.RehabMedsScreen
import com.solstice.app.ui.screens.ScanScreen
import com.solstice.app.ui.screens.SettingsDialog
import com.solstice.app.ui.screens.SleepMindScreen
import com.solstice.app.ui.screens.SolsticeAppLockOverlay
import com.solstice.app.ui.screens.SolsticeOnboardingOverlay
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.ui.theme.SolsticeTheme
import com.solstice.app.viewmodel.SolsticeUiState
import com.solstice.app.viewmodel.SolsticeViewModel

private data class SolsticeNavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val primaryNavItems = listOf(
    SolsticeNavItem("Aria", Icons.Rounded.Favorite, Icons.Outlined.FavoriteBorder, "nav_aria"),
    SolsticeNavItem("Home", Icons.Rounded.Dashboard, Icons.Outlined.Dashboard, "nav_home")
)

@Composable
fun SolsticeApp(viewModel: SolsticeViewModel) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val firebaseAuth = remember(context) {
        com.solstice.app.data.cloud.FirebaseSafeRuntime.authOrNull(context)
    }

    // Live Firebase Auth state observation (single source of truth for Cloud Firestore & Admin gates)
    var currentUser by remember(firebaseAuth) { mutableStateOf(firebaseAuth?.currentUser) }
    var silentSignInAttempted by remember(firebaseAuth) { mutableStateOf(false) }
    var localRecoveryBypass by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(firebaseAuth) {
        if (firebaseAuth == null) {
            viewModel.onFirebaseUserChanged(null)
            onDispose { }
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                val u = auth.currentUser
                currentUser = u
                viewModel.onFirebaseUserChanged(u)
            }
            firebaseAuth.addAuthStateListener(listener)
            viewModel.onFirebaseUserChanged(firebaseAuth.currentUser)
            onDispose {
                firebaseAuth.removeAuthStateListener(listener)
            }
        }
    }

    LaunchedEffect(firebaseAuth, currentUser, silentSignInAttempted) {
        if (firebaseAuth != null && currentUser == null && !silentSignInAttempted) {
            silentSignInAttempted = true
            val silentUser = com.solstice.app.ui.screens.GoogleAuthHelper.trySilentSignIn(context)
            if (silentUser != null) {
                currentUser = silentUser
                viewModel.onFirebaseUserChanged(silentUser)
            }
        }
    }

    SolsticeTheme(darkTheme = state.darkTheme) {
        val signedInUser = currentUser
        if (firebaseAuth != null && signedInUser == null && !localRecoveryBypass) {
            com.solstice.app.ui.screens.SolsticeAuthScreen(
                onSignedIn = { user ->
                    currentUser = user
                    viewModel.onFirebaseUserChanged(user)
                },
                onContinueLocalRecovery = {
                    localRecoveryBypass = true
                    viewModel.onFirebaseUserChanged(null)
                }
            )
        } else {
            // Scope all remembered UI state to the authenticated user's UID (or local session when CI build has no google-services.json)
            key(signedInUser?.uid ?: "local_device_session") {
                SolsticeSignedInShell(
                    state = state,
                    viewModel = viewModel
                )
            }
        }
    }
}

@Composable
private fun SolsticeSignedInShell(
    state: SolsticeUiState,
    viewModel: SolsticeViewModel
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // Companion is Tab 0, Home Hub is Tab 1
    var homeDestinationName by rememberSaveable { mutableStateOf(HomeDestination.HUB.name) }
        val homeDestination = remember(homeDestinationName) {
            runCatching { HomeDestination.valueOf(homeDestinationName) }.getOrDefault(HomeDestination.HUB)
        }
        var showSettings by remember { mutableStateOf(false) }
        val snackbarHostState = remember { SnackbarHostState() }

        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            viewModel.refreshLiveSignals()
        }

        // Back stack: Tracker Screen -> Home Hub -> Companion
        BackHandler(enabled = selectedTab == 1 && homeDestination != HomeDestination.HUB) {
            homeDestinationName = HomeDestination.HUB.name
        }
        BackHandler(enabled = selectedTab == 1 && homeDestination == HomeDestination.HUB) {
            selectedTab = 0
        }

        LaunchedEffect(state.statusBanner) {
            val msg = state.statusBanner
            if (msg != null) {
                snackbarHostState.showSnackbar(msg)
                viewModel.clearStatusBanner()
            }
        }

        if (state.settings.appLockEnabled && !state.isAppUnlocked) {
            SolsticeAppLockOverlay(
                selectedAvatar = state.settings.selectedAvatar,
                onUnlocked = viewModel::unlockApp
            )
            return
        }

        if (!state.settings.onboardingCompleted) {
            SolsticeOnboardingOverlay(
                initialName = state.settings.userName,
                initialFractureSite = state.settings.fractureSite,
                selectedAvatar = state.settings.selectedAvatar,
                companionDisplayName = state.settings.activeCompanionDisplayName,
                onComplete = viewModel::completeOnboarding,
                onSkip = {
                    viewModel.updateSettings { it.copy(onboardingCompleted = true) }
                }
            )
            return
        }

        if (state.showPrivacyConsentDialog) {
            com.solstice.app.ui.screens.PrivacyConsentDialog(
                initialAnalyticsConsent = state.cloudUserProfile?.analyticsConsent ?: false,
                initialChatAdaptationConsent = state.cloudUserProfile?.chatAdaptationConsent ?: false,
                onSave = viewModel::savePrivacyConsent
            )
        }

        val pendingDriveAuthIntent by viewModel.pendingDriveAuthIntent.collectAsStateWithLifecycle()
        val pendingVaultRecovery by viewModel.pendingVaultRecovery.collectAsStateWithLifecycle()
        val updateState by viewModel.updateState.collectAsStateWithLifecycle()

        pendingVaultRecovery?.let { recovery ->
            var enteredSecret by remember(recovery) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = viewModel::dismissVaultRecoveryPrompt,
                title = { Text("Decrypt & Restore Memories", fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = recovery.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        androidx.compose.material3.OutlinedTextField(
                            value = enteredSecret,
                            onValueChange = { enteredSecret = it },
                            label = { Text("Vault Passphrase or Backup Gmail") },
                            placeholder = { Text("e.g. your passphrase or gmail@gmail.com") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vault_recovery_passphrase_input")
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.submitVaultRecoveryPassphrase(enteredSecret) },
                        modifier = Modifier.testTag("vault_recovery_submit_button")
                    ) {
                        Text("Decrypt & Restore")
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissVaultRecoveryPrompt) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showSettings) {
            SettingsDialog(
                settings = state.settings,
                onDismiss = { showSettings = false },
                onSave = viewModel::updateSettings,
                onTestChatApi = viewModel::testDedicatedChatApi,
                onSyncDriveApi = viewModel::syncEncryptedVaultToDriveApi,
                onRestoreDriveApi = { viewModel.restoreEncryptedVaultFromDriveApi() },
                onGoogleAccountSelected = viewModel::setGoogleAccount,
                availableNimModels = state.availableNimModels,
                isFetchingNimModels = state.isFetchingNimModels,
                onFetchNimModels = viewModel::fetchLiveNimModels,
                onExportVaultUri = viewModel::exportEncryptedVaultToUri,
                onRestoreVaultUri = { uri -> viewModel.restoreEncryptedVaultFromUri(uri) },
                onExportChatUri = viewModel::exportChatTranscriptToUri,
                pendingDriveAuthIntent = pendingDriveAuthIntent,
                onConsumeDriveAuthIntent = viewModel::consumePendingDriveAuthIntent,
                onDriveAuthConsentResult = viewModel::onDriveOAuthConsentResult,
                onAuthorizeDriveCloud = viewModel::authorizeGoogleDriveCloud,
                onUnlinkDriveVault = viewModel::unlinkDriveVaultFile,
                updateState = updateState,
                onCheckForUpdate = { repoSlug, token ->
                    viewModel.checkForAppUpdate(
                        silent = false,
                        overrideRepoSlug = repoSlug,
                        overrideToken = token
                    )
                },
                isPreviewingVoice = state.isPreviewingVoice,
                onPreviewVoice = viewModel::previewCompanionVoice,
                cloudUserProfile = state.cloudUserProfile,
                relationshipProgress = state.relationshipProgress,
                onSwitchCompanion = viewModel::switchCompanionProfile,
                onSavePrivacyConsent = viewModel::savePrivacyConsent,
                onEraseCloudTelemetry = viewModel::eraseCloudTelemetryAndSamples,
                onResetCompanionWarmth = viewModel::resetCompanionWarmthAndWifeMode,
                onSignOut = {
                    showSettings = false
                    viewModel.signOutFirebase(context)
                }
            )
        }

        when (val uState = updateState) {
            is com.solstice.app.domain.AppUpdateState.Available,
            is com.solstice.app.domain.AppUpdateState.Downloading,
            is com.solstice.app.domain.AppUpdateState.ReadyToInstall -> {
                val info = when (uState) {
                    is com.solstice.app.domain.AppUpdateState.Available -> uState.info
                    is com.solstice.app.domain.AppUpdateState.Downloading -> uState.info
                    is com.solstice.app.domain.AppUpdateState.ReadyToInstall -> uState.info
                    else -> null
                }
                if (info != null) {
                    val isDownloading = uState is com.solstice.app.domain.AppUpdateState.Downloading
                    val progressPct = (uState as? com.solstice.app.domain.AppUpdateState.Downloading)?.progressPercent ?: 0
                    val isReady = uState is com.solstice.app.domain.AppUpdateState.ReadyToInstall
                    val sizeMbLabel = if (info.apkSizeBytes > 0L) {
                        " · %.1f MB".format(info.apkSizeBytes / (1024f * 1024f))
                    } else ""
                    AlertDialog(
                        onDismissRequest = { if (!isDownloading) viewModel.dismissUpdateDialog() },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = "Solstice update available",
                                tint = ext.companionRose
                            )
                        },
                        title = {
                            Text(
                                text = if (isReady) "Update Ready to Install" else "Solstice ${info.tagName} Available",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Version ${info.versionName}${if (info.versionCode > 0) " (Build ${info.versionCode})" else ""}$sizeMbLabel",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ext.companionRose
                                )
                                Text(
                                    text = info.releaseNotes.take(420),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (isDownloading) {
                                    Spacer(Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = { (progressPct / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "Downloading update... $progressPct%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = { viewModel.downloadAndInstallUpdate() },
                                enabled = !isDownloading,
                                modifier = Modifier.testTag("install_app_update_button")
                            ) {
                                Text(
                                    when {
                                        isDownloading -> "Downloading..."
                                        isReady -> "Install Now"
                                        else -> "Download & Install"
                                    }
                                )
                            }
                        },
                        dismissButton = {
                            if (!isDownloading) {
                                TextButton(
                                    onClick = viewModel::dismissUpdateDialog,
                                    modifier = Modifier.testTag("dismiss_app_update_button")
                                ) {
                                    Text("Later")
                                }
                            }
                        }
                    )
                }
            }
            else -> Unit
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isTablet = maxWidth >= 720.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!isTablet) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            windowInsets = WindowInsets.navigationBars,
                            tonalElevation = 0.dp
                        ) {
                            primaryNavItems.forEachIndexed { idx, item ->
                                val selected = selectedTab == idx
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (idx == 1 && selectedTab == 1) {
                                            homeDestinationName = HomeDestination.HUB.name
                                        }
                                        selectedTab = idx
                                    },
                                    modifier = Modifier.testTag(item.testTag),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = { Text(if (idx == 0) state.settings.activeCompanionDisplayName else item.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = if (idx == 0) ext.companionRose else MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = if (idx == 0) ext.companionRose else MaterialTheme.colorScheme.primary,
                                        indicatorColor = if (idx == 0) ext.companionRose.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer
                                    )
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
                    if (isTablet) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            primaryNavItems.forEachIndexed { idx, item ->
                                val selected = selectedTab == idx
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        if (idx == 1 && selectedTab == 1) {
                                            homeDestinationName = HomeDestination.HUB.name
                                        }
                                        selectedTab = idx
                                    },
                                    modifier = Modifier.testTag(item.testTag),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = if (idx == 0) state.settings.activeCompanionDisplayName else item.label
                                        )
                                    },
                                    label = { Text(if (idx == 0) state.settings.activeCompanionDisplayName else item.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = if (idx == 0) ext.companionRose else MaterialTheme.colorScheme.onPrimaryContainer,
                                        indicatorColor = if (idx == 0) ext.companionRose.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer
                                    )
                                )
                            }
                        }
                        VerticalDivider(color = ext.glassStroke)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        AnimatedContent(
                            targetState = if (selectedTab == 0) "ARIA" else homeDestination.name,
                            transitionSpec = {
                                val enteringChat = targetState == "ARIA"
                                val slideSpec = spring<androidx.compose.ui.unit.IntOffset>(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                                (slideInHorizontally(animationSpec = slideSpec) { fullWidth ->
                                    if (enteringChat) -fullWidth / 10 else fullWidth / 10
                                } + fadeIn(animationSpec = tween(170))) togetherWith
                                    (slideOutHorizontally(animationSpec = slideSpec) { fullWidth ->
                                        if (enteringChat) fullWidth / 12 else -fullWidth / 12
                                    } + fadeOut(animationSpec = tween(140)))
                            },
                            label = "solstice_route_motion"
                        ) { routeKey ->
                            when (routeKey) {
                                "ARIA" -> AriaCompanionHost(
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenSettings = { showSettings = true },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .widthIn(max = 860.dp)
                                )

                                HomeDestination.NUTRITION.name -> NutritionFitnessScreen(
                                    state = state,
                                    onBack = { homeDestinationName = HomeDestination.HUB.name },
                                    onLogQuickPreset = viewModel::logQuickMealPreset,
                                    onLogCustomMeal = viewModel::logCustomMeal,
                                    onLogWaterGlass = { viewModel.logWaterGlass() },
                                    onDeleteMeal = viewModel::deleteMealLog,
                                    onLogWorkout = viewModel::logWorkout,
                                    onDeleteWorkout = viewModel::deleteWorkoutLog,
                                    modifier = Modifier.fillMaxSize()
                                )

                                HomeDestination.BODY_SCALE.name -> BodyScaleScreen(
                                    state = state,
                                    onBack = { homeDestinationName = HomeDestination.HUB.name },
                                    onLogMeasurement = viewModel::logBodyMeasurement,
                                    onDeleteMeasurement = viewModel::deleteBodyMeasurement,
                                    modifier = Modifier.fillMaxSize()
                                )

                                HomeDestination.DOSEZY_MEDS.name -> RehabMedsScreen(
                                    state = state,
                                    isTablet = isTablet,
                                    onToggleMedication = viewModel::toggleMedicationTaken,
                                    onSnoozeMedication = viewModel::snoozeMedication15m,
                                    onSkipMedication = viewModel::skipMedicationToday,
                                    onRefillMedication = { viewModel.refillMedication(it) },
                                    onAddMedication = viewModel::addMedication,
                                    onDeleteMedication = viewModel::deleteMedication,
                                    onLogRehabSession = viewModel::logRehabSession,
                                    onUpdateRehabPhase = { phaseId ->
                                        viewModel.updateSettings { it.copy(rehabPhase = phaseId) }
                                    },
                                    onBack = { homeDestinationName = HomeDestination.HUB.name },
                                    modifier = Modifier.fillMaxSize()
                                )

                                HomeDestination.MOODIARY.name, HomeDestination.SANCTUARY.name -> SleepMindScreen(
                                    state = state,
                                    isTablet = isTablet,
                                    onLogSleep = viewModel::logSleep,
                                    onLogFocusSession = viewModel::logFocusSession,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onImportMoodUri = viewModel::importMoodDiaryUri,
                                    onLogQuickMood = viewModel::logQuickMood,
                                    onLogRichMood = viewModel::logRichMoodEntry,
                                    onDeleteMoodEntry = viewModel::deleteMoodEntry,
                                    onSyncMoodiaryMcp = viewModel::syncMoodiaryLocalMcp,
                                    onImportPhotoMemory = viewModel::importGooglePhotoToMemory,
                                    onLogSanctuarySearch = viewModel::logSanctuaryThoughtOrSearch,
                                    onToggleFeedLike = viewModel::toggleFeedLike,
                                    onDeleteFeedPost = viewModel::deleteFeedPost,
                                    onUpdateMemory = viewModel::updateMemoryNode,
                                    onDeleteMemory = viewModel::deleteMemoryNode,
                                    onExportEncryptedVault = viewModel::exportEncryptedVaultToUri,
                                    onRestoreEncryptedVault = { uri -> viewModel.restoreEncryptedVaultFromUri(uri) },
                                    onSyncDriveApi = viewModel::syncEncryptedVaultToDriveApi,
                                    onRestoreDriveApi = { viewModel.restoreEncryptedVaultFromDriveApi() },
                                    initialSubTab = if (routeKey == HomeDestination.SANCTUARY.name) 2 else 1,
                                    onBack = { homeDestinationName = HomeDestination.HUB.name },
                                    modifier = Modifier.fillMaxSize()
                                )

                                HomeDestination.PERFICE.name -> PerficeInsightsScreen(
                                    state = state,
                                    onBack = { homeDestinationName = HomeDestination.HUB.name },
                                    onAddTracker = viewModel::addCustomTracker,
                                    onDeleteTracker = viewModel::deleteCustomTracker,
                                    onLogEntry = viewModel::logCustomTrackerEntry,
                                    onDeleteEntry = viewModel::deleteCustomTrackerEntry,
                                    modifier = Modifier.fillMaxSize()
                                )

                                HomeDestination.DAILY_SCAN.name -> ScanScreen(
                                    state = state,
                                    isTablet = isTablet,
                                    onPhotoCaptured = viewModel::analyzeCapturedPhoto,
                                    onDeleteScan = viewModel::deleteBodyScan,
                                    onBack = { homeDestinationName = HomeDestination.HUB.name },
                                    modifier = Modifier.fillMaxSize()
                                )

                                else -> HomeScreen(
                                    state = state,
                                    isTablet = isTablet,
                                    onOpenAria = { selectedTab = 0 },
                                    onOpenDestination = { dest -> homeDestinationName = dest.name },
                                    onSyncDriveNow = viewModel::syncEncryptedVaultToDriveApi,
                                    onToggleHabit = viewModel::toggleHabit,
                                    onAddHabit = viewModel::addDailyHabit,
                                    onDeleteHabit = viewModel::deleteDailyHabit,
                                    onOpenSettings = { showSettings = true },
                                    onToggleTheme = viewModel::toggleDarkTheme,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }

                    // Persistent Aria side-pane on wide tablets when viewing Home or any tracker
                    if (isTablet && selectedTab != 0) {
                        VerticalDivider(color = ext.glassStroke)
                        AriaCompanionHost(
                            state = state,
                            viewModel = viewModel,
                            onOpenSettings = { showSettings = true },
                            modifier = Modifier
                                .width(380.dp)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }

        val identityPack by viewModel.identityPack.collectAsStateWithLifecycle()
        val videoCallMode by viewModel.videoCallMode.collectAsStateWithLifecycle()
        com.solstice.app.ui.screens.AriaVideoCallOverlay(
            mode = videoCallMode,
            state = state,
            pack = identityPack,
            onAcceptCall = viewModel::acceptIncomingVideoCall,
            onDeclineCall = viewModel::declineIncomingVideoCall,
            onEndCall = { secs, lines -> viewModel.endVideoCall(secs, lines) },
            onSendVoiceText = viewModel::sendMessageToAria
        )
}

@Composable
private fun AriaCompanionHost(
    state: SolsticeUiState,
    viewModel: SolsticeViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val identityPack by viewModel.identityPack.collectAsStateWithLifecycle()
    CompanionScreen(
        state = state,
        onSendMessage = viewModel::sendMessageToAria,
        onSendPhotoMessage = viewModel::sendPhotoMessageToAria,
        onRetryMessage = viewModel::retryCompanionMessage,
        onDeleteMessage = viewModel::deleteCompanionMessage,
        onClearChat = viewModel::clearCompanionChat,
        onTriggerCheckIn = viewModel::generateActiveIntervention,
        onSelectAvatar = viewModel::selectAvatar,
        onToggleVoiceAutoSpeak = { enabled ->
            viewModel.updateSettings { it.copy(ariaVoiceAutoSpeak = enabled) }
        },
        onConsumeSpeech = viewModel::consumeLastAriaSpeech,
        onOpenSettings = onOpenSettings,
        onToggleTheme = viewModel::toggleDarkTheme,
        onSelectModel = viewModel::selectCompanionModel,
        onToggleSmartRouting = viewModel::toggleSmartModelRouting,
        onFetchNimModels = viewModel::fetchLiveNimModels,
        identityPack = identityPack,
        onImportIdentityPack = viewModel::importAriaIdentityPack,
        onStartVideoCall = viewModel::startVideoCall,
        onTestIncomingCall = viewModel::triggerIncomingVideoCall,
        onSendDocumentMessage = viewModel::sendDocumentToAria,
        onImportExternalMemory = viewModel::importExternalAiMemoryUri,
        onLoadOlderMessages = viewModel::loadOlderCompanionMessages,
        onSelectVoice = viewModel::selectCompanionVoice,
        onPreviewVoice = viewModel::previewCompanionVoice,
        onDraftChanged = viewModel::updateChatDraft,
        onSetReplyingTo = viewModel::setReplyingTo,
        onToggleReaction = viewModel::toggleMessageReaction,
        onTogglePin = viewModel::toggleMessagePinned,
        onToggleStar = viewModel::toggleMessageStarred,
        onDismissLockScreenBanner = viewModel::dismissLockScreenCallBanner,
        onSendUserVoiceNote = viewModel::sendUserVoiceNote,
        onAcceptProposal = viewModel::acceptMarriageProposal,
        onDeclineProposal = viewModel::declineMarriageProposal,
        onDismissMilestoneBanner = viewModel::dismissMilestoneBanner,
        onSaveAdminCotConfig = viewModel::saveAdminCotConfig,
        modifier = modifier
    )
}
