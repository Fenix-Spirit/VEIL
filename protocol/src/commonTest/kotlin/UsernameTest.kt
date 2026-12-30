import com.spiritfenix.veil.protocol.normalizeUsername
import kotlin.test.*

class UsernameTest {
	@Test
	fun aValidNameIsLowercased() {
		assertEquals("rodrigo_1.a-b", normalizeUsername("Rodrigo_1.A-b"))
	}

	@Test
	fun theLengthIsThreeToThirtyTwo() {
		assertNull(normalizeUsername("ab"))
		assertEquals("abc", normalizeUsername("abc"))
		assertEquals("a".repeat(32), normalizeUsername("a".repeat(32)))
		assertNull(normalizeUsername("a".repeat(33)))
	}

	@Test
	fun otherCharactersAreRefused() {
		assertNull(normalizeUsername("ana maria"))
		assertNull(normalizeUsername("ana@server"))
		assertNull(normalizeUsername("an\u00e3"))
		// the Kelvin sign: not ASCII, but it lowercases to an ordinary "k"
		assertNull(normalizeUsername("\u212Aelvin"))
	}
}
