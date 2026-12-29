import com.spiritfenix.veil.client.net.InvalidServerAddress
import com.spiritfenix.veil.client.net.serverAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Step C14a: the password and the tokens may only travel encrypted.
 * http is accepted only when it never leaves this computer.
 */
class ServerAddressTest {
	private fun refused(address: String) {
		assertFailsWith<InvalidServerAddress>("\"$address\" must be refused") { serverAddress(address) }
	}

	// ---- accepted

	@Test
	fun httpsIsAccepted() {
		assertEquals("https://veil.test", serverAddress("https://veil.test"))
		assertEquals("https://veil.test:8443", serverAddress("https://veil.test:8443"))
	}

	@Test
	fun httpIsAcceptedOnThisComputer() {
		assertEquals("http://localhost:8080", serverAddress("http://localhost:8080"))
		assertEquals("http://127.0.0.1:8080", serverAddress("http://127.0.0.1:8080"))
		assertEquals("http://[::1]:8080", serverAddress("http://[::1]:8080"))
	}

	@Test
	fun theAddressIsCleaned() {
		// openRelay replaces "http" with "ws", so the first part must be in lowercase
		assertEquals("https://veil.test", serverAddress("HTTPS://veil.test"))
		assertEquals("https://veil.test", serverAddress(" https://veil.test/ "))
	}

	// ---- refused

	@Test
	fun httpToAnotherComputerIsRefused() {
		refused("http://veil.test")
		refused("http://192.168.1.20:8080")
	}

	@Test
	fun addressesThatOnlyLookLocalAreRefused() {
		refused("http://localhost.evil.test")
		refused("http://evil.test/localhost")
		// everything before the @ is a username: the real host here is evil.test
		refused("http://localhost@evil.test")
		refused("http://localhost:8080@evil.test")
	}

	@Test
	fun anAddressWithoutHttpsIsRefused() {
		// Ktor fills in the missing parts with http://localhost, so this could look like a local address
		refused("veil.test")
		refused("veil.test:8443")
		refused("/veil")
		refused("")
	}

	@Test
	fun otherKindsOfAddressesAreRefused() {
		refused("ftp://veil.test")
		refused("ftp://localhost")
		refused("https://")
		refused("https://veil.test:notaport")
	}
}
