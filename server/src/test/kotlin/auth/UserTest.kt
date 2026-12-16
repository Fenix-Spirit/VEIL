package auth

import com.spiritfenix.veil.server.auth.User
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.uuid.Uuid

class UserTest {
	@Test
	fun noLeakUser(){
		val user = User(Uuid.random(),"test", "HASH-7c2e91")
		assertFalse("HASH-7c2e91" in user.toString())
		assertFalse("test" in user.toString())
	}
}