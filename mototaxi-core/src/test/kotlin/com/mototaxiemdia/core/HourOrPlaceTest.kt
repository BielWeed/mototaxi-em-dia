package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Hora com "e" perto da rua, hora no nome do lugar e a segunda corrida pedida no meio da primeira. Só dados inventados. */
class HourOrPlaceTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    /** Quarta-feira, 14:00. */
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG", zoneId = zone.id, normalPriceCents = 900)
    private val places = listOf(Place("centro", "Centro", 800), Place("hospital", "Hospital", 1000), Place("santa", "Santa Rita", 1000), Place("bar", "Bar Sete da Noite", 1000))
    private val ctx = TalkContext(settings, (1..7).map { DayHours(it, true, 0, 1440) }, places, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" })

    private fun say(vararg said: String): TalkTurn =
        said.fold(TalkTurn(TalkState(), null)) { turn, text -> RideTalk().handle(turn.state, TalkInput(text), ctx) }

    private fun goingTo(dropoff: String) = say("quero uma moto", "centro", dropoff)
    private fun TalkTurn.at() = state.draft.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(zone).let { z -> "%d %d:%02d".format(java.util.Locale.ROOT, z.dayOfMonth, z.hour, z.minute) } }
    private fun TalkTurn.open() = openWhen(state.draft)
    private val dated = arrayOf("quero uma moto amanhã às 8h", "centro", "hospital")

    private fun assertDoubt(said: String, turn: TalkTurn) {
        assertNull("$said: ${turn.at()}", turn.at())
        assertNull("$said: ${turn.reply}", turn.state.shownPriceCents)
        assertTrue("$said: ${turn.reply}", turn.open() != null || turn.state.step == TalkStep.ASK_WHEN)
    }

    @Test
    fun `hora com e antes da rua com numero e hora`() {
        listOf("18 e 30 av brasil 20, santa rita", "18 e 30 avenida brasil 20, santa rita", "dezoito e trinta av brasil 20, santa rita").forEach {
            val turn = goingTo(it)
            assertEquals("$it: ${turn.reply}", "30 18:30" to null, turn.at() to turn.open())
            assertTrue("$it: ${turn.state.draft.dropoff}", turn.state.draft.dropoff.startsWith("Av") && "18" !in turn.state.draft.dropoff && "30" !in turn.state.draft.dropoff)
        }
    }

    @Test
    fun `numero que pode ser hora ou casa fica na duvida e sem valor`() = listOf(
        "15 e 30 rua b, santa rita", "18 e 30 rua 7, santa rita", "8 e 30 av brasil 20, santa rita", "av brasil 20, santa rita, 18 e 30",
        "15 e 30 rua b, 2 pessoas", "15 e 30 rua b troco pra 50",
    ).forEach { assertDoubt(it, goingTo(it)) }

    @Test
    fun `dois numeros que nao sao hora continuam sem duvida`() = listOf(
        "rua b casa 15 e 30, santa rita", "hospital, troco pra 50", "hospital, somos 2", "rua 18 de maio 30, santa rita", "rua vinte e oito de setembro 40, santa rita",
        "rua das flores 10 e 20, santa rita", "rua b 20, sala 10 e 20, santa rita", "rua b 20, portão 10 e 20, santa rita", "rua b 20, torre 1 e 10, santa rita", "esquina da 5 e 10, santa rita",
    ).forEach {
        val turn = goingTo(it)
        assertEquals("$it: ${turn.reply}", null to null, turn.at() to turn.open())
    }

    @Test
    fun `hora no nome do lugar nao vira a hora da corrida nem corta o nome`() {
        mapOf(
            "pizzaria das seis da tarde, santa rita" to "Pizzaria das Seis da Tarde", "pizzaria das 6 da tarde, santa rita" to "Pizzaria das 6 da Tarde",
            "mercadinho dezoito horas, santa rita" to "Mercadinho Dezoito Horas", "feira das 18h, santa rita" to "Feira das 18h",
        ).forEach { (said, name) ->
            val turn = goingTo(said)
            assertDoubt(said, turn)
            // A vírgula que o endereço ganha antes do número não conta: nenhuma palavra do nome pode sumir.
            assertTrue("$said: ${turn.state.draft.dropoff}", splitWords(turn.state.draft.dropoff).joinToString(" ").startsWith(splitWords(name).joinToString(" ")))
        }
        val marked = say("quero uma moto amanhã às 8h", "centro", "pizzaria das seis da tarde, santa rita")
        assertEquals("31 8:00", marked.at())
        assertNull(marked.state.shownPriceCents)
    }

    @Test
    fun `hora dita com as depois do lugar continua sendo a hora`() {
        mapOf("pizzaria às seis da tarde" to "30 18:00", "mercado às 18h" to "30 18:00", "mercado 18h" to "30 18:00", "hospital dezoito horas" to "30 18:00", "padaria do hospital às dezoito horas" to "30 18:00").forEach { (said, at) ->
            assertEquals(said, at, goingTo("$said, santa rita").at())
        }
        listOf("farmácia 24 horas, santa rita", "Bar Sete da Noite", "bar das três marias, santa rita", "loja das duas irmãs, santa rita").forEach { assertNull(it, goingTo(it).at()) }
        assertNull(goingTo("loja das duas irmãs, santa rita").open())
        assertNull(goingTo("Bar Sete da Noite").open())
    }

    @Test
    fun `pedir outra corrida nao muda a primeira e o robo explica`() {
        listOf("quero outra às 18h", "quero outra moto às 18h", "e mais uma às 18h", "preciso de outra corrida sexta às 9h", "quero outra às 18h, do hospital pra santa rita").forEach {
            val before = say(*dated)
            val turn = say(*dated, it)
            assertEquals(it, before.state.draft, turn.state.draft)
            assertEquals(it, 1000L to TalkStep.REVIEW, turn.state.shownPriceCents to turn.state.step)
            assertTrue("$it: ${turn.reply}", "Uma corrida de cada vez" in turn.reply!! && "08:00" in turn.reply!!)
            assertEquals(it, before.state.draft, say(*dated, it, "1").effects.filterIsInstance<TalkEffect.CreateRides>().single().draft)
        }
        val now = say("quero uma moto", "centro", "hospital", "quero outra às 18h")
        assertEquals(null to null, now.at() to now.open())
        val asking = say("quero uma moto amanhã às 8h", "centro", "quero outra às 18h")
        assertEquals(TalkStep.ASK_DROPOFF to "31 8:00", asking.state.step to asking.at())
    }

    @Test
    fun `trocar a hora desta corrida continua funcionando`() {
        listOf("às 18h", "muda pra 18h", "quero às 18h").forEach { assertEquals(it, "31 18:00", say(*dated, it).at()) }
        assertEquals("depois do aviso", "31 18:00", say(*dated, "quero outra às 18h", "às 18h").at())
        // "Outra hora" fala desta corrida, e não de uma segunda.
        listOf("quero outra hora, às 18h", "outro horário, às 18h").forEach { assertTrue(it, "Uma corrida de cada vez" !in say(*dated, it).reply.orEmpty()) }
        assertNotNull("a segunda, depois de confirmar a primeira", say(*dated, "1", "quero outra às 18h").at())
    }

    @Test
    fun `dinheiro com e nao abre duvida de hora`() = listOf("ontem paguei 7 e 50", "vou pagar com 20 e 10", "deu 12 e 50?", "da outra vez foi 12 e 50").forEach {
        val turn = say(*dated, it)
        assertEquals("$it: ${turn.reply}", "31 8:00" to null, turn.at() to turn.open())
    }

    @Test
    fun `outra que fala desta mesma corrida nao para no aviso`() = listOf(
        "outra farmácia, rua b 20, às 9h", "quero outra às 18h e cancela essa", "outra pergunta, às 18h tem moto?", "outra mala vai às 18h", "outra semana às 9h", "quero outra sexta às 9h", "quero outra às 18h, fala com a atendente",
    ).forEach { assertTrue(it, "Uma corrida de cada vez" !in say(*dated, it).reply.orEmpty()) }

    @Test
    fun `mais uma moto nesta corrida nao vira outra corrida`() {
        listOf(dated, arrayOf("quero uma moto", "centro", "hospital")).forEach { order ->
            val made = say(*order, "quero mais uma moto pra amanhã às 8h, são 2 motos", "1").effects.filterIsInstance<TalkEffect.CreateRides>().single()
            assertEquals(2, made.draft.bikes)
        }
        assertNull(say(*dated, "mais uma moto às 8h").state.shownPriceCents)
        assertTrue("Uma corrida de cada vez" in say(*dated, "quero outra corrida pra 2 pessoas às 18h").reply.orEmpty())
    }

    @Test
    fun `outra sexta pode ser o dia desta corrida e fica na duvida`() {
        assertNull(say(*dated, "quero outra sexta às 9h").state.shownPriceCents)
        assertEquals("31 8:00", say(*dated, "quero outra moto sexta às 9h").at())
    }

    @Test
    fun `ok depois do aviso mostra o resumo de novo e so o numero confirma`() {
        val ok = say(*dated, "quero outra às 18h", "ok")
        assertEquals(TalkStep.REVIEW to 0, ok.state.step to ok.effects.size)
        assertEquals(1, say(*dated, "quero outra às 18h", "1").effects.filterIsInstance<TalkEffect.CreateRides>().size)
    }
}
