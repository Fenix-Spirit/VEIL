package com.spiritfenix.veil.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha

@Composable
fun SkeletonBox(modifier: Modifier) {
	val transition = rememberInfiniteTransition(label = "skeleton_pulse")
	val alpha by transition.animateFloat(
		initialValue = 0.3f,
		targetValue = 0.7f,
		animationSpec = infiniteRepeatable(
			animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
			repeatMode = RepeatMode.Reverse
		),
		label = "skeleton_alpha"
	)
	Surface(
		modifier = modifier.alpha(alpha),
		color = MaterialTheme.colorScheme.outlineVariant,
	) {}
}