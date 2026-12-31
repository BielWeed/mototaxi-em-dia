package com.barberflow.app.mototaxi.ui

import com.barberflow.app.ui.FreshSandboxRunner
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.Place
import com.mototaxiemdia.core.PriceRule
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
internal class PrecosTelaTest : MototaxiUiTestBase() {
    private val places = listOf(
        Place("p1", "Centro", 800L),
        Place("p2", "Rodoviária", 1000L),
    )
    private val defaultSettings = BaseSettings(
        priceRule = PriceRule.HIGHEST,
        nightExtraCents = 300L,
        nightStartMinute = 22 * 60,
        nightEndMinute = 6 * 60,
    )

    @Test
    fun `preco normal que falta aparece em vermelho e e salvo em centavos`() {
        val saved = mutableListOf<Long>()
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { _, _, _ -> },
                onTirarLugar = {},
                onPrecoNormal = { saved += it },
                onRegra = {},
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }
        shows("Preço normal da corrida", "Falta colocar", "Sem ele o robô não diz o valor para bairro fora da lista.")
        click("Preço normal da corrida")
        typeInto("Preço", "0")
        click("Salvar")
        shows("Digite um valor maior que zero.")
        typeInto("Preço", "9,50")
        click("Salvar")
        assertEquals(listOf(950L), saved)
    }

    @Test
    fun `preco normal cadastrado aparece e explica onde vale`() {
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings.copy(normalPriceCents = 900L),
                onSalvarLugar = { _, _, _ -> },
                onTirarLugar = {},
                onPrecoNormal = {},
                onRegra = {},
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }
        shows("R$ 9", "Vale para todo bairro da cidade que não está na lista abaixo.", "Outra cidade, roça ou viagem", "A atendente combina o valor")
    }

    @Test
    fun `lista mostra lugares com preco regra atual e resumo da noite`() {
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { _, _, _ -> },
                onTirarLugar = {},
                onPrecoNormal = {},
                onRegra = {},
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }

        shows(
            "Bairros e preços",
            "Centro",
            "R$ 8",
            "Rodoviária",
            "R$ 10",
            "O mais caro dos dois",
            "O preço do lugar para onde vai",
            "Mais R$ 3, das 22h às 6h",
            "A atendente combina o valor",
        )
    }

    @Test
    fun `trocar regra entre mais caro e destino chama onRegra`() {
        val rules = mutableListOf<PriceRule>()
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { _, _, _ -> },
                onTirarLugar = {},
                onPrecoNormal = {},
                onRegra = { rules += it },
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }

        click("O preço do lugar para onde vai")
        click("O mais caro dos dois")
        assertEquals(listOf(PriceRule.DESTINATION, PriceRule.HIGHEST), rules)
    }

    @Test
    fun `novo lugar aceita inteiro e virgula e salva em centavos`() {
        val saved = mutableListOf<Triple<String?, String, Long>>()
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { id, nome, cents -> saved += Triple(id, nome, cents) },
                onTirarLugar = {},
                onPrecoNormal = {},
                onRegra = {},
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }

        click("+ Novo bairro ou lugar")
        typeInto("Nome do bairro ou lugar", "Boa Vista")
        typeInto("Preço", "12")
        click("Salvar")

        click("+ Novo bairro ou lugar")
        typeInto("Nome do bairro ou lugar", "Santa Rita")
        typeInto("Preço", "10,50")
        click("Salvar")

        assertEquals(
            listOf(
                Triple(null, "Boa Vista", 1200L),
                Triple(null, "Santa Rita", 1050L),
            ),
            saved,
        )
    }

    @Test
    fun `preco invalido ou vazio mostra erro e nao salva`() {
        val saved = mutableListOf<Triple<String?, String, Long>>()
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { id, nome, cents -> saved += Triple(id, nome, cents) },
                onTirarLugar = {},
                onPrecoNormal = {},
                onRegra = {},
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }

        click("+ Novo bairro ou lugar")
        typeInto("Nome do bairro ou lugar", "Hospital")
        typeInto("Preço", "abc")
        click("Salvar")
        shows("Valor inválido. Ex.: 10 ou 10,00")
        assertEquals(0, saved.size)

        typeInto("Preço", "")
        click("Salvar")
        shows("Valor inválido. Ex.: 10 ou 10,00")
        assertEquals(0, saved.size)
    }

    @Test
    fun `nome repetido ignorando acento e maiuscula avisa e nao salva`() {
        val saved = mutableListOf<Triple<String?, String, Long>>()
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { id, nome, cents -> saved += Triple(id, nome, cents) },
                onTirarLugar = {},
                onPrecoNormal = {},
                onRegra = {},
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }

        click("+ Novo bairro ou lugar")
        typeInto("Nome do bairro ou lugar", "rodoviaria")
        typeInto("Preço", "11,00")
        click("Salvar")

        shows("Já existe um lugar com esse nome.")
        assertEquals(0, saved.size)
    }

    @Test
    fun `editar lugar salva novo preco e tirar da lista chama onTirarLugar`() {
        val saved = mutableListOf<Triple<String?, String, Long>>()
        val removed = mutableListOf<String>()
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { id, nome, cents -> saved += Triple(id, nome, cents) },
                onTirarLugar = { removed += it },
                onPrecoNormal = {},
                onRegra = {},
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }

        click("Centro")
        typeInto("Preço", "9,00")
        click("Salvar")
        assertEquals(listOf(Triple("p1", "Centro", 900L)), saved)

        click("Rodoviária")
        click("Tirar da lista")
        assertEquals(listOf("p2"), removed)
    }

    @Test
    fun `preco da noite desliga mandando zero e liga salvando valor e horario`() {
        val nightCalls = mutableListOf<Triple<Long, Int, Int>>()
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { _, _, _ -> },
                onTirarLugar = {},
                onPrecoNormal = {},
                onRegra = {},
                onNoite = { extra, start, end -> nightCalls += Triple(extra, start, end) },
                onVoltar = {},
            )
        }

        click("Preço da noite")
        toggleSwitch("Cobrar a mais à noite")
        click("Salvar")
        assertEquals(listOf(Triple(0L, 22 * 60, 6 * 60)), nightCalls)

        click("Preço da noite")
        typeInto("Valor a mais", "3,50")
        typeInto("Começa", "21:30")
        typeInto("Termina", "05:00")
        click("Salvar")
        assertEquals(Triple(350L, 21 * 60 + 30, 5 * 60), nightCalls.last())
    }

    @Test
    fun `rotacao preserva formulario de novo lugar aberto`() {
        val saved = mutableListOf<Triple<String?, String, Long>>()
        show {
            PrecosTela(
                places = places,
                settings = defaultSettings,
                onSalvarLugar = { id, nome, cents -> saved += Triple(id, nome, cents) },
                onTirarLugar = {},
                onPrecoNormal = {},
                onRegra = {},
                onNoite = { _, _, _ -> },
                onVoltar = {},
            )
        }

        click("+ Novo bairro ou lugar")
        typeInto("Nome do bairro ou lugar", "Santa Rita")
        typeInto("Preço", "10,00")
        rotate()

        shows("Novo bairro ou lugar")
        click("Salvar")
        assertEquals(listOf(Triple(null, "Santa Rita", 1000L)), saved)
    }
}
