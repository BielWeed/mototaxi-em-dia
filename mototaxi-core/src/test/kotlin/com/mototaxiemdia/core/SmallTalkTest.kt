package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmallTalkTest {

    @Test
    fun `cumprimentos agradecimentos e despedidas comuns sao reconhecidos`() {
        val greetings = listOf(
            "oi", "Oi!", "oiii", "oie", "olá", "opa", "opaaa", "e aí", "eai", "eae", "iae", "salve", "coé",
            "bom dia", "Boa tarde!", "Boa noite", "boa notie", "boa tade", "bdia", "bnoite", "buenas",
            "tudo bem?", "td bem?", "tudo bão?", "bão demais sô?", "uai boa noite", "ô de casa", "aoba",
            "fala chefe", "fala meu amigo", "oi moça", "oi pessoal", "tá aí?", "tem alguém aí?", "tá on?",
            "oi, estão atendendo?", "boa noite, tá atendendo?", "👋",
            "oi base", "oi, base", "boa noite mototaxi", "bom dia, mototáxi", "boa noite moto taxi", "fala mototaxi",
        )
        for (text in greetings) {
            assertEquals("'$text' devia ser GREETING", SmallTalkKind.GREETING, smallTalkOnly(text))
            assertTrue("'$text' devia ser small talk", isSmallTalk(text))
        }

        val thanks = listOf(
            "valeu", "vlw", "obrigado", "Obrigada!", "obrigadooo", "obrgado", "brigado", "obg", "obgd",
            "muito obrigado", "tmj", "tamo junto", "deus abençoe", "gratidão", "valeu mototaxi", "obrigado, base",
        )
        for (text in thanks) {
            assertEquals("'$text' devia ser THANKS", SmallTalkKind.THANKS, smallTalkOnly(text))
            assertTrue("'$text' devia ser small talk", isSmallTalk(text))
        }

        val goodbyes = listOf(
            "tchau", "xauuu", "até mais", "até logo", "até amanhã", "falou", "flw", "fica com Deus",
            "bom trabalho", "boas corridas", "tchau, moto taxi",
        )
        for (text in goodbyes) {
            assertEquals("'$text' devia ser GOODBYE", SmallTalkKind.GOODBYE, smallTalkOnly(text))
            assertTrue("'$text' devia ser small talk", isSmallTalk(text))
        }
    }

    @Test
    fun `palavras de adega nao sao mais vocativos e moto taxi sozinho nao e cumprimento`() {
        assertEquals("loja", splitSmallTalk("oi, loja").rest)
        assertEquals("adega", splitSmallTalk("boa noite, adega").rest)
        assertNull(splitSmallTalk("moto taxi").kind)
        assertNull(splitSmallTalk("mototaxi").kind)
        assertNull(splitSmallTalk("base").kind)
        assertEquals("moto", splitSmallTalk("oi, moto").rest)
        assertEquals("fala com a base", splitSmallTalk("fala com a base").rest)
        assertNull(splitSmallTalk("fala com a base").kind)
    }

    @Test
    fun `sim claro so conta como conversa curta quando nao ha confirmacao pendente`() {
        for (text in listOf("sim", "ok", "beleza", "isso", "certo", "👍")) {
            assertNull("'$text' não pode virar small talk na confirmação", smallTalkOnly(text, yesCounts = false))
            assertEquals("'$text' é ACK fora da confirmação", SmallTalkKind.ACK, smallTalkOnly(text, yesCounts = true))
            assertTrue("'$text' não pode virar nome nem endereço", isSmallTalk(text))
        }
        assertNull(smallTalkOnly("ok, obrigado", yesCounts = false))
        assertEquals(SmallTalkKind.THANKS, smallTalkOnly("ok, obrigado", yesCounts = true))
        assertTrue(isSmallTalk("tá bom"))
        assertTrue(isSmallTalk("não quero nada"))
    }

    @Test
    fun `cumprimento junto de pedido devolve o restante intacto`() {
        assertEquals("quero uma moto pro centro", afterGreeting("opa, quero uma moto pro centro"))
        assertEquals("cadê a moto?", afterGreeting("oi, cadê a moto?"))
        assertEquals("atendente", afterGreeting("bom dia, atendente"))
        assertEquals("quanto fica do centro pro hospital", afterGreeting("boa noite chefe, quanto fica do centro pro hospital"))
        assertEquals("", afterGreeting("oi, base"))
        assertEquals("", afterGreeting("valeu, atendente"))
        assertEquals("quero uma moto", splitSmallTalk("quero uma moto, obrigado").rest)
    }

    @Test
    fun `nomes de lugares pessoas enderecos e risadas nao sao engolidos como cumprimento`() {
        val places = listOf("Centro", "Santa Rita", "Rodoviária", "Hospital", "Boa Vista")
        val boaVista = splitSmallTalk("boa vista", places)
        assertNull(boaVista.kind)
        assertEquals("boa vista", boaVista.rest)

        val notSmallTalk = listOf(
            "Ana", "Paulo", "Olavo", "Salvador", "Valéria", "Eloá", "Brígida",
            "Rua Boa Noite, 120", "Rua Bom Dia 45", "Rua da Boa Vista 10", "Rua Goiás, 120, Centro",
            "kkkk", "hahaha", "rsrs", "1", "2", "moto", "cancelar", "cadê a moto?", "vai demorar?",
            "boa sorte", "valeu a pena", "", "?",
        )
        for (text in notSmallTalk) {
            assertNull("'$text' não é small talk sozinho", smallTalkOnly(text, places))
            assertFalse("'$text' não pode ser isSmallTalk", isSmallTalk(text))
        }
    }

    @Test
    fun `mensagem gigante de oi repetido nao trava o robo`() {
        val places = List(200) { "Bairro Comprido $it" }
        val started = System.nanoTime()
        for (text in listOf("x " + "oi ".repeat(1_300), "oi ".repeat(39) + "x", "oi x ".repeat(20))) {
            splitSmallTalk(text, places)
        }
        val millis = (System.nanoTime() - started) / 1_000_000
        assertTrue("levou $millis ms", millis < 1_500)
    }
}
