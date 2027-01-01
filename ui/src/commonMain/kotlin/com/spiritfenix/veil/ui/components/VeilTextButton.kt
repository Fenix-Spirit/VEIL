package com.spiritfenix.veil.ui.components

import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier

@Composable
fun VeilTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
	CompositionLocalProvider(LocalRippleConfiguration provides null) {
		TextButton(onClick = onClick, modifier = modifier, enabled = enabled) {
			content()
		}
	}
}