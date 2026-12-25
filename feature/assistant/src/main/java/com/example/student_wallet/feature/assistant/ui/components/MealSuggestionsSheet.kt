package com.example.student_wallet.feature.assistant.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.assistant.R

private data class BuiltInMeal(@StringRes val nameRes: Int, val price: Long)
private data class MealIdea(val name: String, val price: Long)

private val builtInMeals = listOf(
    BuiltInMeal(R.string.assistant_meal_xoi_man, 18_000),
    BuiltInMeal(R.string.assistant_meal_banh_mi_trung, 22_000),
    BuiltInMeal(R.string.assistant_meal_banh_cuon, 25_000),
    BuiltInMeal(R.string.assistant_meal_bun_thit_nuong, 30_000),
    BuiltInMeal(R.string.assistant_meal_com_ga, 35_000),
    BuiltInMeal(R.string.assistant_meal_bun_bo, 42_000),
    BuiltInMeal(R.string.assistant_meal_com_suon_trung, 48_000),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MealSuggestionsSheet(
    initialBudget: Long,
    recentMeals: List<Pair<String, Long>> = emptyList(),
    motionEnabled: Boolean,
    onRecord: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var budget by rememberSaveable(initialBudget) { mutableLongStateOf(initialBudget) }
    var selectedName by rememberSaveable(initialBudget) { mutableStateOf<String?>(null) }
    val mealIdeas = builtInMeals.map { MealIdea(stringResource(it.nameRes), it.price) }
    val favorites = recentMeals.filter { it.second <= budget }.take(2).map { MealIdea(it.first, it.second) }
    val options = (favorites + mealIdeas.filter { it.price <= budget }.asReversed())
        .distinctBy { it.name.lowercase() }.take(3)
    val selection = options.firstOrNull { it.name == selectedName }
    val reveal = remember { Animatable(1f) }
    LaunchedEffect(options, motionEnabled) {
        if (motionEnabled && options.isNotEmpty()) {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(230))
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CelebratingMascot(motionEnabled, Modifier.size(62.dp))
                Column {
                    Text(stringResource(R.string.assistant_meals_title), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        stringResource(R.string.assistant_meals_subtitle, MoneyFormatter.format(budget)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(25_000L, 35_000L, 50_000L).forEach { amount ->
                    FilterChip(
                        selected = budget == amount,
                        onClick = {
                            budget = amount
                            selectedName = null
                        },
                        label = { Text(stringResource(R.string.assistant_meals_budget_chip_k, amount / 1_000)) },
                    )
                }
            }
            if (options.isEmpty()) {
                Text(stringResource(R.string.assistant_meals_empty))
            }
            options.forEach { meal ->
                val selected = meal == selection
                val rowColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    animationSpec = if (motionEnabled) tween(180) else snap(),
                    label = "mealSelection",
                )
                Surface(
                    modifier = Modifier.fillMaxWidth().selectable(
                        selected = selected, role = Role.RadioButton, onClick = { selectedName = meal.name },
                    ),
                    shape = RoundedCornerShape(14.dp),
                    color = rowColor,
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 13.dp)
                            .graphicsLayer {
                                val progress = if (motionEnabled) reveal.value else 1f
                                alpha = 0.8f + progress * 0.2f
                                translationY = (1f - progress) * 3.dp.toPx()
                            },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            if (meal in favorites) {
                                stringResource(R.string.assistant_meals_eaten_before, meal.name)
                            } else {
                                meal.name
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(MoneyFormatter.format(meal.price), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Text(
                stringResource(R.string.assistant_meals_price_disclaimer),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (options.isNotEmpty()) {
                Button(
                    onClick = { selection?.let { onRecord(it.name) } },
                    enabled = selection != null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.assistant_meals_record_action)) }
            }
        }
    }
}
