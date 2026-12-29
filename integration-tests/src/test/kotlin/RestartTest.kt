import com.spiritfenix.veil.client.Login
import com.spiritfenix.veil.client.conversation.ReceivedMessage
import com.spiritfenix.veil.client.Registration
import com.spiritfenix.veil.server.auth.CURRENT_TERMS_VERSION
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals

/** Step C15c, part 3: closing the app, opening it again and logging in, against the real server. */
class RestartTest {

	@Test
	fun aConversationContinuesAfterTheAppRestarts() = endToEnd { server ->
		val bobsDisk = MemoryDisk()
		val alice = server.newUser("alice")
		val bob = server.newUser("bob", bobsDisk)
		val aliceInbox = goOnline(alice)

		// Bob uses the app for a while ...
		val bobInbox = Channel<ReceivedMessage>(Channel.UNLIMITED)
		val firstRun = launch { bob.connect { bobInbox.send(it) } }
		alice.send("bob@server", "hello Bob")
		assertEquals("hello Bob", bobInbox.nextText())
		bob.send("alice@server", "hello Alice")
		assertEquals("hello Alice", aliceInbox.nextText())

		// ... closes it, and Alice writes in the meantime ...
		firstRun.cancelAndJoin()
		alice.send("bob@server", "are you there?")

		// ... and he opens it again. Only the disk is the same.
		val bobAgain = server.startApp(bobsDisk)
		assertEquals<Login>(Login.LoggedIn("bob@server"), bobAgain.login("bob", PASSWORD))
		val newInbox = goOnline(bobAgain)

		assertEquals("are you there?", newInbox.nextText())
		bobAgain.send("alice@server", "I'm back")
		assertEquals("I'm back", aliceInbox.nextText())
	}

	/** Step C17b, part 5b: the saved session is renewed by the real server. */
	@Test
	fun afterARestartBobGoesOnlineWithoutHisPassword() = endToEnd { server ->
		val bobsDisk = MemoryDisk()
		val alice = server.newUser("alice")
		server.newUser("bob", bobsDisk)
		val aliceInbox = goOnline(alice)

		// twice, because the second restart needs the token that the first one saved
		repeat(2) { restart ->
			val bob = server.startApp(bobsDisk)
			val bobInbox = Channel<ReceivedMessage>(Channel.UNLIMITED)
			val online = launch { bob.connect { bobInbox.send(it) } }

			alice.send("bob@server", "hello $restart")
			assertEquals("hello $restart", bobInbox.nextText())
			bob.send("alice@server", "hi $restart")
			assertEquals("hi $restart", aliceInbox.nextText())
			online.cancelAndJoin()
		}
	}

	@Test
	fun aNewLaptopCannotTakeTheMessagesOfTheOldOne() = endToEnd { server ->
		val alice = server.newUser("alice")
		val oldLaptop = server.newUser("bob")
		goOnline(alice)
		alice.send("bob@server", "hello Bob")

		// on the new laptop, Bob tries to register and then logs in
		val newLaptop = server.startApp(MemoryDisk())
		assertEquals<Registration>(
			Registration.UsernameTaken,
			newLaptop.register("bob", PASSWORD, CURRENT_TERMS_VERSION, ageConfirmed = true),
		)
		assertEquals<Login>(Login.NoKeysOnThisDevice, newLaptop.login("bob", PASSWORD))

		// the message is still there for the laptop that can read it
		assertEquals(1, server.waitingFor("bob"))
		assertEquals("hello Bob", goOnline(oldLaptop).nextText())
	}

	@Test
	fun aWrongPasswordIsRefusedByTheRealServer() = endToEnd { server ->
		val disk = MemoryDisk()
		server.newUser("bob", disk)

		assertEquals<Login>(Login.WrongCredentials, server.startApp(disk).login("bob", "wrong password"))
	}
}
