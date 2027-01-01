import com.spiritfenix.veil.ui.chats.chatTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlin.test.*
import kotlin.time.Instant

class ChatTimeTest {
	private fun millis(iso: String) = Instant.parse(iso).toEpochMilliseconds()

	private val now = millis("2027-03-15T11:30:00Z")

	private fun shown(iso: String, zone: TimeZone = TimeZone.UTC) = chatTime(millis(iso), now, zone)

	@Test
	fun todayShowsTheTime() {
		assertEquals("09:05", shown("2027-03-15T09:05:00Z"))
	}

	@Test
	fun anEarlierDayThisYearShowsDayAndMonth() {
		assertEquals("02/01", shown("2027-01-02T23:59:00Z"))
	}

	@Test
	fun anotherYearShowsTheYearToo() {
		assertEquals("31/12/2026", shown("2026-12-31T23:59:00Z"))
	}

	// 23:30 UTC on the 14th is already the 15th one hour to the east
	@Test
	fun theTimeZoneDecidesWhatTodayIs() {
		assertEquals("00:30", shown("2027-03-14T23:30:00Z", UtcOffset(hours = 1).asTimeZone()))
	}
}
