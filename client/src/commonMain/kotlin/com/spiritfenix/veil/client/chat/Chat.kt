package com.spiritfenix.veil.client.chat

data class Chat(val contact: String, val lastMessage: ChatMessage, val unread: Int) {
	override fun toString(): String {
		return "Chat(lastMessage=$lastMessage, unread=$unread)"
	}
}