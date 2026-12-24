import com.spiritfenix.veil.protocol.ClientFrame
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.ServerFrame
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketExtension
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.Channel
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** A WebSocket without a network: two channels, and the test plays the server on the other end of them. */
internal open class FakeWebSocketSession(
	override val incoming: Channel<Frame> = Channel(Channel.UNLIMITED),
	override val outgoing: Channel<Frame> = Channel(Channel.UNLIMITED),
) : WebSocketSession {
	override val coroutineContext: CoroutineContext = EmptyCoroutineContext
	override var masking: Boolean = false
	override var maxFrameSize: Long = Long.MAX_VALUE
	override val extensions: List<WebSocketExtension<*>> = emptyList()

	override suspend fun flush() {}

	@Deprecated("Use cancel() instead.", level = DeprecationLevel.ERROR)
	override fun terminate() {}

	/** The next frame that the client sent, exactly as it was written. */
	suspend fun nextSentText(): String = (outgoing.receive() as Frame.Text).readText()

	suspend fun nextSent(): ClientFrame = ProtocolJson.decodeFromString(ClientFrame.serializer(), nextSentText())

	suspend fun serverSends(frame: ServerFrame) =
		serverSendsText(ProtocolJson.encodeToString(ServerFrame.serializer(), frame))

	suspend fun serverSendsText(text: String) = incoming.send(Frame.Text(text))
}
