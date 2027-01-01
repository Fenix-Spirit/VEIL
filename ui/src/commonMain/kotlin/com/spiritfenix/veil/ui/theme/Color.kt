package com.spiritfenix.veil.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class VeilColors(
	val mutedText: Color,
	val security: Color,
	val attention: Color,
	val textOnAttention: Color,
	val raised: Color,
)

val LocalVeilColors = staticCompositionLocalOf<VeilColors> { error("No VeilTheme above this") }

// light variant

private val LightBackground = Color(0xFFF6F7F9)
private val LightSurface = Color(0xFFFFFFFF)
private val LightRaised = Color(0xFFFFFFFF)
private val LightBorder = Color(0xFFE3E6EB)
private val LightInk = Color(0xFF111418)
private val LightTextOnInk = Color(0xFFFFFFFF)
private val LightSecondaryText = Color(0xFF5B6270)
private val LightMutedText = Color(0xFF6B7280)
private val LightSecurity = Color(0xFF24476B)
private val LightAttention = Color(0xFFC9500F)
private val LightTextOnAttention = Color(0xFFFFFFFF)
private val LightDanger = Color(0xFFC62828)

val lightTheme = lightColorScheme(
	primary = LightInk,
	onPrimary = LightTextOnInk,
	primaryContainer = LightInk,
	onPrimaryContainer = LightTextOnInk,
	secondary = LightSecondaryText,
	onSecondary = LightSurface,
	secondaryContainer = LightBorder,
	onSecondaryContainer = LightInk,
	tertiary = LightSecondaryText,
	onTertiary = LightSurface,
	tertiaryContainer = LightBorder,
	onTertiaryContainer = LightInk,
	error = LightDanger,
	onError = LightTextOnInk,
	background = LightBackground,
	onBackground = LightInk,
	surface = LightSurface,
	onSurface = LightInk,
	surfaceVariant = LightSurface,
	onSurfaceVariant = LightSecondaryText,
	surfaceTint = LightSurface,
	surfaceDim = LightBackground,
	surfaceBright = LightSurface,
	surfaceContainerLowest = LightSurface,
	surfaceContainerLow = LightSurface,
	surfaceContainer = LightRaised,
	surfaceContainerHigh = LightRaised,
	surfaceContainerHighest = LightSurface,
	inverseSurface = LightInk,
	inverseOnSurface = LightTextOnInk,
	inversePrimary = LightTextOnInk,
	outline = LightMutedText,
	outlineVariant = LightBorder,
)
internal val LightVeilColors = VeilColors(
	mutedText = LightMutedText,
	security = LightSecurity,
	attention = LightAttention,
	textOnAttention = LightTextOnAttention,
	raised = LightRaised,
)


// dark variant

private val DarkBackground = Color(0xFF0E1013)
private val DarkSurface = Color(0xFF1A1D22)
private val DarkRaised = Color(0xFF1F2329)
private val DarkBorder = Color(0xFF262A31)
private val DarkInk = Color(0xFFEDEFF2)
private val DarkTextOnInk = Color(0xFF111418)
private val DarkSecondaryText = Color(0xFF9AA1AD)
private val DarkMutedText = Color(0xFF8A919D)
private val DarkSecurity = Color(0xFF86A8CF)
private val DarkAttention = Color(0xFFF08A4B)
private val DarkTextOnAttention = Color(0xFF2A1204)
private val DarkDanger = Color(0xFFEF6B6B)

val darkTheme = darkColorScheme(
	primary = DarkInk,
	onPrimary = DarkTextOnInk,
	primaryContainer = DarkInk,
	onPrimaryContainer = DarkTextOnInk,
	secondary = DarkSecondaryText,
	onSecondary = DarkSurface,
	secondaryContainer = DarkBorder,
	onSecondaryContainer = DarkInk,
	tertiary = DarkSecondaryText,
	onTertiary = DarkSurface,
	tertiaryContainer = DarkBorder,
	onTertiaryContainer = DarkInk,
	error = DarkDanger,
	onError = DarkTextOnInk,
	background = DarkBackground,
	onBackground = DarkInk,
	surface = DarkSurface,
	onSurface = DarkInk,
	surfaceVariant = DarkSurface,
	onSurfaceVariant = DarkSecondaryText,
	surfaceTint = DarkSurface,
	surfaceDim = DarkBackground,
	surfaceBright = DarkSurface,
	surfaceContainerLowest = DarkSurface,
	surfaceContainerLow = DarkSurface,
	surfaceContainer = DarkRaised,
	surfaceContainerHigh = DarkRaised,
	surfaceContainerHighest = DarkSurface,
	inverseSurface = DarkInk,
	inverseOnSurface = DarkTextOnInk,
	inversePrimary = DarkTextOnInk,
	outline = DarkMutedText,
	outlineVariant = DarkBorder,
)
internal val DarkVeilColors = VeilColors(
	mutedText = DarkMutedText,
	security = DarkSecurity,
	attention = DarkAttention,
	textOnAttention = DarkTextOnAttention,
	raised = DarkRaised,
)