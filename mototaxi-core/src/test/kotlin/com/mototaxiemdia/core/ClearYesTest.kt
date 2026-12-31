package com.mototaxiemdia.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClearYesTest {

    @Test
    fun `somente a mensagem inteira sendo um sim claro confirma`() {
        val yes = listOf(
            "sim", "Sim!", "SIM", "ok", "Ok.", "*sim*", "confirmar", "confirma", "confirmo", "confirmado",
            "pode", "pode seguir", "pode confirmar", "isso", "certo", "beleza", "fechado",
            "👍", "👍🏽", "ok 👍", "confima", "comfirma", "confimar", "comfirmar",
            "sim, por favor", "Por favor, confirma", "sim, pode confirmar", "ok, confirmado",
        )
        for (text in yes) {
            assertTrue("'$text' devia confirmar", isClearYes(text))
        }
    }

    @Test
    fun `duvida ressalva negacao e numero nunca viram sim claro`() {
        val notYes = listOf(
            "", "   ", "?", "sim?", "pode ser", "acho que sim", "ok, mas...", "ok mas muda o destino",
            "sim, só muda o endereço", "confirma o endereço?", "não confirma", "nao", "não", "sin",
            "simm", "talvez", "ok 2", "sim 1", "1", "👎", "👍👎", "😂", "certo?", "confirmação",
            "isso não", "por favor", "beleza?", "sim não", "tá bom", "ok, obrigado",
        )
        for (text in notYes) {
            assertFalse("'$text' não pode confirmar", isClearYes(text))
        }
    }
}
