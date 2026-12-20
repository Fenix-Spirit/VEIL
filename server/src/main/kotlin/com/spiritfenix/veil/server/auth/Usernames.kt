package com.spiritfenix.veil.server.auth


const val SERVER_NAME = "server"

/**
 * returns the canonical lowercase name, or null if invalid
 *
 * the validation must happen on the original characters, before lowercasing, because some non-ASCII characters lowercase into ASCII
 */
fun normalizeUsername(username: String): String? {
	if (username.length !in 3..32) return null
	if (username.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it != '_' && it != '-' && it != '.'}) return null
	return username.lowercase()
}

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