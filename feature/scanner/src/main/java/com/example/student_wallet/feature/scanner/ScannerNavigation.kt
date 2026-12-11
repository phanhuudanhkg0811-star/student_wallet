package com.example.student_wallet.feature.scanner

import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.student_wallet.feature.scanner.capture.ReceiptCaptureRoute
import com.example.student_wallet.feature.scanner.debt.DebtPaymentRoute
import com.example.student_wallet.feature.scanner.library.ReceiptLibraryRoute
import com.example.student_wallet.feature.scanner.qr.QrScanRoute
import com.example.student_wallet.feature.scanner.receipt.ReceiptReviewRoute

object ScannerRoutes {
    const val HUB = "scanner"
    const val CAPTURE = "scanner/capture"
    const val QR = "scanner/qr"
    const val LIBRARY = "scanner/library"
    const val DEBT = "scanner/debt"

    private const val REVIEW_BASE = "scanner/review"
    private const val ARG_IMAGE_PATH = "imagePath"
    internal const val REVIEW = "$REVIEW_BASE?$ARG_IMAGE_PATH={$ARG_IMAGE_PATH}"

    internal fun review(imagePath: String): String =
        "$REVIEW_BASE?$ARG_IMAGE_PATH=${Uri.encode(imagePath)}"

    internal val reviewArguments = listOf(
        navArgument(ARG_IMAGE_PATH) { type = NavType.StringType },
    )

    internal fun imagePathOf(arguments: Bundle?): String? =
        arguments?.getString(ARG_IMAGE_PATH)
}

/** Adds the scanner screens to the app navigation graph. */
fun NavGraphBuilder.scannerGraph(navController: NavController) {
    val back: () -> Unit = { navController.popBackStack() }
    val open: (String) -> Unit = { route -> navController.navigate(route) { launchSingleTop = true } }

    composable(ScannerRoutes.HUB) {
        ScannerScreen(
            onBack = back,
            onOpenCapture = { open(ScannerRoutes.CAPTURE) },
            onOpenQr = { open(ScannerRoutes.QR) },
            onOpenLibrary = { open(ScannerRoutes.LIBRARY) },
            onOpenDebt = { open(ScannerRoutes.DEBT) },
        )
    }
    composable(ScannerRoutes.CAPTURE) {
        ReceiptCaptureRoute(
            onCaptured = { path -> open(ScannerRoutes.review(path)) },
            onBack = back,
        )
    }
    composable(ScannerRoutes.REVIEW, arguments = ScannerRoutes.reviewArguments) { entry ->
        val imagePath = ScannerRoutes.imagePathOf(entry.arguments)
        if (imagePath == null) {
            LaunchedEffect(Unit) { navController.popBackStack() }
            return@composable
        }
        ReceiptReviewRoute(
            imagePath = imagePath,
            onBack = back,
            onSaved = { navController.popBackStack(ScannerRoutes.CAPTURE, inclusive = true) },
        )
    }
    composable(ScannerRoutes.QR) { QrScanRoute(onBack = back) }
    composable(ScannerRoutes.LIBRARY) { ReceiptLibraryRoute(onBack = back) }
    composable(ScannerRoutes.DEBT) { DebtPaymentRoute(onBack = back) }
}
