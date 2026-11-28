package tm.veloxpass.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.HudLabels
import tm.veloxpass.core.designsystem.LocalGhostCloak
import tm.veloxpass.core.designsystem.R as DesignR
import tm.veloxpass.core.designsystem.SecureScreenEffect
import tm.veloxpass.core.designsystem.StealthCommandHudDrawer
import tm.veloxpass.core.designsystem.VeloxBrandHeader
import tm.veloxpass.core.model.AppFeatures
import tm.veloxpass.core.model.LicenseStatusKind
import tm.veloxpass.feature.auth.AuthAccountCard
import tm.veloxpass.feature.auth.AuthStrings
import tm.veloxpass.feature.auth.CaptchaPromptDialog
import tm.veloxpass.feature.auth.LicenseGateScreen
import tm.veloxpass.feature.auth.PermissionsOnboardingDialog
import tm.veloxpass.feature.auth.StartupFailureScreen
import tm.veloxpass.feature.checkout.CheckoutScreen
import tm.veloxpass.feature.schedule.ScheduleScreen
import tm.veloxpass.feature.schedule.ScheduleStrings
import tm.veloxpass.feature.sniper.TaskBuilderScreen
import tm.veloxpass.feature.sniper.TaskDetailScreen
import tm.veloxpass.feature.sniper.TasksMonitorScreen
import tm.veloxpass.feature.tickets.TicketsScreen
import tm.veloxpass.feature.vault.VaultScreen

@Composable
fun VeloxRootScreen(vm: MainViewModel) {
    val language by vm.language.collectAsStateWithLifecycle()
    val ghostCloak by vm.ghostCloak.collectAsStateWithLifecycle()
    val railAlive by vm.railAlive.collectAsStateWithLifecycle()
    val airAlive by vm.airAlive.collectAsStateWithLifecycle()
    val license by vm.licenseState.collectAsStateWithLifecycle()
    val startupError by vm.startupError.collectAsStateWithLifecycle()
    val licenseChecking by vm.licenseChecking.collectAsStateWithLifecycle()
    val licenseError by vm.licenseError.collectAsStateWithLifecycle()
    val hudTelemetry by vm.hudTelemetry.collectAsStateWithLifecycle()
    val panicBusy by vm.panicBusy.collectAsStateWithLifecycle()
    val captchaPrompt by vm.activeCaptcha.collectAsStateWithLifecycle()
    val prefill by vm.pendingPrefill.collectAsStateWithLifecycle()
    val activeHold by vm.activeHold.collectAsStateWithLifecycle()
    val showPermDialog by vm.showPermissionsOnboarding.collectAsStateWithLifecycle()

    var hudOpen by remember { mutableStateOf(false) }

    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    val licenseCleared = !AppFeatures.LICENSE_GATE_ENABLED || license.status == LicenseStatusKind.ACTIVE

    LaunchedEffect(activeHold?.holdId, licenseCleared) {
        if (activeHold != null && licenseCleared && currentRoute != "checkout") {
            navController.navigate("checkout") {
                launchSingleTop = true
            }
        }
    }

    val railLabel = stringResource(R.string.mode_rail)
    val airLabel = stringResource(R.string.mode_air)
    val pickLocationTitle = stringResource(R.string.pick_location)
    val searchPlaceholder = stringResource(R.string.search_placeholder)
    val closeLabel = stringResource(R.string.btn_close)

    val authStrings = AuthStrings(
        railLabel = railLabel,
        airLabel = airLabel,
        sessionActive = stringResource(R.string.session_active),
        sessionOffline = stringResource(R.string.session_offline),
        phoneHint = stringResource(R.string.phone_hint),
        requestOtp = stringResource(R.string.request_otp),
        otpHint = stringResource(R.string.otp_hint),
        verifyOtp = stringResource(R.string.verify_otp),
        passwordHint = stringResource(R.string.password_hint),
        signIn = stringResource(R.string.sign_in),
        signOut = stringResource(R.string.sign_out),
    )

    val scheduleStrings = ScheduleStrings(
        railLabel = railLabel,
        airLabel = airLabel,
        availabilityTab = stringResource(R.string.tab_availability),
        timetableTab = stringResource(R.string.tab_timetable),
        originLabel = stringResource(R.string.label_origin),
        destinationLabel = stringResource(R.string.label_destination),
        searchBtn = stringResource(R.string.btn_search),
        snipeBtn = stringResource(R.string.btn_snipe),
        pickLocationTitle = pickLocationTitle,
        searchPlaceholder = searchPlaceholder,
        closeLabel = closeLabel,
        emptyResults = stringResource(R.string.empty_schedule),
        seatsLeftLabel = stringResource(R.string.seats_left),
    )

    val hudLabels = HudLabels(
        statusGhost = stringResource(DesignR.string.hud_ghost_cloak),
        statusGatePrefix = stringResource(DesignR.string.hud_rate_gate),
        statusArmedSuffix = stringResource(DesignR.string.hud_armed),
        statusIdle = stringResource(DesignR.string.hud_standby),
        metricTasks = stringResource(DesignR.string.hud_tasks),
        metricGate = stringResource(DesignR.string.hud_rate_gate),
        metricMidnight = stringResource(DesignR.string.sniper_trigger_midnight_short),
        gateClear = stringResource(DesignR.string.hud_clear),
        panicStop = stringResource(DesignR.string.hud_panic_stop),
        ghostCloak = stringResource(DesignR.string.hud_ghost),
        ghostUnmask = stringResource(DesignR.string.hud_unmask),
        testSiren = stringResource(DesignR.string.hud_test_siren),
    )

    CompositionLocalProvider(LocalGhostCloak provides ghostCloak) {
        SecureScreenEffect()

        val errText = startupError
        if (errText != null) {
            StartupFailureScreen(
                errorDetail = errText,
                retryLabel = stringResource(R.string.btn_refresh),
                onRetry = vm::refreshStartup,
            )
            return@CompositionLocalProvider
        }

        if (AppFeatures.LICENSE_GATE_ENABLED && license.status != LicenseStatusKind.ACTIVE) {
            LicenseGateScreen(
                license = license,
                checking = licenseChecking,
                errorMessage = licenseError,
                currentLanguage = language,
                title = stringResource(R.string.license_gate_title),
                copyIdLabel = stringResource(R.string.copy_id),
                refreshLabel = stringResource(R.string.btn_refresh),
                onLanguageChange = vm::setLanguage,
                onRefresh = vm::refreshStartup,
            )
            return@CompositionLocalProvider
        }

        captchaPrompt?.let { req ->
            CaptchaPromptDialog(
                prompt = req,
                title = stringResource(R.string.captcha_title),
                hint = stringResource(R.string.captcha_hint),
                submitLabel = stringResource(R.string.captcha_submit),
                cancelLabel = stringResource(R.string.captcha_cancel),
                onSubmit = vm::submitCaptcha,
                onCancel = vm::dismissCaptcha,
            )
        }

        if (showPermDialog) {
            PermissionsOnboardingDialog(
                onOpenPermissions = {
                    vm.dismissPermissionsOnboarding()
                    navController.navigate(TopRoute.VAULT.route) {
                        popUpTo(TopRoute.SCHEDULE.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onDismiss = vm::dismissPermissionsOnboarding,
            )
        }

        val showBottomBar = TopRoute.entries.any { it.route == currentRoute }

        Scaffold(
            containerColor = CyberPalette.Obsidian,
            topBar = {
                Column {
                    VeloxBrandHeader(
                        railAlive = railAlive,
                        airAlive = airAlive,
                        telemetry = hudTelemetry,
                        hudOpen = hudOpen,
                        hudLabels = hudLabels,
                        currentLanguage = language,
                        ghostCloak = ghostCloak,
                        authOnlineLabel = stringResource(R.string.session_active),
                        authOfflineLabel = stringResource(R.string.session_offline),
                        onToggleHud = { hudOpen = !hudOpen },
                        onLanguageChange = vm::setLanguage,
                        onAuthBadgeClick = {
                            navController.navigate(TopRoute.VAULT.route) {
                                popUpTo(TopRoute.SCHEDULE.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                    StealthCommandHudDrawer(
                        visible = hudOpen,
                        telemetry = hudTelemetry,
                        ghostCloak = ghostCloak,
                        panicBusy = panicBusy,
                        labels = hudLabels,
                        onPanicStop = vm::panicStopAll,
                        onToggleGhost = vm::toggleGhostCloak,
                        onTestSiren = vm::testSiren,
                    )
                    HorizontalDivider(color = CyberPalette.Hairline)
                }
            },
            bottomBar = {
                if (showBottomBar) {
                    VeloxBottomNavBar(
                        currentRoute = currentRoute,
                        hudTelemetry = hudTelemetry,
                        onNavigate = { dest ->
                            navController.navigate(dest.route) {
                                popUpTo(TopRoute.SCHEDULE.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding(),
            ) {
                NavHost(
                    navController = navController,
                    startDestination = TopRoute.SCHEDULE.route,
                ) {
                    composable(TopRoute.SCHEDULE.route) {
                        ScheduleScreen(
                            strings = scheduleStrings,
                            onCreateSniperFromSchedule = { p ->
                                vm.setPendingPrefill(p)
                                navController.navigate("task_builder")
                            },
                        )
                    }
                    composable(TopRoute.SNIPER.route) {
                        TasksMonitorScreen(
                            emptyMessage = stringResource(R.string.empty_tasks),
                            onCreateNew = {
                                vm.setPendingPrefill(null)
                                navController.navigate("task_builder")
                            },
                            onOpenDetail = { taskId ->
                                navController.navigate("task_detail/$taskId")
                            },
                            onOpenCheckout = { hold ->
                                vm.setActiveHold(hold)
                                navController.navigate("checkout")
                            },
                        )
                    }
                    composable(
                        route = "task_detail/{taskId}",
                        arguments = listOf(navArgument("taskId") { type = NavType.LongType }),
                    ) { entry ->
                        val taskId = entry.arguments?.getLong("taskId") ?: 0L
                        TaskDetailScreen(
                            taskId = taskId,
                            onBack = { navController.popBackStack() },
                            onOpenCheckout = { hold ->
                                vm.setActiveHold(hold)
                                navController.navigate("checkout")
                            },
                            onCloneTask = { p ->
                                vm.setPendingPrefill(p)
                                navController.navigate("task_builder")
                            },
                            onBookReturn = { p ->
                                vm.setPendingPrefill(p)
                                navController.navigate("task_builder")
                            },
                        )
                    }
                    composable(TopRoute.TICKETS.route) {
                        TicketsScreen(
                            railLabel = railLabel,
                            airLabel = airLabel,
                            emptyMessage = stringResource(R.string.empty_tickets),
                            refreshLabel = stringResource(R.string.btn_refresh),
                            onBookReturn = { p ->
                                vm.setPendingPrefill(p)
                                navController.navigate("task_builder")
                            },
                        )
                    }
                    composable(TopRoute.VAULT.route) {
                        VaultScreen(
                            accountsLabel = stringResource(R.string.vault_accounts),
                            cardsLabel = stringResource(R.string.vault_cards),
                            passengersLabel = stringResource(R.string.vault_passengers),
                            authAccountSlot = { AuthAccountCard(strings = authStrings) },
                        )
                    }
                    composable("task_builder") {
                        TaskBuilderScreen(
                            prefill = prefill,
                            railLabel = railLabel,
                            airLabel = airLabel,
                            pickLocationTitle = pickLocationTitle,
                            searchPlaceholder = searchPlaceholder,
                            closeLabel = closeLabel,
                            onDone = {
                                vm.setPendingPrefill(null)
                                navController.navigate(TopRoute.SNIPER.route) {
                                    popUpTo(TopRoute.SNIPER.route) { inclusive = true }
                                }
                            },
                            onCancel = {
                                vm.setPendingPrefill(null)
                                navController.popBackStack()
                            },
                        )
                    }
                    composable("checkout") {
                        val hold = activeHold
                        if (hold == null) {
                            LaunchedEffect(Unit) {
                                navController.popBackStack()
                            }
                        } else {
                            CheckoutScreen(
                                hold = hold,
                                onCompleted = {
                                    vm.setActiveHold(null)
                                    navController.navigate(TopRoute.TICKETS.route) {
                                        popUpTo(TopRoute.SCHEDULE.route)
                                    }
                                },
                                onBack = {
                                    vm.setActiveHold(null)
                                    navController.popBackStack()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
