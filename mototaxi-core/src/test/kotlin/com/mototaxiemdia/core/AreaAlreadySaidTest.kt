package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** O bairro que o passageiro já disse não se pergunta de novo nem se perde, mesmo fora da lista de preços. */
class AreaAlreadySaidTest {
    private val talk = RideTalk()
    private val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG")
    private val hours = (1..7).map { DayHours(it, open = true, openMinute = 6 * 60, closeMinute = 23 * 60) }
    private val places = listOf(
        Place("centro", "Centro", 800),
        Place("santa-rita", "Santa Rita", 1000),
        Place("hospital", "Hospital", 1000),
    )
    private val now = ZonedDateTime.of(2026, 12, 31, 14, 0, 0, 0, ZoneId.of(settings.zoneId)).toInstant().toEpochMilli()

    private fun ctx(list: List<Place> = places) = TalkContext(
        settings, hours, list, Passenger("p-ana", "Ana"), emptyList(), freeDrivers = 2, now = now, newKey = { "chave" },
    )

    private fun say(state: TalkState, text: String, list: List<Place> = places) = talk.handle(state, TalkInput(text), ctx(list))

    private val askPickup = TalkState(TalkStep.ASK_PICKUP)
    private val askDropoff = TalkState(TalkStep.ASK_DROPOFF, RideDraft(pickup = "Rua Goiás, 120, Centro", pickupPlaceId = "centro"))

    @Test
    fun `conversa do teste no celular nao pergunta o bairro de novo`() {
        val t1 = say(askPickup, "Rua das Acácias número 1207, bairro vila nova")
        assertEquals(TalkStep.ASK_DROPOFF, t1.state.step)
        assertFalse(t1.reply!!.contains("Qual é o bairro"))

        val t2 = say(t1.state, "Centro")
        assertEquals(TalkStep.REVIEW, t2.state.step)
        assertTrue(t2.reply!!, t2.reply!!.contains("Buscar em: Rua das Acácias, número 1207, Bairro Vila Nova"))
        assertTrue(t2.reply!!, t2.reply!!.contains("a atendente vai combinar com você"))
    }

    private val withArea = listOf(
        "rua das acacias 1207 bairro vila nova",
        "rua das acacias, 1207, vila nova",
        "rua das acacias 1207, vila nova",
        "rua das acacias 1207 - bairro esperança",
        "rua das acacias 1207 vila nova",
        "rua das acacias 1207 jardim america",
        "rua das acacias, 1207, apto 3, vila nova",
        "rua das acacias, b. esperança",
        "padaria do ze, bairro vila nova",
        "rua das acacias 1207, vila nova, perto da igreja",
        "rua das acacias 1207, vila nova, monte carmelo",
        "rua das acacias 1207, o bairro é esperança",
    )

    private val withoutArea = listOf(
        "rua das acacias 1207",
        "rua das acacias, 1207, casa 2",
        "rua das acacias, 1207, fundos",
        "rua das acacias, 1207, portão verde",
        "rua das acacias, 1207, apto 3 bloco b",
        "rua das acacias, 1207, perto do hospital",
        "rua das acacias, 1207, monte carmelo",
        "rua das acacias, 1207, monte carmelo mg",
        "rua das acacias, 1207, por favor",
        "rua das acacias 1207 por favor",
        "rua das acacias, esquina com a rua bahia",
        "rua das acacias 1207, não sei o bairro",
        "rua das acacias 1207, bairro não sei",
        "rua vila nova 1207",
        "padaria do ze",
        "r. das acacias",
    )

    @Test
    fun `bairro dito fora da lista vale na busca e no destino`() {
        for (text in withArea) {
            assertEquals("busca '$text'", TalkStep.ASK_DROPOFF, say(askPickup, text).state.step)
            assertEquals("destino '$text'", TalkStep.REVIEW, say(askDropoff, text).state.step)
        }
    }

    @Test
    fun `sem bairro continua perguntando`() {
        for (text in withoutArea) {
            assertEquals("busca '$text'", TalkStep.ASK_PICKUP_AREA, say(askPickup, text).state.step)
            assertEquals("destino '$text'", TalkStep.ASK_DROPOFF_AREA, say(askDropoff, text).state.step)
        }
    }

    @Test
    fun `bairro da lista continua dando o preco`() {
        val t = say(askPickup, "rua das acacias 1207, bairro santa rita")
        assertEquals("santa-rita", t.state.draft.pickupPlaceId)
        assertEquals(TalkStep.ASK_DROPOFF, t.state.step)
    }

    @Test
    fun `bairro que serve para dois lugares da lista ainda pergunta qual`() {
        val two = listOf(Place("n1", "Vila Nova Um", 800), Place("n2", "Vila Nova Dois", 900))
        assertEquals(TalkStep.ASK_PICKUP_AREA, say(askPickup, "rua das acacias 1207, bairro vila nova", two).state.step)
    }

    @Test
    fun `resposta com bairro fora da lista fica escrita no endereco`() {
        val pickup = say(say(askPickup, "rua das acacias 1207").state, "vila nova")
        assertEquals("Rua das Acacias, 1207, Vila Nova", pickup.state.draft.pickup)
        assertEquals("", pickup.state.draft.pickupPlaceId)
        assertEquals(TalkStep.ASK_DROPOFF, pickup.state.step)

        val dropoff = say(say(askDropoff, "rua das acacias 1207").state, "é no bairro esperança")
        assertTrue(dropoff.state.draft.dropoff, dropoff.state.draft.dropoff.endsWith("Bairro Esperança"))
        assertEquals(TalkStep.REVIEW, dropoff.state.step)
    }

    @Test
    fun `resposta de bairro com destino ou troco junto guarda so o bairro`() {
        val asked = say(askPickup, "rua das acacias 1207").state
        val change = say(asked, "vila nova, troco pra 50").state.draft
        assertEquals("Rua das Acacias, 1207, Vila Nova", change.pickup)
        assertEquals(5000L, change.changeForCents)

        val both = say(asked, "vila nova, vou para o hospital").state.draft
        assertEquals("Rua das Acacias, 1207, Vila Nova", both.pickup)
        assertEquals("hospital", both.dropoffPlaceId)
    }

    @Test
    fun `quem nao sabe o bairro segue sem escrever isso no endereco`() {
        val t = say(say(askPickup, "rua das acacias 1207").state, "não sei")
        assertEquals("Rua das Acacias, 1207", t.state.draft.pickup)
        assertEquals(TalkStep.ASK_DROPOFF, t.state.step)
    }
}
