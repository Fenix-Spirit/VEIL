package com.spiritfenix.veil.client

data class Chat(val contact: String, val lastMessage: ChatMessage) {
	override fun toString(): String {
		return "Chat(lastMessage=$lastMessage)"
	}
}