package com.barberflow.app.mototaxi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.ALERTS_OFF_TEXT
import com.barberflow.app.instalacao.blockedAlertsText
import com.barberflow.app.messaging.BlindWindowNotice
import com.barberflow.app.messaging.RobotAlertsState
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.mototaxi.data.RideStore
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackNotice
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.BaseSnapshot
import com.mototaxiemdia.core.DayHours
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.Place
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.RideStatus
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.delay

private const val CLOCK_TICK_MS = 15_000L
private const val UNDO_VISIBLE_MS = 10_000L

/** Telas abertas por cima da aba, da mais antiga para a de cima. Cada uma é um texto ("corrida:id"), para sobreviver à rotação. */
internal class Pilha(private val state: MutableState<List<String>>) {
    val topo: String? get() = state.value.lastOrNull()

    /** O segundo toque rápido no mesmo lugar não empilha a mesma tela duas vezes. */
    fun abrir(rota: String) {
        if (topo != rota) state.value += rota
    }

    fun trocar(rota: String) {
        state.value = state.value.dropLast(1) + rota
    }

    fun voltar() {
        state.value = state.value.dropLast(1)
    }

    fun fechar() {
        state.value = emptyList()
    }
}

/** O que toda tela da base lê, num lugar só. */
internal class Moto(
    val db: AppDatabase,
    val host: ScreenHost,
    val store: RideStore,
    val acoes: MotoAcoes,
    /** `null` até o banco responder: a tela não diz "nenhuma corrida" sem ter lido. */
    val retrato: BaseSnapshot?,
    /** Ajustes já lidos do banco: antes disso os campos abririam vazios e salvar apagaria o que havia. */
    val lido: Boolean,
    val settings: BaseSettings,
    val hours: List<DayHours>,
    val places: List<Place>,
    val agora: Long,
) {
    val zoneId: String get() = settings.zoneId
    val drivers: List<Driver> get() = retrato?.drivers.orEmpty()
    val naFila: List<Driver> = drivers.filter { it.state == DriverState.AT_BASE }.sortedBy { it.place }
    val hoje: LocalDate = Instant.ofEpochMilli(agora).atZone(safeZoneId(settings.zoneId)).toLocalDate()
}

@Composable
internal fun rememberMoto(db: AppDatabase, host: ScreenHost): Moto {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(db) { RideStore(db) }
    val warn = remember { mutableStateOf<(String) -> Unit>({}) }
    warn.value = { message -> host.execute { throw FeedbackNotice(message) } }
    val acoes = remember(db, context) { MotoAcoes(db, context, scope, warn = { warn.value(it) }) }
    val retrato by remember(store) { store.snapshot }.collectAsState(initial = null)
    val settings by remember(store) { store.settings }.collectAsState(initial = null)
    val hours by remember(store) { store.hours }.collectAsState(initial = null)
    val places by remember(store) { store.places }.collectAsState(initial = null)
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Corrida que acabou de entrar não pode parecer pedida "no futuro".
    LaunchedEffect(retrato) {
        while (true) {
            agora = System.currentTimeMillis()
            delay(CLOCK_TICK_MS)
        }
    }
    return Moto(
        db, host, store, acoes, retrato,
        lido = listOf(retrato, settings, hours, places).none { it == null },
        settings = settings ?: BaseSettings(),
        hours = hours.orEmpty(),
        places = places.orEmpty(),
        agora = agora,
    )
}

/** Aba com as telas que abrem por cima dela, o voltar do Android e o "Desfazer" do último toque. */
@Composable
internal fun AbaMoto(
    moto: Moto,
    mostraDesfazerSozinha: Boolean = false,
    // Pedido para mostrar a raiz da aba (o cartão de quem espera): fecha o que estava por cima e avisa que atendeu.
    raizPedida: Boolean = false,
    onRaiz: () -> Unit = {},
    outraTela: @Composable (rota: String, pilha: Pilha) -> Boolean = { _, _ -> false },
    aba: @Composable (Pilha) -> Unit,
) {
    val state = rememberSaveable { mutableStateOf(emptyList<String>()) }
    // O aviso tocado com a aba guardada: ela volta com a pilha antiga, e só o número do pedido já atendido conta a diferença.
    var pedidoVisto by rememberSaveable { mutableIntStateOf(moto.host.tabRequest) }
    if (moto.host.tabRequest > pedidoVisto) {
        pedidoVisto = moto.host.tabRequest
        state.value = emptyList()
    }
    val pilha = remember(state) { Pilha(state) }
    LaunchedEffect(raizPedida) {
        if (raizPedida) {
            pilha.fechar()
            onRaiz()
        }
    }
    val topo = pilha.topo
    val onSubtela = moto.host.onSubtela
    DisposableEffect(topo != null) {
        onSubtela(topo != null)
        onDispose { onSubtela(false) }
    }
    BackHandler(enabled = topo != null) { pilha.voltar() }
    val step = moto.acoes.undoStep
    LaunchedEffect(step) {
        if (step != null) {
            delay(UNDO_VISIBLE_MS)
            moto.acoes.dismissUndo(step)
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (topo == null) aba(pilha) else if (!outraTela(topo, pilha)) TelaDaCorrida(topo, moto, pilha)
        if (step != null && (topo != null || !mostraDesfazerSozinha)) {
            BarraDesfazer(
                mensagem = step.message,
                onDesfazer = moto.acoes::undo,
                enabled = moto.acoes.busy.isEmpty(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

internal fun faixaDoRobo(robot: RobotStatus?): RoboFaixa = when {
    robot == null -> RoboFaixa("Conferindo o robô…", ligado = false)
    robot.isActive -> RoboFaixa("Robô respondendo no WhatsApp", ligado = true)
    robot.soFaltaLigar -> RoboFaixa("Robô desligado. Toque para ligar", ligado = false)
    else -> RoboFaixa("O robô não está respondendo. Toque para ver o que falta", ligado = false)
}

/** Tudo pronto, só a chave está desligada: um toque resolve. */
internal val RobotStatus.soFaltaLigar: Boolean get() = paused && copy(paused = false).isActive

/**
 * O que o celular não vai avisar, com a mesma frase do Funcionamento. "Passageiros sem resposta" fica de fora: a pessoa pode ter
 * desligado esse de propósito, e a Base não insiste.
 */
internal fun avisosDesligados(robot: RobotStatus?): String? {
    if (robot?.isActive != true) return null
    return when (val avisos = robot.effectiveAlertsState) {
        RobotAlertsState.Enabled -> null
        RobotAlertsState.StopAlertsOff -> ALERTS_OFF_TEXT
        is RobotAlertsState.ChannelsOff -> avisos.channelNames.filter { it != BlindWindowNotice.CHANNEL_NAME }.ifEmpty { null }?.let(::blockedAlertsText)
    }
}

internal fun baseUi(moto: Moto, robot: RobotStatus?, esperandoResposta: Int, versaoNova: Boolean = false): BaseUi {
    val retrato = moto.retrato ?: BaseSnapshot(emptyList(), emptyList())
    val rides = retrato.rides
    val precisando = rides.filter { it.status == RideStatus.WAITING || it.status == RideStatus.QUOTE }
    val aberta = rides.filter { it.status != RideStatus.DONE && it.status != RideStatus.CANCELLED }
    return BaseUi(
        robo = faixaDoRobo(robot),
        precisando = precisando,
        naRua = naRua(retrato),
        livres = moto.naFila,
        drivers = retrato.drivers,
        vezDe = QueueRules.turns(retrato),
        avisos = aberta.filter { it.passengerNoticePending && it.cancelAskedAt == null && !it.correctionPending },
        correcoes = rides.filter { it.correctionPending },
        cancelamentos = aberta.filter { it.cancelAskedAt != null },
        esperandoResposta = esperandoResposta,
        agora = moto.agora,
        zoneId = moto.zoneId,
        ocupado = moto.acoes.busy,
        desfazer = moto.acoes.undoStep?.message,
        avisosDesligados = avisosDesligados(robot),
        faltaPreco = moto.settings.normalPriceCents <= 0,
        versaoNova = versaoNova,
    )
}

internal fun naRua(retrato: BaseSnapshot) = retrato.drivers
    .filter { it.state == DriverState.ON_ROAD }
    .sortedBy { it.since }
    .map { driver -> driver to retrato.rides.firstOrNull { it.status == RideStatus.ON_ROAD && it.driverId == driver.id } }
