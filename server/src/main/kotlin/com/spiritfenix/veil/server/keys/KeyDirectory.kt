package com.spiritfenix.veil.server.keys

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import kotlin.uuid.Uuid

interface KeyDirectory {
	/**
	 * replaces any previous bundle
	 */
	suspend fun publish(userId: Uuid, bundle: KeyBundle)

	/**
	 * at most one oneTimePrekey per fetch, consume it after use
	 *
	 * returns null only for a user that has no bundle
	 *
	 * an exhausted pool still returns the bundle with an empty list,
	 */
	suspend fun fetch(userId: Uuid): KeyBundle?
}