package com.spiritfenix.veil.server.keys

import com.spiritfenix.veil.protocol.restdtos.keys.*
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

	/**
	 * returns false if user does not exist, if prekeys are not acceptable or if the new number of prekeys exceeds the maximum allowed
	 *
	 * nothing is added when it returns false
	 */
	suspend fun addOneTimePrekeys(userId: Uuid, prekeys: List<OneTimePrekey>): Boolean
}