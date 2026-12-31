package com.mototaxiemdia.core

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PricesTest {
    private val saoPaulo = ZoneId.of("America/Sao_Paulo")
    private val manaus = ZoneId.of("America/Manaus")

    private val centro = Place(id = "p-centro", name = "Centro", priceCents = 800L)
    private val santaRita = Place(id = "p-santa-rita", name = "Santa Rita", priceCents = 1000L)
    private val boaVista = Place(id = "p-boa-vista", name = "Boa Vista", priceCents = 1200L)

    private fun at(hour: Int, minute: Int, zone: ZoneId = saoPaulo, day: Int = 30): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `preco mais caro e preco do destino`() {
        val noon = at(12, 0)
        val highest = BaseSettings(priceRule = PriceRule.HIGHEST, nightExtraCents = 300L)
        assertEquals(1200L, Prices.quote(centro, boaVista, noon, highest))
        assertEquals(1200L, Prices.quote(boaVista, centro, noon, highest))
        assertEquals(800L, Prices.quote(centro, centro, noon, highest))

        val destination = BaseSettings(priceRule = PriceRule.DESTINATION, nightExtraCents = 300L)
        assertEquals(1200L, Prices.quote(centro, boaVista, noon, destination))
        assertEquals(800L, Prices.quote(boaVista, centro, noon, destination))
    }

    @Test
    fun `sem algum lugar ou com lugar arquivado devolve nulo`() {
        val noon = at(12, 0)
        val archived = Place(id = "p-old", name = "Antigo", priceCents = 900L, archived = true)
        val highest = BaseSettings(priceRule = PriceRule.HIGHEST)
        val destination = BaseSettings(priceRule = PriceRule.DESTINATION)

        assertNull(Prices.quote(null, santaRita, noon, highest))
        assertNull(Prices.quote(centro, null, noon, highest))
        assertNull(Prices.quote(null, null, noon, highest))
        assertNull(Prices.quote(null, santaRita, noon, destination))
        assertNull(Prices.quote(centro, null, noon, destination))
        assertNull(Prices.quote(archived, santaRita, noon, highest))
        assertNull(Prices.quote(centro, archived, noon, destination))
    }

    @Test
    fun `noite cruzando meia noite 22h sim 5h59 sim 6h00 nao`() {
        val settings = BaseSettings(
            priceRule = PriceRule.HIGHEST,
            nightExtraCents = 300L,
            nightStartMinute = 22 * 60,
            nightEndMinute = 6 * 60,
        )

        assertFalse(Prices.isNight(at(21, 59), settings))
        assertEquals(1000L, Prices.quote(centro, santaRita, at(21, 59), settings))

        assertTrue(Prices.isNight(at(22, 0), settings))
        assertEquals(1300L, Prices.quote(centro, santaRita, at(22, 0), settings))

        assertTrue(Prices.isNight(at(0, 0, day = 31), settings))
        assertEquals(1300L, Prices.quote(centro, santaRita, at(0, 0, day = 31), settings))

        assertTrue(Prices.isNight(at(5, 59, day = 31), settings))
        assertEquals(1300L, Prices.quote(centro, santaRita, at(5, 59, day = 31), settings))

        assertFalse(Prices.isNight(at(6, 0, day = 31), settings))
        assertEquals(1000L, Prices.quote(centro, santaRita, at(6, 0, day = 31), settings))
    }

    @Test
    fun `noite com inicio igual ao fim nunca aplica`() {
        val settings = BaseSettings(
            nightExtraCents = 300L,
            nightStartMinute = 22 * 60,
            nightEndMinute = 22 * 60,
        )

        for (hour in listOf(0, 6, 12, 21, 22, 23)) {
            val instant = at(hour, 0)
            assertFalse("Não deveria ser noite às ${hour}h", Prices.isNight(instant, settings))
            assertEquals(1000L, Prices.quote(centro, santaRita, instant, settings))
        }
    }

    @Test
    fun `noite no mesmo dia e respeito ao fuso configurado`() {
        val sameDay = BaseSettings(
            nightExtraCents = 250L,
            nightStartMinute = 18 * 60,
            nightEndMinute = 23 * 60,
        )
        assertFalse(Prices.isNight(at(17, 59), sameDay))
        assertTrue(Prices.isNight(at(18, 0), sameDay))
        assertTrue(Prices.isNight(at(22, 59), sameDay))
        assertFalse(Prices.isNight(at(23, 0), sameDay))
        assertEquals(1250L, Prices.quote(centro, santaRita, at(20, 0), sameDay))

        // 22:30 em São Paulo (UTC-3) é 21:30 em Manaus (UTC-4).
        val moment = at(22, 30, zone = saoPaulo)
        val spSettings = BaseSettings(zoneId = saoPaulo.id, nightExtraCents = 300L)
        val manausSettings = BaseSettings(zoneId = manaus.id, nightExtraCents = 300L)
        assertTrue(Prices.isNight(moment, spSettings))
        assertFalse(Prices.isNight(moment, manausSettings))
        assertEquals(1300L, Prices.quote(centro, santaRita, moment, spSettings))
        assertEquals(1000L, Prices.quote(centro, santaRita, moment, manausSettings))
    }
}
