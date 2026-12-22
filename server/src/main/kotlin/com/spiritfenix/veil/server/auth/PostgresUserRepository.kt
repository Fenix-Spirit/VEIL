package com.spiritfenix.veil.server.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.uuid.Uuid

private object Users : Table("users") {
	val id = uuid("id")
	val username = text("username")
	val passwordHash = text("password_hash")
	override val primaryKey = PrimaryKey(id)
}
/** Must be called inside a transaction. */
internal fun insertUser(username: String, passwordHash: String): User? {
	val id = Uuid.random()
	val insertedCount = Users.insertIgnore {
		it[this.id] = id
		it[this.username] = username
		it[this.passwordHash] = passwordHash
	}.insertedCount
	return if (insertedCount == 1) {
		User(id, username, passwordHash)
	} else {
		null
	}
}

class PostgresUserRepository(private val database: Database) : UserRepository {
	private fun ResultRow.toUser(): User = User(this[Users.id], this[Users.username], this[Users.passwordHash])

	override suspend fun createUser(username: String, passwordHash: String): User? = withContext(Dispatchers.IO) {
		transaction(database) {
			insertUser(username, passwordHash)
		}
	}

	override suspend fun findUser(username: String): User? = withContext(Dispatchers.IO) {
		transaction(database) {
			Users.selectAll().where { Users.username eq username }.firstOrNull()?.toUser()
		}
	}

	override suspend fun findById(id: Uuid): User? = withContext(Dispatchers.IO) {
		transaction(database) {
			Users.selectAll().where { Users.id eq id }.firstOrNull()?.toUser()
		}
	}
}