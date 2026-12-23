import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RefreshRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RestDtosTest {
	private inline fun <reified T> assertRoundTrip(value: T) {
		val json = ProtocolJson.encodeToString(value)
		assertEquals(value, ProtocolJson.decodeFromString<T>(json))
	}

	private val signedPrekey = SignedPrekey(
		id = 1,
		publicKey = "99876",
		signature = "xdfcgvhb",
	)
	private val oneTimePrekey = OneTimePrekey(
		id = 2,
		publicKey = "543345",
	)
	private val keybundle = KeyBundle(
		identitySigningKey = "idk",
		identityAgreementKey = "idak",
		identityAgreementSignature = "idas",
		signedPrekey = signedPrekey,
		oneTimePrekeys = listOf(oneTimePrekey,oneTimePrekey),
		suite = 1
	)
	private val fetchedKeyBundle = FetchedKeyBundle(
		handle = "user@server",
		identitySigningKey = "idk",
		identityAgreementKey = "idak",
		identityAgreementSignature = "idas",
		signedPrekey = signedPrekey,
		oneTimePrekey = oneTimePrekey,
		suite = 1
	)
	private val login = LoginRequest(
	username = "user",
	password = "passwd123",
	deviceId = "D123456"
	)
	private val register = RegisterRequest(
		username = "user",
		password = "passwd123",
		keyBundle = keybundle,
		termsVersion = 1,
		ageConfirmed = true
	)
	private val authResponse = AuthResponse(
		handle = "user",
		deviceId = "D123456",
		accessToken = "token1",
		refreshToken = "token2",
		expiresInSeconds = 3600
	)

	@Test
	fun roundTrip() {
		assertRoundTrip(authResponse)
		assertRoundTrip(login)
		assertRoundTrip(RefreshRequest(refreshToken = "token2"))
		assertRoundTrip(register)
		assertRoundTrip(fetchedKeyBundle)
		assertRoundTrip(keybundle)
		assertRoundTrip(oneTimePrekey)
		assertRoundTrip(
			ReplenishPrekeysRequest(
				oneTimePrekeys = listOf(oneTimePrekey,oneTimePrekey,oneTimePrekey)
			)
		)
		assertRoundTrip(signedPrekey)}

	@Test
	fun keyBundleTest() {
		val json = ProtocolJson.encodeToString(keybundle)
		assertEquals("""{"identitySigningKey":"idk","identityAgreementKey":"idak","identityAgreementSignature":"idas","signedPrekey":{"id":1,"publicKey":"99876","signature":"xdfcgvhb"},"oneTimePrekeys":[{"id":2,"publicKey":"543345"},{"id":2,"publicKey":"543345"}],"suite":1}""",json)
	}

	@Test
	fun secretsStayHidden(){
		val secret1 = login.toString()
		assertFalse { "passwd123" in secret1 || "user" in secret1 }
		val secret2 = register.toString()
		assertFalse { "passwd123" in secret2 || "user" in secret2 }
		val secret3 = authResponse.toString()
		assertFalse { "token1" in secret3 || "token2" in secret3 }
		val secret4 = RefreshRequest(refreshToken = "token2").toString()
		assertFalse { "token2" in secret4 }
	}

	@Test
	fun optionalFieldsTests(){
		val json1 = ProtocolJson.encodeToString(fetchedKeyBundle.copy(oneTimePrekey = null))
		assertRoundTrip(fetchedKeyBundle.copy(oneTimePrekey = null))
		assertEquals("""{"handle":"user@server","identitySigningKey":"idk","identityAgreementKey":"idak","identityAgreementSignature":"idas","signedPrekey":{"id":1,"publicKey":"99876","signature":"xdfcgvhb"},"suite":1}""",json1)

		val json2 = ProtocolJson.encodeToString(login.copy(deviceId = null))
		assertRoundTrip(login.copy(deviceId = null))
		assertEquals("""{"username":"user","password":"passwd123"}""",json2)
	}
}