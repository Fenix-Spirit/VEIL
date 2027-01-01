package com.spiritfenix.veil.ui.chats

import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

fun chatTime(timestampMillis: Long, nowMillis: Long, zone: TimeZone): String {
	val sent = Instant.fromEpochMilliseconds(timestampMillis).toLocalDateTime(zone)
	val now = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone)
	return when {
		sent.date == now.date -> "${sent.hour.twoDigits()}:${sent.minute.twoDigits()}"
		sent.year == now.year -> "${sent.day.twoDigits()}/${sent.month.number.twoDigits()}"
		else -> "${sent.day.twoDigits()}/${sent.month.number.twoDigits()}/${sent.year}"
	}
}

private fun Int.twoDigits() = toString().padStart(2, '0')