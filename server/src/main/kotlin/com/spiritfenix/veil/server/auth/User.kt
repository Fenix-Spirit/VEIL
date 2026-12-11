package com.spiritfenix.veil.server.auth

/**
 * toString is overridden to return a secure representation of the user, with no data leaks
 */
data class User(
	val username: String,
	val passwordHash: String
){
	override fun toString(): String = "User()"
}