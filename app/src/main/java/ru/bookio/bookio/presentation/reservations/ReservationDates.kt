package ru.bookio.bookio.presentation.reservations

import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Instant

/** Сервер задаёт сроки; экран только показывает их в часовом поясе устройства. */
internal fun reservationDate(value: Instant): String = runCatching {
    val formatter = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.forLanguageTag("ru"))
    java.time.Instant.parse(value.toString()).atZone(ZoneId.systemDefault()).format(formatter)
}.getOrElse { value.toString() }
