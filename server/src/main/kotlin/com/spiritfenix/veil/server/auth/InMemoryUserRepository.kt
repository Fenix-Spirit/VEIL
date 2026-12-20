package com.spiritfenix.veil.server.auth

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.uuid.Uuid

/**
 * this should be used ONLY for development, NOT FOR PRODUCTION
 */
class InMemoryUserRepository : UserRepository {
	private val mutex = Mutex()
	private val users = mutableMapOf<String, User>()

	override suspend fun createUser(username: String, passwordHash: String): User? = mutex.withLock {
		if (username !in users) {
			val newUser = User(Uuid.random(),username, passwordHash)
			users[username] = newUser
			newUser
		}
		else{
			null
		}
	}

	override suspend fun findUser(username: String): User? = mutex.withLock {
		users[username]
	}

	override suspend fun findById(id: Uuid): User? = mutex.withLock {
		users.values.find { it.uuid == id }
	}
}