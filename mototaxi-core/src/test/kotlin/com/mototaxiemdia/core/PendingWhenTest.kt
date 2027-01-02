package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pedido com dia ou hora em aberto: o valor só entra junto com a data combinada. */
class PendingWhenTest {
    private val hour = 60 * 60_000L
    private val settings = BaseSettings(scheduledAlertMinutes = 15)
    private val note = pendingWhenNote("amanhã cedo") + ". Mensagem do passageiro: portão azul"
    private val quote = Ride(
        id = "r1", number = 14, status = RideStatus.QUOTE, groupKey = "g1", passengerName = "Ana", pickup = "Centro", dropoff = "Hospital",
        note = note, createdAt = 0L,
    )
    private val base = BaseSnapshot(rides = listOf(quote), drivers = emptyList())

    private fun price(agreed: AgreedWhen?) = QueueRules.setPrice(base, "r1", 1_500L, now = hour, settings = settings, agreed = agreed)

    @Test
    fun `sem a data combinada o valor e recusado e nada muda`() {
        assertTrue(quote.needsWhen)
        assertEquals(QueueResult.Refused("Antes do valor, combine o dia e a hora."), price(null))
    }

    @Test
    fun `hora que ja passou e recusada`() = assertEquals(QueueResult.Refused("Essa hora já passou. Confira o dia e a hora."), price(AgreedWhen(hour - 1)))

    @Test
    fun `para agora entra na fila, e com data fica marcada, guardando o que a pessoa falou`() {
        val now = (price(AgreedWhen(null)) as QueueResult.Ok).snapshot.rides.single()
        assertEquals(listOf(RideStatus.WAITING, null, 1_500L), listOf(now.status, now.scheduledAt, now.priceCents))
        assertEquals("O passageiro falou em: \"amanhã cedo\". Mensagem do passageiro: portão azul", now.note)
        assertFalse(now.needsWhen)
        val later = (price(AgreedWhen(30 * hour)) as QueueResult.Ok).snapshot.rides.single()
        assertEquals(listOf(RideStatus.SCHEDULED, 30 * hour, 1_500L), listOf(later.status, later.scheduledAt, later.priceCents))
    }

    @Test
    fun `desfazer devolve a pergunta inteira`() {
        val done = price(AgreedWhen(30 * hour)) as QueueResult.Ok
        assertEquals(quote, (QueueRules.undo(done.snapshot, done.undo!!) as QueueResult.Ok).snapshot.rides.single())
    }

    @Test
    fun `corrida sem essa duvida continua como antes, e a resposta nao mexe na data dela`() {
        val plain = quote.copy(note = "Mensagem do passageiro: portão azul", scheduledAt = 30 * hour)
        val priced = QueueRules.setPrice(BaseSnapshot(listOf(plain), emptyList()), "r1", 1_500L, hour, settings, AgreedWhen(null)) as QueueResult.Ok
        assertEquals(plain.copy(status = RideStatus.SCHEDULED, priceCents = 1_500L), priced.snapshot.rides.single())
    }
}
