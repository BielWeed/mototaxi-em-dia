package com.mototaxiemdia.core

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

private const val MINUTES_PER_DAY = 24 * 60
private val DEFAULT_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")

// Fuso inválido em configuração antiga não deve derrubar o robô; cai no padrão de BaseSettings.
internal fun zoneOrDefault(zoneId: String): ZoneId =
    runCatching { ZoneId.of(zoneId) }.getOrElse { DEFAULT_ZONE }

object Hours {
    fun isOpen(hours: List<DayHours>, zoneId: String, at: Long): Boolean {
        if (hours.isEmpty()) return true
        val local = Instant.ofEpochMilli(at).atZone(zoneOrDefault(zoneId)).toLocalDateTime()
        val dayOfWeek = local.dayOfWeek.value
        val prevDay = if (dayOfWeek == 1) 7 else dayOfWeek - 1
        val minute = local.hour * 60 + local.minute
        return hours.any { shift ->
            if (!shift.open || shift.dayOfWeek !in 1..7) return@any false
            if (shift.openMinute !in 0 until MINUTES_PER_DAY || shift.closeMinute !in 0..MINUTES_PER_DAY) return@any false
            if (shift.closeMinute > shift.openMinute) {
                shift.dayOfWeek == dayOfWeek && minute in shift.openMinute until shift.closeMinute
            } else {
                (shift.dayOfWeek == dayOfWeek && minute >= shift.openMinute) ||
                    (shift.dayOfWeek == prevDay && minute < shift.closeMinute)
            }
        }
    }

    fun nextOpening(hours: List<DayHours>, zoneId: String, at: Long): Long? {
        if (hours.isEmpty()) return null
        val zone = zoneOrDefault(zoneId)
        val startDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        var earliest: Long? = null
        // Inclui +7 dias para alcançar o mesmo dia da semana seguinte quando o turno de hoje já passou.
        for (dayOffset in 0L..7L) {
            val date = startDate.plusDays(dayOffset)
            val dow = date.dayOfWeek.value
            for (shift in hours) {
                if (!shift.open || shift.dayOfWeek != dow) continue
                if (shift.openMinute !in 0 until MINUTES_PER_DAY || shift.closeMinute !in 0..MINUTES_PER_DAY) continue
                val openTime = LocalTime.of(shift.openMinute / 60, shift.openMinute % 60)
                val candidate = ZonedDateTime.of(date, openTime, zone).toInstant().toEpochMilli()
                if (candidate <= at) continue
                if (earliest == null || candidate < earliest) {
                    earliest = candidate
                }
            }
        }
        return earliest
    }
}
