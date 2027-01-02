package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.RapidTapGuard
import com.barberflow.app.update.UPDATE_BANNER_TITLE
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.needsWhen
import kotlinx.coroutines.launch

data class RoboFaixa(
    val texto: String,
    val ligado: Boolean,
)

data class BaseUi(
    val robo: RoboFaixa,
    val precisando: List<Ride>,
    val naRua: List<Pair<Driver, Ride?>>,
    val livres: List<Driver>,
    val drivers: List<Driver>,
    val vezDe: Map<String, Driver?>,
    val avisos: List<Ride>,
    val correcoes: List<Ride>,
    val cancelamentos: List<Ride>,
    val esperandoResposta: Int,
    val agora: Long,
    val zoneId: String,
    val ocupado: Set<String> = emptySet(),
    val desfazer: String? = null,
    /** O robô responde, mas o celular não vai avisar de alguma coisa: a frase diz de quê. */
    val avisosDesligados: String? = null,
    /** A base não disse o preço normal: o passageiro de bairro fora da lista fica sem valor. */
    val faltaPreco: Boolean = false,
    val versaoNova: Boolean = false,
)

data class BaseToques(
    val onRobo: () -> Unit = {},
    val onLigarAvisos: () -> Unit = {},
    val onFaltaPreco: () -> Unit = {},
    val onVersaoNova: () -> Unit = {},
    val onNovaCorrida: () -> Unit = {},
    val onAbrirCorrida: (String) -> Unit = {},
    val onWhatsMotoqueiro: (rideId: String, driverId: String) -> Unit = { _, _ -> },
    val onJaFalei: (rideId: String, driverId: String) -> Unit = { _, _ -> },
    val onFoiChamado: (rideId: String, driverId: String) -> Unit = { _, _ -> },
    val onAindaNao: (rideId: String) -> Unit = {},
    val onMandarOutro: (rideId: String) -> Unit = {},
    val onAvisarPassageiro: (rideId: String) -> Unit = {},
    val onNaoPrecisaAvisar: (rideId: String) -> Unit = {},
    val onCorrigir: (rideId: String) -> Unit = {},
    val onCorrigido: (rideId: String) -> Unit = {},
    val onCancelarPedido: (rideId: String) -> Unit = {},
    val onManterCorrida: (rideId: String) -> Unit = {},
    val onVoltou: (driverId: String) -> Unit = {},
    val onAbrirMotoqueiro: (String) -> Unit = {},
    val onChegou: () -> Unit = {},
    val onResponder: () -> Unit = {},
    val onDesfazer: () -> Unit = {},
)

@Composable
fun BaseTela(
    ui: BaseUi,
    toques: BaseToques,
    modifier: Modifier = Modifier,
) {
    val driversById = remember(ui.drivers, ui.livres, ui.naRua) {
        buildMap<String, Driver> {
            ui.drivers.forEach { put(it.id, it) }
            ui.livres.forEach { put(it.id, it) }
            ui.naRua.forEach { (d, _) -> put(d.id, d) }
        }
    }
    // Emenda 4: pedido de cancelamento sobe em destaque em qualquer situação aberta, não só ON_ROAD.
    val cancelamentosAbertos = remember(ui.cancelamentos, ui.precisando) {
        (ui.cancelamentos + ui.precisando.filter { it.cancelAskedAt != null }).distinctBy { it.id }
    }
    val heldByDriver = remember(ui.precisando, cancelamentosAbertos) {
        buildMap<String, Ride> {
            (ui.precisando + cancelamentosAbertos).forEach { ride ->
                val held = ride.heldDriverId
                if (held != null && !containsKey(held)) put(held, ride)
            }
        }
    }
    val precisandoOrdenadas = remember(ui.precisando, driversById) {
        // Com pedido de cancelar, a corrida já está em destaque no alto: dois cartões dariam dois caminhos.
        val abertas = ui.precisando.filter { it.cancelAskedAt == null }
        val prioritarias = abertas.filter { isPrioritariaNoTopo(it, driversById) }
        val restantes = abertas.filterNot { isPrioritariaNoTopo(it, driversById) }
        prioritarias + restantes
    }
    // O número da espera vem da hora do pedido, não do lugar na tela. Quem já tem motoqueiro separado não conta.
    val lugarNaEspera = remember(precisandoOrdenadas) {
        precisandoOrdenadas.filter { it.heldDriverId == null }
            .sortedWith(QueueRules.WAITING_ORDER)
            .mapIndexed { i, ride -> ride.id to i + 1 }.toMap()
    }
    var verTodas by rememberSaveable { mutableStateOf(false) }
    val visiveis = if (verTodas) precisandoOrdenadas else precisandoOrdenadas.take(CORRIDAS_A_VISTA)
    val escondidas = precisandoOrdenadas.size - CORRIDAS_A_VISTA
    val lista = rememberLazyListState()
    val escopo = rememberCoroutineScope()
    val density = LocalDensity.current
    val colunasNaRua = if (density.fontScale >= 1.35f) 1 else 2
    val linhasNaRua = remember(ui.naRua, colunasNaRua) { ui.naRua.chunked(colunasNaRua) }

    // Posição dos títulos "NA RUA" e "LIVRES" na lista, para os atalhos: conta tudo o que vem antes deles.
    val inicioNaRua = 2 + listOf(ui.avisosDesligados != null, ui.faltaPreco, ui.versaoNova, ui.esperandoResposta > 0).count { it } +
        cancelamentosAbertos.size + ui.correcoes.size + ui.avisos.size + 1 +
        if (precisandoOrdenadas.isEmpty()) 1 else visiveis.size + (if (precisandoOrdenadas.size > 1) 1 else 0) + (if (escondidas > 0) 1 else 0)
    val inicioLivres = inicioNaRua + 1 + maxOf(1, linhasNaRua.size)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = lista,
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 24.dp,
                top = 8.dp,
                bottom = if (ui.desfazer != null) 96.dp else 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "cabecalho") {
                CabecalhoDeAba(
                    titulo = "Base",
                    botao = "+ Nova corrida",
                    onBotao = toques.onNovaCorrida,
                )
            }
            item(key = "robo") {
                FaixaDoRobo(robo = ui.robo, onClick = toques.onRobo)
            }
            if (ui.avisosDesligados != null) {
                item(key = "avisos_desligados") {
                    FaixaDoRobo(RoboFaixa("${ui.avisosDesligados.trimEnd('.')}. Toque para ligar", ligado = false), onClick = toques.onLigarAvisos)
                }
            }
            if (ui.faltaPreco) {
                item(key = "falta_preco") {
                    FaixaDoRobo(RoboFaixa("Falta o preço da corrida. Toque para colocar", ligado = false), onClick = toques.onFaltaPreco)
                }
            }
            if (ui.versaoNova) {
                item(key = "versao_nova") {
                    FaixaDoRobo(RoboFaixa("$UPDATE_BANNER_TITLE. Toque para ver", ligado = true), onClick = toques.onVersaoNova)
                }
            }
            if (ui.esperandoResposta > 0) {
                item(key = "esperando_resposta") {
                    FaixaEsperandoResposta(
                        quantidade = ui.esperandoResposta,
                        onClick = toques.onResponder,
                    )
                }
            }
            items(cancelamentosAbertos, key = { "cancel_${it.id}" }) { ride ->
                CartaoCancelamento(
                    ride = ride,
                    driver = driversById[ride.driverId ?: ride.heldDriverId],
                    busy = ride.id in ui.ocupado,
                    onCancelar = { toques.onCancelarPedido(ride.id) },
                    onManter = { toques.onManterCorrida(ride.id) },
                )
            }
            items(ui.correcoes, key = { "corr_${it.id}" }) { ride ->
                CartaoCorrecao(
                    ride = ride,
                    busy = ride.id in ui.ocupado,
                    onWhats = { toques.onCorrigir(ride.id) },
                    onJaAvisei = { toques.onCorrigido(ride.id) },
                )
            }
            items(ui.avisos, key = { "aviso_${it.id}" }) { ride ->
                CartaoAvisoPassageiro(
                    ride = ride,
                    driver = driversById[ride.driverId],
                    busy = ride.id in ui.ocupado,
                    onWhats = { toques.onAvisarPassageiro(ride.id) },
                    onNaoPrecisa = { toques.onNaoPrecisaAvisar(ride.id) },
                )
            }

            item(key = "rotulo_precisando") {
                val titulo = if (precisandoOrdenadas.isEmpty()) {
                    "PRECISANDO DE MOTO"
                } else {
                    "PRECISANDO DE MOTO: ${precisandoOrdenadas.size}"
                }
                Rotulo(titulo, modifier = Modifier.padding(top = 6.dp))
            }
            if (precisandoOrdenadas.isEmpty()) {
                item(key = "precisando_vazio") {
                    CartaoVazio("Nenhuma corrida esperando. Quando alguém pedir ou você tocar em + Nova corrida, aparece aqui.")
                }
            } else {
                if (precisandoOrdenadas.size > 1) {
                    item(key = "atalhos") {
                        BotoesResponsivos(
                            primeiro = { mod ->
                                BotaoContorno("Ver na rua (${ui.naRua.size})", { escopo.launch { lista.animateScrollToItem(inicioNaRua) } }, mod)
                            },
                            segundo = { mod ->
                                BotaoContorno("Ver livres (${ui.livres.size})", { escopo.launch { lista.animateScrollToItem(inicioLivres) } }, mod)
                            },
                        )
                    }
                }
                items(visiveis, key = { "prec_${it.id}" }) { ride ->
                    CartaoCorridaGrande(
                        ride = ride,
                        lugarNaEspera = lugarNaEspera[ride.id].takeIf { precisandoOrdenadas.size > 1 },
                        heldDriver = ride.heldDriverId?.let { driversById[it] },
                        turnDriver = ui.vezDe[ride.id],
                        ehPrimeiroDaFila = ui.vezDe[ride.id]?.id == ui.livres.firstOrNull { it.id !in heldByDriver }?.id,
                        agora = ui.agora,
                        zoneId = ui.zoneId,
                        ocupado = ui.ocupado,
                        toques = toques,
                    )
                }
                if (escondidas > 0) {
                    item(key = "ver_mais") {
                        val texto = when {
                            verTodas -> "Mostrar só as $CORRIDAS_A_VISTA primeiras"
                            escondidas == 1 -> "Ver mais 1 corrida esperando"
                            else -> "Ver mais $escondidas corridas esperando"
                        }
                        BotaoContorno(texto, { verTodas = !verTodas }, Modifier.fillMaxWidth())
                    }
                }
            }

            item(key = "rotulo_na_rua") {
                val titulo = if (ui.naRua.isEmpty()) "NA RUA" else "NA RUA: ${ui.naRua.size}"
                Rotulo(titulo, modifier = Modifier.padding(top = 6.dp))
            }
            if (ui.naRua.isEmpty()) {
                item(key = "na_rua_vazio") {
                    CartaoVazio("Nenhum motoqueiro na rua agora.")
                }
            } else {
                items(
                    items = linhasNaRua,
                    key = { par -> "rua_${par.joinToString("_") { it.first.id }}" },
                ) { linha ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        linha.forEach { (driver, ride) ->
                            CartaoNaRua(
                                driver = driver,
                                ride = ride,
                                zoneId = ui.zoneId,
                                busy = driver.id in ui.ocupado || (ride != null && ride.id in ui.ocupado),
                                onVoltou = { toques.onVoltou(driver.id) },
                                onAbrir = { toques.onAbrirMotoqueiro(driver.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (colunasNaRua == 2 && linha.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            item(key = "rotulo_livres") {
                val tapGuard = remember { RapidTapGuard() }
                AoLadoOuEmbaixo(
                    principal = { Rotulo("LIVRES, NA ORDEM") },
                    lateral = {
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .clickable(role = Role.Button) { tapGuard.tap(toques.onChegou) }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Text(
                                text = "+ Chegou alguém",
                                color = MotoCores.Texto,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    vao = 8.dp,
                )
            }
            if (ui.livres.isEmpty()) {
                item(key = "livres_vazio") {
                    CartaoVazio("Nenhum motoqueiro livre no ponto. Toque em + Chegou alguém quando chegar.")
                }
            } else {
                itemsIndexed(ui.livres, key = { _, driver -> "livre_${driver.id}" }) { index, driver ->
                    val holdingRide = heldByDriver[driver.id]
                    val situacao = when {
                        holdingRide != null && holdingRide.askedAt != null -> "chamando"
                        holdingRide != null -> "reservado para ${nomePassageiro(holdingRide)}"
                        driver.place == 1 || index == 0 -> "é a vez"
                        else -> null
                    }
                    LinhaLivre(
                        driver = driver,
                        posicao = driver.place ?: (index + 1),
                        ehPrimeiro = driver.place == 1 || index == 0,
                        situacao = situacao,
                        onClick = { toques.onAbrirMotoqueiro(driver.id) },
                    )
                }
            }
        }

        if (ui.desfazer != null) {
            BarraDesfazer(
                mensagem = ui.desfazer,
                onDesfazer = toques.onDesfazer,
                enabled = ui.ocupado.isEmpty(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

/** Quantas corridas esperando a tela abre de uma vez; as outras ficam atrás de um botão, para a rua e os livres não sumirem. */
private const val CORRIDAS_A_VISTA = 3

private fun isPrioritariaNoTopo(ride: Ride, driversById: Map<String, Driver>): Boolean {
    val held = ride.heldDriverId?.let { driversById[it] } ?: return false
    return ride.askedAt != null || held.state == DriverState.AT_BASE
}

@Composable
private fun FaixaDoRobo(robo: RoboFaixa, onClick: () -> Unit) {
    val tapGuard = remember { RapidTapGuard() }
    val fundo = if (robo.ligado) MotoCores.VerdeFundo else MotoCores.AmareloClaro
    val bolinha = if (robo.ligado) MotoCores.VerdePonto else MotoCores.Erro
    val textoCor = if (robo.ligado) MotoCores.VerdeTexto else MotoCores.Texto
    Surface(
        onClick = { tapGuard.tap(onClick) },
        shape = RoundedCornerShape(12.dp),
        color = fundo,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(bolinha),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = robo.texto,
                color = textoCor,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = textoCor,
            )
        }
    }
}

@Composable
private fun FaixaEsperandoResposta(quantidade: Int, onClick: () -> Unit) {
    val tapGuard = remember { RapidTapGuard() }
    val texto = if (quantidade == 1) {
        "1 pessoa esperando você responder"
    } else {
        "$quantidade pessoas esperando você responder"
    }
    Surface(
        onClick = { tapGuard.tap(onClick) },
        shape = RoundedCornerShape(12.dp),
        color = MotoCores.AmareloClaro,
        border = BorderStroke(1.5.dp, MotoCores.Amarelo),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = texto,
                color = MotoCores.Texto,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MotoCores.Texto,
            )
        }
    }
}

@Composable
private fun CartaoCancelamento(
    ride: Ride,
    driver: Driver?,
    busy: Boolean,
    onCancelar: () -> Unit,
    onManter: () -> Unit,
) {
    val passageiro = nomePassageiro(ride)
    val mensagem = when {
        ride.status == RideStatus.ON_ROAD && driver != null ->
            "$passageiro desistiu, e ${driver.name} já foi chamado"
        ride.askedAt != null && driver != null ->
            "$passageiro desistiu, e ${driver.name} está sendo chamado"
        else -> "$passageiro pediu para cancelar a corrida"
    }
    Cartao(fundo = MotoCores.ErroFundo, borda = MotoCores.Erro, larguraBorda = 1.5.dp) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = mensagem,
                color = MotoCores.Texto,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${ride.pickup} para ${ride.dropoff}",
                color = MotoCores.Cinza,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            BotoesResponsivos(
                primeiro = { mod ->
                    BotaoPerigo(texto = "Cancelar a corrida", onClick = onCancelar, modifier = mod, enabled = !busy)
                },
                segundo = { mod ->
                    BotaoContorno(texto = "Manter", onClick = onManter, modifier = mod, enabled = !busy)
                },
                pesoPrimeiro = 1.3f,
                pesoSegundo = 0.9f,
            )
        }
    }
}

@Composable
private fun CartaoCorrecao(
    ride: Ride,
    busy: Boolean,
    onWhats: () -> Unit,
    onJaAvisei: () -> Unit,
) {
    val passageiro = nomePassageiro(ride)
    val dito = ride.toldDriverName?.trim().orEmpty()
    val mensagem = if (dito.isNotEmpty()) {
        "Avise $passageiro: o robô tinha dito que $dito foi"
    } else {
        "Avise $passageiro sobre a mudança na corrida"
    }
    Cartao(fundo = MotoCores.AmareloClaro, borda = MotoCores.Erro, larguraBorda = 1.5.dp) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = mensagem,
                color = MotoCores.Texto,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Bold,
            )
            BotoesResponsivos(
                primeiro = { mod ->
                    BotaoPrincipal(texto = "WhatsApp de $passageiro", onClick = onWhats, modifier = mod, enabled = !busy)
                },
                segundo = { mod ->
                    BotaoContorno(texto = "Já avisei", onClick = onJaAvisei, modifier = mod, enabled = !busy)
                },
                pesoPrimeiro = 1.3f,
                pesoSegundo = 0.9f,
            )
        }
    }
}

@Composable
private fun CartaoAvisoPassageiro(
    ride: Ride,
    driver: Driver?,
    busy: Boolean,
    onWhats: () -> Unit,
    onNaoPrecisa: () -> Unit,
) {
    val passageiro = nomePassageiro(ride)
    val mensagem = if (driver != null) {
        "Falta avisar $passageiro que ${driver.name} foi"
    } else {
        "Falta avisar $passageiro sobre a corrida"
    }
    Cartao(fundo = MotoCores.AmareloClaro, borda = null) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = mensagem,
                color = MotoCores.Texto,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Bold,
            )
            BotoesResponsivos(
                primeiro = { mod ->
                    BotaoPrincipal(texto = "WhatsApp de $passageiro", onClick = onWhats, modifier = mod, enabled = !busy)
                },
                segundo = { mod ->
                    BotaoContorno(texto = "Não precisa", onClick = onNaoPrecisa, modifier = mod, enabled = !busy)
                },
                pesoPrimeiro = 1.4f,
                pesoSegundo = 0.9f,
            )
        }
    }
}

@Composable
private fun CartaoCorridaGrande(
    ride: Ride,
    /** 1 = pediu primeiro; null = é a única, ou já tem motoqueiro separado. */
    lugarNaEspera: Int?,
    heldDriver: Driver?,
    turnDriver: Driver?,
    ehPrimeiroDaFila: Boolean,
    agora: Long,
    zoneId: String,
    ocupado: Set<String>,
    toques: BaseToques,
) {
    val openGuard = remember { RapidTapGuard() }
    val otherGuard = remember { RapidTapGuard() }
    val rideBusy = ride.id in ocupado
    val passageiro = nomePassageiro(ride)
    val titulo = ride.passengerName.trim().ifEmpty { "Corrida ${ride.number}" }
    val tempo = haQuantoTempo(ride.createdAt, agora)
    val pediuTexto = if (tempo == "agora") "pediu agora" else "pediu $tempo"

    Cartao(fundo = MotoCores.Branco, borda = MotoCores.Amarelo, larguraBorda = 2.5.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { openGuard.tap { toques.onAbrirCorrida(ride.id) } }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (lugarNaEspera != null) {
                Text(
                    text = "${lugarNaEspera}ª da espera",
                    color = MotoCores.Texto,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MotoCores.Amarelo)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            AoLadoOuEmbaixo(
                principal = {
                    Text(
                        text = titulo,
                        color = MotoCores.Texto,
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                },
                lateral = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = pediuTexto,
                            color = MotoCores.Cinza,
                            fontSize = 13.sp,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MotoCores.Cinza,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                vao = 8.dp,
                vaoEmbaixo = 2.dp,
            )
            if (ride.kind == RideKind.PARCEL) {
                Text(
                    text = if (ride.parcelWhat.isBlank()) "📦 Encomenda" else "📦 Encomenda: ${ride.parcelWhat}",
                    color = MotoCores.Texto,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            AoLadoOuEmbaixo(
                principal = { Rota(de = ride.pickup, para = ride.dropoff) },
                lateral = {
                    Text(
                        text = ride.priceCents?.let(::dinheiro) ?: "Combinar",
                        color = MotoCores.Texto,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                vao = 12.dp,
                vaoEmbaixo = 6.dp,
            )
            DetalhesExtrasDaCorrida(ride = ride, agora = agora, zoneId = zoneId)
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            thickness = 1.dp,
            color = MotoCores.Borda,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                ride.status == RideStatus.QUOTE -> {
                    Text(
                        text = if (ride.needsWhen) "Combine o dia e o valor com $passageiro" else "Combine o valor com $passageiro",
                        color = MotoCores.Texto,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    BotaoPrincipal(
                        texto = "Combinar valor",
                        onClick = { toques.onAbrirCorrida(ride.id) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !rideBusy,
                    )
                }

                ride.askedAt != null && heldDriver != null -> {
                    val busy = rideBusy || heldDriver.id in ocupado
                    Text(
                        text = "Você mandou a mensagem para ${heldDriver.name}?",
                        color = MotoCores.Texto,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    BotoesResponsivos(
                        primeiro = { mod ->
                            BotaoPrincipal(
                                texto = "${heldDriver.name} foi chamado",
                                onClick = { toques.onFoiChamado(ride.id, heldDriver.id) },
                                modifier = mod,
                                enabled = !busy,
                            )
                        },
                        segundo = { mod ->
                            BotaoContorno(
                                texto = "Ainda não",
                                onClick = { toques.onAindaNao(ride.id) },
                                modifier = mod,
                                enabled = !busy,
                            )
                        },
                        pesoPrimeiro = 1.35f,
                        pesoSegundo = 0.9f,
                    )
                }

                heldDriver != null && heldDriver.state != DriverState.AT_BASE -> {
                    Text(
                        text = "Reservada para ${heldDriver.name}, que ainda está na rua",
                        color = MotoCores.Texto,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    BotaoContorno(
                        texto = "Mandar outro",
                        onClick = { toques.onMandarOutro(ride.id) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !rideBusy,
                    )
                }

                else -> {
                    val alvo = if (heldDriver != null && heldDriver.state == DriverState.AT_BASE) {
                        heldDriver
                    } else {
                        turnDriver
                    }
                    if (alvo != null) {
                        val busy = rideBusy || alvo.id in ocupado
                        val chamada = when {
                            heldDriver != null && heldDriver.id == alvo.id -> "Reservada para ${alvo.name}"
                            ehPrimeiroDaFila -> "É a vez de ${alvo.name}"
                            else -> "O próximo da fila é ${alvo.name}"
                        }
                        AoLadoOuEmbaixo(
                            principal = {
                                Text(
                                    text = chamada,
                                    color = MotoCores.Texto,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            },
                            lateral = {
                                Box(
                                    modifier = Modifier
                                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                        .clickable(enabled = !busy, role = Role.Button) {
                                            if (!busy) otherGuard.tap { toques.onMandarOutro(ride.id) }
                                        }
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.CenterEnd,
                                ) {
                                    Text(
                                        text = "Mandar outro",
                                        color = if (busy) MotoCores.Cinza else MotoCores.Texto,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        textDecoration = TextDecoration.Underline,
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            vao = 8.dp,
                        )
                        if (alvo.phone.isNotBlank()) {
                            BotoesResponsivos(
                                primeiro = { mod ->
                                    BotaoPrincipal(
                                        texto = "WhatsApp de ${alvo.name}",
                                        onClick = { toques.onWhatsMotoqueiro(ride.id, alvo.id) },
                                        modifier = mod,
                                        enabled = !busy,
                                    )
                                },
                                segundo = { mod ->
                                    BotaoContorno(
                                        texto = "Já falei com ele",
                                        onClick = { toques.onJaFalei(ride.id, alvo.id) },
                                        modifier = mod,
                                        enabled = !busy,
                                    )
                                },
                                pesoPrimeiro = 1.2f,
                                pesoSegundo = 1f,
                            )
                        } else {
                            BotaoPrincipal(
                                texto = "Já falei com ele",
                                onClick = { toques.onJaFalei(ride.id, alvo.id) },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy,
                            )
                        }
                    } else {
                        Text(
                            text = "Nenhum motoqueiro livre",
                            color = MotoCores.Texto,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        BotaoContorno(
                            texto = "Mandar outro",
                            onClick = { toques.onMandarOutro(ride.id) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !rideBusy,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetalhesExtrasDaCorrida(ride: Ride, agora: Long, zoneId: String) {
    val linhas = remember(ride, agora, zoneId) {
        buildList {
            ride.scheduledAt?.let { add("Hora marcada: ${horaMarcadaTexto(it, agora, zoneId)}") }
            if (ride.kind == RideKind.PARCEL) {
                if (ride.parcelReceiver.isNotBlank()) add("Quem recebe: ${ride.parcelReceiver}")
                ride.parcelPayer?.let { add("Quem paga: ${quemPagaTexto(it)}") }
            }
            ride.changeForCents?.let { add("Troco para ${dinheiro(it)}") }
            if (ride.note.isNotBlank()) {
                add(ride.note)
            }
        }
    }
    if (linhas.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            linhas.forEach { texto ->
                Text(
                    text = texto,
                    color = MotoCores.Cinza,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

@Composable
private fun CartaoNaRua(
    driver: Driver,
    ride: Ride?,
    zoneId: String,
    busy: Boolean,
    onVoltou: () -> Unit,
    onAbrir: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val openGuard = remember { RapidTapGuard() }
    val saiu = "saiu ${hora(ride?.calledAt ?: driver.since, zoneId)}"
    val detalhe = if (ride != null && ride.dropoff.isNotBlank()) "$saiu, ${ride.dropoff}" else saiu
    Cartao(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { openGuard.tap(onAbrir) }
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = driver.name,
                    color = MotoCores.Texto,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = detalhe,
                    color = MotoCores.Cinza,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            // Emenda 14: "Voltou" sempre com no mínimo 48 dp de altura.
            BotaoPreto(
                texto = "Voltou",
                onClick = onVoltou,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                enabled = !busy,
            )
        }
    }
}

@Composable
private fun LinhaLivre(
    driver: Driver,
    posicao: Int,
    ehPrimeiro: Boolean,
    situacao: String?,
    onClick: () -> Unit,
) {
    val tapGuard = remember { RapidTapGuard() }
    Surface(
        onClick = { tapGuard.tap(onClick) },
        shape = RoundedCornerShape(14.dp),
        color = MotoCores.Branco,
        border = BorderStroke(1.dp, MotoCores.Borda),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (ehPrimeiro) MotoCores.Amarelo else MotoCores.Neutro),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = posicao.toString(),
                    color = MotoCores.Texto,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(12.dp))
            AoLadoOuEmbaixo(
                principal = {
                    Text(
                        text = driver.name,
                        color = MotoCores.Texto,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = if (ehPrimeiro) FontWeight.Bold else FontWeight.Medium,
                    )
                },
                lateral = {
                    if (!situacao.isNullOrBlank()) {
                        Text(
                            text = situacao,
                            color = if (situacao == "é a vez" || situacao == "chamando") MotoCores.Texto else MotoCores.Cinza,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
                modifier = Modifier.weight(1f),
                vao = 8.dp,
                vaoEmbaixo = 2.dp,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MotoCores.Cinza,
            )
        }
    }
}

@Composable
private fun CartaoVazio(mensagem: String) {
    Cartao(fundo = MotoCores.Branco, borda = MotoCores.Borda) {
        Text(
            text = mensagem,
            color = MotoCores.Cinza,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(14.dp),
        )
    }
}
