package tm.veloxpass.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.LocalGhostCloak
import tm.veloxpass.core.designsystem.VeloxBrandHeader
import tm.veloxpass.core.model.LicenseStatusKind
import tm.veloxpass.feature.auth.AuthAccountCard
import tm.veloxpass.feature.auth.AuthStrings
import tm.veloxpass.feature.auth.CaptchaPromptDialog
import tm.veloxpass.feature.auth.LicenseGateScreen
import tm.veloxpass.feature.checkout.CheckoutScreen
import tm.veloxpass.feature.schedule.ScheduleScreen
import tm.veloxpass.feature.schedule.ScheduleStrings
import tm.veloxpass.feature.sniper.TaskBuilderScreen
import tm.veloxpass.feature.sniper.TasksMonitorScreen
import tm.veloxpass.feature.tickets.TicketsScreen
import tm.veloxpass.feature.vault.VaultScreen

private enum class TopRoute(val route: String, val icon: ImageVector, val labelRes: Int) {
    SCHEDULE("schedule", CyberIcons.Schedule, R.string.nav_schedule),
    SNIPER("sniper", CyberIcons.Tasks, R.string.nav_sniper),
    TICKETS("tickets", CyberIcons.Tickets, R.string.nav_tickets),
    VAULT("vault", CyberIcons.VaultMask, R.string.nav_vault),
}

@Composable
fun VeloxRootScreen(vm: MainViewModel) {
    val language by vm.language.collectAsStateWithLifecycle()
    val ghostCloak by vm.ghostCloak.collectAsStateWithLifecycle()
    val railAlive by vm.railAlive.collectAsStateWithLifecycle()
    val airAlive by vm.airAlive.collectAsStateWithLifecycle()
    val license by vm.licenseState.collectAsStateWithLifecycle()
    val cooldown by vm.rateCooldownSec.collectAsStateWithLifecycle()
    val captchaPrompt by vm.activeCaptcha.collectAsStateWithLifecycle()
    val prefill by vm.pendingPrefill.collectAsStateWithLifecycle()
    val activeHold by vm.activeHold.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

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

    CompositionLocalProvider(LocalGhostCloak provides ghostCloak) {
        if (license.status != LicenseStatusKind.ACTIVE) {
            LicenseGateScreen(
                license = license,
                title = stringResource(R.string.license_gate_title),
                copyIdLabel = stringResource(R.string.copy_id),
                refreshLabel = stringResource(R.string.btn_refresh),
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

        val showBottomBar = TopRoute.entries.any { it.route == currentRoute }

        Scaffold(
            containerColor = CyberPalette.Obsidian,
            topBar = {
                Column {
                    VeloxBrandHeader(
                        railAlive = railAlive,
                        airAlive = airAlive,
                        rateCooldownSec = cooldown,
                        currentLanguage = language,
                        ghostCloak = ghostCloak,
                        onLanguageChange = vm::setLanguage,
                        onToggleGhostCloak = vm::toggleGhostCloak,
                    )
                    HorizontalDivider(color = CyberPalette.Hairline)
                }
            },
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(containerColor = CyberPalette.CardSurface) {
                        TopRoute.entries.forEach { dest ->
                            NavigationBarItem(
                                selected = currentRoute == dest.route,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(TopRoute.SCHEDULE.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(dest.icon, contentDescription = null, modifier = Modifier.size(22.dp))
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyberPalette.Cyan,
                                    selectedTextColor = CyberPalette.Cyan,
                                    unselectedIconColor = CyberPalette.TextSecondary,
                                    unselectedTextColor = CyberPalette.TextSecondary,
                                    indicatorColor = CyberPalette.Cyan.copy(alpha = 0.14f),
                                ),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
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
                            createLabel = stringResource(R.string.btn_new_task),
                            emptyMessage = stringResource(R.string.empty_tasks),
                            closeLabel = closeLabel,
                            onCreateNew = {
                                vm.setPendingPrefill(null)
                                navController.navigate("task_builder")
                            },
                            onOpenCheckout = { hold ->
                                vm.setActiveHold(hold)
                                navController.navigate("checkout")
                            },
                        )
                    }
                    composable(TopRoute.TICKETS.route) {
                        TicketsScreen(
                            railLabel = railLabel,
                            airLabel = airLabel,
                            emptyMessage = stringResource(R.string.empty_tickets),
                            refreshLabel = stringResource(R.string.btn_refresh),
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
