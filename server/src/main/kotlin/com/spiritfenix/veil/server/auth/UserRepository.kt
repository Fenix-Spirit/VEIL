package com.spiritfenix.veil.server.auth

import kotlin.uuid.Uuid

/**
 * Callers MUST pass canonical usernames
 * @see normalizeUsername
 */
interface UserRepository {
	/**
	 * @return User, null means the username is already taken; nothing else makes this return null
	 */
	suspend fun createUser(username: String, passwordHash: String): User?

	/**
	 * @return User, null if the user does not exist
	 */
	suspend fun findUser(username: String): User?

	/**
	 * @return [User], null if the user does not exist
	 */
	suspend fun findById(id: Uuid): User?
}