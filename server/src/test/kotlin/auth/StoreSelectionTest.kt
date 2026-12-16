package auth

import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.userRepositoryFor
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class StoreSelectionTest {
	@Test
	fun memoryStoreIsSelected() {
		assertIs<InMemoryUserRepository>(userRepositoryFor("memory"))
	}

	@Test
	fun missingSettingIsRejectedWithAMessageNamingTheSetting() {
		val error = assertFailsWith<IllegalArgumentException> { userRepositoryFor(null) }
		assertTrue("STORE" in error.message.orEmpty())
	}

	@Test
	fun otherValuesAreRejectedAndNamedInTheMessage() {
		for (value in listOf("", "Memory", "postgres", "nonsense")) {
			val error = assertFailsWith<IllegalArgumentException> { userRepositoryFor(value) }
			assertTrue("STORE" in error.message.orEmpty(), "value: '$value'")
			assertTrue(value in error.message.orEmpty(), "value: '$value'")
		}
	}
}