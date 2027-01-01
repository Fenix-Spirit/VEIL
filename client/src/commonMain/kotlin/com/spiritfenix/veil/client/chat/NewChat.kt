package com.spiritfenix.veil.client.chat

sealed interface NewChat {
	data class Open(val contact: String) : NewChat
	data object InvalidUsername : NewChat
	data object Yourself : NewChat
}