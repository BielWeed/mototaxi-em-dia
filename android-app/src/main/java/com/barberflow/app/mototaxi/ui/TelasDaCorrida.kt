package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.mototaxi.data.RideRequest
import com.barberflow.app.mototaxi.data.isOver
import com.barberflow.app.mototaxi.data.toRide
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.Prices
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideDraft
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.RideUnderstanding
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.UUID

/** Depois disto, "Ainda está na rua" deixou de ser um toque errado de agora há pouco. */
private const val REOPEN_WINDOW_MS = 2 * 60 * 60_000L

internal fun rotaCorrida(id: String) = "corrida:$id"
internal fun rotaMotoqueiro(id: String) = "motoqueiro:$id"

/** A chave nasce com a tela: tocar duas vezes em "Pronto" grava uma corrida só. */
internal fun rotaNovaCorrida(passengerId: String = "") = "nova:${UUID.randomUUID()}:$passengerId"
internal const val ROTA_CHEGOU = "chegou"

/** Telas que abrem de mais de uma aba: a corrida, a escolha do motoqueiro, o motoqueiro, quem chegou e a corrida nova. */
@Composable
internal fun TelaDaCorrida(rota: String, moto: Moto, pilha: Pilha) {
    val id = rota.substringAfter(':')
    when (rota.substringBefore(':')) {
        "corrida" -> Corrida(id, moto, pilha)
        "quem" -> QuemVai(id, moto, pilha)
        "troca" -> Troca(id, moto, pilha)
        "motoqueiro" -> Motoqueiro(id, moto, pilha)
        "chegou" -> ChegouTela(
            fora = moto.drivers.filter { it.state == DriverState.AWAY },
            agora = moto.agora,
            zoneId = moto.zoneId,
            onChegou = {
                moto.acoes.arrived(it)
                pilha.voltar()
            },
            onNovo = { nome, telefone ->
                moto.acoes.saveDriver(null, nome, telefone, arriving = true)
                pilha.voltar()
            },
            onVoltar = pilha::voltar,
        )
        "nova" -> NovaCorrida(key = id.substringBefore(':'), passengerId = id.substringAfter(':'), moto, pilha)
        // Rota de uma versão antiga do app, guardada pelo Android: volta para a aba.
        else -> LaunchedEffect(rota) { pilha.fechar() }
    }
}

@Composable
private fun rememberRide(id: String, moto: Moto): Ride? {
    val ride by remember(id, moto.db) { moto.db.rides().rideFlow(id).map { it?.toRide() } }.collectAsState(initial = null)
    return ride
}

@Composable
private fun Vazio() = Box(Modifier.fillMaxSize().background(MotoCores.Fundo))

private val Ride.hasPersonalData: Boolean get() = (pickup + dropoff + passengerPhone + note).isNotBlank()

/** A corrida que precisa de motoqueiro mora na aba Base: é lá que a secretária vê o próximo passo. */
private fun mostrarNaBase(moto: Moto, pilha: Pilha) {
    pilha.fechar()
    moto.host.navigate(Destination.Tab(MainTab.BASE))
}

@Composable
private fun Corrida(id: String, moto: Moto, pilha: Pilha) {
    val ride = rememberRide(id, moto) ?: return Vazio()
    val acoes = moto.acoes
    // Quem já saiu da lista continua com nome na corrida antiga.
    val driver by remember(ride.driverId, ride.heldDriverId) {
        moto.db.rides().allDriversFlow().map { list -> list.firstOrNull { it.id == (ride.driverId ?: ride.heldDriverId) } }
    }.collectAsState(initial = null)
    val finished = ride.finishedAt
    CorridaTela(
        ride = ride,
        motoqueiro = driver?.let { row -> moto.drivers.firstOrNull { it.id == row.id } ?: Driver(row.id, row.name, row.phone, archived = row.archived) },
        zoneId = moto.zoneId,
        onWhats = { acoes.chat(ride.passengerPhone, ride.conversationId) },
        onLigar = { acoes.call(ride.passengerPhone) },
        onVoltou = {
            ride.driverId?.let(acoes::back)
            pilha.voltar()
        },
        onAvisarDeNovo = { acoes.tellPassenger(id) },
        onTrocar = { pilha.abrir("troca:$id") },
        onSalvar = { pickup, dropoff, cents -> acoes.editRide(id, pickup, dropoff, cents) },
        onCombinar = { cents, quando -> acoes.editRide(id, ride.pickup, ride.dropoff, cents, quando) },
        onCancelar = {
            acoes.cancel(id)
            pilha.voltar()
        },
        onEscolherMoto = { pilha.abrir("quem:$id") },
        onVoltar = pilha::voltar,
        onChamarAgora = {
            acoes.callNow(id)
            mostrarNaBase(moto, pilha)
        },
        onReabrir = if (ride.hasPersonalData && finished != null && moto.agora - finished < REOPEN_WINDOW_MS) ({ acoes.reopen(id) }) else null,
        onApagarDados = if (ride.isOver && ride.passengerId == null && ride.hasPersonalData) {
            { acoes.write(id) { it.eraseRide(id) } }
        } else {
            null
        },
    )
}

@Composable
private fun QuemVai(id: String, moto: Moto, pilha: Pilha) {
    val ride = rememberRide(id, moto) ?: return Vazio()
    val retrato = moto.retrato ?: return Vazio()
    var jaFalou by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val separados = retrato.rides.filter { it.id != id }.mapNotNull { it.heldDriverId }.toSet()
    val livres = moto.naFila.filter { it.id !in separados }
    QuemVaiTela(
        ride = ride,
        primeiro = livres.firstOrNull(),
        livres = livres,
        naRua = naRua(retrato).filter { (driver, _) -> driver.id !in separados },
        onEscolher = { driverId ->
            val driver = moto.drivers.firstOrNull { it.id == driverId }
            when {
                driver == null -> Unit
                driver.state != DriverState.AT_BASE -> {
                    moto.acoes.reserve(id, driverId)
                    mostrarNaBase(moto, pilha)
                }
                // Sem telefone não há mensagem para abrir: ela fala com ele ali no ponto.
                driver.phone.isBlank() -> jaFalou = driverId
                else -> {
                    moto.acoes.messageDriver(id, driverId)
                    mostrarNaBase(moto, pilha)
                }
            }
        },
        onVoltar = pilha::voltar,
        zoneId = moto.zoneId,
    )
    jaFalou?.let { driverId ->
        PerguntaSeFoiChamado(moto.drivers.firstOrNull { it.id == driverId }, "Você já falou com", onNao = { jaFalou = null }) {
            moto.acoes.called(id, driverId)
            mostrarNaBase(moto, pilha)
        }
    }
}

/** Abrir o WhatsApp do novo motoqueiro ainda não troca nada: só quando ela diz que mandou. */
@Composable
private fun Troca(id: String, moto: Moto, pilha: Pilha) {
    val ride = rememberRide(id, moto) ?: return Vazio()
    val retrato = moto.retrato ?: return Vazio()
    var escolhido by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val separados = retrato.rides.mapNotNull { it.heldDriverId }.toSet()
    QuemVaiTela(
        ride = ride,
        primeiro = null,
        livres = moto.naFila.filter { it.id !in separados },
        naRua = emptyList(),
        onEscolher = { driverId ->
            if (moto.drivers.firstOrNull { it.id == driverId }?.phone.isNullOrBlank()) {
                escolhido = driverId
            } else {
                moto.acoes.openDriverChat(id, driverId) { escolhido = driverId }
            }
        },
        onVoltar = pilha::voltar,
        zoneId = moto.zoneId,
        mostrarNaRua = false,
    )
    escolhido?.let { driverId ->
        val driver = moto.drivers.firstOrNull { it.id == driverId }
        val pergunta = if (driver?.phone.isNullOrBlank()) "Você já falou com" else "Você mandou a mensagem para"
        PerguntaSeFoiChamado(driver, pergunta, onNao = { escolhido = null }) {
            moto.acoes.swap(id, driverId)
            pilha.voltar()
        }
    }
}

@Composable
private fun PerguntaSeFoiChamado(driver: Driver?, pergunta: String, onNao: () -> Unit, onSim: () -> Unit) {
    val nome = driver?.name ?: return
    ConfirmacaoMoto(
        titulo = "$pergunta $nome?",
        mensagem = "Depois de confirmar, $nome fica na rua com esta corrida.",
        confirmar = "$nome foi chamado",
        perigo = false,
        onConfirmar = onSim,
        onCancelar = onNao,
    )
}

/** Começo e fim do dia, no relógio da base. */
internal fun limitesDoDia(day: LocalDate, zoneId: String): Pair<Long, Long> {
    val zone = safeZoneId(zoneId)
    return day.atStartOfDay(zone).toInstant().toEpochMilli() to day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

@Composable
private fun Motoqueiro(id: String, moto: Moto, pilha: Pilha) {
    val driver = moto.drivers.firstOrNull { it.id == id } ?: return Vazio()
    val acoes = moto.acoes
    val (from, to) = limitesDoDia(moto.hoje, moto.zoneId)
    val totals by remember(from) { moto.db.rides().totals(from, to) }.collectAsState(initial = emptyList())
    val fees by remember(from) { moto.db.rides().fees(moto.hoje.toString()) }.collectAsState(initial = emptyList())
    val total = totals.firstOrNull { it.driverId == id }
    val fee = fees.firstOrNull { it.driverId == id }
    val price = moto.settings.dailyFeeCents
    MotoqueiroTela(
        driver = driver,
        corridasHoje = total?.rides ?: 0,
        totalHojeCents = total?.totalCents ?: 0,
        diaria = if (price <= 0) null else DiariaUi(valorCents = fee?.cents ?: price, paga = fee != null),
        zoneId = moto.zoneId,
        tamanhoDaFila = moto.naFila.size,
        onPassarVez = { acoes.passTurn(id) },
        onSaiuDoPonto = { acoes.left(id) },
        onChegou = { acoes.arrived(id) },
        onVoltou = { acoes.back(id) },
        onMoverPara = { acoes.moveTo(id, it) },
        onReceberDiaria = { acoes.receiveFee(id, price) },
        onLigar = { acoes.call(driver.phone) },
        onSalvar = { nome, telefone -> acoes.saveDriver(id, nome, telefone) },
        onTirarDaLista = { acoes.archive(id, pilha::voltar) },
        onVoltar = pilha::voltar,
        onDesfazerDiaria = { acoes.undoFee(id) },
    )
}

@Composable
private fun NovaCorrida(key: String, passengerId: String, moto: Moto, pilha: Pilha) {
    var passageiro by remember(passengerId) { mutableStateOf<ClientEntity?>(null) }
    var pronto by remember(passengerId) { mutableStateOf(passengerId.isEmpty()) }
    LaunchedEffect(passengerId) {
        if (passengerId.isNotEmpty()) passageiro = moto.db.passengers().client(passengerId)?.takeIf { it.anonymizedAt == null }
        pronto = true
    }
    // O formulário guarda o que recebeu ao abrir: só abre depois de ler o passageiro.
    if (!pronto) return Vazio()
    val conhecido = passageiro
    NovaCorridaTela(
        places = moto.places,
        sugestaoDePreco = { origem, destino, quando ->
            Prices.quoteAddresses(
                origem,
                RideUnderstanding.address(origem, moto.places).place?.id.orEmpty(),
                destino,
                RideUnderstanding.address(destino, moto.places).place?.id.orEmpty(),
                quando ?: moto.agora,
                moto.places,
                moto.settings,
            )
        },
        inicial = NovaCorridaForm(
            pickup = conhecido?.savedAddress.orEmpty(),
            passengerName = conhecido?.name.orEmpty(),
            passengerPhone = conhecido?.phone.orEmpty(),
        ),
        agora = moto.agora,
        zoneId = moto.zoneId,
        aceitaEncomenda = moto.settings.acceptsParcels,
        onPronto = { form ->
            moto.acoes.create(form.toRequest(key, conhecido?.id, moto)) { rides ->
                val first = rides.firstOrNull()
                if (first?.status == RideStatus.WAITING) pilha.trocar("quem:${first.id}") else pilha.voltar()
            }
        },
        onVoltar = pilha::voltar,
    )
}

private fun NovaCorridaForm.toRequest(key: String, passengerId: String?, moto: Moto) = RideRequest(
    draft = RideDraft(
        kind = if (isParcel) RideKind.PARCEL else RideKind.PASSENGER,
        pickup = pickup,
        pickupPlaceId = RideUnderstanding.address(pickup, moto.places).place?.id.orEmpty(),
        dropoff = dropoff,
        dropoffPlaceId = RideUnderstanding.address(dropoff, moto.places).place?.id.orEmpty(),
        scheduledAt = scheduledAt,
        parcelWhat = parcelWhat,
        parcelReceiver = parcelReceiver,
        parcelPayer = parcelPayer,
        changeForCents = changeForCents,
    ),
    priceCents = priceCents,
    groupKey = key,
    passengerId = passengerId,
    name = passengerName,
    phone = passengerPhone,
    note = note,
)
