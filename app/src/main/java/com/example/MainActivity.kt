package com.example

import android.content.pm.ActivityInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ai.JarvisAiService
import com.example.data.auth.UserAuthManager
import com.example.data.repository.JarvisVaultRepository
import com.example.data.system.JarvisSystemController
import com.example.data.system.PendingActionConfirmation
import com.example.data.voice.JarvisAudioRecorderAndTts
import com.example.ui.auth.AuthScreen
import com.example.ui.components.BatteryMonitor
import com.example.ui.components.Jarvis3DFuturisticLogo
import com.example.ui.components.JarvisAnimationManager
import com.example.ui.screens.EngineScreen
import com.example.ui.screens.LiveVoiceScreen
import com.example.ui.screens.SkillsScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisRose
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.JarvisViewModel
import com.example.util.configureAppCheck
import com.google.firebase.firestore.FirebaseFirestore
import android.view.WindowManager
import androidx.compose.ui.platform.LocalView

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // CRITICAL: Configure App Check with launch intent BEFORE setContent, ViewModels, or Firebase operations
        configureAppCheck(this, intent)

        // Ensure explicit RGBA_8888 pixel format and default sRGB colorMode to prevent W/HWUI: Unknown dataspace 0
        window.setFormat(PixelFormat.RGBA_8888)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
        }

        // Enable waking and displaying HUD over lockscreen when "Jarvis" wake word triggers
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                JarvisRootApp()
            }
        }
    }
}

enum class JarvisTab(val title: String, val icon: ImageVector) {
    ENGINE("HUD", Icons.Default.Terminal),
    VAULT("Vault", Icons.Default.FolderSpecial),
    SKILLS("Skills", Icons.Default.AutoAwesome),
    VOICE("Voice", Icons.Default.GraphicEq)
}

@Composable
fun JarvisRootApp() {
    val context = LocalContext.current
    val userAuthManager = remember(context) { UserAuthManager(context) }
    val currentUser by userAuthManager.observeAuthState()
        .collectAsStateWithLifecycle(initialValue = userAuthManager.currentUser)

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = {},
            userAuthManager = userAuthManager
        )
    } else {
        val uid = user.uid
        val userEmail = user.email ?: ""
        key(uid) {
            JarvisAuthenticatedShell(
                currentUserId = uid,
                userEmail = userEmail,
                userAuthManager = userAuthManager
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisAuthenticatedShell(
    currentUserId: String,
    userEmail: String,
    userAuthManager: UserAuthManager
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val permissionsManager = remember(context) { com.example.data.system.JarvisPermissionsManager(context) }
    var permissionsState by remember { mutableStateOf(permissionsManager.inspectPermissionsState()) }
    var showPermissionsDialog by rememberSaveable {
        mutableStateOf(permissionsManager.shouldShowFirstLaunchOnboarding())
    }

    val viewModel: JarvisViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                JarvisViewModel(
                    repository = JarvisVaultRepository(app),
                    aiService = JarvisAiService(app),
                    currentUserId = currentUserId,
                    systemController = JarvisSystemController(app),
                    voiceEngine = JarvisAudioRecorderAndTts(app),
                    appContext = app
                )
            }
        }
    )

    // Refresh permissions state whenever user returns from Android Settings (Accessibility / Overlay / Notification Access)
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                permissionsState = permissionsManager.inspectPermissionsState()
                viewModel.refreshHardwareTelemetry()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Unified runtime permission launcher (Microphone, Direct Call, Contacts, Camera, Scoped Storage/Notifications)
    val startupPermissionsLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionsManager.markFirstLaunchOnboardingCompleted()
        permissionsState = permissionsManager.inspectPermissionsState()
        viewModel.refreshHardwareTelemetry()
    }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        val missing = permissionsManager.getMissingRuntimePermissions()
        if (missing.isNotEmpty()) {
            startupPermissionsLauncher.launch(missing)
        }
    }

    if (showPermissionsDialog) {
        com.example.ui.components.JarvisPermissionsInstructionDialog(
            permissionsState = permissionsState,
            onGrantRuntimePermissions = {
                val missing = permissionsManager.getMissingRuntimePermissions()
                if (missing.isNotEmpty()) {
                    startupPermissionsLauncher.launch(missing)
                } else {
                    permissionsManager.openAppDetailsSettings()
                }
            },
            onOpenAccessibilitySettings = {
                permissionsManager.openAccessibilitySettings()
            },
            onOpenOverlaySettings = {
                permissionsManager.openOverlaySettings()
            },
            onOpenNotificationSettings = {
                permissionsManager.openNotificationListenerSettings()
            },
            onDismiss = {
                permissionsManager.markFirstLaunchOnboardingCompleted()
                showPermissionsDialog = false
            }
        )
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val vaultState by viewModel.vaultNotesState.collectAsStateWithLifecycle()
    val skillsState by viewModel.skillsState.collectAsStateWithLifecycle()
    val chatState by viewModel.chatMessagesState.collectAsStateWithLifecycle()
    val cachedVoiceCommands by viewModel.cachedVoiceCommandsState.collectAsStateWithLifecycle()
    val recentTaskHistory by viewModel.recentTaskHistoryState.collectAsStateWithLifecycle()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val selectedTab = JarvisTab.entries[selectedTabIndex]

    if (selectedTabIndex != 0) {
        BackHandler {
            selectedTabIndex = 0
        }
    }

    // Read-Back & Action Confirmation Dialog for External / Destructive Actions (Addendum Section 3)
    val pendingConfirmation = uiState.pendingConfirmation
    if (pendingConfirmation != null) {
        ActionConfirmationDialog(
            confirmation = pendingConfirmation,
            onConfirm = { target, payload -> viewModel.confirmPendingAction(target, payload) },
            onCancel = { viewModel.cancelPendingAction() }
        )
    }

    // 30-Second Voice Calibration & Android BiometricPrompt Verification Utility Dialog
    if (uiState.showVoiceCalibrationDialog) {
        com.example.ui.components.VoiceCalibrationDialog(
            isCalibrating30Sec = uiState.isCalibrating30SecVoice,
            calibrationElapsedSeconds = uiState.calibrationElapsedSeconds,
            calibrationRemainingSeconds = uiState.calibrationRemainingSeconds,
            liveAudioLevel = uiState.recordingAudioLevel,
            isBiometricIdentityVerified = uiState.biometricSecurityState.isIdentityVerifiedSession,
            biometricStatusMessage = uiState.biometricSecurityState.lastAuthStatusMessage,
            calibrationSummary = uiState.calibrationSummary,
            onAuthenticateBiometric = {
                viewModel.authenticateWithBiometricPrompt(context)
            },
            onStart30SecCalibration = {
                val missing = permissionsManager.getMissingRuntimePermissions()
                if (missing.contains(android.Manifest.permission.RECORD_AUDIO)) {
                    startupPermissionsLauncher.launch(arrayOf(android.Manifest.permission.RECORD_AUDIO))
                } else {
                    viewModel.startThirtySecondVoiceCalibration()
                }
            },
            onFinishAndSaveCalibration = {
                viewModel.finishAndSaveThirtySecondVoiceCalibration()
            },
            onCancelCalibration = {
                viewModel.cancelThirtySecondVoiceCalibration()
            },
            onDismiss = {
                viewModel.closeVoiceCalibrationUtility()
            }
        )
    }

    val configuration = LocalConfiguration.current
    val isExpandedScreen = configuration.screenWidthDp >= 600
    val isAnyTaskActive = uiState.isGenerating ||
        uiState.isRecordingAudio ||
        uiState.isProcessingVoiceCommand ||
        uiState.isSpeakingTts ||
        uiState.isLiveConnected ||
        uiState.hardwareTelemetry.isSirenActive ||
        uiState.hardwareTelemetry.isCruiseScrollActive

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Jarvis3DFuturisticLogo(modifier = Modifier.size(38.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "J.A.R.V.I.S.",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                val isOnline = uiState.hardwareTelemetry.isOnline
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isOnline) JarvisEmerald.copy(alpha = 0.2f) else JarvisAmber.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = if (isOnline) "ONLINE" else "OFFLINE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isOnline) JarvisEmerald else JarvisAmber,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                BatteryMonitor(compact = true)
                            }
                            if (userEmail.isNotBlank()) {
                                Text(
                                    text = "${userEmail} · ${uiState.privacyMode.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (isAnyTaskActive) {
                        IconButton(
                            onClick = { viewModel.stopAllActiveWork() },
                            modifier = Modifier.testTag("stop_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.StopCircle,
                                contentDescription = "Stop All",
                                tint = JarvisRose
                            )
                        }
                    }

                    IconButton(
                        onClick = { viewModel.cyclePrivacyMode() },
                        modifier = Modifier.testTag("privacy_mode_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Privacy Mode: ${uiState.privacyMode.label}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    IconButton(
                        onClick = {
                            userAuthManager.launchSignOut(scope)
                        },
                        modifier = Modifier.testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Sign Out",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            if (!isExpandedScreen) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    JarvisTab.entries.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTabIndex == index,
                            onClick = { selectedTabIndex = index },
                            icon = {
                                Icon(imageVector = tab.icon, contentDescription = tab.title)
                            },
                            label = {
                                Text(tab.title, style = MaterialTheme.typography.labelMedium)
                            },
                            modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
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
            if (isExpandedScreen) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    JarvisTab.entries.forEachIndexed { index, tab ->
                        NavigationRailItem(
                            selected = selectedTabIndex == index,
                            onClick = { selectedTabIndex = index },
                            icon = { Icon(tab.icon, contentDescription = tab.title) },
                            label = { Text(tab.title) },
                            modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                // Status / Error Banner with 1-Tap Undo for Swipe-to-Delete
                AnimatedVisibility(visible = uiState.errorBanner != null || uiState.statusBanner != null) {
                    val isErr = uiState.errorBanner != null
                    val bannerText = uiState.errorBanner ?: uiState.statusBanner.orEmpty()
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isErr)
                            MaterialTheme.colorScheme.error.copy(alpha = 0.18f)
                        else
                            JarvisEmerald.copy(alpha = 0.18f),
                        border = BorderStroke(
                            1.dp,
                            if (isErr) MaterialTheme.colorScheme.error else JarvisEmerald
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = bannerText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isErr) MaterialTheme.colorScheme.error else JarvisEmerald,
                                modifier = Modifier.weight(1f)
                            )

                            if (uiState.canUndoDelete && !isErr) {
                                TextButton(
                                    onClick = { viewModel.undoLastDelete() },
                                    modifier = Modifier.testTag("undo_delete_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Undo,
                                        contentDescription = "Undo Delete",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("UNDO", fontWeight = FontWeight.Bold)
                                }
                            }

                            IconButton(
                                onClick = { viewModel.dismissBanners() },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                when (selectedTab) {
                    JarvisTab.ENGINE -> {
                        EngineScreen(
                            uiState = uiState,
                            chatState = chatState,
                            skillsState = skillsState,
                            vaultState = vaultState,
                            cachedVoiceCommands = cachedVoiceCommands,
                            recentTaskHistory = recentTaskHistory,
                            onSelectEngineMode = viewModel::setEngineMode,
                            onToggleSearchGrounding = viewModel::toggleSearchGrounding,
                            onToggleMapsGrounding = viewModel::toggleMapsGrounding,
                            onSendPrompt = { raw ->
                                viewModel.sendPromptOrSkill(
                                    rawInput = raw,
                                    onNavigateToVault = { selectedTabIndex = JarvisTab.VAULT.ordinal }
                                )
                            },
                            onSpeakText = viewModel::speakMessageWithTts,
                            onStopTts = viewModel::stopTts,
                            onClearHistory = viewModel::clearTerminalHistory,
                            onNavigateToVault = { selectedTabIndex = JarvisTab.VAULT.ordinal },
                            onToggleAudioRecordVoice = {
                                viewModel.toggleAudioRecordVoiceCapture(
                                    onNavigateToVault = { selectedTabIndex = JarvisTab.VAULT.ordinal }
                                )
                            },
                            onOpenLiveVoiceTab = { selectedTabIndex = JarvisTab.VOICE.ordinal },
                            onStartLiveVoiceSession = {
                                selectedTabIndex = JarvisTab.VOICE.ordinal
                                viewModel.connectLiveSession(startAudioMic = true)
                            },
                            onSelectVisualEffectsMode = viewModel::setVisualEffectsMode,
                            onToggleAlwaysOnWake = viewModel::toggleAlwaysOnWakeService,
                            onEnrollOwnerVoice = viewModel::startOwnerVoiceEnrollment,
                            onToggleOwnerVoiceLock = viewModel::toggleOwnerVoiceLock,
                            onOpenAccessibilitySettings = viewModel::openAccessibilitySettings,
                            onToggleFloatingOverlay = viewModel::toggleFloatingOverlayHud,
                            onToggleSentryMode = viewModel::toggleSentryMode,
                            onTriggerBeacon = viewModel::triggerWhereAreYouBeacon,
                            onOpenPermissionsGuide = {
                                permissionsState = permissionsManager.inspectPermissionsState()
                                showPermissionsDialog = true
                            },
                            onCycleVoiceStrictness = viewModel::cycleVoiceStrictness,
                            onRunSystemDiagnosticReport = viewModel::runSystemDiagnosticReport,
                            onStartQuickTimer = { secs -> viewModel.startQuickTimer(secs) },
                            onStartFocusPomodoro = { viewModel.startFocusPomodoro(25) },
                            onProcessClipboardWithAi = viewModel::processClipboardWithAi,
                            onOpenDirectWhatsAppNumber = viewModel::openDirectWhatsAppNumber,
                            onAdjustBrightness = viewModel::adjustScreenBrightness,
                            onTriggerSosEmergency = viewModel::triggerSosEmergencyProtocol,
                            onAuthenticateBiometric = {
                                viewModel.authenticateWithBiometricPrompt(context)
                            },
                            onToggleVaultBiometricGate = {
                                viewModel.toggleVaultBiometricGate(context)
                            },
                            onReportBatteryPowerWithAi = {
                                viewModel.reportBatteryPowerStatusWithAi(enablePowerSaver = false)
                            },
                            onOptimizeAndCloseHighDrainApps = { pkg ->
                                viewModel.optimizePowerAndCloseHighDrainApps(pkg)
                            },
                            onTogglePowerSavingMode = {
                                val nextSave = uiState.visualEffectsMode != com.example.ui.components.VisualEffectsMode.BATTERY_SAVER
                                viewModel.toggleJarvisPowerSavingMode(enable = nextSave)
                            },
                            onOpenSystemBatterySaverSettings = viewModel::openSystemBatterySaverSettings,
                            onExecuteCachedCommand = { cmd ->
                                viewModel.executeCachedCommandFromRoom(cmd)
                            },
                            onClearTaskHistory = viewModel::clearLocalTaskHistory
                        )
                    }
                    JarvisTab.VAULT -> {
                        val isVaultLocked = uiState.biometricSecurityState.isVaultBiometricGateEnabled &&
                            !uiState.biometricSecurityState.isIdentityVerifiedSession
                        if (isVaultLocked) {
                            androidx.compose.runtime.LaunchedEffect(Unit) {
                                viewModel.authenticateWithBiometricPrompt(context)
                            }
                            com.example.ui.components.VaultBiometricLockGateCard(
                                statusMessage = uiState.biometricSecurityState.lastAuthStatusMessage,
                                isThirtySecondVoiceCalibrated = uiState.calibrationSummary.isThirtySecondCalibrated,
                                enrolledPitchHz = uiState.enrolledPitchHz,
                                onAuthenticateWithBiometricPrompt = {
                                    viewModel.authenticateWithBiometricPrompt(context)
                                },
                                onOpenVoiceCalibration = {
                                    viewModel.openVoiceCalibrationUtility()
                                }
                            )
                        } else {
                            VaultScreen(
                                uiState = uiState,
                                vaultState = vaultState,
                                skillsState = skillsState,
                                interviewQuestions = viewModel.interviewQuestions,
                                onSaveNote = viewModel::saveVaultNote,
                                onDeleteNote = viewModel::deleteVaultNote,
                                onDeleteSkill = viewModel::deleteSkill,
                                onCompileInterview = viewModel::compileBusinessInterview,
                                onRunSkillFromVault = { skill ->
                                    selectedTabIndex = JarvisTab.ENGINE.ordinal
                                    viewModel.sendPromptOrSkill(skill.command)
                                },
                                onTeachSkillWithAi = viewModel::teachSkillFromNaturalLanguage,
                                onGenerateVaultBrief = viewModel::generateVaultBrief,
                                onEnhanceNoteWithAi = viewModel::enhanceVaultNoteWithAi,
                                onRunBusinessTask = viewModel::generateVaultBusinessTask,
                                onClearBusinessTaskResult = viewModel::clearVaultTaskResult,
                                onSearchQueryChange = viewModel::setVaultSearchQuery,
                                onSortOrderChange = viewModel::setVaultSortOrder,
                                onToggleAudioRecordVoice = {
                                    viewModel.toggleAudioRecordVoiceCapture(
                                        onNavigateToVault = { selectedTabIndex = JarvisTab.VAULT.ordinal },
                                        onSkillTriggered = { selectedTabIndex = JarvisTab.ENGINE.ordinal }
                                    )
                                },
                                onReadNoteSummaryAloud = viewModel::readNoteSummaryAloud,
                                onSpeakText = viewModel::speakMessageWithTts,
                                onStopTts = viewModel::stopTts,
                                onExecuteKeywordPhrase = { phrase ->
                                    viewModel.executeKeywordTrigger(
                                        rawPhrase = phrase,
                                        onNavigateToVault = { selectedTabIndex = JarvisTab.VAULT.ordinal },
                                        onNavigateToEngine = { selectedTabIndex = JarvisTab.ENGINE.ordinal }
                                    )
                                },
                                onConsumeOpenNewNoteDialog = viewModel::consumeOpenNewNoteDialogRequest
                            )
                        }
                    }
                    JarvisTab.SKILLS -> {
                        SkillsScreen(
                            uiState = uiState,
                            skillsState = skillsState,
                            onRunSkillWithContext = { skill, extra ->
                                val fullCmd = if (extra.isNotBlank()) "${skill.command} $extra" else skill.command
                                selectedTabIndex = JarvisTab.ENGINE.ordinal
                                viewModel.sendPromptOrSkill(fullCmd)
                            },
                            onTeachSkillWithAi = viewModel::teachSkillFromNaturalLanguage,
                            onSaveManualSkill = viewModel::saveManualSkill,
                            onDeleteSkill = viewModel::deleteSkill,
                            onApplyWallpaper = viewModel::applyAiWallpaper,
                            onRestoreWallpaper = viewModel::restorePreviousWallpaper,
                            onToggleTorch = viewModel::toggleTorch,
                            onSetVolume = viewModel::setSystemVolume,
                            onRunProtocol = viewModel::runSystemProtocol,
                            onToggleSiren = viewModel::toggleEmergencySiren
                        )
                    }
                    JarvisTab.VOICE -> {
                        LiveVoiceScreen(
                            uiState = uiState,
                            onConnectLive = viewModel::connectLiveSession,
                            onDisconnectLive = viewModel::disconnectLiveSession,
                            onSendLiveText = viewModel::sendLiveTextPrompt,
                            onSpeakWithTts = viewModel::speakMessageWithTts
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionConfirmationDialog(
    confirmation: PendingActionConfirmation,
    onConfirm: (String, String) -> Unit,
    onCancel: () -> Unit
) {
    val hostView = LocalView.current
    val animationManager = remember { JarvisAnimationManager() }
    var target by remember(confirmation.id) { mutableStateOf(confirmation.targetSummary) }
    var payload by remember(confirmation.id) { mutableStateOf(confirmation.payloadText) }

    AlertDialog(
        onDismissRequest = {
            animationManager.triggerRejectOrStopHaptic(hostView)
            onCancel()
        },
        title = {
            Text(
                text = confirmation.title,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${confirmation.riskLevel.label} · Say 'Confirm' or 'Cancel'",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisAmber,
                    fontWeight = FontWeight.Bold
                )
                if (confirmation.actionType == "CALL" || confirmation.actionType == "WHATSAPP" || confirmation.actionType == "SMS") {
                    OutlinedTextField(
                        value = target,
                        onValueChange = { target = it },
                        label = { Text("Recipient / Number") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (confirmation.actionType == "WHATSAPP" || confirmation.actionType == "SMS") {
                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it },
                        label = { Text("Message") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = payload,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    animationManager.triggerActionConfirmationHaptic(hostView)
                    onConfirm(target, payload)
                },
                modifier = Modifier.testTag("confirm_action_button")
            ) {
                Text("Confirm")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    animationManager.triggerRejectOrStopHaptic(hostView)
                    onCancel()
                },
                modifier = Modifier.testTag("cancel_action_button")
            ) {
                Text("Cancel")
            }
        }
    )
}
