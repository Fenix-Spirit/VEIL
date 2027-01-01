package com.spiritfenix.veil.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.spiritfenix.veil.ui.generated.resources.*
import org.jetbrains.compose.resources.Font

@Composable
fun typography(): Typography {
	val dmSans = FontFamily(
		Font(Res.font.DMSans_Regular),
		Font(Res.font.DMSans_Medium, FontWeight.Medium),
		Font(Res.font.DMSans_SemiBold, FontWeight.SemiBold),
	)
	fun style(weight: FontWeight, size: Int, line: Int) =
		TextStyle(fontFamily = dmSans, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

	val display = style(FontWeight.SemiBold, 28, 34)
	val title = style(FontWeight.SemiBold, 20, 26)
	val body = style(FontWeight.Normal, 15, 22)
	val label = style(FontWeight.SemiBold, 14, 20).copy(letterSpacing = 0.1.sp)
	val caption = style(FontWeight.Normal, 12, 16)

	return Typography(
		displayLarge = display, displayMedium = display, displaySmall = display,
		headlineLarge = title, headlineMedium = title, headlineSmall = title,
		titleLarge = title, titleMedium = label, titleSmall = label,
		bodyLarge = body, bodyMedium = body, bodySmall = caption,
		labelLarge = label, labelMedium = caption, labelSmall = caption,
	)
}

@Immutable
data class VeilType(val mono: TextStyle, val monoLarge: TextStyle)

@Composable
fun veilType(): VeilType {
	val dmMono = FontFamily(
		Font(Res.font.DMMono_Regular),
		Font(Res.font.DMMono_Medium, FontWeight.Medium),
	)
	return VeilType(
		mono = TextStyle(fontFamily = dmMono, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
		monoLarge = TextStyle(fontFamily = dmMono, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
	)
}

val LocalVeilType = staticCompositionLocalOf<VeilType> { error("No Typography above this") }