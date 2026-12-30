package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.normalizeUsername

class Authenticator(
	private val users: UserRepository,
	private val hasher: PasswordHasher,
	private val dummyHash: String,
) {
	suspend fun authenticate(rawUsername: String, password: String): User? {
		val username = normalizeUsername(rawUsername) ?: return null
		val user = users.findUser(username)
		if (user == null) {
			//equalizes the cost with the real path; the result is deliberately ignored
			hasher.verify(password, dummyHash)
			return null
		}
		if (hasher.verify(password, user.passwordHash)) {
			return user
		}
		return null
	}
}