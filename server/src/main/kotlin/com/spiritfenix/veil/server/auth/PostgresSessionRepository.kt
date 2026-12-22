package com.spiritfenix.veil.server.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.time.ZoneOffset
import kotlin.uuid.Uuid


class PostgresSessionRepository(private val database: Database): SessionRepository {
	private object Sessions : Table("sessions") {
		val id = uuid("id")
		val userId = uuid("user_id")
		val deviceId = uuid("device_id")
		val accessTokenHash = text("access_token_hash")
		val refreshTokenHash = text("refresh_token_hash")
		val accessExpiresAt = timestampWithTimeZone("access_expires_at")
		val refreshExpiresAt = timestampWithTimeZone("refresh_expires_at")
		val createdAt = timestampWithTimeZone("created_at")
		val familyId = uuid("family_id")
		val revokedAt = timestampWithTimeZone("revoked_at").nullable()
		val rotatedAt = timestampWithTimeZone("rotated_at").nullable()
		override val primaryKey = PrimaryKey(id)
	}
	private fun ResultRow.toSession(): Session = Session(
		this[Sessions.id],
		this[Sessions.userId],
		this[Sessions.deviceId],
		this[Sessions.accessTokenHash],
		this[Sessions.refreshTokenHash],
		this[Sessions.accessExpiresAt].toInstant(),
		this[Sessions.refreshExpiresAt].toInstant(),
		this[Sessions.createdAt].toInstant(),
		this[Sessions.familyId],
		this[Sessions.revokedAt]?.toInstant(),
		this[Sessions.rotatedAt]?.toInstant()
	)
	private fun insertSession(session: Session) {
		Sessions.insert {
			it[this.id] = session.id
			it[this.userId] = session.userId
			it[this.deviceId] = session.deviceId
			it[this.accessTokenHash] = session.accessTokenHash
			it[this.refreshTokenHash] = session.refreshTokenHash
			it[this.accessExpiresAt] = session.accessExpiresAt.atOffset(ZoneOffset.UTC)
			it[this.refreshExpiresAt] = session.refreshExpiresAt.atOffset(ZoneOffset.UTC)
			it[this.createdAt] = session.createdAt.atOffset(ZoneOffset.UTC)
			it[this.familyId] = session.familyId
			it[this.revokedAt] = session.revokedAt?.atOffset(ZoneOffset.UTC)
			it[this.rotatedAt] = session.rotatedAt?.atOffset(ZoneOffset.UTC)
		}
	}

	override suspend fun create(session: Session) {
		withContext(Dispatchers.IO) {
			transaction(database) {
				insertSession(session)
			}
		}
	}

	override suspend fun findByAccessHash(hash: String): Session? = withContext(Dispatchers.IO) {
		transaction(database) {
			Sessions.selectAll().where {
				Sessions.accessTokenHash eq hash
			}.firstOrNull()?.toSession()
		}
	}

	override suspend fun revoke(sessionId: Uuid, now: Instant): Boolean = withContext(Dispatchers.IO) {
		transaction(database) {
			Sessions.update({ Sessions.id eq sessionId and Sessions.revokedAt.isNull() }) {
				it[Sessions.revokedAt] = now.atOffset(ZoneOffset.UTC)
			} > 0
		}
	}

	override suspend fun rotate(oldSessionId: Uuid, next: Session, now: Instant): Boolean = withContext(Dispatchers.IO) {
		transaction(database) {
			val changed = Sessions.update(
				{(Sessions.id eq oldSessionId) and Sessions.rotatedAt.isNull() and Sessions.revokedAt.isNull()}
			) {
				it[Sessions.rotatedAt] = now.atOffset(ZoneOffset.UTC)
			}
			if (changed == 0) return@transaction false
			insertSession(next)
			true
		}
	}

	override suspend fun findByRefreshHash(hash: String): Session? = withContext(Dispatchers.IO) {
		transaction(database) {
			Sessions.selectAll().where {
				Sessions.refreshTokenHash eq hash
			}.firstOrNull()?.toSession()
		}
	}

	override suspend fun revokeFamily(familyId: Uuid, now: Instant): Int = withContext(Dispatchers.IO) {
		transaction(database) {
			Sessions.update({ Sessions.familyId eq familyId and Sessions.revokedAt.isNull() }) {
				it[Sessions.revokedAt] = now.atOffset(ZoneOffset.UTC)
			}
		}
	}

	override suspend fun deleteExpired(now: Instant): Int = withContext(Dispatchers.IO) {
		transaction(database) {
			Sessions.deleteWhere { Sessions.refreshExpiresAt lessEq now.atOffset(ZoneOffset.UTC) }
		}
	}
}