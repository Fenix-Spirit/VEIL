package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.server.keys.KeyDirectory
import com.spiritfenix.veil.server.keys.insertKeyBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.ZoneOffset

interface AccountRegistration {
	/** Creates the user and publishes the keys together. Null means the username is taken. */
	suspend fun register(username: String, passwordHash: String, bundle: KeyBundle, terms: AcceptedTerms): User?
}
class InMemoryAccountRegistration(private val users: UserRepository, private val keys: KeyDirectory): AccountRegistration {
	override suspend fun register(username: String, passwordHash: String, bundle: KeyBundle, terms: AcceptedTerms): User? {
		val user = users.createUser(username, passwordHash) ?: return null
		keys.publish(user.uuid, bundle)
		return user
	}
}
class PostgresAccountRegistration(private val database: Database) : AccountRegistration {
	private object Terms: Table("terms_acceptances") {
		val acceptedAt = timestampWithTimeZone("accepted_at")
		val version = integer("version")
		val user = uuid("user_id")
	}
	override suspend fun register(username: String, passwordHash: String, bundle: KeyBundle, terms: AcceptedTerms): User? =
		withContext(Dispatchers.IO) {
			transaction(database) {
				val user = insertUser(username, passwordHash) ?: return@transaction null
				Terms.insert {
					it[Terms.acceptedAt] = terms.acceptedAt.atOffset(ZoneOffset.UTC)
					it[Terms.version] = terms.version
					it[Terms.user] = user.uuid
				}
				insertKeyBundle(user.uuid, bundle)
				user
			}
		}
}