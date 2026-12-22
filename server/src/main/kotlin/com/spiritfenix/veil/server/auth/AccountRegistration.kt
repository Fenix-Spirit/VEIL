package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.server.keys.KeyDirectory
import com.spiritfenix.veil.server.keys.insertKeyBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

interface AccountRegistration {
	/** Creates the user and publishes the keys together. Null means the username is taken. */
	suspend fun register(username: String, passwordHash: String, bundle: KeyBundle): User?
}
class InMemoryAccountRegistration(private val users: UserRepository, private val keys: KeyDirectory): AccountRegistration {
	override suspend fun register(username: String, passwordHash: String, bundle: KeyBundle): User? {
		val user = users.createUser(username, passwordHash) ?: return null
		keys.publish(user.uuid, bundle)
		return user
	}
}
class PostgresAccountRegistration(private val database: Database) : AccountRegistration {
	override suspend fun register(username: String, passwordHash: String, bundle: KeyBundle): User? =
		withContext(Dispatchers.IO) {
			transaction(database) {
				val user = insertUser(username, passwordHash) ?: return@transaction null
				insertKeyBundle(user.uuid, bundle)
				user
			}
		}
}