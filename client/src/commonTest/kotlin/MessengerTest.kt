import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.conversation.ConversationStore
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.conversation.Messenger
import com.spiritfenix.veil.client.conversation.ONLY_DEVICE
import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.client.conversation.SavedConversation
import com.spiritfenix.veil.client.toBase64
import com.spiritfenix.veil.crypto.DecryptionFailed
import com.spiritfenix.veil.crypto.HandshakeFailed
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.*

private const val ALICE = "alice@server"
private const val BOB = "bob@server"
private const val CAROL = "carol@server"

/** One person's device. Only [disk] survives a restart; [keys] are the ones it registered with. */
private class TestDevice(val keys: OwnKeys) {
	val disk = FakeDisk()

	/** Every call is like closing the app and opening it again. */
	suspend fun openApp(wrap: (KeyVault) -> KeyVault = { it }): Messenger {
		val vault = wrap(disk.openVault())
		return Messenger(KeyStore(vault), ConversationStore(vault))
	}

	suspend fun savedPrekeyIds(): Set<Int> =
		assertNotNull(KeyStore(disk.openVault()).loadOwnKeys()).oneTimePrekeys.keys

	suspend fun savedConversation(contact: String = ALICE): Conversation? =
		ConversationStore(disk.openVault()).loadAll(contact, ONLY_DEVICE).singleOrNull()
}

/** A registered device with the one-time prekeys 1, 2 and 3. */
private suspend fun newDevice(): TestDevice {
	val device = TestDevice(newOwnKeys(oneTimePrekeyCount = 3))
	KeyStore(device.disk.openVault()).saveOwnKeys(device.keys)
	return device
}

private suspend fun newBob(): TestDevice = newDevice()

/** Null when the message was already read before. */
private suspend fun Messenger.read(payload: Payload, from: String = ALICE, ephemeral: Boolean = false): String? =
	receive(from, payload, ephemeral)?.decodeToString()

private suspend fun Messenger.write(text: String, to: String = ALICE): Payload = send(to, text.encodeToByteArray())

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
				startedByMe = saved.startedByMe,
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
	private suspend fun TestDevice.crashBeforeDeletingThePrekey(message: Payload) {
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

	// ---- step C7d: sending, and doing two things at the same time
	// [SlowVault] lets other coroutines run in the middle of every read and write

	/** Alice wrote first and Bob read it, so Bob has a saved conversation. */
	private suspend fun TestDevice.aliceWritesFirst(): Conversation {
		val alice = Conversation.start(newOwnKeys(), keys.asFetchedBundle())
		assertEquals("hi Bob", openApp().read(alice.sendText("hi Bob")))
		return alice
	}

	@Test
	fun bobCanAnswer() = runTest {
		val bob = newBob()
		val alice = bob.aliceWritesFirst()

		assertEquals("hi Alice", alice.readText(bob.openApp().write("hi Alice")))

		val typing = bob.openApp().send(ALICE, "typing".encodeToByteArray(), ephemeral = true)
		assertEquals("typing", alice.decrypt(typing, ephemeral = true).decodeToString())
	}

	@Test
	fun aNumberIsNeverUsedAgainAfterARestart() = runTest {
		val bob = newBob()
		bob.aliceWritesFirst()

		val numbers = List(3) { bob.openApp().write("message").hdr.n }

		assertEquals(listOf(0, 1, 2), numbers)
	}

	@Test
	fun nothingIsReturnedWhenSavingFails() = runTest {
		// a payload that was returned but not saved would be sent, and its number used again later
		val bob = newBob()
		bob.aliceWritesFirst()
		val crashing = bob.openApp { CrashingVault(it, allowedPuts = 0) }

		assertFailsWith<IllegalStateException> { crashing.write("lost") }
	}

	@Test
	fun sendingNeedsAConversation() = runTest {
		val app = newBob().openApp()
		assertFailsWith<IllegalStateException> { app.write("hello?") }
	}

	@Test
	fun messagesSentAtTheSameTimeHaveDifferentNumbers() = runTest {
		val bob = newBob()
		val alice = bob.aliceWritesFirst()
		val app = bob.openApp { SlowVault(it) }

		val payloads = coroutineScope { List(10) { async { app.write("message $it") } }.awaitAll() }

		assertEquals((0..9).toSet(), payloads.map { it.hdr.n }.toSet())
		assertEquals(List(10) { "message $it" }, payloads.map { alice.readText(it) })
	}

	@Test
	fun theSameMessageArrivingTwiceAtOnceIsReadOnlyOnce() = runTest {
		val bob = newBob()
		val message = bob.aliceWritesFirst().sendText("only once")
		val app = bob.openApp { SlowVault(it) }

		val texts = coroutineScope { List(2) { async { app.read(message) } }.awaitAll() }

		assertEquals(listOf("only once"), texts.filterNotNull())
	}

	@Test
	fun sendingAndReceivingAtTheSameTimeKeepsBothChanges() = runTest {
		val bob = newBob()
		val message = bob.aliceWritesFirst().sendText("are you there?")
		val app = bob.openApp { SlowVault(it) }

		coroutineScope {
			launch { assertEquals(0, app.write("yes").hdr.n) }
			launch { assertEquals("are you there?", app.read(message)) }
		}

		// the disk must know about both
		assertEquals(1, bob.openApp().write("next").hdr.n, "the number 0 was already used")
		assertNull(bob.openApp().read(message), "the message was already read")
	}

	// ---- step C7e: writing to somebody for the first time

	@Test
	fun aliceStartsAConversationAndBobAnswers() = runTest {
		val alice = newDevice()
		val bob = newBob()

		alice.openApp().start(BOB, bob.keys.asFetchedBundle())

		assertEquals("hi Bob", bob.openApp().read(alice.openApp().write("hi Bob", to = BOB)))
		assertEquals("hi Alice", alice.openApp().read(bob.openApp().write("hi Alice"), from = BOB))
		val afterTheReply = alice.openApp().write("how are you?", to = BOB)
		assertNull(afterTheReply.hdr.start, "the handshake is only sent until the first reply")
		assertEquals("how are you?", bob.openApp().read(afterTheReply))
	}

	@Test
	fun startKeepsAConversationThatAlreadyExists() = runTest {
		// Bob's first message arrives while Alice is still fetching his key bundle
		val alice = newDevice()
		val bob = newBob()
		bob.openApp().start(ALICE, alice.keys.asFetchedBundle())
		assertEquals("I was faster", alice.openApp().read(bob.openApp().write("I was faster"), from = BOB))

		alice.openApp().start(BOB, bob.keys.asFetchedBundle())

		assertEquals("still here?", alice.openApp().read(bob.openApp().write("still here?"), from = BOB))
		assertEquals("yes", bob.openApp().read(alice.openApp().write("yes", to = BOB)))
	}

	@Test
	fun startingTwiceKeepsTheFirstConversation() = runTest {
		// for example, two quick clicks on the same button
		val alice = newDevice()
		val bob = newBob()
		alice.openApp().start(BOB, bob.keys.asFetchedBundle())
		alice.openApp().start(BOB, bob.keys.withoutOneTimePrekey(1).asFetchedBundle())

		val first = alice.openApp().write("hi", to = BOB)

		assertEquals(1, assertNotNull(first.hdr.start).opk)
		assertEquals("hi", bob.openApp().read(first))
	}

	@Test
	fun startWaitsForAMessageThatIsBeingReceived() = runTest {
		val alice = newDevice()
		val bob = newBob()
		bob.openApp().start(ALICE, alice.keys.asFetchedBundle())
		val fromBob = bob.openApp().write("one")
		val app = alice.openApp { SlowVault(it) }

		coroutineScope {
			launch { assertEquals("one", app.read(fromBob, from = BOB)) }
			launch { app.start(BOB, bob.keys.asFetchedBundle()) }
		}

		assertEquals("two", alice.openApp().read(bob.openApp().write("two"), from = BOB))
	}

	@Test
	fun aBundleWithAWrongSignatureSavesNothing() = runTest {
		val alice = newDevice()
		val bundle = newBob().keys.asFetchedBundle()
		val somebodyElse = newOwnKeys().asFetchedBundle()
		val forged = bundle.copy(identityAgreementSignature = somebodyElse.identityAgreementSignature)

		assertFailsWith<HandshakeFailed> { alice.openApp().start(BOB, forged) }

		assertNull(alice.savedConversation(BOB))
	}

	// ---- step C7f, part 2: Alice and Bob write to each other for the first time at the same moment

	/** Each one started a conversation. Alice has the smaller signing key, so hers comes first alphabetically. */
	private suspend fun bothStart(): Pair<TestDevice, TestDevice> {
		val (alice, bob) = listOf(newDevice(), newDevice()).sortedBy { it.keys.signing.publicKey.toBase64() }
		alice.openApp().start(BOB, bob.keys.asFetchedBundle())
		bob.openApp().start(ALICE, alice.keys.asFetchedBundle())
		return alice to bob
	}

	@Test
	fun bothFirstMessagesAreRead() = runTest {
		val (alice, bob) = bothStart()
		val fromAlice = alice.openApp().write("I am Alice", to = BOB)
		val fromBob = bob.openApp().write("I am Bob", to = ALICE)

		assertEquals("I am Alice", bob.openApp().read(fromAlice, from = ALICE))
		assertEquals("I am Bob", alice.openApp().read(fromBob, from = BOB))

		assertNull(bob.openApp().read(fromAlice, from = ALICE), "it was already read")
		assertNull(alice.openApp().read(fromBob, from = BOB), "it was already read")
	}

	@Test
	fun bothAppsChooseTheSameConversation() = runTest {
		val (alice, bob) = bothStart()
		val fromAlice = alice.openApp().write("I am Alice", to = BOB)
		val fromBob = bob.openApp().write("I am Bob", to = ALICE)
		assertEquals("I am Alice", bob.openApp().read(fromAlice, from = ALICE))
		assertEquals("I am Bob", alice.openApp().read(fromBob, from = BOB))

		repeat(2) {
			assertEquals("a$it", bob.openApp().read(alice.openApp().write("a$it", to = BOB), from = ALICE))
			assertEquals("b$it", alice.openApp().read(bob.openApp().write("b$it", to = ALICE), from = BOB))
		}

		// the handshake is sent until the first reply in the same conversation
		val message = "if this has a handshake, they are using different conversations"
		assertNull(alice.openApp().write("done", to = BOB).hdr.start, message)
		assertNull(bob.openApp().write("done", to = ALICE).hdr.start, message)
	}

	@Test
	fun messagesOnTheWayCanStillBeRead() = runTest {
		val (alice, bob) = bothStart()
		val a = List(2) { alice.openApp().write("a$it", to = BOB) }
		val b = List(2) { bob.openApp().write("b$it", to = ALICE) }

		// Bob knows about both conversations now, Alice does not yet
		assertEquals("a0", bob.openApp().read(a[0], from = ALICE))
		val reply = bob.openApp().write("reply", to = ALICE)
		val a2 = alice.openApp().write("a2", to = BOB)

		assertEquals("reply", alice.openApp().read(reply, from = BOB))
		for (n in 0..1) assertEquals("b$n", alice.openApp().read(b[n], from = BOB))
		assertEquals("a1", bob.openApp().read(a[1], from = ALICE))
		assertEquals("a2", bob.openApp().read(a2, from = ALICE))
	}

	@Test
	fun theServerCannotPretendToBeAKnownContact() = runTest {
		val alice = newDevice()
		val bob = newBob()
		alice.openApp().start(BOB, bob.keys.asFetchedBundle())
		val fromAlice = alice.openApp().write("hi Bob", to = BOB)

		// the server makes its own keys and says that the message is from Bob
		val fake = Conversation.start(newOwnKeys(), alice.keys.asFetchedBundle()).sendText("I am Bob")
		assertFailsWith<HandshakeFailed> { alice.openApp().read(fake, from = BOB) }

		assertEquals(setOf(1, 2, 3), alice.savedPrekeyIds(), "nothing may be deleted")
		assertEquals("hi Bob", bob.openApp().read(fromAlice))
		assertEquals("hi Alice", alice.openApp().read(bob.openApp().write("hi Alice"), from = BOB))
	}

	// ---- step C14b, part 1: is there already a conversation? Then no key bundle has to be fetched

	@Test
	fun aStartedConversationIsFoundOnlyForThatContact() = runTest {
		val alice = newDevice()
		assertFalse(alice.openApp().hasConversation(BOB))

		alice.openApp().start(BOB, newBob().keys.asFetchedBundle())

		assertTrue(alice.openApp().hasConversation(BOB))
		assertFalse(alice.openApp().hasConversation(CAROL))
	}

	@Test
	fun aConversationThatTheContactStartedIsFoundToo() = runTest {
		val bob = newBob()
		assertFalse(bob.openApp().hasConversation(ALICE))

		bob.aliceWritesFirst()

		assertTrue(bob.openApp().hasConversation(ALICE))
	}

	@Test
	fun hasConversationWaitsForAMessageThatIsBeingReceived() = runTest {
		val bob = newBob()
		val first = Conversation.start(newOwnKeys(), bob.keys.asFetchedBundle()).sendText("hi Bob")
		val app = bob.openApp { SlowVault(it) }

		coroutineScope {
			launch { assertEquals("hi Bob", app.read(first)) }
			launch { assertTrue(app.hasConversation(ALICE), "it must not answer in the middle of receive") }
		}
	}
}
