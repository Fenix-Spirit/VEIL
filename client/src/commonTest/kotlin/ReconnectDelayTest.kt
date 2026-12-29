import com.spiritfenix.veil.client.relay.reconnectDelay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class ReconnectDelayTest {
	@Test
	fun theFirstRetryWaitsOneSecond() {
		assertEquals(1.seconds, reconnectDelay(0))
	}

	@Test
	fun theWaitDoublesAfterEveryFailure() {
		val expected = listOf(1, 2, 4, 8, 16).map { it.seconds }
		assertEquals(expected, (0..4).map { reconnectDelay(it) })
	}

	@Test
	fun theWaitNeverPassesThirtySeconds() {
		assertEquals(30.seconds, reconnectDelay(5))
		assertEquals(30.seconds, reconnectDelay(100))
		assertEquals(30.seconds, reconnectDelay(Int.MAX_VALUE))
	}
}
