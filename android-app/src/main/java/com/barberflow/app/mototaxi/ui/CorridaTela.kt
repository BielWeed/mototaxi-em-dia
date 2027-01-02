package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.shell.ScreenColumn
import com.barberflow.app.ui.shell.SubHeader
import com.mototaxiemdia.core.AgreedWhen
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.needsWhen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CorridaTela(
    ride: Ride,
    motoqueiro: Driver?,
    zoneId: String,
    onWhats: () -> Unit,
    onLigar: () -> Unit,
    onVoltou: () -> Unit,
    onAvisarDeNovo: () -> Unit,
    onTrocar: () -> Unit,
    onSalvar: (pickup: String, dropoff: String, priceCents: Long?) -> Unit,
    onCancelar: () -> Unit,
    onEscolherMoto: () -> Unit,
    onVoltar: () -> Unit,
    onChamarAgora: () -> Unit = {},
    /** null = já não faz sentido reabrir (a corrida acabou há muito tempo). */
    onReabrir: (() -> Unit)? = null,
    /** null = a corrida é de um passageiro cadastrado (apaga-se por lá), está aberta ou já não tem dados. */
    onApagarDados: (() -> Unit)? = null,
    /** O valor e o dia combinados, juntos: só quando o passageiro falou de dia ou hora e o robô não fechou a data. */
    onCombinar: (priceCents: Long, quando: AgreedWhen) -> Unit = { _, _ -> },
    relogio: () -> Long = System::currentTimeMillis,
    modifier: Modifier = Modifier,
) {
    var valorCombinado by rememberSaveable(ride.id) { mutableStateOf("") }
    var erroCombinado by rememberSaveable(ride.id) { mutableStateOf<String?>(null) }
    var quando by rememberSaveable(ride.id) { mutableStateOf<Quando?>(null) }
    var diaTexto by rememberSaveable(ride.id) { mutableStateOf("") }
    var horaTexto by rememberSaveable(ride.id) { mutableStateOf("") }
    var erroQuando by rememberSaveable(ride.id) { mutableStateOf<String?>(null) }
    var abrirEditar by rememberSaveable(ride.id) { mutableStateOf(false) }
    var pickupEdit by rememberSaveable(ride.id) { mutableStateOf(ride.pickup) }
    var dropoffEdit by rememberSaveable(ride.id) { mutableStateOf(ride.dropoff) }
    var valorEdit by rememberSaveable(ride.id) {
        mutableStateOf(ride.priceCents?.let(::textoParaCampoDinheiro).orEmpty())
    }
    var erroPickup by rememberSaveable(ride.id) { mutableStateOf<String?>(null) }
    var erroDropoff by rememberSaveable(ride.id) { mutableStateOf<String?>(null) }
    var erroValor by rememberSaveable(ride.id) { mutableStateOf<String?>(null) }
    var abrirCancelar by rememberSaveable(ride.id) { mutableStateOf(false) }
    var abrirApagar by rememberSaveable(ride.id) { mutableStateOf(false) }

    val nomePass = nomePassageiro(ride)
    val aberta = ride.status != RideStatus.DONE && ride.status != RideStatus.CANCELLED
    val faixaFundo = when (ride.status) {
        RideStatus.DONE -> MotoCores.VerdeFundo
        RideStatus.CANCELLED -> MotoCores.Neutro
        RideStatus.WAITING, RideStatus.QUOTE, RideStatus.SCHEDULED, RideStatus.ON_ROAD -> MotoCores.AmareloClaro
    }
    val faixaTextoCor = if (ride.status == RideStatus.DONE) MotoCores.VerdeTexto else MotoCores.Texto
    val statusTexto = textoEstadoCorrida(ride, motoqueiro, zoneId)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = tituloTelaCorrida(ride), onBack = onVoltar)
        ScreenColumn(modifier = Modifier.weight(1f)) {
            Cartao(fundo = faixaFundo, borda = null) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = statusTexto,
                        color = faixaTextoCor,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (ride.outOfTurn) {
                        Text(
                            text = "Fora da vez",
                            color = MotoCores.Cinza,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (ride.status == RideStatus.QUOTE) {
                Cartao(fundo = MotoCores.Branco, borda = MotoCores.Amarelo, larguraBorda = 2.5.dp) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (ride.needsWhen) {
                            EscolherQuando(
                                quando = quando,
                                dia = diaTexto,
                                hora = horaTexto,
                                resumo = quando?.let { lerQuando(it, diaTexto, horaTexto, relogio(), zoneId) }?.at?.let { diaDaSemanaEHora(it, zoneId) },
                                erro = erroQuando,
                                onMudar = { novoQuando, novoDia, novaHora ->
                                    quando = novoQuando
                                    diaTexto = novoDia
                                    horaTexto = novaHora
                                    erroQuando = null
                                },
                            )
                        }
                        Text(
                            text = "Qual valor foi combinado?",
                            color = MotoCores.Texto,
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Valor por moto. Depois de salvar, a corrida entra na fila.",
                            color = MotoCores.Cinza,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                        Campo(
                            rotulo = "Valor combinado (R$)",
                            valor = valorCombinado,
                            onMudar = {
                                valorCombinado = it
                                erroCombinado = null
                            },
                            erro = erroCombinado,
                            teclado = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                        BotaoPrincipal(
                            texto = "Salvar valor",
                            onClick = {
                                val cents = lerCentavos(valorCombinado)
                                val agora = relogio()
                                val combinado = quando?.let { lerQuando(it, diaTexto, horaTexto, agora, zoneId) }
                                val hora = combinado?.at
                                if (ride.needsWhen) {
                                    erroQuando = when {
                                        quando == null -> "Escolha para quando é a corrida"
                                        combinado == null && quando == Quando.OUTRO_DIA -> "Digite o dia e a hora assim: 05/01 e 17:30"
                                        combinado == null -> "Digite a hora assim: 17:30"
                                        hora != null && hora <= agora -> "Essa hora já passou. Confira o dia e a hora"
                                        else -> null
                                    }
                                }
                                if (cents == null || cents <= 0L) {
                                    erroCombinado = "Digite um valor válido. Ex.: 10 ou 12,50"
                                } else if (ride.needsWhen) {
                                    if (erroQuando == null && combinado != null) onCombinar(cents, combinado)
                                } else {
                                    onSalvar(ride.pickup, ride.dropoff, cents)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Cartao {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AoLadoOuEmbaixo(
                        principal = {
                            Text(
                                text = ride.passengerName.trim().ifEmpty { "Sem nome" },
                                color = MotoCores.Texto,
                                fontSize = 17.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        },
                        lateral = {
                            Text(
                                text = ride.priceCents?.let(::dinheiro) ?: "A combinar",
                                color = if (ride.priceCents != null) MotoCores.Texto else MotoCores.Cinza,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        vao = 12.dp,
                        vaoEmbaixo = 2.dp,
                    )

                    Rota(de = ride.pickup, para = ride.dropoff)

                    ride.scheduledAt?.let {
                        DetalheCorrida("Hora marcada: ${dataEHora(it, zoneId)}")
                    }
                    if (ride.kind == RideKind.PARCEL) {
                        val oQue = ride.parcelWhat.trim()
                        DetalheCorrida(if (oQue.isNotEmpty()) "Encomenda: $oQue" else "Encomenda")
                        if (ride.parcelReceiver.isNotBlank()) {
                            DetalheCorrida("Quem recebe: ${ride.parcelReceiver.trim()}")
                        }
                        ride.parcelPayer?.let {
                            DetalheCorrida("Quem paga: ${quemPagaTexto(it)}")
                        }
                    }
                    ride.changeForCents?.let {
                        DetalheCorrida("Troco para ${dinheiro(it)}")
                    }
                    if (ride.note.isNotBlank()) {
                        DetalheCorrida("Observação: ${ride.note.trim()}")
                    }

                    Text(
                        text = "Corrida ${ride.number}, pedida às ${hora(ride.createdAt, zoneId)}",
                        color = MotoCores.Cinza,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
            }

            val temTelefone = ride.passengerPhone.isNotBlank()
            val temWhats = temTelefone || ride.conversationId != null
            if (temWhats && temTelefone) {
                BotoesResponsivos(
                    primeiro = { mod ->
                        BotaoContorno(texto = "WhatsApp de $nomePass", onClick = onWhats, modifier = mod)
                    },
                    segundo = { mod ->
                        BotaoContorno(texto = "Ligar para $nomePass", onClick = onLigar, modifier = mod)
                    },
                )
            } else if (temWhats) {
                BotaoContorno(
                    texto = "WhatsApp de $nomePass",
                    onClick = onWhats,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            when (ride.status) {
                RideStatus.ON_ROAD -> {
                    val rotuloVoltou = if (motoqueiro != null) "${motoqueiro.name} voltou" else "Voltou"
                    BotaoPreto(
                        texto = rotuloVoltou,
                        onClick = onVoltou,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                RideStatus.WAITING -> {
                    BotaoPrincipal(
                        texto = "Escolher motoqueiro",
                        onClick = onEscolherMoto,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                RideStatus.SCHEDULED -> {
                    BotaoPrincipal(
                        texto = "Chamar agora",
                        onClick = onChamarAgora,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                RideStatus.DONE -> if (onReabrir != null) {
                    BotaoContorno(
                        texto = "Ainda está na rua",
                        onClick = onReabrir,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                RideStatus.QUOTE, RideStatus.CANCELLED -> Unit
            }

            if (aberta) {
                Cartao {
                    val emRua = ride.status == RideStatus.ON_ROAD
                    if (emRua) {
                        LinhaDeMenu(
                            titulo = "Avisar $nomePass de novo",
                            detalhe = null,
                            onClick = onAvisarDeNovo,
                        )
                        LinhaDeMenu(
                            titulo = "Trocar motoqueiro",
                            detalhe = null,
                            onClick = onTrocar,
                            comDivisoria = true,
                        )
                    }
                    LinhaDeMenu(
                        titulo = "Mudar endereço ou valor",
                        detalhe = null,
                        onClick = {
                            pickupEdit = ride.pickup
                            dropoffEdit = ride.dropoff
                            valorEdit = ride.priceCents?.let(::textoParaCampoDinheiro).orEmpty()
                            erroPickup = null
                            erroDropoff = null
                            erroValor = null
                            abrirEditar = true
                        },
                        comDivisoria = emRua,
                    )
                    LinhaDeMenu(
                        titulo = "Cancelar a corrida",
                        detalhe = detalheCancelar(ride, motoqueiro),
                        onClick = { abrirCancelar = true },
                        perigo = true,
                        comDivisoria = true,
                    )
                }
            }
            if (onApagarDados != null) {
                Cartao {
                    LinhaDeMenu(titulo = "Apagar dados desta corrida", detalhe = null, onClick = { abrirApagar = true }, perigo = true)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (abrirApagar) {
        ConfirmacaoMoto(
            titulo = "Apagar os dados desta corrida?",
            mensagem = "Nome, telefone e endereço somem deste aparelho. O valor continua na conta do motoqueiro.",
            confirmar = "Sim, apagar",
            perigo = true,
            onConfirmar = {
                abrirApagar = false
                onApagarDados?.invoke()
            },
            onCancelar = { abrirApagar = false },
        )
    }

    if (abrirCancelar) {
        ConfirmacaoMoto(
            titulo = "Cancelar a corrida?",
            mensagem = mensagemConfirmarCancelamento(ride, motoqueiro, nomePass),
            confirmar = "Sim, cancelar",
            perigo = true,
            onConfirmar = {
                abrirCancelar = false
                onCancelar()
            },
            onCancelar = { abrirCancelar = false },
        )
    }

    if (abrirEditar) {
        BasicAlertDialog(
            onDismissRequest = { abrirEditar = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MotoCores.Branco,
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Mudar endereço ou valor",
                        color = MotoCores.Texto,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Campo(
                        rotulo = "Onde buscar",
                        valor = pickupEdit,
                        onMudar = {
                            pickupEdit = it
                            erroPickup = null
                        },
                        erro = erroPickup,
                        teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    Campo(
                        rotulo = "Para onde vai",
                        valor = dropoffEdit,
                        onMudar = {
                            dropoffEdit = it
                            erroDropoff = null
                        },
                        erro = erroDropoff,
                        teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    Campo(
                        rotulo = "Valor por moto (R$)",
                        valor = valorEdit,
                        onMudar = {
                            valorEdit = it
                            erroValor = null
                        },
                        ajuda = if (ride.priceCents == null) "Deixe vazio para combinar depois" else null,
                        erro = erroValor,
                        teclado = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    BotoesResponsivos(
                        primeiro = { mod ->
                            BotaoContorno(
                                texto = "Cancelar",
                                onClick = { abrirEditar = false },
                                modifier = mod,
                            )
                        },
                        segundo = { mod ->
                            BotaoPrincipal(
                                texto = "Salvar",
                                onClick = {
                                    val de = pickupEdit.trim()
                                    val para = dropoffEdit.trim()
                                    val valorLimpo = valorEdit.trim()
                                    val cents = if (valorLimpo.isEmpty()) null else lerCentavos(valorLimpo)
                                    var ok = true
                                    if (de.isEmpty()) {
                                        erroPickup = "Escreva onde buscar"
                                        ok = false
                                    }
                                    if (para.isEmpty()) {
                                        erroDropoff = "Escreva para onde vai"
                                        ok = false
                                    }
                                    if (valorLimpo.isEmpty() && ride.priceCents != null) {
                                        erroValor = "Escreva o valor"
                                        ok = false
                                    }
                                    if (valorLimpo.isNotEmpty() && (cents == null || cents <= 0L)) {
                                        erroValor = "Valor inválido. Ex.: 10 ou 12,50"
                                        ok = false
                                    }
                                    if (cents != null && ride.needsWhen) {
                                        erroValor = "Deixe vazio aqui. O valor vai junto com o dia e a hora"
                                        ok = false
                                    }
                                    if (ok) {
                                        abrirEditar = false
                                        onSalvar(de, para, cents)
                                    }
                                },
                                modifier = mod,
                            )
                        },
                    )
                }
            }
        }
    }
}

internal enum class Quando(val texto: String) { AGORA("É para agora"), HOJE("Hoje"), AMANHA("Amanhã"), OUTRO_DIA("Outro dia") }

/** Nulo = falta escrever a hora (ou o dia). */
internal fun lerQuando(quando: Quando, dia: String, hora: String, agora: Long, zoneId: String): AgreedWhen? = when (quando) {
    Quando.AGORA -> AgreedWhen(null)
    Quando.HOJE -> parseHorarioNoDia(hora, amanha = false, agora = agora, zoneId = zoneId)?.let(::AgreedWhen)
    Quando.AMANHA -> parseHorarioNoDia(hora, amanha = true, agora = agora, zoneId = zoneId)?.let(::AgreedWhen)
    Quando.OUTRO_DIA -> parseDiaEHora(dia, hora, agora, zoneId)?.let(::AgreedWhen)
}

@Composable
private fun EscolherQuando(
    quando: Quando?,
    dia: String,
    hora: String,
    resumo: String?,
    erro: String?,
    onMudar: (quando: Quando?, dia: String, hora: String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Para quando é a corrida?",
            color = MotoCores.Texto,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Quando.AGORA to Quando.HOJE, Quando.AMANHA to Quando.OUTRO_DIA).forEach { (um, outro) ->
                BotoesResponsivos(
                    primeiro = { mod -> OpcaoBotao(um.texto, quando == um, { onMudar(um, dia, hora) }, mod) },
                    segundo = { mod -> OpcaoBotao(outro.texto, quando == outro, { onMudar(outro, dia, hora) }, mod) },
                )
            }
        }
        if (quando == Quando.OUTRO_DIA) {
            Campo(
                rotulo = "Dia",
                valor = dia,
                onMudar = { onMudar(quando, it, hora) },
                ajuda = "Ex.: 05/01",
                teclado = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        if (quando != null && quando != Quando.AGORA) {
            Campo(
                rotulo = "Hora",
                valor = hora,
                onMudar = { onMudar(quando, dia, it) },
                ajuda = "Ex.: 17:30",
                teclado = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        resumo?.let { Text(text = "Fica marcada para $it", color = MotoCores.Texto, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold) }
        erro?.let { Text(text = it, color = MotoCores.Erro, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun DetalheCorrida(texto: String) {
    Text(
        text = texto,
        color = MotoCores.Texto,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
}

private fun tituloTelaCorrida(ride: Ride): String {
    val nome = ride.passengerName.trim()
    return if (nome.isNotEmpty()) "Corrida de $nome" else "Corrida ${ride.number}"
}

private fun textoEstadoCorrida(ride: Ride, motoqueiro: Driver?, zoneId: String): String = when (ride.status) {
    RideStatus.ON_ROAD -> when {
        motoqueiro != null -> "${motoqueiro.name} foi chamado" + ride.calledAt?.let { " às ${hora(it, zoneId)}" }.orEmpty()
        else -> "Motoqueiro na rua"
    }
    RideStatus.WAITING -> when {
        ride.askedAt != null && motoqueiro != null -> "Esperando confirmar se ${motoqueiro.name} foi chamado"
        ride.heldDriverId != null && motoqueiro != null -> "Reservada para ${motoqueiro.name}"
        else -> "Precisando de moto"
    }
    RideStatus.QUOTE -> if (ride.needsWhen) "Falta combinar o dia, a hora e o valor" else "Falta combinar o valor"
    RideStatus.SCHEDULED -> {
        ride.scheduledAt?.let { "Marcada para ${dataEHora(it, zoneId)}" } ?: "Com hora marcada"
    }
    RideStatus.DONE -> {
        ride.finishedAt?.let { "Terminada às ${hora(it, zoneId)}" } ?: "Corrida terminada"
    }
    RideStatus.CANCELLED -> "Corrida cancelada"
}

private fun detalheCancelar(ride: Ride, motoqueiro: Driver?): String = when {
    ride.status == RideStatus.ON_ROAD && motoqueiro != null && ride.driverPlaceBefore != null ->
        "${motoqueiro.name} volta para o ${ride.driverPlaceBefore}º lugar"
    ride.status == RideStatus.ON_ROAD && motoqueiro != null ->
        "${motoqueiro.name} volta para a fila"
    ride.heldDriverId != null && motoqueiro != null ->
        "${motoqueiro.name} fica livre de novo"
    else -> "Nenhum motoqueiro foi chamado ainda"
}

private fun mensagemConfirmarCancelamento(ride: Ride, motoqueiro: Driver?, nomePass: String): String = when {
    ride.status == RideStatus.ON_ROAD && motoqueiro != null && ride.driverPlaceBefore != null ->
        "${motoqueiro.name} volta para o ${ride.driverPlaceBefore}º lugar na fila. Se já falou com $nomePass, lembre de avisar pelo WhatsApp."
    ride.status == RideStatus.ON_ROAD && motoqueiro != null ->
        "${motoqueiro.name} volta para a fila. Se já falou com $nomePass, lembre de avisar pelo WhatsApp."
    ride.heldDriverId != null && motoqueiro != null ->
        "${motoqueiro.name} fica livre de novo na fila."
    // Quem pediu pelo WhatsApp já leu "corrida anotada", e o robô não manda mensagem sem ser perguntado.
    ride.conversationId != null || ride.passengerPhone.isNotBlank() ->
        "A corrida sai da lista. O robô não avisa $nomePass: use o WhatsApp de $nomePass para contar."
    else -> "A corrida sai da lista. Nenhum motoqueiro foi chamado ainda."
}
