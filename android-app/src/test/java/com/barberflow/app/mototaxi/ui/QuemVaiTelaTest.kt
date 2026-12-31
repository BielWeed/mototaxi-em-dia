package com.barberflow.app.mototaxi.ui

import android.os.SystemClock
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.rapidTapClock
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1200dp-xhdpi")
class QuemVaiTelaTest : ClientesHarness() {
    private val zoneId = "America/Sao_Paulo"
    private val zone = ZoneId.of(zoneId)

    private fun ms(iso: String): Long = LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli()

    private val joao = Driver("d-joao", "João", "34900000001", DriverState.AT_BASE, place = 1, since = ms("2026-12-30T13:40:00"))
    private val carlos = Driver("d-carlos", "Carlos", "34900000002", DriverState.AT_BASE, place = 2, since = ms("2026-12-30T13:50:00"))
    private val pedro = Driver("d-pedro", "Pedro", "34900000003", DriverState.ON_ROAD, place = null, since = ms("2026-12-30T14:02:00"))
    private val bia = Driver("d-bia", "Bia", "34900000004", DriverState.ON_ROAD, place = null, since = ms("2026-12-30T14:10:00"))

    private val corridaAna = Ride(
        id = "r-ana",
        number = 14,
        status = RideStatus.WAITING,
        groupKey = "g-ana",
        passengerName = "Ana",
        passengerPhone = "34900000014",
        pickup = "Rua Goiás, 120, Centro",
        dropoff = "Rodoviária",
        priceCents = 1_000L,
        createdAt = ms("2026-12-30T14:12:00"),
    )

    private val corridaPedro = corridaAna.copy(
        id = "r-pedro",
        number = 12,
        status = RideStatus.ON_ROAD,
        dropoff = "Santa Rita",
        calledAt = ms("2026-12-30T14:02:00"),
    )

    @After
    fun restaurarRelogio() {
        rapidTapClock = SystemClock::uptimeMillis
    }

    @Test
    fun `mostra titulo sem artigo aviso do primeiro livres e na rua`() {
        mostrar {
            QuemVaiTela(
                ride = corridaAna,
                primeiro = joao,
                livres = listOf(carlos),
                naRua = listOf(pedro to corridaPedro, bia to null),
                onEscolher = {},
                onVoltar = {},
                zoneId = zoneId,
            )
        }

        mostra(
            "Quem vai buscar Ana?",
            "João continua sendo o primeiro da fila. Fica anotado que foi fora da vez.",
            "LIVRES",
            "Carlos",
            "2º da fila",
            "NA RUA, VÃO QUANDO TERMINAR",
            "Pedro",
            "saiu 14:02, Santa Rita",
            "Bia",
            "saiu 14:10",
        )
    }

    @Test
    fun `escolher motoqueiro livre ou na rua devolve o id certo`() {
        val escolhidos = mutableListOf<String>()
        mostrar {
            QuemVaiTela(
                ride = corridaAna,
                primeiro = joao,
                livres = listOf(carlos),
                naRua = listOf(pedro to corridaPedro),
                onEscolher = { escolhidos += it },
                onVoltar = {},
                zoneId = zoneId,
            )
        }

        clicar("Carlos")
        clicar("Pedro")
        assertEquals(listOf(carlos.id, pedro.id), escolhidos)
    }

    @Test
    fun `sem primeiro da fila esconde faixa de fora da vez`() {
        mostrar {
            QuemVaiTela(
                ride = corridaAna,
                primeiro = null,
                livres = emptyList(),
                naRua = listOf(pedro to corridaPedro),
                onEscolher = {},
                onVoltar = {},
                zoneId = zoneId,
            )
        }

        mostra("Quem vai buscar Ana?", "Pedro")
        naoMostra("João continua sendo o primeiro da fila. Fica anotado que foi fora da vez.")
    }

    @Test
    fun `listas vazias mostram frases curtas orientando o que fazer`() {
        mostrar {
            QuemVaiTela(
                ride = corridaAna,
                primeiro = null,
                livres = emptyList(),
                naRua = emptyList(),
                onEscolher = {},
                onVoltar = {},
            )
        }

        mostra(
            "Nenhum motoqueiro livre no ponto agora.",
            "Nenhum motoqueiro na rua agora.",
        )
    }

    @Test
    fun `encomenda ajusta titulo e seta voltar chama onVoltar`() {
        val encomenda = corridaAna.copy(kind = RideKind.PARCEL, passengerName = "Paulo")
        var voltou = 0
        mostrar {
            QuemVaiTela(
                ride = encomenda,
                primeiro = null,
                livres = listOf(carlos),
                naRua = emptyList(),
                onEscolher = {},
                onVoltar = { voltou++ },
            )
        }

        mostra("Quem leva a encomenda de Paulo?")
        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
    }

    @Test
    fun `toque duplo rapido no mesmo motoqueiro escolhe apenas uma vez`() {
        var tapAt = 10_000L
        rapidTapClock = { tapAt }
        var escolhas = 0

        mostrar {
            QuemVaiTela(
                ride = corridaAna,
                primeiro = joao,
                livres = listOf(carlos),
                naRua = emptyList(),
                onEscolher = { escolhas++ },
                onVoltar = {},
            )
        }

        clicar("Carlos")
        tapAt += 150L
        clicar("Carlos")
        assertEquals(1, escolhas)
    }
}
