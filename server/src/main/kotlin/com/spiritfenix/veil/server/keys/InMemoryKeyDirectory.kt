package com.spiritfenix.veil.server.keys

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.uuid.Uuid

/**
 * this should be used ONLY for development, NOT FOR PRODUCTION
 */
class InMemoryKeyDirectory: KeyDirectory {
	private val mutex = Mutex()
	private val keyBundles = mutableMapOf<Uuid, KeyBundle>()

	override suspend fun publish(userId: Uuid, bundle: KeyBundle) {
		mutex.withLock {
			keyBundles[userId] = bundle.copy(oneTimePrekeys = bundle.oneTimePrekeys.toList())
		}
	}

	override suspend fun fetch(userId: Uuid): KeyBundle? {
		return mutex.withLock {
			val bundle = keyBundles[userId] ?: return@withLock null
			val oneTimePrekey = bundle.oneTimePrekeys.firstOrNull()
			keyBundles[userId] = bundle.copy(oneTimePrekeys = bundle.oneTimePrekeys.drop(1))
			bundle.copy(oneTimePrekeys = listOfNotNull(oneTimePrekey))
		}
	}
}