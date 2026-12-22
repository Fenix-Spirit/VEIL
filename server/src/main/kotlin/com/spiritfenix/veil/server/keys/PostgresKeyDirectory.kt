package com.spiritfenix.veil.server.keys

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteReturning
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.uuid.Uuid

private object KeyBundles : Table("key_bundles") {
	val userId = uuid("user_id")
	val suite = integer("suite")
	val identitySigningKey = text("identity_signing_key")
	val identityAgreementKey = text("identity_agreement_key")
	val identityAgreementSignature = text("identity_agreement_signature")
	val signedPrekeyId = integer("signed_prekey_id")
	val signedPrekey = text("signed_prekey")
	val signedPrekeySignature = text("signed_prekey_signature")
}
private object OneTimePrekeys : Table("one_time_prekeys") {
	val userId = uuid("user_id")
	val prekeyId = integer("prekey_id")
	val publicKey = text("public_key")
}
/** Must be called inside a transaction. */
internal fun insertKeyBundle(userId: Uuid, bundle: KeyBundle) {
	KeyBundles.deleteWhere { KeyBundles.userId eq userId }
	KeyBundles.insert {
		it[KeyBundles.userId] = userId
		it[KeyBundles.suite] = bundle.suite
		it[KeyBundles.identitySigningKey] = bundle.identitySigningKey
		it[KeyBundles.identityAgreementKey] = bundle.identityAgreementKey
		it[KeyBundles.identityAgreementSignature] = bundle.identityAgreementSignature
		it[KeyBundles.signedPrekeyId] = bundle.signedPrekey.id
		it[KeyBundles.signedPrekey] = bundle.signedPrekey.publicKey
		it[KeyBundles.signedPrekeySignature] = bundle.signedPrekey.signature
	}
	OneTimePrekeys.batchInsert(bundle.oneTimePrekeys) { prekey ->
		this[OneTimePrekeys.userId] = userId
		this[OneTimePrekeys.prekeyId] = prekey.id
		this[OneTimePrekeys.publicKey] = prekey.publicKey
	}
}

class PostgresKeyDirectory(private val database: Database): KeyDirectory {
	private fun ResultRow.toKeyBundle(oneTimePrekeys: List<OneTimePrekey>): KeyBundle {
		return KeyBundle(
			suite = this[KeyBundles.suite],
			identitySigningKey = this[KeyBundles.identitySigningKey],
			identityAgreementKey = this[KeyBundles.identityAgreementKey],
			identityAgreementSignature = this[KeyBundles.identityAgreementSignature],
			signedPrekey = SignedPrekey(
				this[KeyBundles.signedPrekeyId],
				this[KeyBundles.signedPrekey],
				this[KeyBundles.signedPrekeySignature],
			),
			oneTimePrekeys = oneTimePrekeys,
		)
	}
	private fun ResultRow.toOneTimePrekey(): OneTimePrekey {
		return OneTimePrekey(
			id = this[OneTimePrekeys.prekeyId],
			publicKey = this[OneTimePrekeys.publicKey]
		)
	}

	override suspend fun publish(userId: Uuid, bundle: KeyBundle) {
		withContext(Dispatchers.IO) {
			transaction(database) {
				insertKeyBundle(userId, bundle)
			}
		}
	}

	override suspend fun fetch(userId: Uuid): KeyBundle? = withContext(Dispatchers.IO) {
		transaction(database) {
			val bundle = KeyBundles.selectAll().forUpdate().where { KeyBundles.userId eq userId }.singleOrNull() ?: return@transaction null
			val prekeyId = OneTimePrekeys.selectAll()
				.where { OneTimePrekeys.userId eq userId }
				.orderBy(OneTimePrekeys.prekeyId to SortOrder.ASC)
				.limit(1)
				.singleOrNull()
				?.get(OneTimePrekeys.prekeyId)
			val prekey = prekeyId?.let { id ->
				OneTimePrekeys.deleteReturning {
					(OneTimePrekeys.userId eq userId) and (OneTimePrekeys.prekeyId eq id)
				}.singleOrNull()?.toOneTimePrekey()
			}
			bundle.toKeyBundle(listOfNotNull(prekey))
		}
	}

	override suspend fun addOneTimePrekeys(userId: Uuid, prekeys: List<OneTimePrekey>): Int? = withContext(Dispatchers.IO) {
		transaction(database) {
			KeyBundles.selectAll().forUpdate().where { KeyBundles.userId eq userId }.singleOrNull() ?: return@transaction null
			val existingPrekeys = OneTimePrekeys.selectAll()
				.where { OneTimePrekeys.userId eq userId }
				.toList()
				.map { it.toOneTimePrekey() }
			if (!isAcceptablePrekeys(existingPrekeys + prekeys)) return@transaction null
			OneTimePrekeys.batchInsert(prekeys) { prekey ->
				this[OneTimePrekeys.userId] = userId
				this[OneTimePrekeys.prekeyId] = prekey.id
				this[OneTimePrekeys.publicKey] = prekey.publicKey
			}
			OneTimePrekeys.selectAll().where { OneTimePrekeys.userId eq userId }.count().toInt()
		}
	}
}