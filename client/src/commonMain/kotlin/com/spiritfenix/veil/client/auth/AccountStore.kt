package com.spiritfenix.veil.client.auth

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.serialization.Serializable
private const val ACCOUNT_FORMAT_VERSION = 1
internal const val ACCOUNT_ID = "account"

@Serializable
internal data class Account(val handle: String, val deviceId: String, val v: Int = ACCOUNT_FORMAT_VERSION)

internal class AccountStore(private val vault: KeyVault) {
	suspend fun save(account: Account) {
		vault.put(ACCOUNT_ID, ProtocolJson.encodeToString(account).encodeToByteArray())
	}

	suspend fun load(): Account? {
		val bytes = vault.get(ACCOUNT_ID) ?: return null
		val account = ProtocolJson.decodeFromString<Account>(bytes.decodeToString())
		check(account.v == ACCOUNT_FORMAT_VERSION) { "Unsupported account format: ${account.v}" }
		return account
	}
}