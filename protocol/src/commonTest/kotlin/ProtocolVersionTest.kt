import com.spiritfenix.veil.protocol.PROTOCOL_VERSION
import kotlin.test.*

class ProtocolVersionTest {
	@Test
	fun versionIsPositive() = assertTrue(PROTOCOL_VERSION >= 1)
}
