package com.barberflow.app.mototaxi.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class HorasTest {
    private val zoneId = "America/Sao_Paulo"
    private val zone = ZoneId.of(zoneId)

    private fun ms(iso: String): Long = LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `haQuantoTempo mostra agora abaixo de um minuto e quando desde passa de agora`() {
        val agora = ms("2026-12-30T14:15:00")
        assertEquals("agora", haQuantoTempo(agora, agora))
        assertEquals("agora", haQuantoTempo(agora - 59_000L, agora))
        assertEquals("agora", haQuantoTempo(agora + 30_000L, agora))
    }

    @Test
    fun `haQuantoTempo mostra minutos horas exatas e horas com minutos`() {
        val agora = ms("2026-12-30T14:15:00")
        assertEquals("há 1 min", haQuantoTempo(agora - 60_000L, agora))
        assertEquals("há 3 min", haQuantoTempo(agora - 3 * 60_000L, agora))
        assertEquals("há 59 min", haQuantoTempo(agora - 59 * 60_000L, agora))
        assertEquals("há 1 h", haQuantoTempo(agora - 60 * 60_000L, agora))
        assertEquals("há 1 h 10 min", haQuantoTempo(agora - 70 * 60_000L, agora))
        assertEquals("há 2 h 5 min", haQuantoTempo(agora - 125 * 60_000L, agora))
    }

    @Test
    fun `hora formata no fuso da base sem depender do fuso do aparelho`() {
        val anterior = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("14:12", hora(ms("2026-12-30T14:12:00"), zoneId))
            assertEquals("07:05", hora(ms("2026-12-30T07:05:00"), zoneId))
            assertEquals("13:12", hora(ms("2026-12-30T14:12:00"), "America/Manaus"))
        } finally {
            TimeZone.setDefault(anterior)
        }
    }

    @Test
    fun `dinheiro omite centavos quando redondo e mostra quando quebrado`() {
        assertEquals("R$ 0", dinheiro(0L))
        assertEquals("R$ 10", dinheiro(1_000L))
        assertEquals("R$ 10,50", dinheiro(1_050L))
        assertEquals("R$ 0,05", dinheiro(5L))
        assertEquals("R$ 1.250", dinheiro(125_000L))
        assertEquals("R$ 1.250,90", dinheiro(125_090L))
    }

    @Test
    fun `telefoneBonito formata celular e fixo brasileiros com e sem ddi`() {
        assertEquals("(34) 90000-0014", telefoneBonito("34900000014"))
        assertEquals("(34) 90000-0014", telefoneBonito("+55 34 90000-0014"))
        assertEquals("(34) 3210-0014", telefoneBonito("3432100014"))
        assertEquals("(34) 3210-0014", telefoneBonito("553432100014"))
        assertEquals("90000-0014", telefoneBonito("900000014"))
        assertEquals("3210-0014", telefoneBonito("32100014"))
    }

    @Test
    fun `telefoneBonito preserva texto vazio ou formato fora do padrao`() {
        assertEquals("", telefoneBonito("   "))
        assertEquals("+15550000001", telefoneBonito("+15550000001"))
    }

    @Test
    fun `lerCentavos aceita formatos brasileiros e recusa entradas invalidas`() {
        assertEquals(1_000L, lerCentavos("10"))
        assertEquals(1_050L, lerCentavos("10,5"))
        assertEquals(1_050L, lerCentavos("10,50"))
        assertEquals(1_050L, lerCentavos("R$ 10,50"))
        assertEquals(1_050L, lerCentavos("10.50"))
        assertEquals(100_000L, lerCentavos("1.000"))
        assertNull(lerCentavos(""))
        assertNull(lerCentavos("abc"))
        assertNull(lerCentavos("-10"))
        assertNull(lerCentavos("10,555"))
    }

    @Test
    fun `parseHorarioNoDia monta horario de hoje e de amanha no fuso da base`() {
        val agora = ms("2026-12-30T14:00:00")
        assertEquals(ms("2026-12-30T17:30:00"), parseHorarioNoDia("17:30", amanha = false, agora = agora, zoneId = zoneId))
        assertEquals(ms("2026-12-31T07:00:00"), parseHorarioNoDia("7h", amanha = true, agora = agora, zoneId = zoneId))
        assertEquals(ms("2026-12-30T23:00:00"), parseHorarioNoDia("23", amanha = false, agora = agora, zoneId = zoneId))
        assertNull(parseHorarioNoDia("25:00", amanha = false, agora = agora, zoneId = zoneId))
        assertNull(parseHorarioNoDia("abc", amanha = false, agora = agora, zoneId = zoneId))
    }

    @Test
    fun `parseDiaEHora aceita as formas do teclado, vira o ano e recusa dia que ja passou`() {
        val agora = ms("2026-12-30T14:00:00")
        listOf("05/01", "5/1", "0501", "5-1", " 05.01 ").forEach { assertEquals(it, ms("2027-01-05T17:30:00"), parseDiaEHora(it, "1730", agora, zoneId)) }
        assertEquals(ms("2026-12-30T17:30:00"), parseDiaEHora("30/12", "17:30", agora, zoneId))
        listOf("29/12", "31/02", "5", "", "amanhã", "51").forEach { assertNull(it, parseDiaEHora(it, "17:30", agora, zoneId)) }
        assertNull(parseDiaEHora("05/01", "", agora, zoneId))
        assertEquals("sábado, 02/01 às 20:00", diaDaSemanaEHora(ms("2027-01-02T20:00:00"), zoneId))
    }

    @Test
    fun `horaMarcadaTexto distingue hoje amanha e outro dia`() {
        val agora = ms("2026-12-30T14:00:00")
        assertEquals("Hoje às 17:30", horaMarcadaTexto(ms("2026-12-30T17:30:00"), agora, zoneId))
        assertEquals("Amanhã às 07:00", horaMarcadaTexto(ms("2026-12-31T07:00:00"), agora, zoneId))
        assertEquals("02/01 às 08:15", horaMarcadaTexto(ms("2027-01-02T08:15:00"), agora, zoneId))
    }
}
