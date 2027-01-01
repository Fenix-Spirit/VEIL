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
	return Typography(
		fontFamily = dmSans,
		titleLarge = TextStyle(
			fontFamily = dmSans,
			fontWeight = FontWeight.SemiBold,
			fontSize = 20.sp,
			lineHeight = 26.sp,
		),
		bodyLarge = TextStyle(
			fontFamily = dmSans,
			fontWeight = FontWeight.Normal,
			fontSize = 15.sp,
			lineHeight = 22.sp,
		),
		bodySmall = TextStyle(
			fontFamily = dmSans,
			fontWeight = FontWeight.Normal,
			fontSize = 12.sp,
			lineHeight = 16.sp,
		),
		labelLarge = TextStyle(
			fontFamily = dmSans,
			fontWeight = FontWeight.SemiBold,
			fontSize = 14.sp,
			lineHeight = 20.sp,
			letterSpacing = 0.1.sp,
		),
		displaySmall = TextStyle(
			fontFamily = dmSans,
			fontWeight = FontWeight.SemiBold,
			fontSize = 28.sp,
			lineHeight = 34.sp,
		),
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