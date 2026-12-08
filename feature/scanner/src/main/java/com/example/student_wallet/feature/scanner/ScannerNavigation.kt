package com.example.student_wallet.feature.scanner

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

object ScannerRoutes {
    const val HUB = "scanner"
}

/** Adds the scanner screens to the app navigation graph. */
fun NavGraphBuilder.scannerGraph(navController: NavController) {
    val back: () -> Unit = { navController.popBackStack() }
    val open: (String) -> Unit = { route -> navController.navigate(route) { launchSingleTop = true } }

    composable(ScannerRoutes.HUB) {
        ScannerScreen(
            onBack = back,
            onOpenCapture = null,
            onOpenQr = null,
            onOpenLibrary = null,
            onOpenDebt = null,
        )
    }
}
