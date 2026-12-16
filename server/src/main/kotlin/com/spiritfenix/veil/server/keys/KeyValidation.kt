package com.spiritfenix.veil.server.keys

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey

const val MAX_KEY_CHARS = 8_192
const val MAX_ONE_TIME_PREKEYS = 100

private fun isValidKeyString(key: String): Boolean {
	if (key.length !in 1..MAX_KEY_CHARS) return false
	return key.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }
}

private fun areAcceptableOneTimePrekeys(oneTimePrekeys: List<OneTimePrekey>, allowEmpty: Boolean): Boolean {
	if (oneTimePrekeys.size > MAX_ONE_TIME_PREKEYS || (!allowEmpty && oneTimePrekeys.isEmpty())) return false
	val ids = HashSet<Int>()
	return oneTimePrekeys.all { it.id >= 0 && ids.add(it.id) && isValidKeyString(it.publicKey) }
}

fun isAcceptablePrekeys(oneTimePrekeys: List<OneTimePrekey>): Boolean {
	return areAcceptableOneTimePrekeys(oneTimePrekeys, allowEmpty = false)
}

fun isAcceptableBundle(keyBundle: KeyBundle): Boolean {
	if (keyBundle.suite < 1) return false
	if (!isValidKeyString(keyBundle.identitySigningKey)) return false
	if (!isValidKeyString(keyBundle.identityAgreementKey)) return false
	if (!isValidKeyString(keyBundle.identityAgreementSignature)) return false
	if (keyBundle.signedPrekey.id < 0) return false
	if (!isValidKeyString(keyBundle.signedPrekey.publicKey)) return false
	if (!isValidKeyString(keyBundle.signedPrekey.signature)) return false
	return areAcceptableOneTimePrekeys(keyBundle.oneTimePrekeys, allowEmpty = true)
}
