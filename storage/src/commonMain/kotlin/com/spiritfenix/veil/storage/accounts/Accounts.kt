package com.spiritfenix.veil.storage.accounts

import com.spiritfenix.veil.storage.vault.BlobStorage

data class LocalAccount(val id: String, val name: String?)

interface Accounts {
	suspend fun list(): List<LocalAccount>
	fun create(): String
	fun storage(id: String): BlobStorage
	suspend fun setName(id: String, name: String)
}