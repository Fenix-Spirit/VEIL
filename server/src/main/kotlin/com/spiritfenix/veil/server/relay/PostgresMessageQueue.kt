package com.spiritfenix.veil.server.relay

import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.ProtocolJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteReturning
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Instant
import java.time.ZoneOffset
import kotlin.uuid.Uuid

class PostgresMessageQueue(private val database: Database, private val maxPerRecipient: Int = 1000): MessageQueue {
	private object QueuedMessages: Table("queued_messages") {
		val recipientId = uuid("recipient_id")
		val id = uuid("id")
		val senderId = uuid("sender_id")
		val payload = text("payload")
		val receivedAt = timestampWithTimeZone("received_at")
		val seq = long("seq").databaseGenerated()
	}
	private object Users : Table("users") {
		val id = uuid("id")
		override val primaryKey = PrimaryKey(id)
	}
	private fun ResultRow.toQueuedMessage(): QueuedMessage = QueuedMessage(
		id = this[QueuedMessages.id],
		recipientId = this[QueuedMessages.recipientId],
		senderId = this[QueuedMessages.senderId],
		payload = ProtocolJson.decodeFromString(Payload.serializer(), this[QueuedMessages.payload]),
		receivedAt = this[QueuedMessages.receivedAt].toInstant()
	)

	override suspend fun enqueue(message: QueuedMessage): EnqueueResult = withContext(Dispatchers.IO) {
		transaction(database){
			Users.selectAll().forUpdate(ForUpdateOption.PostgreSQL.ForNoKeyUpdate()).where { Users.id eq message.recipientId }.singleOrNull()
			return@transaction when {
				QueuedMessages.selectAll().where { (QueuedMessages.recipientId eq message.recipientId) and (QueuedMessages.id eq message.id) }.count() > 0 -> EnqueueResult.DUPLICATE
				QueuedMessages.selectAll().where { QueuedMessages.recipientId eq message.recipientId }.count() >= maxPerRecipient -> EnqueueResult.FULL
				else -> {
					QueuedMessages.insert {
						it[recipientId] = message.recipientId
						it[id] = message.id
						it[senderId] = message.senderId
						it[payload] = ProtocolJson.encodeToString(Payload.serializer(), message.payload)
						it[receivedAt] = message.receivedAt.atOffset(ZoneOffset.UTC)
					}
					EnqueueResult.STORED
				}
			}
		}
	}

	override suspend fun pending(recipientId: Uuid): List<QueuedMessage> = withContext(Dispatchers.IO) {
		transaction(database) {
			QueuedMessages
				.selectAll()
				.where { QueuedMessages.recipientId eq recipientId }
				.orderBy(QueuedMessages.receivedAt to SortOrder.ASC, QueuedMessages.seq to SortOrder.ASC)
				.toList()
				.map { it.toQueuedMessage() }
		}
	}

	override suspend fun acknowledge(recipientId: Uuid, messageId: Uuid): Boolean = withContext(Dispatchers.IO) {
		transaction(database) {
			QueuedMessages.deleteWhere { QueuedMessages.recipientId eq recipientId and (QueuedMessages.id eq messageId) } > 0
		}
	}

	override suspend fun purgeOlderThan(cutoff: Instant): List<QueuedMessage> = withContext(Dispatchers.IO) {
		transaction(database) {
			QueuedMessages
				.deleteReturning { QueuedMessages.receivedAt less cutoff.atOffset(ZoneOffset.UTC) }
				.toList()
				.map { it.toQueuedMessage() }
		}
	}
}