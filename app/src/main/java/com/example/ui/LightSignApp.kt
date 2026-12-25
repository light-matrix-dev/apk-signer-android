package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.data.local.AppThemeMode
import com.example.di.LightSignContainer
import com.example.ui.screens.CompatibilityScreen
import com.example.ui.screens.CreateIdentityScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.IdentitiesScreen
import com.example.ui.screens.MultiFormatSigningScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SignApkScreen
import com.example.ui.screens.VerifyApkScreen
import com.example.ui.theme.LocalLightSignColors
import com.example.ui.viewmodel.IdentitiesAndHistoryViewModel
import com.example.ui.viewmodel.MultiFormatViewModel
import com.example.ui.viewmodel.SignApkViewModel
import com.example.ui.viewmodel.VerifyAndCompareViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object SignApkRoute
@Serializable data object VerifyApkRoute
@Serializable data object IdentitiesRoute
@Serializable data object CreateIdentityRoute
@Serializable data object CompatibilityRoute
@Serializable data object HistoryRoute
@Serializable data object MultiFormatRoute
@Serializable data object SettingsRoute

private data class TopLevelDestination(
    val labelRes: Int,
    val icon: ImageVector,
    val route: Any,
    val testTag: String
)

private val topLevelDestinations = listOf(
    TopLevelDestination(R.string.nav_home, Icons.Filled.Home, HomeRoute, "nav_home"),
    TopLevelDestination(R.string.nav_sign, Icons.Filled.Create, SignApkRoute, "nav_sign"),
    TopLevelDestination(R.string.nav_verify, Icons.Filled.VerifiedUser, VerifyApkRoute, "nav_verify"),
    TopLevelDestination(R.string.nav_identities, Icons.Filled.Key, IdentitiesRoute, "nav_identities")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LightSignApp(
    container: LightSignContainer,
    themeMode: AppThemeMode = AppThemeMode.FOLLOW_SYSTEM
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    var showThemeDialog by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    val signViewModel: SignApkViewModel = viewModel(
        factory = SignApkViewModel.Factory(
            safGateway = container.safGateway,
            workflowCoordinator = container.workflowCoordinator,
            identityRepository = container.identityRepository,
            preferencesRepository = container.preferencesRepository
        )
    )
    val verifyCompareViewModel: VerifyAndCompareViewModel = viewModel(
        factory = VerifyAndCompareViewModel.Factory(
            safGateway = container.safGateway,
            workflowCoordinator = container.workflowCoordinator
        )
    )
    val identityHistoryViewModel: IdentitiesAndHistoryViewModel = viewModel(
        factory = IdentitiesAndHistoryViewModel.Factory(
            identityRepository = container.identityRepository,
            historyRepository = container.historyRepository,
            cryptoManager = container.cryptoManager,
            safGateway = container.safGateway
        )
    )
    val multiFormatViewModel: MultiFormatViewModel = viewModel(
        factory = MultiFormatViewModel.Factory(
            safGateway = container.safGateway,
            dualOutputManager = container.dualOutputManager,
            splitBundleEngine = container.splitBundleEngine,
            detachedFileEngine = container.detachedFileEngine,
            pdfEngine = container.pdfEngine,
            identityRepository = container.identityRepository,
            historyRepository = container.historyRepository,
            preferencesRepository = container.preferencesRepository
        )
    )

    val identities by identityHistoryViewModel.identities.collectAsStateWithLifecycle()
    val history by identityHistoryViewModel.history.collectAsStateWithLifecycle()
    val identityUiState by identityHistoryViewModel.uiState.collectAsStateWithLifecycle()
    val signUiState by signViewModel.uiState.collectAsStateWithLifecycle()
    val verifyUiState by verifyCompareViewModel.verifyState.collectAsStateWithLifecycle()
    val compareUiState by verifyCompareViewModel.compareState.collectAsStateWithLifecycle()
    val multiFormatUiState by multiFormatViewModel.uiState.collectAsStateWithLifecycle()

    val isSubScreen = currentDest?.hasRoute<CreateIdentityRoute>() == true ||
        currentDest?.hasRoute<CompatibilityRoute>() == true ||
        currentDest?.hasRoute<HistoryRoute>() == true ||
        currentDest?.hasRoute<MultiFormatRoute>() == true ||
        currentDest?.hasRoute<SettingsRoute>() == true

    val screenTitle = when {
        currentDest?.hasRoute<SignApkRoute>() == true -> stringResource(R.string.title_sign_apk)
        currentDest?.hasRoute<VerifyApkRoute>() == true -> stringResource(R.string.title_verify_apk)
        currentDest?.hasRoute<IdentitiesRoute>() == true -> stringResource(R.string.title_identities)
        currentDest?.hasRoute<CreateIdentityRoute>() == true -> stringResource(R.string.title_create_identity)
        currentDest?.hasRoute<CompatibilityRoute>() == true -> stringResource(R.string.title_compatibility)
        currentDest?.hasRoute<HistoryRoute>() == true -> stringResource(R.string.title_history)
        currentDest?.hasRoute<MultiFormatRoute>() == true -> stringResource(R.string.title_multiformat)
        currentDest?.hasRoute<SettingsRoute>() == true -> stringResource(R.string.title_settings)
        else -> stringResource(R.string.app_name)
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
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(screenTitle) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.primary
                    ),
                    navigationIcon = {
                        if (isSubScreen) {
                            IconButton(
                                onClick = { navController.popBackStack() },
                                modifier = Modifier.testTag("topbar_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_navigate_back)
                                )
                            }
                        }
                    },
                    actions = {
                        if (!isSubScreen) {
                            IconButton(
                                onClick = { showThemeDialog = true },
                                modifier = Modifier.testTag("topbar_theme_button")
                            ) {
                                val themeIcon = when (themeMode) {
                                    AppThemeMode.FOLLOW_SYSTEM -> Icons.Filled.BrightnessAuto
                                    AppThemeMode.LIGHT -> Icons.Filled.LightMode
                                    AppThemeMode.DARK -> Icons.Filled.DarkMode
                                }
                                Icon(
                                    imageVector = themeIcon,
                                    contentDescription = stringResource(R.string.cd_theme_switcher)
                                )
                            }
                            IconButton(
                                onClick = { navController.navigate(CompatibilityRoute) },
                                modifier = Modifier.testTag("topbar_compatibility_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CompareArrows,
                                    contentDescription = stringResource(R.string.cd_compatibility_checker)
                                )
                            }
                            IconButton(
                                onClick = { navController.navigate(HistoryRoute) },
                                modifier = Modifier.testTag("topbar_history_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.History,
                                    contentDescription = stringResource(R.string.cd_operation_history)
                                )
                            }
                            IconButton(
                                onClick = { navController.navigate(SettingsRoute) },
                                modifier = Modifier.testTag("topbar_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = stringResource(R.string.cd_settings)
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavRail && !isSubScreen) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = LocalLightSignColors.current.navBarSurface,
                            modifier = Modifier.navigationBarsPadding()
                        ) {
                            topLevelDestinations.forEach { dest ->
                                val selected = currentDest?.hasRoute(dest.route::class) == true
                                val label = stringResource(dest.labelRes)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = {
                                        Icon(imageVector = dest.icon, contentDescription = label)
                                    },
                                    label = { Text(label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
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
                if (useNavRail && !isSubScreen) {
                    NavigationRail(containerColor = LocalLightSignColors.current.navBarSurface) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentDest?.hasRoute(dest.route::class) == true
                            val label = stringResource(dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(imageVector = dest.icon, contentDescription = label)
                                },
                                label = { Text(label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            identityCount = identities.size,
                            recentOperations = history,
                            onNavigateSignApk = { navigateTopLevel(SignApkRoute) },
                            onNavigateVerifyApk = { navigateTopLevel(VerifyApkRoute) },
                            onNavigateIdentities = { navigateTopLevel(IdentitiesRoute) },
                            onNavigateCompatibility = { navController.navigate(CompatibilityRoute) },
                            onNavigateHistory = { navController.navigate(HistoryRoute) },
                            onNavigateMultiFormat = { navController.navigate(MultiFormatRoute) }
                        )
                    }

                    composable<SignApkRoute> {
                        SignApkScreen(
                            uiState = signUiState,
                            identities = identities,
                            onImportApk = signViewModel::importApk,
                            onSelectIdentity = signViewModel::selectIdentity,
                            onUpdateSchemes = signViewModel::updateSchemes,
                            suggestedOutputFileName = signViewModel::suggestedOutputFileName,
                            onPrepareSigningPassword = signViewModel::preparePendingPassword,
                            onCancelSigningPassword = signViewModel::clearPendingPassword,
                            onExecuteSigning = signViewModel::executeSigningToDestination,
                            onDismissResultDialog = signViewModel::dismissResultDialog,
                            onVerifySignedApk = { result ->
                                val (cachedFile, cachedName) = signViewModel.getLastSignedApkForVerification()
                                val destUri = result.outputDestinationUri?.let {
                                    runCatching { android.net.Uri.parse(it) }.getOrNull()
                                }
                                verifyCompareViewModel.verifyApkFromUriOrFallback(
                                    uri = destUri,
                                    fallbackFile = cachedFile,
                                    displayName = result.outputFileName ?: cachedName
                                )
                                navigateTopLevel(VerifyApkRoute)
                            },
                            onNavigateCreateIdentity = {
                                identityHistoryViewModel.clearTransientMessages()
                                navController.navigate(CreateIdentityRoute)
                            },
                            getInstallableApk = { result ->
                                val (cachedFile, _) = signViewModel.getLastSignedApkForVerification()
                                val destUri = result.outputDestinationUri?.let {
                                    runCatching { android.net.Uri.parse(it) }.getOrNull()
                                }
                                cachedFile to destUri
                            }
                        )
                    }

                    composable<VerifyApkRoute> {
                        VerifyApkScreen(
                            uiState = verifyUiState,
                            onSelectApkToVerify = verifyCompareViewModel::verifyApkFromUri
                        )
                    }

                    composable<IdentitiesRoute> {
                        IdentitiesScreen(
                            identities = identities,
                            uiState = identityUiState,
                            getCertificateDetails = identityHistoryViewModel::getCertificateDetails,
                            onNavigateCreateIdentity = {
                                identityHistoryViewModel.clearTransientMessages()
                                navController.navigate(CreateIdentityRoute)
                            },
                            onExportEncryptedBackup = identityHistoryViewModel::exportEncryptedBackup,
                            onRestoreFromUri = identityHistoryViewModel::restoreIdentityFromUri,
                            onDeleteIdentity = identityHistoryViewModel::deleteIdentity,
                            onClearMessages = identityHistoryViewModel::clearTransientMessages
                        )
                    }

                    composable<CreateIdentityRoute> {
                        CreateIdentityScreen(
                            uiState = identityUiState,
                            onCreateIdentity = identityHistoryViewModel::createIdentity,
                            onDoneNavigateBack = { navController.popBackStack() }
                        )
                    }

                    composable<CompatibilityRoute> {
                        CompatibilityScreen(
                            uiState = compareUiState,
                            onSelectInstalledApk = verifyCompareViewModel::importInstalledApk,
                            onSelectCandidateApk = verifyCompareViewModel::importCandidateApk,
                            onCompareNow = verifyCompareViewModel::runCompatibilityCheck
                        )
                    }

                    composable<HistoryRoute> {
                        HistoryScreen(
                            records = history,
                            onClearHistory = identityHistoryViewModel::clearHistory
                        )
                    }

                    composable<MultiFormatRoute> {
                        MultiFormatSigningScreen(
                            uiState = multiFormatUiState,
                            identities = identities,
                            onSelectTab = multiFormatViewModel::selectTab,
                            onSelectIdentity = multiFormatViewModel::selectIdentity,
                            onUpdateSchemes = multiFormatViewModel::updateSchemes,
                            onSetOutputATree = multiFormatViewModel::setOutputATree,
                            onSetBackupBTree = multiFormatViewModel::setBackupBTree,
                            onSetBackupBEnabled = multiFormatViewModel::setBackupBEnabled,
                            onPreparePendingPassword = multiFormatViewModel::preparePendingPassword,
                            onClearPendingPassword = multiFormatViewModel::clearPendingPassword,
                            onImportBundle = multiFormatViewModel::importBundle,
                            suggestedBundleOutputName = multiFormatViewModel::suggestedBundleOutputName,
                            onSignBundle = multiFormatViewModel::signBundle,
                            onImportDetachedSource = multiFormatViewModel::importDetachedSource,
                            onImportDetachedSig = multiFormatViewModel::importDetachedSigForVerify,
                            suggestedDetachedSigName = multiFormatViewModel::suggestedDetachedSigName,
                            onSignDetached = multiFormatViewModel::signDetachedFile,
                            onVerifyDetached = multiFormatViewModel::verifyDetachedFile,
                            onImportPdf = multiFormatViewModel::importPdf,
                            suggestedPdfOutputName = multiFormatViewModel::suggestedPdfOutputName,
                            onSignPdf = multiFormatViewModel::signPdf,
                            onVerifyPdf = multiFormatViewModel::verifyCurrentPdf,
                            onDismissResultDialog = multiFormatViewModel::dismissResultDialog,
                            onNavigateCreateIdentity = {
                                identityHistoryViewModel.clearTransientMessages()
                                navController.navigate(CreateIdentityRoute)
                            }
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen(
                            themeMode = themeMode,
                            defaultSchemes = signUiState.schemes,
                            onSelectThemeMode = { mode ->
                                coroutineScope.launch {
                                    container.preferencesRepository.updateThemeMode(mode)
                                }
                            },
                            onUpdateDefaultSchemes = signViewModel::updateSchemes
                        )
                    }
                }
            }
        }

        if (showThemeDialog) {
            ThemeSwitcherDialog(
                currentMode = themeMode,
                onSelectMode = { mode ->
                    coroutineScope.launch {
                        container.preferencesRepository.updateThemeMode(mode)
                    }
                    showThemeDialog = false
                },
                onDismiss = { showThemeDialog = false }
            )
        }
    }
}

@Composable
private fun ThemeSwitcherDialog(
    currentMode: AppThemeMode,
    onSelectMode: (AppThemeMode) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = {
            Text(
                text = stringResource(R.string.theme_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ThemeModeOptionRow(
                    title = stringResource(R.string.theme_follow_system),
                    description = stringResource(R.string.theme_follow_system_desc),
                    selected = currentMode == AppThemeMode.FOLLOW_SYSTEM,
                    testTag = "theme_option_follow_system",
                    onClick = { onSelectMode(AppThemeMode.FOLLOW_SYSTEM) }
                )
                ThemeModeOptionRow(
                    title = stringResource(R.string.theme_light),
                    description = stringResource(R.string.theme_light_desc),
                    selected = currentMode == AppThemeMode.LIGHT,
                    testTag = "theme_option_light",
                    onClick = { onSelectMode(AppThemeMode.LIGHT) }
                )
                ThemeModeOptionRow(
                    title = stringResource(R.string.theme_dark),
                    description = stringResource(R.string.theme_dark_desc),
                    selected = currentMode == AppThemeMode.DARK,
                    testTag = "theme_option_dark",
                    onClick = { onSelectMode(AppThemeMode.DARK) }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("theme_dialog_close_button")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun ThemeModeOptionRow(
    title: String,
    description: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
