package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.AppLanguage
import com.example.system.NotificationHelper
import com.example.ui.components.DailyReportDialog
import com.example.ui.navigation.*
import com.example.ui.screens.*
import com.example.ui.theme.NeverBackTheme
import com.example.ui.viewmodel.DashboardViewModel
import com.example.ui.viewmodel.LibraryAndToolsViewModel
import com.example.ui.viewmodel.NeverBackViewModelFactory
import com.example.ui.viewmodel.ProtectionViewModel
import androidx.activity.compose.setContent
import java.time.LocalDate

private data class TopLevelDestination(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : FragmentActivity() {

    private var pendingDeepLinkDest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingDeepLinkDest = intent?.getStringExtra(NotificationHelper.EXTRA_NAV_DESTINATION)

        val app = application as NeverBackApplication
        val factory = NeverBackViewModelFactory(app, app.repository)

        setContent {
            val dashboardVm: DashboardViewModel = viewModel(factory = factory)
            val protectionVm: ProtectionViewModel = viewModel(factory = factory)
            val toolsVm: LibraryAndToolsViewModel = viewModel(factory = factory)

            val dashState by dashboardVm.uiState.collectAsStateWithLifecycle()
            val selectedAudits by dashboardVm.selectedDayAudits.collectAsStateWithLifecycle()
            val protState by protectionVm.uiState.collectAsStateWithLifecycle()
            val toolsState by toolsVm.uiState.collectAsStateWithLifecycle()
            val isSessionUnlocked by toolsVm.isSessionUnlocked.collectAsStateWithLifecycle()
            val settings = toolsState.settings

            var showDailyReportQuickDialog by remember { mutableStateOf(false) }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        dashboardVm.refreshSystemStatus()
                        protectionVm.refreshHealth()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val forceRtl = when (settings.language) {
                AppLanguage.ARABIC -> true
                AppLanguage.ENGLISH -> false
                AppLanguage.SYSTEM -> null
            }

            NeverBackTheme(
                themeMode = settings.themeMode,
                highContrast = settings.highContrast,
                forceRtl = forceRtl
            ) {
                if (!toolsState.isSettingsLoaded) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (settings.isPinEnabled && !isSessionUnlocked) {
                    LockGateScreen(
                        biometricEnabled = settings.biometricEnabled,
                        onVerifyPin = toolsVm::verifyPin,
                        onUnlocked = toolsVm::markSessionUnlocked
                    )
                } else {
                    val navController = rememberNavController()
                    val snackbarHostState = remember { SnackbarHostState() }

                    LaunchedEffect(toolsState.statusBannerMessage) {
                        toolsState.statusBannerMessage?.let { msg ->
                            snackbarHostState.showSnackbar(msg)
                            toolsVm.clearStatusBanner()
                        }
                    }

                    LaunchedEffect(pendingDeepLinkDest) {
                        when (pendingDeepLinkDest) {
                            NotificationHelper.DEST_PAUSE_SCREEN -> {
                                navController.navigate(PauseExerciseRoute)
                                pendingDeepLinkDest = null
                            }
                            NotificationHelper.DEST_DAILY_REPORT -> {
                                showDailyReportQuickDialog = true
                                pendingDeepLinkDest = null
                            }
                        }
                    }

                    if (showDailyReportQuickDialog) {
                        DailyReportDialog(
                            targetDate = LocalDate.now(),
                            existingReport = dashState.todayReport,
                            onDismiss = { showDailyReportQuickDialog = false },
                            onSubmit = { status, note ->
                                dashboardVm.submitDailyReport(LocalDate.now(), status, note)
                                showDailyReportQuickDialog = false
                            }
                        )
                    }

                    val topDestinations = remember {
                        listOf(
                            TopLevelDestination(HomeRoute, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
                            TopLevelDestination(CalendarRoute, R.string.nav_calendar, Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth, "nav_calendar"),
                            TopLevelDestination(StatisticsRoute, R.string.nav_statistics, Icons.Rounded.BarChart, Icons.Outlined.BarChart, "nav_statistics"),
                            TopLevelDestination(LibraryRoute, R.string.nav_library, Icons.AutoMirrored.Rounded.MenuBook, Icons.AutoMirrored.Outlined.MenuBook, "nav_library"),
                            TopLevelDestination(SettingsRoute, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
                        )
                    }

                    val navBackStackEntry by navController.currentBackStackEntryAsState()
                    val currentDestination = navBackStackEntry?.destination
                    val isTopLevel = topDestinations.any { dest ->
                        currentDestination?.hasRoute(dest.route::class) == true
                    }

                    fun navigateTopLevel(route: Any) {
                        navController.navigate(route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useRail = maxWidth >= 600.dp

                        Scaffold(
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            bottomBar = {
                                if (isTopLevel && !useRail) {
                                    NavigationBar {
                                        topDestinations.forEach { dest ->
                                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                                            val label = stringResource(dest.labelRes)
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { navigateTopLevel(dest.route) },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                        contentDescription = label
                                                    )
                                                },
                                                label = { Text(label, maxLines = 1) },
                                                modifier = Modifier.testTag(dest.testTag)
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
                                if (isTopLevel && useRail) {
                                    NavigationRail {
                                        topDestinations.forEach { dest ->
                                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                                            val label = stringResource(dest.labelRes)
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = { navigateTopLevel(dest.route) },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                        contentDescription = label
                                                    )
                                                },
                                                label = { Text(label, maxLines = 1) },
                                                modifier = Modifier.testTag(dest.testTag)
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    NavHost(
                                        navController = navController,
                                        startDestination = HomeRoute,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .widthIn(max = 840.dp)
                                    ) {
                                        composable<HomeRoute> {
                                            HomeScreen(
                                                uiState = dashState,
                                                onSubmitDailyReport = dashboardVm::submitDailyReport,
                                                onNavigateToCommitment = { navController.navigate(PersonalCommitmentRoute) },
                                                onNavigateToPauseExercise = { navController.navigate(PauseExerciseRoute) },
                                                onNavigateToSchedule = { navController.navigate(ScheduleRoute) },
                                                onNavigateToStatistics = { navigateTopLevel(StatisticsRoute) },
                                                onNavigateToProtectionHealth = { navController.navigate(ProtectionHealthRoute) },
                                                onNavigateToIndependence = { navController.navigate(IndependenceRoute) },
                                                onNavigateToAchievements = { navController.navigate(AchievementsRoute) },
                                                onNavigateToTriggerJournal = { navController.navigate(TriggerJournalRoute) },
                                                onNavigateToCalendar = { navigateTopLevel(CalendarRoute) }
                                            )
                                        }

                                        composable<CalendarRoute> {
                                            CalendarScreen(
                                                uiState = dashState,
                                                audits = selectedAudits,
                                                onPreviousMonth = dashboardVm::previousMonth,
                                                onNextMonth = dashboardVm::nextMonth,
                                                onCurrentMonth = dashboardVm::resetToCurrentMonth,
                                                onSelectDate = dashboardVm::openDayDetail,
                                                onSubmitReportForDate = dashboardVm::submitDailyReport
                                            )
                                        }

                                        composable<StatisticsRoute> {
                                            StatisticsScreen(
                                                uiState = dashState,
                                                onNavigateToIndependence = { navController.navigate(IndependenceRoute) }
                                            )
                                        }

                                        composable<LibraryRoute> {
                                            LibraryScreen(
                                                uiState = toolsState,
                                                onSearchChange = toolsVm::setSearchQuery,
                                                onSelectCategory = toolsVm::setCategoryFilter,
                                                onSelectStage = toolsVm::setStageFilter,
                                                onAddCategory = toolsVm::addCategory,
                                                onSaveMessage = toolsVm::saveMessage,
                                                onUpdateMessage = toolsVm::updateMessage,
                                                onDeleteMessage = toolsVm::deleteMessage,
                                                onMoveOrder = toolsVm::moveMessageOrder,
                                                onPreviewSound = protectionVm::previewSoundLevel,
                                                onPrepareTxtPreview = toolsVm::prepareTxtImportPreview,
                                                onClearTxtPreview = toolsVm::clearTxtImportPreview,
                                                onConfirmTxtImport = toolsVm::confirmTxtImport,
                                                onExportTxtContent = toolsVm::buildMessagesTxtExport,
                                                onImportError = toolsVm::reportStatusError
                                            )
                                        }

                                        composable<SettingsRoute> {
                                            SettingsScreen(
                                                toolsState = toolsState,
                                                protectionState = protState,
                                                onSetThemeMode = toolsVm::setThemeMode,
                                                onSetHighContrast = toolsVm::setHighContrast,
                                                onSetLanguage = toolsVm::setLanguage,
                                                onSetProtectionEnabled = protectionVm::setProtectionEnabled,
                                                onSetSoundSettings = protectionVm::setSoundSettings,
                                                onSetVibrationPreset = protectionVm::setVibrationPreset,
                                                onSetRepeatInterval = protectionVm::setRepeatIntervalSeconds,
                                                onSetNotificationPrivacy = protectionVm::setNotificationPrivacy,
                                                onSetCustomNotificationCopy = protectionVm::setCustomNotificationCopy,
                                                onSetQuietHours = protectionVm::setQuietHours,
                                                onSetDailyReminder = protectionVm::setDailyReminder,
                                                onSetRandomRotation = toolsVm::setRandomRotation,
                                                onPreviewSound = protectionVm::previewSoundLevel,
                                                onPreviewVibration = protectionVm::previewVibration,
                                                onSetPin = toolsVm::setPin,
                                                onRemovePin = toolsVm::removePin,
                                                onSetBiometric = toolsVm::setBiometricEnabled,
                                                onSetEncryptBackupsDefault = toolsVm::setEncryptBackupsByDefault,
                                                onBuildJsonBackup = toolsVm::buildJsonBackupString,
                                                onBuildEncryptedBackup = toolsVm::buildEncryptedBackupString,
                                                onInspectBackup = toolsVm::inspectBackupContent,
                                                onDismissBackupPreview = toolsVm::dismissBackupPreview,
                                                onConfirmRestoreBackup = toolsVm::confirmRestoreBackup,
                                                onImportError = toolsVm::reportStatusError,
                                                onClearAllData = toolsVm::clearAllData,
                                                onNavigateToSchedule = { navController.navigate(ScheduleRoute) },
                                                onNavigateToSelectedApps = { navController.navigate(SelectedAppsRoute) },
                                                onNavigateToProtectionHealth = { navController.navigate(ProtectionHealthRoute) },
                                                onNavigateToCommitment = { navController.navigate(PersonalCommitmentRoute) },
                                                onNavigateToLibrary = { navigateTopLevel(LibraryRoute) },
                                                onNavigateToTriggerJournal = { navController.navigate(TriggerJournalRoute) },
                                                onNavigateToPauseExercise = { navController.navigate(PauseExerciseRoute) }
                                            )
                                        }

                                        composable<PersonalCommitmentRoute> {
                                            PersonalCommitmentScreen(
                                                commitment = toolsState.commitment,
                                                onSave = {
                                                    toolsVm.saveCommitment(it)
                                                    navController.popBackStack()
                                                },
                                                onBack = { navController.popBackStack() }
                                            )
                                        }

                                        composable<PauseExerciseRoute> {
                                            PauseExerciseScreen(
                                                uiState = toolsState,
                                                onSaveAlternativeAction = toolsVm::saveAlternativeAction,
                                                onDeleteAlternativeAction = toolsVm::deleteAlternativeAction,
                                                onLogPauseCompleted = { trig, note, conf ->
                                                    toolsVm.saveJournalEntry(trig, note, true, conf)
                                                },
                                                onBack = { navController.popBackStack() }
                                            )
                                        }

                                        composable<ScheduleRoute> {
                                            ProtectionScheduleScreen(
                                                uiState = protState,
                                                onSavePeriod = protectionVm::saveSchedulePeriod,
                                                onDeletePeriod = protectionVm::deleteSchedulePeriod,
                                                onBack = { navController.popBackStack() }
                                            )
                                        }

                                        composable<SelectedAppsRoute> {
                                            SelectedAppsScreen(
                                                uiState = protState,
                                                onSearchChange = protectionVm::setSearchQuery,
                                                onFilterSelectedChange = protectionVm::setFilterSelectedOnly,
                                                onToggleApp = protectionVm::toggleAppSelection,
                                                onRefreshApps = protectionVm::loadInstalledApps,
                                                onBack = { navController.popBackStack() }
                                            )
                                        }

                                        composable<ProtectionHealthRoute> {
                                            ProtectionHealthScreen(
                                                uiState = protState,
                                                onRefresh = protectionVm::refreshHealth,
                                                onBack = { navController.popBackStack() }
                                            )
                                        }

                                        composable<IndependenceRoute> {
                                            IndependenceScreen(
                                                uiState = dashState,
                                                onLogDecisionBeforeReminder = dashboardVm::logDecisionBeforeReminder,
                                                onUpdateConfidence = dashboardVm::updateConfidenceRating,
                                                onSetStage = dashboardVm::setIndependenceStage,
                                                onBack = { navController.popBackStack() }
                                            )
                                        }

                                        composable<AchievementsRoute> {
                                            AchievementsScreen(
                                                uiState = dashState,
                                                onUpdatePointsConfig = dashboardVm::updatePointsConfiguration,
                                                onAddMilestone = dashboardVm::addFutureMilestone,
                                                onBack = { navController.popBackStack() }
                                            )
                                        }

                                        composable<TriggerJournalRoute> {
                                            TriggerJournalScreen(
                                                uiState = toolsState,
                                                onSaveEntry = toolsVm::saveJournalEntry,
                                                onDeleteEntry = toolsVm::deleteJournalEntry,
                                                onBack = { navController.popBackStack() }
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
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLinkDest = intent.getStringExtra(NotificationHelper.EXTRA_NAV_DESTINATION)
    }
}
