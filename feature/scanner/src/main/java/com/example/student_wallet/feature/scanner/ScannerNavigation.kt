package com.example.student_wallet.feature.scanner

import android.net.Uri
import android.os.Bundle
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import com.example.student_wallet.feature.scanner.capture.ReceiptCaptureRoute
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import com.example.student_wallet.feature.scanner.debt.DebtForms
import com.example.student_wallet.feature.scanner.debt.DebtPaymentRoute
import com.example.student_wallet.feature.scanner.debt.RequestForm
import com.example.student_wallet.feature.scanner.library.ReceiptLibraryRoute
import com.example.student_wallet.feature.scanner.qr.QrScanRoute
import com.example.student_wallet.feature.scanner.qr.pay.PayListRoute
import com.example.student_wallet.feature.scanner.qr.pay.PayRoute
import com.example.student_wallet.feature.scanner.receipt.ReceiptImageViewer
import com.example.student_wallet.feature.scanner.receipt.ReceiptReviewRoute
import kotlinx.coroutines.CancellationException
import org.koin.compose.koinInject

object ScannerRoutes {
    const val HUB = "scanner"
    const val CAPTURE = "scanner/capture"
    const val QR = "scanner/qr"
    const val LIBRARY = "scanner/library"
    const val DEBT = "scanner/debt"
    internal const val PAYMENTS = "scanner/pay"
    internal const val PAYMENT = "scanner/pay/{id}"

    internal fun payment(id: String): String = "$PAYMENTS/$id"

    private const val ARG_AMOUNT = "amount"
    private const val ARG_CONTENT = "content"
    internal const val DEBT_PATTERN = "$DEBT?$ARG_AMOUNT={$ARG_AMOUNT}&$ARG_CONTENT={$ARG_CONTENT}"

    /**
     * [DEBT] with a new request already filled in for the user to check. Nothing is created by opening it, and values the form
     * would not accept are left empty.
     */
    fun debtRequest(amount: Long?, content: String?): String = listOfNotNull(
        amount?.let { "$ARG_AMOUNT=$it" },
        content?.takeIf(String::isNotBlank)?.let { "$ARG_CONTENT=${Uri.encode(it)}" },
    ).joinToString("&").let { if (it.isEmpty()) DEBT else "$DEBT?$it" }

    internal val debtArguments = listOf(ARG_AMOUNT, ARG_CONTENT).map { name ->
        navArgument(name) {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        }
    }

    internal fun debtPrefillOf(arguments: Bundle?): RequestForm? =
        DebtForms.prefill(arguments?.getString(ARG_AMOUNT), arguments?.getString(ARG_CONTENT))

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

    composable(ScannerRoutes.HUB) { entry ->
        val images = koinInject<ReceiptImageStore>()
        var count by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(entry, images) {
            entry.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    count = images.listReceipts().size
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    count = null
                }
            }
        }
        ScannerScreen(
            receiptCount = count,
            snackbarHostState = rememberSaveFeedback(entry),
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
            onSaved = { path, summary ->
                navController.popBackStack(ScannerRoutes.CAPTURE, inclusive = true)
                val saved = Bundle().apply {
                    putString("path", path)
                    putString("summary", summary)
                }
                navController.currentBackStackEntry?.savedStateHandle?.set("scannerSaved", saved)
            },
        )
    }
    composable(ScannerRoutes.QR) {
        QrScanRoute(
            onBack = back,
            onOpenPayment = { open(ScannerRoutes.payment(it)) },
            onOpenPayments = { open(ScannerRoutes.PAYMENTS) },
        )
    }
    composable(ScannerRoutes.PAYMENTS) {
        PayListRoute(onBack = back, onOpen = { open(ScannerRoutes.payment(it)) })
    }
    composable(ScannerRoutes.PAYMENT, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
        PayRoute(
            sessionId = entry.arguments?.getString("id").orEmpty(),
            onBack = back,
            onOpen = { id ->
                navController.navigate(ScannerRoutes.payment(id)) {
                    popUpTo(ScannerRoutes.PAYMENT) { inclusive = true }
                }
            },
        )
    }
    composable(ScannerRoutes.LIBRARY) { entry ->
        ReceiptLibraryRoute(
            onBack = back,
            onCapture = { open(ScannerRoutes.CAPTURE) },
            snackbarHostState = rememberSaveFeedback(entry),
        )
    }
    composable(ScannerRoutes.DEBT_PATTERN, arguments = ScannerRoutes.debtArguments) { entry ->
        DebtPaymentRoute(prefill = ScannerRoutes.debtPrefillOf(entry.arguments), onBack = back)
    }
}

@Composable
private fun rememberSaveFeedback(entry: NavBackStackEntry): SnackbarHostState {
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    var showImage by rememberSaveable { mutableStateOf<String?>(null) }
    val handle = entry.savedStateHandle
    val saved by handle.getStateFlow<Bundle?>("scannerSaved", null).collectAsStateWithLifecycle()
    LaunchedEffect(saved) {
        val result = saved ?: return@LaunchedEffect
        val action = snackbar.showSnackbar(
            message = resources.getString(R.string.scanner_saved_snackbar, result.getString("summary").orEmpty()),
            actionLabel = resources.getString(R.string.scanner_action_view_image),
            duration = SnackbarDuration.Short,
        )
        if (action == SnackbarResult.ActionPerformed) showImage = result.getString("path")
        handle["scannerSaved"] = null
    }
    showImage?.let { path -> ReceiptImageViewer(path) { showImage = null } }
    return snackbar
}
