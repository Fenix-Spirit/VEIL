package keys

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import com.spiritfenix.veil.server.keys.isAcceptableBundle
import com.spiritfenix.veil.server.keys.isAcceptablePrekeys
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KeyBundleValidationTest {
	private val key = "A".repeat(43)
	private val signature = "B".repeat(86)

	private fun bundle(
		identitySigningKey: String = key,
		identityAgreementKey: String = key,
		identityAgreementSignature: String = signature,
		signedPrekey: SignedPrekey = SignedPrekey(1, key, signature),
		oneTimePrekeys: List<OneTimePrekey> = listOf(OneTimePrekey(1, key), OneTimePrekey(2, key)),
		suite: Int = 1,
	) = KeyBundle(identitySigningKey, identityAgreementKey, identityAgreementSignature, signedPrekey, oneTimePrekeys, suite)

	@Test
	fun aNormalBundleIsAccepted() = assertTrue(isAcceptableBundle(bundle()))

	@Test
	fun aBundleWithNoOneTimePrekeysIsAccepted() = assertTrue(isAcceptableBundle(bundle(oneTimePrekeys = emptyList())))

	@Test
	fun largePostQuantumSizedKeysAreAccepted() {
		val big = "A".repeat(2_000)
		assertTrue(isAcceptableBundle(bundle(identityAgreementKey = big, signedPrekey = SignedPrekey(1, big, signature))))
	}

	@Test
	fun emptyOrBlankFieldsAreRejected() {
		assertFalse(isAcceptableBundle(bundle(identitySigningKey = "")))
		assertFalse(isAcceptableBundle(bundle(identityAgreementKey = "")))
		assertFalse(isAcceptableBundle(bundle(identityAgreementSignature = "")))
		assertFalse(isAcceptableBundle(bundle(signedPrekey = SignedPrekey(1, "", signature))))
		assertFalse(isAcceptableBundle(bundle(signedPrekey = SignedPrekey(1, key, ""))))
		assertFalse(isAcceptableBundle(bundle(oneTimePrekeys = listOf(OneTimePrekey(1, "")))))
	}

	@Test
	fun charactersOutsideUrlSafeBase64AreRejected() {
		for (bad in listOf("abc+def", "abc/def", "abc=", "ab cd", "abc\n", "ключ")) {
			assertFalse(isAcceptableBundle(bundle(identitySigningKey = bad)), "value: '$bad'")
		}
	}

	@Test
	fun oversizedFieldsAreRejected() {
		val tooBig = "A".repeat(8_193)
		assertFalse(isAcceptableBundle(bundle(identitySigningKey = tooBig)))
		assertFalse(isAcceptableBundle(bundle(identityAgreementSignature = tooBig)))
		assertFalse(isAcceptableBundle(bundle(oneTimePrekeys = listOf(OneTimePrekey(1, tooBig)))))
	}

	@Test
	fun theNumberOfOneTimePrekeysIsLimited() {
		val hundred = (1..100).map { OneTimePrekey(it, key) }
		val hundredAndOne = (1..101).map { OneTimePrekey(it, key) }
		assertTrue(isAcceptableBundle(bundle(oneTimePrekeys = hundred)))
		assertFalse(isAcceptableBundle(bundle(oneTimePrekeys = hundredAndOne)))
	}

	@Test
	fun duplicateOrNegativeIdsAreRejected() {
		assertFalse(isAcceptableBundle(bundle(oneTimePrekeys = listOf(OneTimePrekey(1, key), OneTimePrekey(1, key)))))
		assertFalse(isAcceptableBundle(bundle(oneTimePrekeys = listOf(OneTimePrekey(-1, key)))))
		assertFalse(isAcceptableBundle(bundle(signedPrekey = SignedPrekey(-1, key, signature))))
	}

	@Test
	fun theSuiteMustBePositive() {
		assertFalse(isAcceptableBundle(bundle(suite = 0)))
		assertFalse(isAcceptableBundle(bundle(suite = -1)))
		assertTrue(isAcceptableBundle(bundle(suite = 99)))
	}

	@Test
	fun prekeyUploadsFollowTheSameRules() {
		assertTrue(isAcceptablePrekeys(listOf(OneTimePrekey(1, key))))
		assertFalse(isAcceptablePrekeys(emptyList()))
		assertFalse(isAcceptablePrekeys(listOf(OneTimePrekey(1, key), OneTimePrekey(1, key))))
		assertFalse(isAcceptablePrekeys(listOf(OneTimePrekey(-1, key))))
		assertFalse(isAcceptablePrekeys((1..101).map { OneTimePrekey(it, key) }))
	}
}