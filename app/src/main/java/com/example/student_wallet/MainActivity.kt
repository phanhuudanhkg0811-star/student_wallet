package com.example.student_wallet

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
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
import org.koin.compose.koinInject

private object AppRoutes {
    const val HOME = "home"
    const val TRANSACTION = "transaction"
    const val BUDGET = "budget"
    const val GROUP = "group"
    const val SECURITY = "security"
    const val AUDIT_JOURNAL = "audit_journal"
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val bottomNavTabs = listOf(
    BottomNavTab(AppRoutes.HOME, "Trang chủ", Icons.Filled.Home, Icons.Outlined.Home),
    BottomNavTab(
        AppRoutes.TRANSACTION,
        "Giao dịch",
        Icons.AutoMirrored.Filled.ReceiptLong,
        Icons.AutoMirrored.Outlined.ReceiptLong,
    ),
    BottomNavTab(
        AppRoutes.BUDGET,
        "Ngân sách",
        Icons.Filled.AccountBalanceWallet,
        Icons.Outlined.AccountBalanceWallet,
    ),
    BottomNavTab(AppRoutes.GROUP, "Nhóm", Icons.Filled.Groups, Icons.Outlined.Groups),
    BottomNavTab(AppRoutes.SECURITY, "Cài đặt", Icons.Filled.Security, Icons.Outlined.Security),
)

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settingsRepository: SettingsRepository = koinInject()
            val appLockManager: AppLockManager = koinInject()
            val settings by settingsRepository.observeSettings()
                .collectAsStateWithLifecycle(initialValue = UserSettings())
            val lockState by appLockManager.state.collectAsStateWithLifecycle()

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

            Student_walletTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (lockState.isInitialized) {
                        StudentWalletMainScreen(settings = settings, isAppLocked = lockState.isLocked)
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

@Composable
fun StudentWalletMainScreen(settings: UserSettings, isAppLocked: Boolean = false) {
    val navController = rememberNavController()
    val haptic = LocalHapticFeedback.current
    var transactionEntryRequest by rememberSaveable { mutableIntStateOf(0) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val openQuickAddTransaction: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        transactionEntryRequest++
        navigateToTab(AppRoutes.TRANSACTION)
    }

    val showFab = currentDestination?.route in setOf(AppRoutes.HOME, AppRoutes.TRANSACTION)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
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
                    Icon(imageVector = Icons.Filled.Add, contentDescription = "Thêm giao dịch")
                }
            }
        },
        bottomBar = {
            Column {
                HorizontalDivider(color = MaterialTheme.financeColors.cardBorder, thickness = 1.dp)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    bottomNavTabs.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.1f else 1f,
                            animationSpec = WalletMotion.SnappySpring,
                            label = "navIconScale_${tab.route}",
                        )
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    navigateToTab(tab.route)
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label,
                                    modifier = Modifier.graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    },
                                )
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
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
                    onOpenSecurity = { navigateToTab(AppRoutes.SECURITY) },
                    onAddTransaction = openQuickAddTransaction,
                    currency = settings.currency,
                )
            }
            composable(AppRoutes.TRANSACTION) {
                TransactionScreen(openEntryRequest = transactionEntryRequest, isAppLocked = isAppLocked)
            }
            composable(AppRoutes.BUDGET) { BudgetScreen() }
            composable(AppRoutes.GROUP) { GroupScreen() }
            composable(AppRoutes.SECURITY) {
                SecurityScreen(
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
        }
    }
}
