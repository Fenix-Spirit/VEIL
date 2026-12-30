package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.normalizeUsername

const val SERVER_NAME = "server"

fun usernameFromHandle(handle: String): String? {
	val atIndex = handle.lastIndexOf('@')
	if (atIndex == -1) return null
	val username = handle.substring(0, atIndex)
	val server = handle.substring(atIndex + 1)
	if (!server.equals(SERVER_NAME, ignoreCase = true)) return null
	return normalizeUsername(username)
}

fun handleFromUsername(username: String): String {
	return "$username@$SERVER_NAME"
}