package com.spiritfenix.veil.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val shapes = Shapes(
	extraSmall = RoundedCornerShape(4.dp),
	small = RoundedCornerShape(10.dp),
	medium = RoundedCornerShape(14.dp),
	large = RoundedCornerShape(14.dp),
	extraLarge = RoundedCornerShape(28.dp)
)

@Immutable
data class ChatDesignTokens(
	val incomingMessageBubble: Shape = RoundedCornerShape(
		topStart = 12.dp,
		topEnd = 12.dp,
		bottomStart = 4.dp,
		bottomEnd = 12.dp
	),
	val outgoingMessageBubble: Shape = RoundedCornerShape(
		topStart = 12.dp,
		topEnd = 12.dp,
		bottomStart = 12.dp,
		bottomEnd = 4.dp
	),
	val inputBarShape: Shape = RoundedCornerShape(14.dp),
	val inputBarMargin: Dp = 12.dp,
	val avatarShape: Shape = CircleShape,
	val iconSize: Dp = 20.dp,

	val bubbleShadowElevation: Dp,
	val inputBarShadowElevation: Dp,
)

val LightChatTokens = ChatDesignTokens(
	bubbleShadowElevation = 1.dp,
	inputBarShadowElevation = 3.dp,
)
val DarkChatTokens = ChatDesignTokens(
	bubbleShadowElevation = 0.dp,
	inputBarShadowElevation = 0.dp,
)

val LocalChatTokens = staticCompositionLocalOf<ChatDesignTokens> { error("No ChatDesignTokens above this") }