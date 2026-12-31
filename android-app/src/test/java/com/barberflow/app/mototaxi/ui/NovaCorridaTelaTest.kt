package com.barberflow.app.mototaxi.ui

import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.rapidTapClock
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.Place
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp-xhdpi")
class NovaCorridaTelaTest : ClientesHarness() {
    private val zoneId = "America/Sao_Paulo"
    private val zone = ZoneId.of(zoneId)
    private val agora = ms("2026-12-30T14:00:00")

    private fun ms(iso: String): Long = LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli()

    private val lugares = listOf(
        Place("p-centro", "Centro", 800L),
        Place("p-hosp", "Hospital", 1_000L),
        Place("p-boa", "Boa Vista", 1_200L),
    )

    private fun sugestao(origem: String, destino: String, quando: Long?): Long? {
        if (origem.isBlank() || destino.isBlank()) return null
        val base = when {
            origem.contains("Boa Vista", ignoreCase = true) || destino.contains("Boa Vista", ignoreCase = true) -> 1_200L
            origem.contains("Hospital", ignoreCase = true) || destino.contains("Hospital", ignoreCase = true) -> 1_000L
            origem.contains("Centro", ignoreCase = true) || destino.contains("Centro", ignoreCase = true) -> 800L
            else -> return null
        }
        val extraNoite = if (quando != null) {
            val h = Instant.ofEpochMilli(quando).atZone(zone).hour
            if (h >= 22 || h < 6) 300L else 0L
        } else {
            0L
        }
        return base + extraNoite
    }

    private fun findTextField(label: String): SemanticsNode =
        roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.EditableText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts()}")

    private fun setText(label: String, value: String) {
        val node = findTextField(label)
        check(node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))) {
            "o campo '$label' recusou '$value'"
        }
        settle()
    }

    private fun editableText(label: String): String =
        findTextField(label).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    @After
    fun restaurarRelogio() {
        rapidTapClock = SystemClock::uptimeMillis
    }

    @Test
    fun `valor sugerido atualiza ao mudar origem e destino ate a pessoa mexer nele`() {
        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = {},
                onVoltar = {},
            )
        }

        setText("Onde buscar", "Rua Goiás, 120, Centro")
        setText("Para onde vai", "Hospital")
        assertEquals("10", editableText("Valor"))

        setText("Para onde vai", "Boa Vista")
        assertEquals("12", editableText("Valor"))
    }

    @Test
    fun `mudar a hora marcada refaz o preco sugerido enquanto a pessoa nao mexeu nele`() {
        var enviado: NovaCorridaForm? = null

        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = { enviado = it },
                onVoltar = {},
            )
        }

        setText("Onde buscar", "Centro")
        setText("Para onde vai", "Hospital")
        assertEquals("10", editableText("Valor"))

        clicar("É para outra hora")
        setText("Hora marcada", "23:00")
        assertEquals("13", editableText("Valor"))

        setText("Hora marcada", "15:00")
        assertEquals("10", editableText("Valor"))

        clicar("Pronto, escolher a moto")
        assertEquals(1_000L, enviado?.priceCents)
        assertEquals(ms("2026-12-30T15:00:00"), enviado?.scheduledAt)
    }

    @Test
    fun `depois que a pessoa mexe no valor a sugestao nao sobrescreve mais`() {
        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = {},
                onVoltar = {},
            )
        }

        setText("Onde buscar", "Centro")
        setText("Para onde vai", "Hospital")
        assertEquals("10", editableText("Valor"))

        setText("Valor", "15")
        setText("Para onde vai", "Boa Vista")
        assertEquals("15", editableText("Valor"))

        clicar("É para outra hora")
        setText("Hora marcada", "23:00")
        assertEquals("15", editableText("Valor"))
    }

    @Test
    fun `valor vazio envia priceCents nulo para combinar`() {
        var enviado: NovaCorridaForm? = null

        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = { enviado = it },
                onVoltar = {},
            )
        }

        setText("Onde buscar", "Rua A, 10")
        setText("Para onde vai", "Fazenda do Zé")
        assertEquals("", editableText("Valor"))

        clicar("Pronto, escolher a moto")
        assertEquals("Rua A, 10", enviado?.pickup)
        assertEquals("Fazenda do Zé", enviado?.dropoff)
        assertNull(enviado?.priceCents)
    }

    @Test
    fun `campos de encomenda so aparecem quando a chave esta ligada e vao no formulario`() {
        var enviado: NovaCorridaForm? = null

        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = { enviado = it },
                onVoltar = {},
            )
        }

        naoMostra("O que é a encomenda", "Quem vai receber", "Quem manda", "Quem recebe")
        clicar("É encomenda")
        mostra("O que é a encomenda", "Quem vai receber", "Quem manda", "Quem recebe")

        setText("Onde buscar", "Centro")
        setText("Para onde vai", "Hospital")
        setText("O que é a encomenda", "Documento")
        setText("Quem vai receber", "Paulo")
        clicar("Quem recebe")
        clicar("Pronto, escolher a moto")

        assertTrue(enviado?.isParcel == true)
        assertEquals("Documento", enviado?.parcelWhat)
        assertEquals("Paulo", enviado?.parcelReceiver)
        assertEquals(ParcelPayer.RECEIVER, enviado?.parcelPayer)
    }

    @Test
    fun `quando a base nao aceita encomenda a chave nao aparece`() {
        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = false,
                onPronto = {},
                onVoltar = {},
            )
        }

        naoMostra("É encomenda", "O que é a encomenda")
        mostra("É para outra hora")
    }

    @Test
    fun `troco e observacao opcionais vao preenchidos no onPronto`() {
        var enviado: NovaCorridaForm? = null

        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = { enviado = it },
                onVoltar = {},
            )
        }

        setText("Onde buscar", "Centro")
        setText("Para onde vai", "Hospital")
        setText("Nome (se quiser)", "Ana")
        setText("Telefone (se quiser)", "34900000014")
        setText("Troco para (se precisar)", "50")
        setText("Observação (se quiser)", "Portão azul")
        clicar("Pronto, escolher a moto")

        assertEquals("Ana", enviado?.passengerName)
        assertEquals("34900000014", enviado?.passengerPhone)
        assertEquals(5_000L, enviado?.changeForCents)
        assertEquals("Portão azul", enviado?.note)
    }

    @Test
    fun `recusa enviar sem onde buscar ou para onde vai`() {
        var enviado: NovaCorridaForm? = null

        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = { enviado = it },
                onVoltar = {},
            )
        }

        clicar("Pronto, escolher a moto")
        assertNull(enviado)
        mostra("Escreva onde buscar", "Escreva para onde vai")
    }

    @Test
    fun `rotacao mantem todos os campos preenchidos do formulario`() {
        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = {},
                onVoltar = {},
            )
        }

        setText("Onde buscar", "Rua Goiás, 120, Centro")
        setText("Para onde vai", "Hospital")
        setText("Valor", "14")
        setText("Nome (se quiser)", "Lúcia")
        setText("Troco para (se precisar)", "50")
        setText("Observação (se quiser)", "Ligar ao chegar")
        clicar("É encomenda")
        setText("O que é a encomenda", "Chave")

        girar()

        assertEquals("Rua Goiás, 120, Centro", editableText("Onde buscar"))
        assertEquals("Hospital", editableText("Para onde vai"))
        assertEquals("14", editableText("Valor"))
        assertEquals("Lúcia", editableText("Nome (se quiser)"))
        assertEquals("50", editableText("Troco para (se precisar)"))
        assertEquals("Ligar ao chegar", editableText("Observação (se quiser)"))
        assertEquals("Chave", editableText("O que é a encomenda"))
    }

    @Test
    fun `toque duplo rapido em pronto chama onPronto apenas uma vez`() {
        var tapAt = 10_000L
        rapidTapClock = { tapAt }
        var envios = 0

        mostrar {
            NovaCorridaTela(
                places = lugares,
                sugestaoDePreco = ::sugestao,
                inicial = NovaCorridaForm(),
                agora = agora,
                zoneId = zoneId,
                aceitaEncomenda = true,
                onPronto = { envios++ },
                onVoltar = {},
            )
        }

        setText("Onde buscar", "Centro")
        setText("Para onde vai", "Hospital")
        clicar("Pronto, escolher a moto")
        tapAt += 200L
        clicar("Pronto, escolher a moto")
        assertEquals(1, envios)
    }
}
