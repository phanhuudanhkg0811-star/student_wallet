package com.example.student_wallet.feature.scanner.common.form

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Date conversions between transaction timestamps and the Material date picker. */
object DraftDates {

    private val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    fun format(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        formatter.format(localDate(epochMillis, zone))

    /** The picker works with midnight UTC of the calendar day. */
    fun toPickerMillis(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        localDate(epochMillis, zone).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    /** Moves [epochMillis] to the picked day while keeping its time of day. */
    fun withPickedDate(
        epochMillis: Long,
        pickerMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val pickedDate = localDate(pickerMillis, ZoneOffset.UTC)
        val time = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalTime()
        return pickedDate.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    private fun localDate(epochMillis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
}
