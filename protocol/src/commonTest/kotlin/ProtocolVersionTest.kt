import com.spiritfenix.veil.protocol.PROTOCOL_VERSION
import kotlin.test.Test
import kotlin.test.assertTrue

class ProtocolVersionTest {
	@Test
	fun versionIsPositive() = assertTrue(PROTOCOL_VERSION >= 1)
}
