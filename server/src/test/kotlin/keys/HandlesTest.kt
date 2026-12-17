package keys

import com.spiritfenix.veil.server.auth.usernameFromHandle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HandlesTest {
	@Test
	fun aValidHandleGivesTheCanonicalUsername() {
		assertEquals("alice", usernameFromHandle("alice@server"))
		assertEquals("alice", usernameFromHandle("ALICE@server"))
		assertEquals("alice", usernameFromHandle("alice@SERVER"))
		assertEquals("a.b-c_d", usernameFromHandle("A.B-C_D@server"))
	}

	@Test
	fun anythingElseIsRejected() {
		for (bad in listOf("", "alice", "@server", "alice@", "alice@other", "a@b@server", "ali ce@server", "ab@server", "alicé@server", "alice@server@server")) {
			assertNull(usernameFromHandle(bad), "handle: '$bad'")
		}
	}
}