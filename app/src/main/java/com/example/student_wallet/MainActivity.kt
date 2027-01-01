package com.example.student_wallet

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.student_wallet.core.account.AccountPushManager
import com.example.student_wallet.core.data.locale.AppLocaleManager
import kotlinx.coroutines.flow.MutableStateFlow
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.ui.locale.ProvideAppLanguage
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.ui.AssistantLauncher
import com.example.student_wallet.feature.assistant.ui.AssistantScreen
import com.example.student_wallet.feature.budget.BudgetScreen
import com.example.student_wallet.feature.group.GroupScreen
import com.example.student_wallet.feature.scanner.ScannerRoutes
import com.example.student_wallet.feature.scanner.scannerGraph
import com.example.student_wallet.feature.security.SecurityScreen
import com.example.student_wallet.feature.security.audit.AuditJournalScreen
import com.example.student_wallet.feature.security.lock.AppLockManager
import com.example.student_wallet.feature.security.ui.AppLockOverlayRoute
import com.example.student_wallet.feature.transaction.TransactionScreen
import com.example.student_wallet.ui.home.HomeScreen
import com.example.student_wallet.ui.navigation.WalletBottomBar
import com.example.student_wallet.ui.navigation.WalletTab
import com.example.student_wallet.ui.welcome.WelcomeScreen
import org.koin.compose.koinInject

private object AppRoutes {
    const val HOME = "home"
    const val TRANSACTION = "transaction"
    const val WALLETS = "wallets"
    const val BUDGET = "budget"
    const val GROUP = "group"
    const val SECURITY = "security"
    const val AUDIT_JOURNAL = "audit_journal"
    const val ASSISTANT = "assistant"
    const val SHOW_MEAL_SUGGESTIONS = "showMealSuggestions"
    const val ASSISTANT_DESTINATION = "$ASSISTANT?$SHOW_MEAL_SUGGESTIONS={$SHOW_MEAL_SUGGESTIONS}"
}

internal fun extractPendingLinkedGroupId(rawExtra: Long): Long? =
    rawExtra.takeIf { it > 0L }

private data class PushGroupTarget(
    val groupId: Long,
    val nonce: Long = System.nanoTime(),
)

class MainActivity : FragmentActivity() {

    private val pendingPushGroupTarget = MutableStateFlow<PushGroupTarget?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumePushIntent(intent)
    }

    private fun consumePushIntent(intent: Intent?) {
        if (intent == null) return
        val openLinked = intent.getBooleanExtra(AccountPushManager.EXTRA_OPEN_LINKED_TAB, false)
        val extraGroupId = extractPendingLinkedGroupId(
            intent.getLongExtra(AccountPushManager.EXTRA_LINKED_GROUP_ID, -1L),
        )
        val fcmGroupId = extractPendingLinkedGroupId(
            intent.getStringExtra("groupId")?.toLongOrNull() ?: -1L,
        )
        val resolvedGroupId = extraGroupId ?: fcmGroupId ?: -1L
        if (openLinked || resolvedGroupId > 0L) {
            pendingPushGroupTarget.value = PushGroupTarget(groupId = resolvedGroupId)
            intent.removeExtra(AccountPushManager.EXTRA_OPEN_LINKED_TAB)
            intent.removeExtra(AccountPushManager.EXTRA_LINKED_GROUP_ID)
            intent.removeExtra("groupId")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumePushIntent(intent)
        val onboarding = getSharedPreferences("student_wallet_onboarding", MODE_PRIVATE)
        val initialLanguage = AppLocaleManager.readSavedLanguage(this)
        setContent {
            var welcomeCompleted by remember { mutableStateOf(onboarding.getBoolean("welcome_completed", false)) }
            val isFirstWalletVisit = remember { !welcomeCompleted }
            val settingsRepository: SettingsRepository = koinInject()
            val appLockManager: AppLockManager = koinInject()
            val settings by settingsRepository.observeSettings()
                .collectAsStateWithLifecycle(initialValue = UserSettings(language = initialLanguage))
            val lockState by appLockManager.state.collectAsStateWithLifecycle()
            val pushTarget by pendingPushGroupTarget.collectAsStateWithLifecycle()

            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // Keep Android status bar and navigation bar icon contrast synced with Light/Dark/System override.
            DisposableEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
                onDispose {}
            }

            DisposableEffect(lockState.isPinEnabled) {
                if (lockState.isPinEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                onDispose {}
            }

            ProvideAppLanguage(language = settings.language) {
                Student_walletTheme(
                    darkTheme = darkTheme,
                    dynamicColor = settings.dynamicColor,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (lockState.isInitialized) {
                            AnimatedContent(
                                targetState = welcomeCompleted,
                                transitionSpec = {
                                    (fadeIn(tween(300, delayMillis = 90)) + scaleIn(initialScale = 0.985f))
                                        .togetherWith(fadeOut(tween(190)))
                                },
                                label = "welcomeToWallet",
                            ) { completed ->
                                if (completed) {
                                    StudentWalletMainScreen(
                                        settings = settings,
                                        isAppLocked = lockState.isLocked,
                                        isFirstWalletVisit = isFirstWalletVisit,
                                        pushGroupTarget = pushTarget,
                                        onConsumePushGroupTarget = { pendingPushGroupTarget.value = null },
                                    )
                                } else {
                                    WelcomeScreen(
                                        onContinue = {
                                            onboarding.edit().putBoolean("welcome_completed", true).apply()
                                            welcomeCompleted = true
                                        },
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background),
                            )
                        }

                        AnimatedVisibility(
                            visible = lockState.isInitialized && lockState.isLocked,
                            enter = fadeIn(tween(220)) + scaleIn(initialScale = 1.03f, animationSpec = tween(220)),
                            exit = fadeOut(tween(240)) + scaleOut(targetScale = 0.96f, animationSpec = tween(240)),
                        ) {
                            // Intercept touch events so the underlying NavHost cannot be tapped while locked.
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ),
                            ) {
                                AppLockOverlayRoute(appLockManager = appLockManager)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudentWalletMainScreen(
    settings: UserSettings,
    isAppLocked: Boolean = false,
    isFirstWalletVisit: Boolean = false,
    pushGroupTarget: PushGroupTarget? = null,
    onConsumePushGroupTarget: () -> Unit = {},
) {
    val navController = rememberNavController()
    val haptic = LocalHapticFeedback.current
    var isGroupDetailVisible by rememberSaveable { mutableStateOf(false) }
    var groupReturnToRootRequest by rememberSaveable { mutableIntStateOf(0) }
    var pendingLinkedGroupId by rememberSaveable { mutableLongStateOf(-1L) }
    var pendingLinkedGroupNonce by rememberSaveable { mutableLongStateOf(0L) }
    var transactionEntryRequest by rememberSaveable { mutableIntStateOf(0) }
    var openSecurityAccountRequest by rememberSaveable { mutableIntStateOf(0) }
    var pendingTransactionDetailId by rememberSaveable { mutableStateOf<Long?>(null) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val selectedTab = when {
        currentRoute == AppRoutes.WALLETS -> AppRoutes.TRANSACTION
        currentRoute == AppRoutes.AUDIT_JOURNAL -> AppRoutes.SECURITY
        currentRoute?.substringBefore('/') == ScannerRoutes.HUB -> AppRoutes.HOME
        else -> currentRoute ?: AppRoutes.HOME
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(pushGroupTarget?.nonce, isAppLocked) {
        if (pushGroupTarget != null && !isAppLocked) {
            pendingLinkedGroupId = pushGroupTarget.groupId
            pendingLinkedGroupNonce = pushGroupTarget.nonce
            if (currentRoute != AppRoutes.GROUP) {
                navigateToTab(AppRoutes.GROUP)
            }
            onConsumePushGroupTarget()
        }
    }

    val openQuickAddTransaction: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        transactionEntryRequest++
        navigateToTab(AppRoutes.TRANSACTION)
    }

    val showFab = currentRoute == AppRoutes.HOME || currentRoute == AppRoutes.TRANSACTION
    val showAssistantFab = !isAppLocked &&
        (showFab || currentRoute == AppRoutes.BUDGET)
    val canShowBottomBar = !isAppLocked && currentRoute?.startsWith("${ScannerRoutes.HUB}/") != true

    val assistantHost = rememberAssistantHost(navController) { place ->
        navigateToTab(
            when (place) {
                AppPlace.GROUP -> AppRoutes.GROUP
                AppPlace.TRANSACTIONS -> AppRoutes.TRANSACTION
                else -> AppRoutes.BUDGET
            },
        )
    }
    val assistant: @Composable () -> Unit = {
        AssistantLauncher(
            host = assistantHost,
            visible = showAssistantFab,
            isHome = currentRoute == AppRoutes.HOME,
            isBudgetOpen = currentRoute == AppRoutes.BUDGET,
            isFirstWalletVisit = isFirstWalletVisit,
            onOpenAssistant = {
                navController.navigate(AppRoutes.ASSISTANT) { launchSingleTop = true }
            },
            onOpenMealSuggestions = {
                navController.navigate("${AppRoutes.ASSISTANT}?${AppRoutes.SHOW_MEAL_SUGGESTIONS}=true") {
                    launchSingleTop = true
                }
            },
            onOpenBudget = { navigateToTab(AppRoutes.BUDGET) },
        )
    }

    val walletLabel = stringResource(R.string.nav_wallet)
    val txLabel = stringResource(R.string.nav_transactions)
    val budgetLabel = stringResource(R.string.nav_budget)
    val groupLabel = stringResource(R.string.nav_group)
    val settingsLabel = stringResource(R.string.nav_settings)
    val bottomNavTabs = remember(walletLabel, txLabel, budgetLabel, groupLabel, settingsLabel) {
        listOf(
            WalletTab(AppRoutes.HOME, walletLabel, R.drawable.ic_nav_wallet),
            WalletTab(AppRoutes.TRANSACTION, txLabel, R.drawable.ic_nav_transactions),
            WalletTab(AppRoutes.BUDGET, budgetLabel, R.drawable.ic_nav_budget),
            WalletTab(AppRoutes.GROUP, groupLabel, R.drawable.ic_nav_group),
            WalletTab(AppRoutes.SECURITY, settingsLabel, R.drawable.ic_nav_settings),
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            if (currentRoute != AppRoutes.TRANSACTION) Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                assistant()
                AnimatedVisibility(
                    visible = showFab,
                    enter = scaleIn(WalletMotion.SnappySpring) + fadeIn(tween(180)),
                    exit = scaleOut(tween(150)) + fadeOut(tween(140)),
                ) {
                    FloatingActionButton(
                        onClick = openQuickAddTransaction,
                        shape = RoundedCornerShape(18.dp),
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        elevation = FloatingActionButtonDefaults.elevation(
                            defaultElevation = 4.dp,
                            pressedElevation = 1.dp,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.fab_add_transaction),
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (canShowBottomBar) {
                val isAssistantRoute = currentRoute == AppRoutes.ASSISTANT_DESTINATION
                val density = LocalDensity.current
                val imeVisible = if (isAssistantRoute) {
                    val imeInsets = WindowInsets.ime
                    val hiddenByIme by remember(density, imeInsets) {
                        androidx.compose.runtime.derivedStateOf {
                            imeInsets.getBottom(density) > 0
                        }
                    }
                    hiddenByIme
                } else {
                    false
                }
                if (!imeVisible) {
                    WalletBottomBar(
                        tabs = bottomNavTabs,
                        selectedRoute = selectedTab,
                        onSelect = { tab ->
                            if (currentRoute != tab.route) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val returnedToRoot = tab.route == selectedTab &&
                                    navController.popBackStack(tab.route, inclusive = false)
                                if (!returnedToRoot) navigateToTab(tab.route)
                            } else if (tab.route == AppRoutes.GROUP && isGroupDetailVisible) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                groupReturnToRootRequest++
                            }
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppRoutes.HOME,
            modifier = Modifier.padding(innerPadding),
            enterTransition = {
                fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                    scaleIn(initialScale = 0.985f, animationSpec = tween(220))
            },
            exitTransition = {
                fadeOut(tween(150, easing = FastOutSlowInEasing))
            },
            popEnterTransition = {
                fadeIn(tween(200, easing = FastOutSlowInEasing))
            },
            popExitTransition = {
                fadeOut(tween(150, easing = FastOutSlowInEasing))
            },
        ) {
            composable(AppRoutes.HOME) {
                HomeScreen(
                    onOpenScanner = {
                        navController.navigate(ScannerRoutes.HUB) { launchSingleTop = true }
                    },
                    onOpenQrScanner = {
                        navController.navigate(ScannerRoutes.QR) { launchSingleTop = true }
                    },
                    onOpenGroup = { navigateToTab(AppRoutes.GROUP) },
                    onOpenBudget = { navigateToTab(AppRoutes.BUDGET) },
                    onOpenTransaction = { navigateToTab(AppRoutes.TRANSACTION) },
                    onWallets = { navController.navigate(AppRoutes.WALLETS) { launchSingleTop = true } },
                    onOpenTransactionDetail = { transactionId ->
                        pendingTransactionDetailId = transactionId
                        navigateToTab(AppRoutes.TRANSACTION)
                    },
                    onOpenSecurity = { navigateToTab(AppRoutes.SECURITY) },
                    currency = settings.currency,
                )
            }
            composable(AppRoutes.WALLETS) {
                com.example.student_wallet.feature.transaction.wallet.WalletScreen(settings.currency, isAppLocked) {
                    navController.popBackStack()
                }
            }
            composable(AppRoutes.TRANSACTION) {
                TransactionScreen(
                    onWallets = { navController.navigate(AppRoutes.WALLETS) { launchSingleTop = true } },
                    openEntryRequest = transactionEntryRequest,
                    isAppLocked = isAppLocked,
                    assistant = assistant,
                    pendingTransactionDetailId = pendingTransactionDetailId,
                    onConsumeTransactionDetail = { pendingTransactionDetailId = null },
                )
            }
            composable(AppRoutes.BUDGET) { BudgetScreen(currency = settings.currency) }
            composable(AppRoutes.GROUP) {
                GroupScreen(
                    isAppLocked = isAppLocked,
                    returnToRootRequest = groupReturnToRootRequest,
                    pendingLinkedGroupId = pendingLinkedGroupId,
                    pendingLinkedGroupNonce = pendingLinkedGroupNonce,
                    onConsumePendingLinkedGroup = {
                        pendingLinkedGroupId = -1L
                        pendingLinkedGroupNonce = 0L
                    },
                    onDetailVisibilityChanged = { isGroupDetailVisible = it },
                    onOpenVietQrPayment = { prefill ->
                        val target = if (prefill != null) {
                            ScannerRoutes.debtRequest(prefill.amount, prefill.note)
                        } else {
                            ScannerRoutes.DEBT
                        }
                        navController.navigate(target) { launchSingleTop = true }
                    },
                    onOpenAccountSettings = {
                        openSecurityAccountRequest++
                        navigateToTab(AppRoutes.SECURITY)
                    },
                )
            }
            composable(AppRoutes.SECURITY) {
                SecurityScreen(
                    isAppLocked = isAppLocked,
                    openAccountPageRequest = openSecurityAccountRequest,
                    onConsumeOpenAccountPage = { openSecurityAccountRequest = 0 },
                    onOpenAuditJournal = {
                        navController.navigate(AppRoutes.AUDIT_JOURNAL) { launchSingleTop = true }
                    },
                )
            }
            scannerGraph(navController)
            composable(
                route = AppRoutes.AUDIT_JOURNAL,
                enterTransition = {
                    slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 3 } +
                        fadeIn(tween(240))
                },
                exitTransition = {
                    fadeOut(tween(180))
                },
                popEnterTransition = {
                    fadeIn(tween(200))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 3 } +
                        fadeOut(tween(200))
                },
            ) {
                AuditJournalScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = AppRoutes.ASSISTANT_DESTINATION,
                arguments = listOf(navArgument(AppRoutes.SHOW_MEAL_SUGGESTIONS) {
                    type = NavType.BoolType
                    defaultValue = false
                }),
            ) { entry ->
                AssistantScreen(
                    host = assistantHost,
                    openMealSuggestionsOnEntry = entry.arguments?.getBoolean(AppRoutes.SHOW_MEAL_SUGGESTIONS) == true,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
