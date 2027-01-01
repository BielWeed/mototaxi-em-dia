package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O que a pessoa escreveu vai na observação da corrida quando diz mais do que os endereços entendidos. */
class OriginalMessageTest {
    private fun note(said: String, pickup: String = "Centro", dropoff: String = "Hospital", released: String = "") =
        originalMessageNote(RideDraft(pickup = pickup, dropoff = dropoff, said = said, released = released))

    @Test
    fun `mensagem que so diz os enderecos nao vai`() {
        assertEquals("", note("me busca no centro e me leva no hospital"))
        assertEquals("", note("oi, bom dia, quero uma moto\ncentro\nhospital"))
        assertEquals("", note(""))
    }

    @Test
    fun `mensagem que diz mais vai como foi escrita`() {
        assertEquals(
            "Mensagem do passageiro: me busca no centro pro hospital, portão azul",
            note("me busca no centro pro hospital, portão azul\nhospital"),
        )
        assertEquals(
            "Mensagem do passageiro: to no centro de blusa azul / hospital, quarto 5",
            note("to no centro de blusa azul\nhospital, quarto 5"),
        )
    }

    @Test
    fun `o que foi trocado pela pessoa nao conta como coisa a mais`() {
        assertEquals("", note("vou pro centro na boa vista\nhospital", dropoff = "Hospital", released = "1|Boa Vista"))
    }

    @Test
    fun `telefone, e-mail e numero comprido nao sao gravados`() {
        val said = "centro, portão azul, meu zap (34) 99999-1234, ana@exemplo.com, cpf 123.456.789-09, cartao 4111111111111111"
        val text = note(said)
        assertFalse(text, "9999" in text)
        assertFalse(text, "@" in text)
        assertFalse(text, "456" in text)
        assertFalse(text, "4111" in text)
        assertTrue(text, "portão azul" in text)
    }

    @Test
    fun `numero de endereco e cep ficam`() {
        val text = note("rua b 1250 lote 12 quadra 3, cep 38500-000, portão azul", pickup = "Rua B, 1250")
        assertTrue(text, "1250 lote 12 quadra 3" in text)
        assertTrue(text, "38500-000" in text)
    }

    @Test
    fun `a conversa inteira entrega a observacao pronta`() {
        val settings = BaseSettings(name = "Base", city = "Monte Carmelo, MG")
        val hours = (1..7).map { DayHours(it, open = true, openMinute = 0, closeMinute = 1440) }
        val places = listOf(Place("centro", "Centro", 800), Place("rodoviaria", "Rodoviária", 1000))
        val ctx = TalkContext(settings, hours, places, Passenger("p", "Lucas"), emptyList(), freeDrivers = 2, now = 1_798_650_000_000L, newKey = { "chave" })
        val talk = RideTalk()
        val end = listOf("quero uma moto", "Rua Goiás, 120, Centro, troco pra 50", "Rodoviária", "1")
            .fold(TalkTurn(TalkState(), null)) { turn, text -> talk.handle(turn.state, TalkInput(text), ctx) }
        val created = end.effects.filterIsInstance<TalkEffect.CreateRides>().single()
        assertEquals("Mensagem do passageiro: Rua Goiás, 120, Centro, troco pra 50", originalMessageNote(created.draft))
    }

    @Test
    fun `corta em 300 caracteres`() {
        val text = note("portão azul ".repeat(60))
        assertEquals(300, text.length)
        assertTrue(text, text.startsWith("Mensagem do passageiro: portão azul"))
        assertTrue(text, text.endsWith("…"))
    }
}
