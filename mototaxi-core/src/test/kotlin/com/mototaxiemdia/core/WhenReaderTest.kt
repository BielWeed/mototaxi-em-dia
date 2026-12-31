package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class WhenReaderTest {

    private val zone = "America/Sao_Paulo"

    private fun epochAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.of(zone)).toInstant().toEpochMilli()

    // Quarta-feira 30/12/2026 14:00 (America/Sao_Paulo).
    private val now = epochAt(2026, 12, 30, 14, 0)

    @Test
    fun `le horarios claros de hoje amanha dia da semana e relativos`() {
        assertEquals(WhenReader.When(epochAt(2026, 12, 31, 7, 0), false), WhenReader.read("amanha 7 da manha", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 31, 7, 0), false), WhenReader.read("amanhã 7 da manhã", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 17, 0), false), WhenReader.read("hoje as 5 da tarde", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 17, 30), false), WhenReader.read("17:30", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 17, 0), false), WhenReader.read("as 17h", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 14, 30), false), WhenReader.read("daqui 30 minutos", now, zone))
        assertEquals(WhenReader.When(epochAt(2027, 1, 1, 8, 0), false), WhenReader.read("sexta 8h", now, zone))

        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 14, 30), false), WhenReader.read("daqui meia hora", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 15, 30), false), WhenReader.read("daqui 1 hora e meia", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 15, 30), false), WhenReader.read("daqui a 1h30", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 14, 20), false), WhenReader.read("em 20 minutos", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 31, 7, 30), false), WhenReader.read("amanha 7 e meia da manha", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 31, 14, 0), false), WhenReader.read("amanha 14h", now, zone))
        assertEquals(WhenReader.When(epochAt(2027, 1, 1, 9, 0), false), WhenReader.read("depois de amanha 9 da manha", now, zone))
        assertEquals(WhenReader.When(epochAt(2027, 1, 4, 8, 0), false), WhenReader.read("segunda as 8 da manha", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 20, 0), false), WhenReader.read("8 da noite", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 17, 30), false), WhenReader.read("as 17h30", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 31, 0, 0), false), WhenReader.read("meia noite", now, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 31, 12, 0), false), WhenReader.read("amanha meio dia", now, zone))
        assertEquals(WhenReader.When(epochAt(2027, 1, 6, 8, 0), false), WhenReader.read("quarta que vem 8h", now, zone))

        val earlyMorning = epochAt(2026, 12, 30, 6, 0)
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 7, 30), false), WhenReader.read("07:30", earlyMorning, zone))
        assertEquals(WhenReader.When(epochAt(2026, 12, 30, 7, 0), false), WhenReader.read("7 da manha", earlyMorning, zone))
    }

    @Test
    fun `hora ambigua no passado hoje ou invalida vira unclear`() {
        val unclearCases = listOf(
            "as 7", "7h", "7:30", "amanha 7", "hoje as 5", "hoje 7h", "sexta 2h", "amanha 2h",
            "13:30", "as 13h", "14:00", "hoje 10 da manha", "7 da manha", "meio dia",
            "amanha", "sexta", "hoje a tarde", "quero marcar", "pra mais tarde", "daqui a pouco",
            "das 14h as 18h", "entre 7 e 8", "7 ou 8 da manha", "25:00", "17:70", "daqui 0 minutos",
            "quarta 18h", "hoje ou amanha 17h", "amanha 9 da tarde", "amanha 15 da manha",
        )
        for (text in unclearCases) {
            assertEquals("'$text' devia ser unclear", WhenReader.When(at = null, unclear = true), WhenReader.read(text, now, zone))
        }
    }

    @Test
    fun `texto que nao fala de hora marcada devolve null`() {
        val noWhen = listOf(
            "", "   ", "rua goias 120 centro", "rua 7 de setembro 120", "banco, espera 5 min e volta",
            "centro. tem troco pra 50?", "preciso de 2 motos", "Boa noite", "Bom dia", "Boa tarde",
            "até amanhã", "até mais tarde", "que calor hoje", "quanto fica a noite?", "voces funcionam 24h?",
            "segunda rua a esquerda", "rua domingo silva 20", "90000-0014", "7", "1", "nao, deixar marcada",
            "em 50 m do hospital",
        )
        for (text in noWhen) {
            assertNull("'$text' não falou de hora", WhenReader.read(text, now, zone))
        }
    }
}
