package auth

import com.spiritfenix.veil.server.auth.normalizeUsername
import kotlin.test.Test
import kotlin.test.assertEquals

class UsernamesTest {
	@Test
	fun usernameTest1(){
		assertEquals("alice", normalizeUsername("alice"))
	}
	@Test
	fun usernameTest2(){
		assertEquals("alice", normalizeUsername("Alice"))
	}
	@Test
	fun usernameTest3(){
		assertEquals("alice_99", normalizeUsername("ALICE_99"))
	}
	@Test
	fun usernameTest4(){
		assertEquals("a.b-c_d", normalizeUsername("a.b-c_d"))
	}
	@Test
	fun usernameTest5(){
		assertEquals("abc", normalizeUsername("abc"))
	}
	@Test
	fun usernameTest6(){
		assertEquals("a123456789012345678901234567890b", normalizeUsername("A123456789012345678901234567890B"))
	}
	@Test
	fun usernameTest7(){
		assertEquals(null, normalizeUsername("ab"))
	}
	@Test
	fun usernameTest8(){
		assertEquals(null, normalizeUsername("A123456789012345678901234567890BC"))
	}
	@Test
	fun usernameTest9(){
		assertEquals(null, normalizeUsername(""))
	}
	@Test
	fun usernameTest10(){
		assertEquals(null, normalizeUsername("a@b"))
	}
	@Test
	fun usernameTest11(){
		assertEquals(null, normalizeUsername("ali ce"))
	}
	@Test
	fun usernameTest12(){
		assertEquals(null, normalizeUsername("ali/ce"))
	}
	@Test
	fun usernameTest13(){
		assertEquals(null, normalizeUsername("ali	"))
	}
	@Test
	fun usernameTest14(){
		assertEquals(null, normalizeUsername("alicé"))
	}
	@Test
	fun usernameTest15(){
		assertEquals(null, normalizeUsername("\u0430lice"))
	}
	@Test
	fun usernameTest16(){
		assertEquals(null, normalizeUsername("a l i c e"))
	}
	@Test
	fun usernameTest17(){
		assertEquals(null, normalizeUsername("\u212Aelvin"))
	}
}