package com.thrym.app.data.local.entity

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Zentraler Konverter für Epoch-Millis ↔ LocalDateTime.
 *
 * T-02: Eliminiert doppelten Converter-Code in Entities.
 * T-03: Nutzt System-Zeitzone statt hartcodiert UTC.
 */
object EpochConverter {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun toLocalDateTime(epochMillis: Long): LocalDateTime =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDateTime()

    fun toLong(dt: LocalDateTime): Long =
        dt.atZone(zone).toInstant().toEpochMilli()

    /**
     * For a time that has just passed. A local time in the hour that happens twice in autumn means
     * the second pass, unless that is still ahead at [notAfter]; [toLong] alone takes the first.
     */
    fun toLong(dt: LocalDateTime, notAfter: Long): Long {
        val laterPass = dt.atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        return if (laterPass <= notAfter) laterPass else toLong(dt)
    }
}
