package com.mototaxiemdia.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HoursTest {
    private val spId = "America/Sao_Paulo"
    private val manausId = "America/Manaus"
    private val sp = ZoneId.of(spId)
    private val manaus = ZoneId.of(manausId)

    // Dezembro de 2026: 18 = sexta (5), 19 = sábado (6), 20 = domingo (7), 21 = segunda (1), 22 = terça (2), 23 = quarta (3), 25 = sexta (5).
    private val friday = LocalDate.of(2026, 12, 18)
    private val saturday = LocalDate.of(2026, 12, 19)
    private val sunday = LocalDate.of(2026, 12, 20)
    private val monday = LocalDate.of(2026, 12, 21)
    private val tuesday = LocalDate.of(2026, 12, 22)
    private val wednesday = LocalDate.of(2026, 12, 23)
    private val nextFriday = LocalDate.of(2026, 12, 25)

    private fun at(date: LocalDate, hour: Int, minute: Int, zone: ZoneId = sp): Long =
        ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toInstant().toEpochMilli()

    @Test
    fun `lista vazia esta sempre aberta e proxima abertura e nula`() {
        val instant = at(monday, 3, 15)
        assertTrue(Hours.isOpen(emptyList(), spId, instant))
        assertNull(Hours.nextOpening(emptyList(), spId, instant))
    }

    @Test
    fun `horario normal dentro e fora da faixa`() {
        val hours = (1..7).map { DayHours(dayOfWeek = it, open = true, openMinute = 6 * 60, closeMinute = 23 * 60) }

        assertFalse(Hours.isOpen(hours, spId, at(monday, 5, 59)))
        assertTrue(Hours.isOpen(hours, spId, at(monday, 6, 0)))
        assertTrue(Hours.isOpen(hours, spId, at(monday, 22, 59)))
        assertFalse(Hours.isOpen(hours, spId, at(monday, 23, 0)))

        assertEquals(at(monday, 6, 0), Hours.nextOpening(hours, spId, at(monday, 2, 0)))
        assertEquals(at(tuesday, 6, 0), Hours.nextOpening(hours, spId, at(monday, 23, 0)))
    }

    @Test
    fun `horario que fecha depois da meia noite`() {
        val hours = listOf(
            DayHours(dayOfWeek = 5, open = true, openMinute = 18 * 60, closeMinute = 2 * 60),
            DayHours(dayOfWeek = 7, open = true, openMinute = 18 * 60, closeMinute = 2 * 60),
        )

        // Sexta -> sábado
        assertFalse(Hours.isOpen(hours, spId, at(friday, 17, 59)))
        assertTrue(Hours.isOpen(hours, spId, at(friday, 18, 0)))
        assertTrue(Hours.isOpen(hours, spId, at(friday, 23, 59)))
        assertTrue(Hours.isOpen(hours, spId, at(saturday, 0, 0)))
        assertTrue(Hours.isOpen(hours, spId, at(saturday, 1, 59)))
        assertFalse(Hours.isOpen(hours, spId, at(saturday, 2, 0)))

        // Domingo (ISO 7) -> segunda (ISO 1)
        assertTrue(Hours.isOpen(hours, spId, at(monday, 1, 59)))
        assertFalse(Hours.isOpen(hours, spId, at(monday, 2, 0)))
        assertEquals(at(nextFriday, 18, 0), Hours.nextOpening(hours, spId, at(monday, 2, 0)))
    }

    @Test
    fun `proxima abertura pulando dia fechado`() {
        val hours = listOf(
            DayHours(dayOfWeek = 1, open = true, openMinute = 6 * 60, closeMinute = 23 * 60),
            DayHours(dayOfWeek = 2, open = false, openMinute = 6 * 60, closeMinute = 23 * 60),
            DayHours(dayOfWeek = 3, open = true, openMinute = 6 * 60, closeMinute = 23 * 60),
        )

        assertFalse(Hours.isOpen(hours, spId, at(tuesday, 10, 0)))
        assertEquals(at(wednesday, 6, 0), Hours.nextOpening(hours, spId, at(monday, 23, 30)))
        assertEquals(at(wednesday, 6, 0), Hours.nextOpening(hours, spId, at(tuesday, 10, 0)))

        // Só abre sexta: sexta tarde da noite pula para a próxima sexta.
        val fridayOnly = listOf(DayHours(dayOfWeek = 5, open = true, openMinute = 15 * 60, closeMinute = 23 * 60))
        assertEquals(at(nextFriday, 15, 0), Hours.nextOpening(fridayOnly, spId, at(friday, 23, 30)))
    }

    @Test
    fun `todos os dias fechados nunca abre`() {
        val allClosed = (1..7).map { DayHours(dayOfWeek = it, open = false, openMinute = 6 * 60, closeMinute = 22 * 60) }
        assertFalse(Hours.isOpen(allClosed, spId, at(monday, 12, 0)))
        assertNull(Hours.nextOpening(allClosed, spId, at(monday, 12, 0)))
    }

    @Test
    fun `dia 24 horas e turno com abertura igual ao fechamento`() {
        val fullMonday = listOf(DayHours(dayOfWeek = 1, open = true, openMinute = 0, closeMinute = 1440))
        assertTrue(Hours.isOpen(fullMonday, spId, at(monday, 0, 0)))
        assertTrue(Hours.isOpen(fullMonday, spId, at(monday, 12, 0)))
        assertTrue(Hours.isOpen(fullMonday, spId, at(monday, 23, 59)))
        assertFalse(Hours.isOpen(fullMonday, spId, at(tuesday, 0, 0)))
        assertEquals(at(monday, 0, 0), Hours.nextOpening(fullMonday, spId, at(sunday, 22, 0)))

        // Abertura == fechamento (06:00 a 06:00) cobre até 05:59 do dia seguinte.
        val roundTheClock = listOf(DayHours(dayOfWeek = 1, open = true, openMinute = 6 * 60, closeMinute = 6 * 60))
        assertFalse(Hours.isOpen(roundTheClock, spId, at(monday, 5, 59)))
        assertTrue(Hours.isOpen(roundTheClock, spId, at(monday, 6, 0)))
        assertTrue(Hours.isOpen(roundTheClock, spId, at(tuesday, 5, 59)))
        assertFalse(Hours.isOpen(roundTheClock, spId, at(tuesday, 6, 0)))
    }

    @Test
    fun `respeita o fuso horario recebido e ordem arbitraria dos turnos`() {
        val hours = listOf(
            DayHours(dayOfWeek = 1, open = true, openMinute = 14 * 60, closeMinute = 22 * 60),
            DayHours(dayOfWeek = 1, open = true, openMinute = 6 * 60, closeMinute = 12 * 60),
        )
        // 06:30 em São Paulo (UTC-3) = 05:30 em Manaus (UTC-4).
        val moment = at(monday, 6, 30, zone = sp)
        assertTrue(Hours.isOpen(hours, spId, moment))
        assertFalse(Hours.isOpen(hours, manausId, moment))
        assertEquals(at(monday, 6, 0, zone = manaus), Hours.nextOpening(hours, manausId, moment))
        // No intervalo do almoço (13:00 SP), a próxima abertura é o turno da tarde (14:00 SP).
        assertEquals(at(monday, 14, 0, zone = sp), Hours.nextOpening(hours, spId, at(monday, 13, 0, zone = sp)))
    }
}
