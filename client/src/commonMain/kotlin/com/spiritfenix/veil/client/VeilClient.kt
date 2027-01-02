package com.spiritfenix.veil.client

import com.spiritfenix.veil.client.auth.Account
import com.spiritfenix.veil.client.auth.AccountStore
import com.spiritfenix.veil.client.auth.SessionKeeper
import com.spiritfenix.veil.client.auth.SessionStore
import com.spiritfenix.veil.client.chat.*
import com.spiritfenix.veil.client.conversation.*
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.net.*
import com.spiritfenix.veil.client.relay.RelayClient
import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.client.relay.reconnectDelay
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.HandshakeFailed
import com.spiritfenix.veil.protocol.SendMessage
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.storage.vault.KeyVault
import io.ktor.client.engine.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.uuid.Uuid

sealed interface Registration {
	data class Created(val handle: String) : Registration
	data object UsernameTaken : Registration
	data object AccountAlreadyOnThisDevice : Registration
}
sealed interface Login {
	data class LoggedIn(val handle: String) : Login
	data object WrongCredentials : Login
	data object NoKeysOnThisDevice : Login
	data object OtherAccountOnThisDevice : Login
}
sealed interface SendResult {
	data object Sent: SendResult
	data object UnknownContact: SendResult
	data object TextTooLong: SendResult
	data object AlreadySending: SendResult
	data object UntrustedKeys: SendResult
	data object NeedsNewerApp: SendResult
}

class VeilClient(serverUrl: String, engine: HttpClientEngine, vault: KeyVault) {
	private val keyStore = KeyStore(vault)
	private val accountStore = AccountStore(vault)
	private val api = ServerApi(serverAddress(serverUrl), engine)
	private val suite = checkNotNull(CipherSuites.byId(1))
	private val messenger = Messenger(keyStore, ConversationStore(vault))
	private val relay = MutableStateFlow<RelayClient?>(null)
	private val history = HistoryStore(vault)
	private val sending = MutableStateFlow<Set<String>>(emptySet())
	private val sessions = SessionKeeper(api, SessionStore(vault))

	private suspend fun checkLoggedIn() {
		check(sessions.isLoggedIn()) {"Register or log in first"}
	}

	private suspend fun sendWhenConnected(contact: String, id: String): SendResult {
		var lost: RelayClient? = null
		while (true) {
			val client = relay.first { it != null && it !== lost }
			val message = checkNotNull(history.find(contact, id))
			try {
				return transmit(contact, message, client!!)
			} catch (e: ConnectionLost) {
				lost = client
			}
		}
	}

	private suspend fun topUpPrekeys() {
		try {
			val count = sessions.withToken { api.prekeyCount(it) }
			if (count >= 20) return
			val keys = keyStore.addOneTimePrekeys(100 - count)
			sessions.withToken { api.uploadPrekeys(it, keys) }
		} catch (e: RequestFailed) {
			//next connection tries again
		}
	}

	internal suspend fun serve(connection: RelayConnection, onMessage: suspend (ReceivedMessage) -> Unit) {
		var client: RelayClient? = null
		try {
			client = RelayClient(connection, messenger, history) { delivery, incoming ->
				incoming.toReceived(delivery)?.let { onMessage(it) }
			}
			relay.value = client
			coroutineScope {
				launch { topUpPrekeys() }
				client.run()
			}
		} finally {
			client?.let { relay.compareAndSet(it, null) }
			connection.close()
		}
	}

	suspend fun register(username: String, password: String, termsVersion: Int, ageConfirmed: Boolean): Registration {
		if (accountStore.load() != null) {
			return Registration.AccountAlreadyOnThisDevice
		}
		val keys = keyStore.loadOrCreateOwnKeys(suite)
		val registerRequest = RegisterRequest(username, password, keys.toKeyBundle(), termsVersion, ageConfirmed)
		val result = api.register(registerRequest)
		return when (result) {
			is RegisterResult.Registered -> {
				accountStore.save(Account(result.session.handle, result.session.deviceId))
				sessions.start(result.session)
				Registration.Created(result.session.handle)
			}
			is RegisterResult.UsernameTaken -> Registration.UsernameTaken
		}
	}

	suspend fun connect(onMessage: suspend (ReceivedMessage) -> Unit) {
		checkLoggedIn()
		var failures = 0
		while (true) {
			try {
				val connection = sessions.withToken{ api.openRelay(it) }
				failures = 0
				serve(connection, onMessage)
			} catch (e: RequestFailed) {
				//if it fails tries again below
			}
			if (!sessions.isLoggedIn()) return
			delay(reconnectDelay(failures))
			failures++
		}
	}

	suspend fun login(username: String, password: String): Login {
		val keys = keyStore.loadOwnKeys() ?: return Login.NoKeysOnThisDevice
		val account = accountStore.load()
		if (account != null && account.handle.substringBeforeLast('@') != username.lowercase()) return Login.OtherAccountOnThisDevice
		val login = api.login(LoginRequest(username, password, account?.deviceId))
		return when (login) {
			is LoginResult.LoggedIn -> {
				if (account == null) {
					val keyBundle = api.fetchKeyBundle(login.session.accessToken, login.session.handle)
					if (keyBundle?.identitySigningKey != keys.signing.publicKey.toBase64()) return Login.NoKeysOnThisDevice
					accountStore.save(Account(login.session.handle, login.session.deviceId))
				}
				sessions.start(login.session)
				Login.LoggedIn(login.session.handle)
			}
			is LoginResult.WrongCredentials -> Login.WrongCredentials
		}
	}

	internal suspend fun prepare(handle: String, text: String, id: String): SendMessage? {
		checkLoggedIn()
		val contact = handle.lowercase()
		if (!messenger.hasConversation(contact)) {
			val bundle = sessions.withToken { api.fetchKeyBundle(it, contact) } ?: return null
			if (bundle.handle != contact) throw RequestFailed()
			messenger.start(contact, bundle)
		}
		val payload = messenger.send(contact,text.encodeToByteArray())
		return SendMessage(id,contact, payload)
	}

	suspend fun send(handle: String, text: String): SendResult {
		checkLoggedIn()
		if (text.encodeToByteArray().size > MAX_PLAINTEXT_BYTES) return SendResult.TextTooLong
		val contact = handle.lowercase()
		val id = Uuid.random().toString()
		val stored = StoredMessage(id, true, Clock.System.now().toEpochMilliseconds(), text, false)
		return onlyOnce(id) {
			history.append(contact, stored)
			sendWhenConnected(contact, id)
		}
	}

	internal suspend fun transmit(contact: String, message: StoredMessage, client: RelayClient): SendResult {
		val frame = if (message.payload != null) {
			SendMessage(message.id, contact, message.payload)
		} else {
			val prepared = try {
				prepare(contact, checkNotNull(message.text), message.id)
					?: run {
						history.remove(contact, message.id)
						return SendResult.UnknownContact
					}
			} catch (e: HandshakeFailed) {
				return SendResult.UntrustedKeys
			} catch (e: UnsupportedMessage) {
				return SendResult.NeedsNewerApp
			}
			history.update(contact, message.id) { it.copy(payload = prepared.payload) }
			prepared
		}
		client.send(frame)
		history.update(contact, message.id) { it.copy(sent = true, payload = null) }
		return SendResult.Sent
	}

	suspend fun sendAgain(handle: String, id: String): SendResult {
		checkLoggedIn()
		val contact = handle.lowercase()
		return onlyOnce(id) {
			val stored = history.find(contact, id) ?: error("No such message")
			if (stored.sent) return@onlyOnce SendResult.Sent
			sendWhenConnected(contact, id)
		}
	}

	private suspend fun onlyOnce(id: String, attempt: suspend () -> SendResult): SendResult {
		val before = sending.getAndUpdate { it + id }
		if (id in before) return SendResult.AlreadySending
		try {
			return attempt()
		} finally {
			sending.getAndUpdate { it - id }
		}
	}

	suspend fun messages(handle: String, limit: Int): List<ChatMessage> {
		val sending = sending.value
		val latest = history.latest(handle.lowercase(), limit)
		return latest.map { it.toChatMessage(sending) }
	}

	suspend fun chats(): List<Chat> {
		val sending = sending.value
		val unread = history.unreadCounts()
		return history.lastMessages().map { [contact, lastMessage] ->
			Chat(contact, lastMessage.toChatMessage(sending), unread[contact] ?: 0)
		}.sortedByDescending { it.lastMessage.timestampMillis }
	}

	fun watchChats(): Flow<List<Chat>> {
		return combine(history.changes, sending) { _, _ ->
			chats()
		}.distinctUntilChanged()
	}

	fun watchLogin(): Flow<String?> {
		return sessions.changes.map {
			if (sessions.isLoggedIn()) {
				accountStore.load()?.handle
			}
			else null
		}.distinctUntilChanged()
	}

	fun watchConnection(): Flow<Boolean> {
		return relay.map { it != null }.distinctUntilChanged()
	}

	fun watchMessages(handle: String, limit: Int): Flow<List<ChatMessage>> {
		return combine(history.changes, sending) { _, _ ->
			messages(handle, limit)
		}.distinctUntilChanged()
	}

	suspend fun markAsRead(handle: String) {
		history.markAsRead(handle.lowercase())
	}

	suspend fun hasAccount(): Boolean {
		return accountStore.load() != null
	}

	suspend fun logout() {
		try {
			sessions.withToken { api.logout(it) }
		} catch (e: RequestFailed) {
			// offline, or already over: still forget it on this device
		}
		sessions.end()
	}
}