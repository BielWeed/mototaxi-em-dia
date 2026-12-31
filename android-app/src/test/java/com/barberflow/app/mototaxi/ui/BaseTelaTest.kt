package com.barberflow.app.mototaxi.ui

import android.os.SystemClock
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.RAPID_TAP_MS
import com.barberflow.app.ui.rapidTapClock
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1800dp-xhdpi")
class BaseTelaTest : ClientesHarness() {
    private val zoneId = "America/Sao_Paulo"
    private val zone = ZoneId.of(zoneId)
    private val agora = ms("2026-12-30T14:15:00")

    private fun ms(iso: String): Long = LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli()

    private val joao = Driver("d-joao", "João", "34900000001", DriverState.AT_BASE, place = 1, since = ms("2026-12-30T13:40:00"))
    private val carlos = Driver("d-carlos", "Carlos", "34900000002", DriverState.AT_BASE, place = 2, since = ms("2026-12-30T13:50:00"))
    private val pedro = Driver("d-pedro", "Pedro", "34900000003", DriverState.ON_ROAD, place = null, since = ms("2026-12-30T14:02:00"))
    private val semTel = Driver("d-sem", "Tiago", "", DriverState.AT_BASE, place = 1, since = ms("2026-12-30T13:30:00"))

    private fun corrida(
        id: String = "r-ana",
        numero: Int = 14,
        nome: String = "Ana",
        status: RideStatus = RideStatus.WAITING,
        kind: RideKind = RideKind.PASSENGER,
        pickup: String = "Rua Goiás, 120, Centro",
        dropoff: String = "Rodoviária",
        priceCents: Long? = 1_000L,
        createdAt: Long = ms("2026-12-30T14:12:00"),
        driverId: String? = null,
        heldDriverId: String? = null,
        askedAt: Long? = null,
        calledAt: Long? = null,
        toldDriverName: String? = null,
        correctionPending: Boolean = false,
        passengerNoticePending: Boolean = false,
        cancelAskedAt: Long? = null,
        scheduledAt: Long? = null,
        changeForCents: Long? = null,
        parcelWhat: String = "",
        parcelReceiver: String = "",
        parcelPayer: ParcelPayer? = null,
    ) = Ride(
        id = id,
        number = numero,
        kind = kind,
        status = status,
        groupKey = "g-$id",
        passengerName = nome,
        passengerPhone = "34900000014",
        pickup = pickup,
        dropoff = dropoff,
        priceCents = priceCents,
        createdAt = createdAt,
        driverId = driverId,
        heldDriverId = heldDriverId,
        askedAt = askedAt,
        calledAt = calledAt,
        toldDriverName = toldDriverName,
        correctionPending = correctionPending,
        passengerNoticePending = passengerNoticePending,
        cancelAskedAt = cancelAskedAt,
        scheduledAt = scheduledAt,
        changeForCents = changeForCents,
        parcelWhat = parcelWhat,
        parcelReceiver = parcelReceiver,
        parcelPayer = parcelPayer,
    )

    private fun uiBase(
        precisando: List<Ride> = emptyList(),
        naRua: List<Pair<Driver, Ride?>> = emptyList(),
        livres: List<Driver> = emptyList(),
        drivers: List<Driver> = (livres + naRua.map { it.first }).distinctBy { it.id },
        vezDe: Map<String, Driver?> = emptyMap(),
        avisos: List<Ride> = emptyList(),
        correcoes: List<Ride> = emptyList(),
        cancelamentos: List<Ride> = emptyList(),
        esperandoResposta: Int = 0,
        ocupado: Set<String> = emptySet(),
        desfazer: String? = null,
    ) = BaseUi(
        robo = RoboFaixa("Robô respondendo no WhatsApp", ligado = true),
        precisando = precisando,
        naRua = naRua,
        livres = livres,
        drivers = drivers,
        vezDe = vezDe,
        avisos = avisos,
        correcoes = correcoes,
        cancelamentos = cancelamentos,
        esperandoResposta = esperandoResposta,
        agora = agora,
        zoneId = zoneId,
        ocupado = ocupado,
        desfazer = desfazer,
    )

    @After
    fun restaurarRelogio() {
        rapidTapClock = SystemClock::uptimeMillis
    }

    @Test
    fun `duas corridas esperando tem o mesmo cartao e motoqueiros diferentes`() {
        val ana = corrida()
        val paulo = corrida(
            id = "r-paulo",
            numero = 15,
            nome = "Paulo",
            kind = RideKind.PARCEL,
            pickup = "Av. Brasil",
            dropoff = "Santa Rita",
            createdAt = ms("2026-12-30T14:14:00"),
            priceCents = 1_300L,
            parcelWhat = "Documentos",
        )
        var whats: Pair<String, String>? = null
        var jaFalei: Pair<String, String>? = null
        var mandarOutro: String? = null
        var aberta: String? = null

        mostrar {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(ana, paulo),
                    livres = listOf(joao, carlos),
                    vezDe = mapOf(ana.id to joao, paulo.id to carlos),
                ),
                toques = BaseToques(
                    onWhatsMotoqueiro = { r, d -> whats = r to d },
                    onJaFalei = { r, d -> jaFalei = r to d },
                    onMandarOutro = { mandarOutro = it },
                    onAbrirCorrida = { aberta = it },
                ),
            )
        }

        mostra(
            "PRECISANDO DE MOTO: 2",
            "Ana",
            "pediu há 3 min",
            "Rua Goiás, 120, Centro",
            "Rodoviária",
            "R$ 10",
            "É a vez de João",
            "WhatsApp de João",
            "Já falei com ele",
            "Mandar outro",
            "1ª da espera",
            "2ª da espera",
            "Paulo",
            "📦 Encomenda: Documentos",
            "Av. Brasil",
            "Santa Rita",
            "R$ 13",
            "pediu há 1 min",
            "O próximo da fila é Carlos",
            "WhatsApp de Carlos",
        )
        naoMostra("É a vez de Carlos")

        clicar("WhatsApp de Carlos")
        assertEquals(paulo.id to carlos.id, whats)

        clicar("WhatsApp de João")
        assertEquals(ana.id to joao.id, whats)
        clicar("Já falei com ele")
        assertEquals(ana.id to joao.id, jaFalei)
        clicar("Mandar outro")
        assertEquals(ana.id, mandarOutro)
        clicar("Paulo")
        assertEquals(paulo.id, aberta)
    }

    @Test
    fun `muita corrida esperando abre tres e guarda o resto atras de um botao`() {
        val nomes = listOf("Ana", "Bia", "Caio", "Duda", "Enzo")
        val espera = nomes.mapIndexed { i, nome -> corrida(id = "r-$i", numero = 20 + i, nome = nome, createdAt = ms("2026-12-30T14:0$i:00")) }
        mostrar {
            BaseTela(
                ui = uiBase(precisando = espera, naRua = listOf(pedro to null), livres = listOf(joao), vezDe = mapOf("r-0" to joao)),
                toques = BaseToques(),
            )
        }
        mostra("PRECISANDO DE MOTO: 5", "Ver na rua (1)", "Ver livres (1)", "3ª da espera", "É a vez de João", "Nenhum motoqueiro livre", "Ver mais 2 corridas esperando")
        naoMostra("Duda", "Enzo")
        clicar("Ver livres (1)")
        mostra("LIVRES, NA ORDEM")
        clicar("Ver mais 2 corridas esperando")
        mostra("Enzo", "5ª da espera", "Mostrar só as 3 primeiras")
    }

    @Test
    fun `corrida sozinha nao ganha numero da espera`() {
        val ana = corrida()
        mostrar { BaseTela(ui = uiBase(precisando = listOf(ana), livres = listOf(joao), vezDe = mapOf(ana.id to joao)), toques = BaseToques()) }
        mostra("Ana", "É a vez de João")
        naoMostra("1ª da espera", "Ver livres (1)")
    }

    @Test
    fun `corrida com askedAt sobe para cartao grande e permite confirmar chamada ou soltar`() {
        val paulo = corrida(id = "r-paulo", nome = "Paulo", createdAt = ms("2026-12-30T14:11:00"))
        val ana = corrida(id = "r-ana", nome = "Ana", heldDriverId = joao.id, askedAt = ms("2026-12-30T14:14:00"))
        var confirmado: Pair<String, String>? = null
        var soltou: String? = null

        mostrar {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(paulo, ana),
                    livres = listOf(joao, carlos),
                    vezDe = mapOf(paulo.id to carlos),
                ),
                toques = BaseToques(
                    onFoiChamado = { r, d -> confirmado = r to d },
                    onAindaNao = { soltou = it },
                ),
            )
        }

        mostra("Você mandou a mensagem para João?", "João foi chamado", "Ainda não")
        clicar("João foi chamado")
        assertEquals(ana.id to joao.id, confirmado)
        clicar("Ainda não")
        assertEquals(ana.id, soltou)
    }

    @Test
    fun `corrida reservada na rua avisa e sobe para cartao grande quando motoqueiro volta`() {
        val reservada = corrida(id = "r-res", nome = "Bia", heldDriverId = pedro.id)
        val normal = corrida(id = "r-nor", nome = "Ana")

        mostrar {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(reservada, normal),
                    naRua = listOf(pedro to null),
                    livres = listOf(joao),
                    vezDe = mapOf(normal.id to joao),
                ),
                toques = BaseToques(),
            )
        }
        mostra("Reservada para Pedro, que ainda está na rua", "É a vez de João")
        fechaHarness()

        val pedroNoPonto = pedro.copy(state = DriverState.AT_BASE, place = 2)
        mostrar {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(normal, reservada),
                    livres = listOf(joao, pedroNoPonto),
                    vezDe = mapOf(normal.id to joao),
                ),
                toques = BaseToques(),
            )
        }
        mostra("Reservada para Pedro", "WhatsApp de Pedro", "Já falei com ele")
    }

    @Test
    fun `sem motoqueiro livre mostra nenhum motoqueiro livre e so mandar outro`() {
        val ana = corrida()
        var mandarOutro: String? = null

        mostrar {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(ana),
                    naRua = listOf(pedro to null),
                    vezDe = mapOf(ana.id to null),
                ),
                toques = BaseToques(onMandarOutro = { mandarOutro = it }),
            )
        }

        mostra("Nenhum motoqueiro livre", "Mandar outro")
        naoMostra("Já falei com ele")
        clicar("Mandar outro")
        assertEquals(ana.id, mandarOutro)
    }

    @Test
    fun `corrida QUOTE mostra combine o valor e abre corrida ao tocar`() {
        val ana = corrida(status = RideStatus.QUOTE, priceCents = null)
        var aberta: String? = null

        mostrar {
            BaseTela(
                ui = uiBase(precisando = listOf(ana), livres = listOf(joao), vezDe = mapOf(ana.id to joao)),
                toques = BaseToques(onAbrirCorrida = { aberta = it }),
            )
        }

        mostra("Combine o valor com Ana", "Combinar valor")
        naoMostra("WhatsApp de João")
        clicar("Combinar valor")
        assertEquals(ana.id, aberta)
    }

    @Test
    fun `motoqueiro sem telefone mostra apenas ja falei com ele`() {
        val ana = corrida()
        var chamado: Pair<String, String>? = null

        mostrar {
            BaseTela(
                ui = uiBase(precisando = listOf(ana), livres = listOf(semTel), vezDe = mapOf(ana.id to semTel)),
                toques = BaseToques(onJaFalei = { r, d -> chamado = r to d }),
            )
        }

        mostra("É a vez de Tiago", "Já falei com ele")
        naoMostra("WhatsApp de Tiago")
        clicar("Já falei com ele")
        assertEquals(ana.id to semTel.id, chamado)
    }

    @Test
    fun `correcao mostra aviso do robo e chama onCorrigir e onCorrigido`() {
        val ana = corrida(toldDriverName = "João", correctionPending = true)
        var corrigir: String? = null
        var corrigido: String? = null

        mostrar {
            BaseTela(
                ui = uiBase(correcoes = listOf(ana)),
                toques = BaseToques(
                    onCorrigir = { corrigir = it },
                    onCorrigido = { corrigido = it },
                ),
            )
        }

        mostra("Avise Ana: o robô tinha dito que João foi", "WhatsApp de Ana", "Já avisei")
        clicar("WhatsApp de Ana")
        assertEquals(ana.id, corrigir)
        clicar("Já avisei")
        assertEquals(ana.id, corrigido)
    }

    @Test
    fun `aviso ao passageiro mostra falta avisar sem artigo e chama toques`() {
        val ana = corrida(status = RideStatus.ON_ROAD, driverId = joao.id, passengerNoticePending = true)
        var avisou: String? = null
        var pulou: String? = null

        mostrar {
            BaseTela(
                ui = uiBase(avisos = listOf(ana), drivers = listOf(joao)),
                toques = BaseToques(
                    onAvisarPassageiro = { avisou = it },
                    onNaoPrecisaAvisar = { pulou = it },
                ),
            )
        }

        mostra("Falta avisar Ana que João foi", "WhatsApp de Ana", "Não precisa")
        clicar("WhatsApp de Ana")
        assertEquals(ana.id, avisou)
        clicar("Não precisa")
        assertEquals(ana.id, pulou)
    }

    @Test
    fun `cancelamento pedido aparece em destaque em ON_ROAD e tambem em corrida WAITING`() {
        val emRua = corrida(
            id = "r-rua",
            nome = "Ana",
            status = RideStatus.ON_ROAD,
            driverId = joao.id,
            cancelAskedAt = agora,
        )
        val chamando = corrida(
            id = "r-ask",
            nome = "Bia",
            status = RideStatus.WAITING,
            heldDriverId = carlos.id,
            askedAt = agora - 30_000L,
            cancelAskedAt = agora,
        )
        var cancelada: String? = null
        var mantida: String? = null

        mostrar {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(chamando),
                    cancelamentos = listOf(emRua),
                    drivers = listOf(joao, carlos),
                    livres = listOf(carlos),
                ),
                toques = BaseToques(
                    onCancelarPedido = { cancelada = it },
                    onManterCorrida = { mantida = it },
                ),
            )
        }

        mostra(
            "Ana desistiu, e João já foi chamado",
            "Bia desistiu, e Carlos está sendo chamado",
            "Cancelar a corrida",
            "Manter",
        )
        clicar("Cancelar a corrida")
        assertEquals(emRua.id, cancelada)
        clicar("Manter")
        assertEquals(emRua.id, mantida)
    }

    @Test
    fun `esperando resposta chama onResponder e listas vazias orientam o que fazer`() {
        var respondeu = 0
        mostrar {
            BaseTela(
                ui = uiBase(esperandoResposta = 1),
                toques = BaseToques(onResponder = { respondeu++ }),
            )
        }

        mostra(
            "1 pessoa esperando você responder",
            "Nenhuma corrida esperando. Quando alguém pedir ou você tocar em + Nova corrida, aparece aqui.",
            "Nenhum motoqueiro na rua agora.",
            "Nenhum motoqueiro livre no ponto. Toque em + Chegou alguém quando chegar.",
        )
        clicar("1 pessoa esperando você responder")
        assertEquals(1, respondeu)
    }

    @Test
    fun `livres mostra reservado para passageiro ou chamando quando heldDriverId`() {
        val reservada = corrida(id = "r-res", nome = "Ana", heldDriverId = carlos.id, askedAt = null)
        val chamando = corrida(id = "r-ask", nome = "Bia", heldDriverId = joao.id, askedAt = agora)

        mostrar {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(reservada, chamando),
                    livres = listOf(joao, carlos),
                ),
                toques = BaseToques(),
            )
        }

        mostra("chamando", "reservado para Ana")
    }

    @Test
    fun `cartao da corrida mostra hora marcada troco encomenda e quem paga`() {
        val enc = corrida(
            nome = "Paulo",
            kind = RideKind.PARCEL,
            scheduledAt = ms("2026-12-30T17:30:00"),
            changeForCents = 5_000L,
            parcelWhat = "Documento",
            parcelReceiver = "Lúcia",
            parcelPayer = ParcelPayer.SENDER,
        )

        mostrar {
            BaseTela(
                ui = uiBase(precisando = listOf(enc), livres = listOf(joao), vezDe = mapOf(enc.id to joao)),
                toques = BaseToques(),
            )
        }

        mostra(
            "Hora marcada: Hoje às 17:30",
            "📦 Encomenda: Documento",
            "Quem recebe: Lúcia",
            "Quem paga: quem manda",
            "Troco para R$ 50",
        )
    }

    @Test
    fun `botao voltou tem pelo menos 48 dp de altura e chama onVoltou`() {
        val corridaPedro = corrida(
            id = "r-pedro",
            status = RideStatus.ON_ROAD,
            driverId = pedro.id,
            dropoff = "Santa Rita",
            calledAt = ms("2026-12-30T14:02:00"),
        )
        var voltouId: String? = null

        mostrar {
            BaseTela(
                ui = uiBase(naRua = listOf(pedro to corridaPedro)),
                toques = BaseToques(onVoltou = { voltouId = it }),
            )
        }

        mostra("Pedro", "saiu 14:02, Santa Rita", "Voltou")
        val botao = clickableWithText("Voltou")
        assertTrue("Voltou precisa ter pelo menos 48 dp; veio ${botao.heightDp()}", botao.heightDp() >= 48f)
        tocar(botao, "Voltou")
        assertEquals(pedro.id, voltouId)
    }

    @Test
    fun `toque duplo rapido no mesmo botao chama uma vez e ocupado desliga botoes`() {
        var tapAt = 10_000L
        rapidTapClock = { tapAt }
        val ana = corrida()
        var chamados = 0

        mostrar {
            BaseTela(
                ui = uiBase(precisando = listOf(ana), livres = listOf(joao), vezDe = mapOf(ana.id to joao)),
                toques = BaseToques(onJaFalei = { _, _ -> chamados++ }),
            )
        }

        clicar("Já falei com ele")
        tapAt += 200L
        clicar("Já falei com ele")
        assertEquals("toque duplo rápido deve contar uma vez", 1, chamados)

        tapAt += RAPID_TAP_MS
        clicar("Já falei com ele")
        assertEquals("toque após o intervalo volta a valer", 2, chamados)

        fechaHarness()
        mostrar {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(ana),
                    livres = listOf(joao),
                    vezDe = mapOf(ana.id to joao),
                    ocupado = setOf(ana.id),
                ),
                toques = BaseToques(onJaFalei = { _, _ -> chamados++ }),
            )
        }
        assertFalse(clickableWithText("Já falei com ele").isEnabled())
        assertFalse(clickableWithText("WhatsApp de João").isEnabled())
    }

    @Test
    fun `barra desfazer funciona e letra em 200 por cento mantem botoes acessiveis`() {
        val ana = corrida()
        var desfez = 0

        mostrar(fontScale = 2f) {
            BaseTela(
                ui = uiBase(
                    precisando = listOf(ana),
                    naRua = listOf(pedro to null),
                    livres = listOf(joao),
                    vezDe = mapOf(ana.id to joao),
                    desfazer = "Pedro voltou: fim da fila",
                ),
                toques = BaseToques(onDesfazer = { desfez++ }),
            )
        }

        mostra("Pedro voltou: fim da fila", "Desfazer", "WhatsApp de João", "Já falei com ele")
        val whats = clickableWithText("WhatsApp de João")
        val jaFalei = clickableWithText("Já falei com ele")
        assertTrue("em 200% os botões empilham", jaFalei.boundsInRoot.top >= whats.boundsInRoot.bottom - 1f)
        clicar("Desfazer")
        assertEquals(1, desfez)
    }
}
