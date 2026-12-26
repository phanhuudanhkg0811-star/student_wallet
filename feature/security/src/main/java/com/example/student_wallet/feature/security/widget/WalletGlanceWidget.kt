package com.example.student_wallet.feature.security.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.student_wallet.core.R as CoreR
import com.example.student_wallet.core.data.locale.AppLocaleManager
import com.example.student_wallet.core.domain.budget.BudgetLevel
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.feature.security.R
import com.example.student_wallet.feature.security.data.SecurityLockStore
import com.example.student_wallet.feature.security.ui.WalletHeroMint
import com.example.student_wallet.feature.security.ui.WalletHeroStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.koin.core.context.GlobalContext

class WalletGlanceWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(SIZE_2X2, SIZE_4X1, SIZE_4X2),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val koin = GlobalContext.getOrNull()
        val txRepo = koin?.let { runCatching { it.get<TransactionRepository>() }.getOrNull() }
        val settingsRepo = koin?.let { runCatching { it.get<SettingsRepository>() }.getOrNull() }

        val budgetRepo = koin?.getOrNull<BudgetRepository>()
        val savingRepo = koin?.getOrNull<SavingGoalRepository>()
        val summaryFlow = if (txRepo != null && settingsRepo != null && budgetRepo != null && savingRepo != null) {
            observeWidgetSummary(txRepo, settingsRepo, budgetRepo, savingRepo)
        } else {
            flowOf(WidgetSummaryCalculator.compute(emptyList(), UserSettings()))
        }

        val initialSummary = runCatching { summaryFlow.first() }
            .getOrElse { WidgetSummaryCalculator.compute(emptyList(), UserSettings()) }
        val lockStore = koin?.getOrNull<SecurityLockStore>()
        val isPinEnabledFlow = lockStore?.lockPrefsFlow
            ?.map { it.isPinEnabled }
            ?: flowOf(false)
        val initialPinEnabled = runCatching { isPinEnabledFlow.first() }.getOrDefault(false)

        val quickAddIntent = Intent(context, QuickAddWidgetActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val quickAddAction = actionStartActivity(quickAddIntent)
        val openAppAction = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) }
            ?.let(::actionStartActivity)

        provideContent {
            val prefs = currentState<Preferences>()
            val refreshNonce = prefs[WalletWidgetUpdater.KEY_REFRESH_NONCE] ?: 0L
            // Keep collecting Room/DataStore inside provideContent so open Glance sessions never stay stale.
            val summary by produceState(initialValue = initialSummary, key1 = refreshNonce) {
                summaryFlow.collect { value = it }
            }
            val isPinEnabled by produceState(initialValue = initialPinEnabled, key1 = refreshNonce) {
                isPinEnabledFlow.collect { value = it }
            }
            val localizedContext = AppLocaleManager.wrapContext(context)

            GlanceTheme {
                val size = LocalSize.current
                when {
                    size.height < 90.dp -> WidgetLayout4x1(
                        context = localizedContext,
                        summary = summary,
                        maskAmounts = isPinEnabled,
                        onOpenApp = openAppAction,
                        onQuickAdd = quickAddAction,
                    )
                    size.width < 220.dp -> WidgetLayout2x2(
                        context = localizedContext,
                        summary = summary,
                        maskAmounts = isPinEnabled,
                        onOpenApp = openAppAction,
                        onQuickAdd = quickAddAction,
                    )
                    else -> WidgetLayout4x2(
                        context = localizedContext,
                        summary = summary,
                        maskAmounts = isPinEnabled,
                        onOpenApp = openAppAction,
                        onQuickAdd = quickAddAction,
                    )
                }
            }
        }
    }

    companion object {
        private val SIZE_2X2 = DpSize(110.dp, 110.dp)
        private val SIZE_4X1 = DpSize(250.dp, 56.dp)
        private val SIZE_4X2 = DpSize(250.dp, 110.dp)
    }
}

private const val MASKED_AMOUNT = "••••••"
private const val MASKED_PERCENT = "••%"

private val WidgetSurfaceColor = ColorProvider(WalletHeroStart)
private val WidgetCardBorderTint = ColorProvider(Color(0xFF255748))
private val WidgetPrimaryColor = ColorProvider(WalletHeroMint)
private val WidgetPrimaryTextColor = ColorProvider(WalletHeroStart)
private val WidgetTitleTextColor = ColorProvider(Color.White)
private val WidgetMutedTextColor = ColorProvider(Color(0xFFD1E7DA))
private val WidgetOkColor = ColorProvider(WalletHeroMint)
private val WidgetWarnColor = ColorProvider(Color(0xFFFFD58C))
private val WidgetBadColor = ColorProvider(Color(0xFFFFB4A8))

private fun budgetLevelColor(level: BudgetLevel): ColorProvider = when (level) {
    BudgetLevel.OK -> WidgetOkColor
    BudgetLevel.WARN -> WidgetWarnColor
    BudgetLevel.BAD -> WidgetBadColor
}

private fun localizedBudgetStatusLabel(context: Context, level: BudgetLevel): String = when (level) {
    BudgetLevel.OK -> context.getString(R.string.security_widget_status_ok)
    BudgetLevel.WARN -> context.getString(R.string.security_widget_status_warn)
    BudgetLevel.BAD -> context.getString(R.string.security_widget_status_bad)
}

@Composable
private fun WidgetLayout2x2(
    context: Context,
    summary: WidgetSummary,
    maskAmounts: Boolean,
    onOpenApp: Action?,
    onQuickAdd: Action,
) {
    val rootModifier = GlanceModifier
        .fillMaxSize()
        .cornerRadius(20.dp)
        .background(WidgetSurfaceColor)
        .padding(8.dp)
        .let { if (onOpenApp != null) it.clickable(onOpenApp) else it }

    val statusColor = budgetLevelColor(summary.budgetLevel)

    Column(
        modifier = rootModifier,
        verticalAlignment = Alignment.Vertical.Top,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(CoreR.drawable.ic_wallet_brand),
                contentDescription = null,
                modifier = GlanceModifier.size(15.dp),
            )
            Spacer(modifier = GlanceModifier.width(3.dp))
            Text(
                text = context.getString(R.string.security_widget_balance_short),
                style = TextStyle(
                    color = WidgetPrimaryColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Spacer(modifier = GlanceModifier.defaultWeight())
            QuickAddPillButton(label = "+", action = onQuickAdd)
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        Text(
            text = if (maskAmounts) MASKED_AMOUNT else MoneyFormatter.format(summary.currentBalance, summary.currency),
            style = TextStyle(
                color = WidgetTitleTextColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )

        Spacer(modifier = GlanceModifier.defaultWeight())

        Text(
            text = context.getString(
                R.string.security_widget_today_prefix,
                if (maskAmounts) MASKED_AMOUNT else MoneyFormatter.format(summary.todayExpense, summary.currency),
            ),
            style = TextStyle(color = WidgetMutedTextColor, fontSize = 11.sp),
            maxLines = 1,
        )
        Spacer(modifier = GlanceModifier.height(4.dp))
        Text(
            text = if (maskAmounts) {
                "${localizedBudgetStatusLabel(context, summary.budgetLevel)} ($MASKED_PERCENT)"
            } else {
                "${localizedBudgetStatusLabel(context, summary.budgetLevel)} (${summary.budgetPercent}%)"
            },
            style = TextStyle(
                color = statusColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun WidgetLayout4x1(
    context: Context,
    summary: WidgetSummary,
    maskAmounts: Boolean,
    onOpenApp: Action?,
    onQuickAdd: Action,
) {
    val rootModifier = GlanceModifier
        .fillMaxSize()
        .cornerRadius(18.dp)
        .background(WidgetSurfaceColor)
        .padding(horizontal = 14.dp, vertical = 10.dp)
        .let { if (onOpenApp != null) it.clickable(onOpenApp) else it }

    val statusColor = budgetLevelColor(summary.budgetLevel)

    Row(
        modifier = rootModifier,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = if (maskAmounts) MASKED_AMOUNT else MoneyFormatter.format(summary.currentBalance, summary.currency),
                style = TextStyle(
                    color = WidgetTitleTextColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
            Spacer(modifier = GlanceModifier.height(2.dp))
            Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                Text(
                    text = context.getString(
                        R.string.security_widget_today_prefix,
                        if (maskAmounts) MASKED_AMOUNT else MoneyFormatter.format(summary.todayExpense, summary.currency),
                    ),
                    style = TextStyle(color = WidgetMutedTextColor, fontSize = 11.sp),
                    maxLines = 1,
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                Text(
                    text = "• ${if (maskAmounts) MASKED_PERCENT else "${summary.budgetPercent}%"}",
                    style = TextStyle(
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = GlanceModifier.width(8.dp))
        QuickAddPillButton(label = context.getString(R.string.security_widget_add_short), action = onQuickAdd)
    }
}

@Composable
private fun WidgetLayout4x2(
    context: Context,
    summary: WidgetSummary,
    maskAmounts: Boolean,
    onOpenApp: Action?,
    onQuickAdd: Action,
) {
    val rootModifier = GlanceModifier
        .fillMaxSize()
        .cornerRadius(22.dp)
        .background(WidgetSurfaceColor)
        .padding(8.dp)
        .let { if (onOpenApp != null) it.clickable(onOpenApp) else it }

    val statusColor = budgetLevelColor(summary.budgetLevel)

    Column(modifier = rootModifier) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(CoreR.drawable.ic_wallet_brand),
                contentDescription = null,
                modifier = GlanceModifier.size(23.dp),
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = context.getString(R.string.security_widget_available_balance),
                    style = TextStyle(
                        color = WidgetPrimaryColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Text(
                    text = if (maskAmounts) MASKED_AMOUNT else MoneyFormatter.format(summary.currentBalance, summary.currency),
                    style = TextStyle(
                        color = WidgetTitleTextColor,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
            QuickAddPillButton(label = context.getString(R.string.security_widget_quick_spend), action = onQuickAdd)
        }

        Spacer(modifier = GlanceModifier.height(4.dp))

        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(12.dp)
                .background(WidgetCardBorderTint)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = context.getString(R.string.security_widget_spent_today_label),
                    style = TextStyle(color = WidgetMutedTextColor, fontSize = 10.sp),
                )
                Text(
                    text = if (maskAmounts) MASKED_AMOUNT else MoneyFormatter.format(summary.todayExpense, summary.currency),
                    style = TextStyle(
                        color = WidgetTitleTextColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
            Column(horizontalAlignment = Alignment.Horizontal.End) {
                Text(
                    text = context.getString(
                        if (summary.isReferenceBudget) R.string.security_widget_month_reference else R.string.security_widget_month_limit,
                    ),
                    style = TextStyle(color = WidgetMutedTextColor, fontSize = 10.sp),
                )
                Text(
                    text = if (maskAmounts) {
                        "$MASKED_AMOUNT / $MASKED_AMOUNT"
                    } else {
                        "${MoneyFormatter.format(summary.monthExpense, summary.currency)} / ${MoneyFormatter.format(summary.budgetLimit, summary.currency)}"
                    },
                    style = TextStyle(
                        color = statusColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Text(
                text = localizedBudgetStatusLabel(context, summary.budgetLevel),
                style = TextStyle(
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Spacer(modifier = GlanceModifier.defaultWeight())
            Text(
                text = if (maskAmounts) MASKED_PERCENT else "${summary.budgetPercent}%",
                style = TextStyle(
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Spacer(modifier = GlanceModifier.height(2.dp))
        LinearProgressIndicator(
            progress = if (maskAmounts) 0f else summary.budgetProgressFraction,
            modifier = GlanceModifier.fillMaxWidth().height(4.dp).cornerRadius(99.dp),
            color = statusColor,
            backgroundColor = WidgetCardBorderTint,
        )
    }
}

@Composable
private fun QuickAddPillButton(
    label: String,
    action: Action,
) {
    Box(
        modifier = GlanceModifier
            .cornerRadius(12.dp)
            .background(WidgetPrimaryColor)
            .clickable(action)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = WidgetPrimaryTextColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}
