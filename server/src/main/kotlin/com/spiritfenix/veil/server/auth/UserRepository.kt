package com.spiritfenix.veil.server.auth

/**
 * Callers MUST pass canonical usernames
 * @see normalizeUsername
 */
interface UserRepository {
	/**
	 * @return User, null if the user already exists
	 */
	suspend fun createUser(username: String, passwordHash: String): User?

	/**
	 *@return User, null if the user does not exist
	 */
	suspend fun getUser(username: String): User?
}