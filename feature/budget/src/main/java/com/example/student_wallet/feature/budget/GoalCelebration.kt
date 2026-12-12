package com.example.student_wallet.feature.budget

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition

@Composable
internal fun GoalCelebration() {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.budget_goal_celebration))
    LottieAnimation(composition, iterations = 1, modifier = Modifier.fillMaxWidth().height(140.dp))
}
