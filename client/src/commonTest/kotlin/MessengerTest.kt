import com.spiritfenix.veil.client.Conversation
import com.spiritfenix.veil.client.ConversationStore
import com.spiritfenix.veil.client.KeyStore
import com.spiritfenix.veil.client.Messenger
import com.spiritfenix.veil.client.ONLY_DEVICE
import com.spiritfenix.veil.client.OwnKeys
import com.spiritfenix.veil.client.SavedConversation
import com.spiritfenix.veil.crypto.DecryptionFailed
import com.spiritfenix.veil.crypto.HandshakeFailed
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.test.runTest
import kotlin.test.*

private const val ALICE = "alice@server"
private const val CAROL = "carol@server"

/** Bob's device. Only [disk] survives a restart; [keys] are the ones he registered with. */
private class BobsDevice(val keys: OwnKeys) {
	val disk = FakeDisk()

	/** Every call is like closing the app and opening it again. */
	suspend fun openApp(wrap: (KeyVault) -> KeyVault = { it }): Messenger {
		val vault = wrap(disk.openVault())
		return Messenger(KeyStore(vault), ConversationStore(vault))
	}

	suspend fun savedPrekeyIds(): Set<Int> =
		assertNotNull(KeyStore(disk.openVault()).loadOwnKeys()).oneTimePrekeys.keys

	suspend fun savedConversation(contact: String = ALICE): Conversation? =
		ConversationStore(disk.openVault()).load(contact, ONLY_DEVICE)
}

/** Bob has the one-time prekeys 1, 2 and 3. */
private suspend fun newBob(): BobsDevice {
	val bob = BobsDevice(newOwnKeys(oneTimePrekeyCount = 3))
	KeyStore(bob.disk.openVault()).saveOwnKeys(bob.keys)
	return bob
}

/** Null when the message was already read before. */
private suspend fun Messenger.read(payload: Payload, from: String = ALICE, ephemeral: Boolean = false): String? =
	receive(from, payload, ephemeral)?.decodeToString()

/**
 * Step C7a: one received message, in the right order: decrypt, save the conversation, delete the prekey.
 * [FakeDisk] is in KeyStoreTest.kt, the other helpers are in ClientTestSupport.kt.
 */
class MessengerTest {

	// ---- the normal case

	@Test
	fun theFirstMessageCreatesTheConversation() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		assertNull(bob.savedConversation())

		assertEquals("hi Bob", bob.openApp().read(alice.sendText("hi Bob")))

		val saved = assertNotNull(bob.savedConversation(), "the conversation must be on the disk")
		assertEquals("hi Alice", alice.readText(saved.sendText("hi Alice")))
	}

	@Test
	fun laterMessagesContinueTheSavedConversation() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		for (text in listOf("one", "two", "three")) {
			assertEquals(text, bob.openApp().read(alice.sendText(text)))
		}

		// after a reply, Alice stops sending the handshake
		alice.readText(assertNotNull(bob.savedConversation()).sendText("got them"))
		val withoutStart = alice.sendText("four")
		assertNull(withoutStart.hdr.start)
		assertEquals("four", bob.openApp().read(withoutStart))
	}

	@Test
	fun ephemeralMessagesUseTheirOwnChain() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		assertEquals("hi", bob.openApp().read(alice.sendText("hi")))

		val typing = alice.encrypt("typing".encodeToByteArray(), ephemeral = true)

		assertEquals("typing", bob.openApp().read(typing, ephemeral = true))
	}

	@Test
	fun everyContactHasTheirOwnConversation() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		// the server gives each person a different one-time prekey
		val carol = Conversation.start(newOwnKeys(), bob.keys.withoutOneTimePrekey(1).asFetchedBundle())
		val app = bob.openApp()

		assertEquals("I am Alice", app.read(alice.sendText("I am Alice"), from = ALICE))
		assertEquals("I am Carol", app.read(carol.sendText("I am Carol"), from = CAROL))
		assertEquals("Alice again", app.read(alice.sendText("Alice again"), from = ALICE))
	}

	// ---- the one-time prekey

	@Test
	fun theUsedPrekeyIsDeletedFromTheDisk() = runTest {
		val bob = newBob()
		val first = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle()).sendText("hi")
		assertEquals(1, assertNotNull(first.hdr.start).opk)

		bob.openApp().read(first)

		assertEquals(setOf(2, 3), bob.savedPrekeyIds())
	}

	@Test
	fun aFirstMessageWithoutAPrekeyDeletesNone() = runTest {
		// what the server answers when Bob has no one-time prekeys left there
		val bob = newBob()
		val bundle = bob.keys.asFetchedBundle().copy(oneTimePrekey = null)

		assertEquals("hi", bob.openApp().read(Conversation.start(newOwnKeys(), bundle).sendText("hi")))

		assertEquals(setOf(1, 2, 3), bob.savedPrekeyIds())
	}

	// ---- when something goes wrong

	@Test
	fun aForgedFirstMessageChangesNothing() = runTest {
		val bob = newBob()
		val real = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle()).sendText("hi Bob")
		val forged = real.copy(ct = (if (real.ct.first() == 'A') "B" else "A") + real.ct.drop(1))

		assertFailsWith<DecryptionFailed> { bob.openApp().read(forged) }

		assertNull(bob.savedConversation(), "nothing may be saved")
		assertEquals(setOf(1, 2, 3), bob.savedPrekeyIds())
		assertEquals("hi Bob", bob.openApp().read(real), "the real message must still work")
	}

	@Test
	fun aStrangerWithoutAHandshakeIsRefused() = runTest {
		val bob = newBob()
		val first = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle()).sendText("hi")
		val withoutStart = first.copy(hdr = first.hdr.copy(start = null))

		assertFailsWith<HandshakeFailed> { bob.openApp().read(withoutStart) }

		assertNull(bob.savedConversation())
	}

	@Test
	fun aCrashWhileSavingDoesNotLoseTheMessage() = runTest {
		val bob = newBob()
		val first = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle()).sendText("hi Bob")

		// one write works, the next one crashes: the conversation is not completely saved yet
		val crashing = bob.openApp { CrashingVault(it, allowedPuts = 1) }
		assertFailsWith<IllegalStateException> { crashing.read(first) }

		// there was no ack, so the server delivers the same message again
		assertEquals("hi Bob", bob.openApp().read(first))
		assertEquals(setOf(2, 3), bob.savedPrekeyIds())
	}

	// ---- step C7b: only the prekey that started the conversation is deleted, even after a crash

	@Test
	fun aContactCannotDeleteOtherPrekeys() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		assertEquals("hi", bob.openApp().read(alice.sendText("hi")))

		// Alice changes her app: her next message says that it used the prekey 3
		val saved = alice.toSaved()
		val lyingAlice = Conversation.restore(
			SavedConversation(
				suiteId = saved.suiteId,
				identities = saved.identities,
				start = assertNotNull(saved.start).copy(opk = 3),
				sending = saved.sending,
				receiving = saved.receiving,
			)
		)
		assertEquals("trust me", bob.openApp().read(lyingAlice.sendText("trust me")))

		assertEquals(setOf(2, 3), bob.savedPrekeyIds(), "somebody else may be using the prekey 3")
	}

	@Test
	fun aPrekeyLeftByACrashIsDeletedWithTheNextMessage() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		bob.crashBeforeDeletingThePrekey(alice.sendText("one"))

		assertEquals("two", bob.openApp().read(alice.sendText("two")))

		assertEquals(setOf(2, 3), bob.savedPrekeyIds())
	}

	@Test
	fun aPrekeyLeftByACrashIsDeletedWhenTheMessageComesAgain() = runTest {
		val bob = newBob()
		val first = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle()).sendText("one")
		bob.crashBeforeDeletingThePrekey(first)

		// its key was already used, so it can't be read twice
		assertNull(bob.openApp().read(first))

		assertEquals(setOf(2, 3), bob.savedPrekeyIds())
	}

	/** Two writes save the conversation (itself and the index). The third one would delete the prekey. */
	private suspend fun BobsDevice.crashBeforeDeletingThePrekey(message: Payload) {
		val crashing = openApp { CrashingVault(it, allowedPuts = 2) }
		assertFailsWith<IllegalStateException> { crashing.read(message) }
		assertNotNull(savedConversation(), "the conversation was saved before the crash")
		assertEquals(setOf(1, 2, 3), savedPrekeyIds(), "the prekey was not deleted yet")
	}

	// ---- step C7c: the server delivers a message again, because the ack never arrived

	@Test
	fun aMessageThatWasAlreadyReadAnswersNull() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		val first = alice.sendText("one")
		assertEquals("one", bob.openApp().read(first))

		// this vault fails at the first write: a repeated message has nothing to save
		assertNull(bob.openApp { CrashingVault(it, allowedPuts = 0) }.read(first))

		assertEquals("two", bob.openApp().read(alice.sendText("two")), "the conversation goes on")
	}

	@Test
	fun aLateMessageIsReadOnceAndThenAnswersNull() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		val (one, two, three) = List(3) { alice.sendText("message ${it + 1}") }
		assertEquals("message 1", bob.openApp().read(one))
		assertEquals("message 3", bob.openApp().read(three))

		// late is not the same as repeated
		assertEquals("message 2", bob.openApp().read(two))
		assertNull(bob.openApp().read(two))
	}

	@Test
	fun otherProblemsAreNotHidden() = runTest {
		val bob = newBob()
		val alice = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle())
		assertEquals("one", bob.openApp().read(alice.sendText("one")))

		val next = alice.sendText("two")
		val forged = next.copy(ct = (if (next.ct.first() == 'A') "B" else "A") + next.ct.drop(1))
		assertFailsWith<DecryptionFailed> { bob.openApp().read(forged) }
		val tooFar = next.copy(hdr = next.hdr.copy(n = 5000))
		assertFailsWith<RatchetError.TooFarAhead> { bob.openApp().read(tooFar) }

		assertEquals("two", bob.openApp().read(next), "the real message still works")
	}
}
