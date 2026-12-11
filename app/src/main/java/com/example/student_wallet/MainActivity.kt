package com.example.student_wallet

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.student_wallet.core.ui.theme.Student_walletTheme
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
    val icon: ImageVector,
)

private val bottomNavTabs = listOf(
    BottomNavTab(AppRoutes.HOME, "Trang chủ", Icons.Filled.Home),
    BottomNavTab(AppRoutes.TRANSACTION, "Giao dịch", Icons.AutoMirrored.Filled.ReceiptLong),
    BottomNavTab(AppRoutes.BUDGET, "Ngân sách", Icons.Filled.AccountBalanceWallet),
    BottomNavTab(AppRoutes.GROUP, "Nhóm", Icons.Filled.Groups),
    BottomNavTab(AppRoutes.SECURITY, "Cài đặt", Icons.Filled.Security),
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

                    if (lockState.isInitialized && lockState.isLocked) {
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

    val showFab = currentDestination?.route in setOf(AppRoutes.HOME, AppRoutes.TRANSACTION)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        floatingActionButton = {
            if (showFab) {
                FloatingActionButton(
                    onClick = {
                        transactionEntryRequest++
                        navigateToTab(AppRoutes.TRANSACTION)
                    },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(imageVector = Icons.Filled.Add, contentDescription = "Thêm giao dịch")
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                bottomNavTabs.forEach { tab ->
                    val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = { navigateToTab(tab.route) },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppRoutes.HOME,
            modifier = Modifier.padding(innerPadding),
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
            composable(AppRoutes.AUDIT_JOURNAL) {
                AuditJournalScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
