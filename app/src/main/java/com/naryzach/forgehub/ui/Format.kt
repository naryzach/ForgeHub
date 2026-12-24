package com.naryzach.forgehub.ui

import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

/** The time of a date as the server writes it. Forgejo sends the year 1 or 1970 for "never". */
fun epochSeconds(date: String?): Long = try {
    if (date.isNullOrBlank()) 0 else OffsetDateTime.parse(date.trim()).toEpochSecond().coerceAtLeast(0)
} catch (_: DateTimeParseException) {
    0
}

/** The day at the place where the phone is, or nothing if there is none. It stays on one line. */
fun formatDate(date: String?): String {
    if (epochSeconds(date) == 0L) return ""
    return OffsetDateTime.parse(date!!.trim()).atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)).replace(' ', '\u00A0')
}

fun count(n: Int, one: String, many: String = one + "s"): String = "$n ${if (n == 1) one else many}"
