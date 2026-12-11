package com.spiritfenix.veil.server.auth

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