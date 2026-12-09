package com.example.student_wallet.feature.scanner

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.example.student_wallet.feature.scanner.capture.ReceiptCaptureRoute

object ScannerRoutes {
    const val HUB = "scanner"
    const val CAPTURE = "scanner/capture"
}

/** Adds the scanner screens to the app navigation graph. */
fun NavGraphBuilder.scannerGraph(navController: NavController) {
    val back: () -> Unit = { navController.popBackStack() }
    val open: (String) -> Unit = { route -> navController.navigate(route) { launchSingleTop = true } }

    composable(ScannerRoutes.HUB) {
        ScannerScreen(
            onBack = back,
            onOpenCapture = { open(ScannerRoutes.CAPTURE) },
            onOpenQr = null,
            onOpenLibrary = null,
            onOpenDebt = null,
        )
    }
    composable(ScannerRoutes.CAPTURE) {
        // The picture is handed to the receipt review screen once it exists; until then it
        // stays in the capture cache, which the image store clears after a day.
        ReceiptCaptureRoute(onCaptured = { back() }, onBack = back)
    }
}
