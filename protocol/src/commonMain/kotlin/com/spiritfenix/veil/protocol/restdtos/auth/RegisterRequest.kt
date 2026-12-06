package com.spiritfenix.veil.protocol.restdtos.auth

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import kotlinx.serialization.Serializable

/**
 * @param username
 * @param password
 * @param keyBundle
 * @param termsVersion version of the Tos that the user has agreed to
 * @param ageConfirmed
 */
@Serializable
data class RegisterRequest(
	val username: String,
	val password: String,
	val keyBundle: KeyBundle,
	val termsVersion: Int,
	val ageConfirmed: Boolean
) {
	override fun toString(): String {
		return "RegisterRequest(, keyBundle=${keyBundle.oneTimePrekeys.size}, termsVersion=$termsVersion, ageConfirmed=$ageConfirmed)"
	}
}