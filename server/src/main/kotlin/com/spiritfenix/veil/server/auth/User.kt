package com.spiritfenix.veil.server.auth

import kotlin.uuid.Uuid

/**
 * toString is overridden to return a secure representation of the user, with no data leaks
 */
data class User(
	val uuid: Uuid,
	val username: String,
	val passwordHash: String
){
	override fun toString(): String = "User(uuid=$uuid)"
}