package com.spiritfenix.veil.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

@Composable
fun VeilTheme(isDarkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
	val colorScheme = if (isDarkTheme) darkTheme else lightTheme
	val extraColors = if (isDarkTheme) DarkVeilColors else LightVeilColors
	val chatTokens = if (isDarkTheme) DarkChatTokens else LightChatTokens
	CompositionLocalProvider(
		LocalVeilColors provides extraColors,
		LocalVeilType provides veilType(),
	) {
		MaterialTheme(
			colorScheme = colorScheme,
			typography = typography(),
			content = content
		)
	}
}
object VeilTheme {
	val colors: VeilColors
		@Composable @ReadOnlyComposable get() = LocalVeilColors.current
	val type: VeilType
		@Composable @ReadOnlyComposable get() = LocalVeilType.current
}