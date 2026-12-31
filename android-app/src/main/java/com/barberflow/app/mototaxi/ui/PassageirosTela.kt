package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.shell.SubHeader
import com.mototaxiemdia.core.Ride
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

private val PT_BR: Locale = Locale.forLanguageTag("pt-BR")

/** A lista inteira num cartão só pesaria no celular de uma base com milhares de passageiros. */
private const val MAX_LISTED = 60

data class EsperandoResposta(
    val conversationId: String,
    val nome: String,
    val desdeMs: Long,
    val motivo: String = "Quer falar com você. O robô está esperando.",
)

data class LinhaPassageiro(
    val id: String,
    val nome: String,
    val corridas: Int,
    val ultimaCorridaEm: Long?,
    val roboDesligado: Boolean = false,
)

/** Quem escreveu no WhatsApp e ainda não é passageiro. */
data class LinhaSemCadastro(val chave: String, val nome: String, val detalhe: String)

data class PassageirosUi(
    val busca: String,
    val esperando: List<EsperandoResposta>,
    val lista: List<LinhaPassageiro>,
    val zoneId: String,
    val agora: Long,
    /** Buscando, só quem bate com a busca. */
    val semCadastro: List<LinhaSemCadastro> = emptyList(),
)

data class FichaUi(
    val id: String,
    val nome: String,
    val telefone: String,
    val endereco: String,
    val totalCorridas: Int,
    val recentes: List<Ride>,
    val nomesMotoqueiros: Map<String, String>,
    val roboLigado: Boolean,
    val zoneId: String,
    val agora: Long,
    val temConversa: Boolean = true,
)

@Composable
fun PassageirosTela(
    ui: PassageirosUi,
    onBuscar: (String) -> Unit,
    onAbrir: (String) -> Unit,
    onNovaCorrida: () -> Unit,
    onWhats: (String) -> Unit,
    onJaRespondi: (String) -> Unit,
    // `null` abre a página inteira; com a chave, já na pessoa.
    onSemCadastro: (String?) -> Unit = {},
) {
    val searching = ui.busca.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        CabecalhoDeAba("Passageiros", "+ Nova corrida", onNovaCorrida, Modifier.padding(horizontal = 24.dp))
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "search") {
                Campo("Procurar nome ou telefone", ui.busca, onBuscar, null, null, KeyboardOptions(keyboardType = KeyboardType.Text))
            }
            if (!searching && ui.esperando.isNotEmpty()) {
                item(key = "waiting-label") {
                    Rotulo("ESPERANDO VOCÊ RESPONDER: ${ui.esperando.size}")
                }
                items(ui.esperando, key = { "wait-${it.conversationId}" }) { item ->
                    WaitingReplyCard(
                        item = item,
                        now = ui.agora,
                        onWhats = { onWhats(item.conversationId) },
                        onReplied = { onJaRespondi(item.conversationId) },
                    )
                }
            }
            if (!searching && ui.semCadastro.isNotEmpty()) {
                item(key = "unregistered") {
                    Cartao {
                        LinhaDeMenu(ClientesTextos.SEM_CADASTRO_TITULO, ClientesTextos.escreveramNoWhatsApp(ui.semCadastro.size), { onSemCadastro(null) })
                    }
                }
            }
            when {
                searching && ui.lista.isEmpty() && ui.semCadastro.isNotEmpty() -> Unit
                searching && ui.lista.isEmpty() -> {
                    item(key = "no-match") {
                        Cartao {
                            Text(
                                text = "Ninguém com esse nome ou telefone",
                                fontSize = 15.sp,
                                color = MotoCores.Cinza,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
                !searching && ui.lista.isEmpty() -> {
                    item(key = "no-passengers") {
                        Cartao {
                            Text(
                                text = "Nenhum passageiro cadastrado ainda.",
                                fontSize = 15.sp,
                                color = MotoCores.Cinza,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
                else -> {
                    item(key = "list-label") {
                        Rotulo(if (searching) "ENCONTRADOS: ${ui.lista.size}" else "TODOS, DO MAIS RECENTE")
                    }
                    item(key = "list-card") {
                        Cartao {
                            ui.lista.take(MAX_LISTED).forEachIndexed { index, passenger ->
                                if (index > 0) HorizontalDivider(color = MotoCores.Borda)
                                LinhaDeMenu(
                                    passenger.nome,
                                    formatPassengerDetail(passenger, ui.zoneId, ui.agora),
                                    { onAbrir(passenger.id) },
                                )
                            }
                        }
                    }
                    if (ui.lista.size > MAX_LISTED) {
                        item(key = "list-more") {
                            Text(
                                text = "Aqui aparecem os $MAX_LISTED primeiros. Para achar os outros, procure pelo nome ou telefone.",
                                fontSize = 13.sp,
                                color = MotoCores.Cinza,
                            )
                        }
                    }
                }
            }
            if (searching && ui.semCadastro.isNotEmpty()) {
                item(key = "unregistered-label") { Rotulo("PESSOAS SEM CADASTRO: ${ui.semCadastro.size}") }
                item(key = "unregistered-found") {
                    Cartao {
                        ui.semCadastro.take(MAX_LISTED).forEachIndexed { index, person ->
                            if (index > 0) HorizontalDivider(color = MotoCores.Borda)
                            LinhaDeMenu(person.nome, person.detalhe, { onSemCadastro(person.chave) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FichaPassageiroTela(
    ficha: FichaUi,
    onNovaCorrida: () -> Unit,
    onWhats: () -> Unit,
    onLigar: () -> Unit,
    onAbrirCorrida: (String) -> Unit,
    onVerTodas: () -> Unit,
    onRobo: (Boolean) -> Unit,
    onSalvarEndereco: (String) -> Unit,
    onSalvarContato: (String, String) -> Unit,
    onApagar: () -> Unit,
    onVoltar: () -> Unit,
) {
    var editingAddress by rememberSaveable(ficha.id) { mutableStateOf(false) }
    var addressInput by rememberSaveable(ficha.id) { mutableStateOf(ficha.endereco) }

    var editingContact by rememberSaveable(ficha.id) { mutableStateOf(false) }
    var nameInput by rememberSaveable(ficha.id) { mutableStateOf(ficha.nome) }
    var phoneInput by rememberSaveable(ficha.id) { mutableStateOf(ficha.telefone) }
    var nameError by rememberSaveable(ficha.id) { mutableStateOf<String?>(null) }
    var phoneError by rememberSaveable(ficha.id) { mutableStateOf<String?>(null) }

    var confirmingErase by rememberSaveable(ficha.id) { mutableStateOf(false) }

    val hasPhone = ficha.telefone.isNotBlank()
    val hasWhats = hasPhone || ficha.temConversa

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = ficha.nome, onBack = onVoltar)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BotaoPrincipal("Nova corrida para ${ficha.nome}", onNovaCorrida, Modifier.fillMaxWidth())

            if (hasWhats && hasPhone) {
                val whatsLabel = "WhatsApp de ${ficha.nome}"
                val callLabel = "Ligar para ${ficha.nome}"
                ResponsiveButtonPair(
                    firstLabel = whatsLabel,
                    secondLabel = callLabel,
                    first = { modifier -> BotaoContorno(whatsLabel, onWhats, modifier) },
                    second = { modifier -> BotaoContorno(callLabel, onLigar, modifier) },
                )
            } else if (hasWhats) {
                BotaoContorno("WhatsApp de ${ficha.nome}", onWhats, Modifier.fillMaxWidth())
            }

            Rotulo("CORRIDAS: ${ficha.totalCorridas}")
            Cartao {
                if (ficha.recentes.isEmpty()) {
                    Text(
                        text = "Nenhuma corrida ainda.",
                        fontSize = 14.sp,
                        color = MotoCores.Cinza,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    ficha.recentes.forEachIndexed { index, ride ->
                        if (index > 0) HorizontalDivider(color = MotoCores.Borda)
                        val placeLabel = ride.dropoff.ifBlank { ride.pickup.ifBlank { "Corrida ${ride.number}" } }
                        val priceLabel = ride.priceCents?.let { dinheiro(it) } ?: "A combinar"
                        val driverName = ride.driverId?.let { ficha.nomesMotoqueiros[it] }
                        val detail = buildString {
                            append(formatRideDayWord(ride.createdAt, ficha.zoneId, ficha.agora))
                            append(" às ")
                            append(hora(ride.createdAt, ficha.zoneId))
                            if (!driverName.isNullOrBlank()) append(", com $driverName")
                        }
                        LinhaDeMenu("$placeLabel, $priceLabel", detail, { onAbrirCorrida(ride.id) })
                    }
                    if (ficha.totalCorridas > 0) {
                        HorizontalDivider(color = MotoCores.Borda)
                        LinhaDeMenu("Ver todas", null, onVerTodas)
                    }
                }
            }

            Rotulo("SOBRE ${ficha.nome.uppercase(PT_BR)}")
            Cartao {
                LinhaDeMenu(
                    "Endereço de costume",
                    ficha.endereco.ifBlank { "Toque para informar" },
                    {
                        addressInput = ficha.endereco
                        editingAddress = true
                    },
                )
                // Quem nunca escreveu não tem conversa para desligar.
                if (ficha.temConversa) {
                    HorizontalDivider(color = MotoCores.Borda)
                    LinhaComChave(
                        "Robô responde ${ficha.nome}",
                        "Desligue para só você responder",
                        ficha.roboLigado,
                        onRobo,
                    )
                }
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu(
                    "Mudar nome ou telefone",
                    if (hasPhone) telefoneBonito(ficha.telefone) else "Sem telefone",
                    {
                        nameInput = ficha.nome
                        phoneInput = ficha.telefone
                        nameError = null
                        phoneError = null
                        editingContact = true
                    },
                )
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu(
                    "Apagar os dados de ${ficha.nome}",
                    "Some nome, telefone e endereço. Não tem volta",
                    { confirmingErase = true },
                    true,
                )
            }
        }
    }

    if (editingAddress) {
        AlertDialog(
            onDismissRequest = { editingAddress = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Endereço de costume",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MotoCores.Texto,
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Campo("Endereço", addressInput, { addressInput = it }, "Rua, número e bairro", null, KeyboardOptions(keyboardType = KeyboardType.Text))
                }
            },
            confirmButton = {
                BotaoPrincipal(
                    "Salvar",
                    {
                        onSalvarEndereco(addressInput.trim())
                        editingAddress = false
                    },
                )
            },
            dismissButton = {
                BotaoContorno("Cancelar", { editingAddress = false })
            },
        )
    }

    if (editingContact) {
        AlertDialog(
            onDismissRequest = { editingContact = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Mudar nome ou telefone",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MotoCores.Texto,
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Campo(
                        "Nome",
                        nameInput,
                        {
                            nameInput = it
                            nameError = null
                        },
                        null,
                        nameError,
                        KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    Campo(
                        "Telefone",
                        phoneInput,
                        {
                            phoneInput = it
                            phoneError = null
                        },
                        "Opcional, com DDD",
                        phoneError,
                        KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                }
            },
            confirmButton = {
                BotaoPrincipal(
                    "Salvar",
                    {
                        val trimmedName = nameInput.trim()
                        val trimmedPhone = phoneInput.trim()
                        var valid = true
                        if (trimmedName.isEmpty()) {
                            nameError = "Digite o nome."
                            valid = false
                        }
                        if (!isValidOptionalPhone(trimmedPhone)) {
                            phoneError = "Digite um telefone válido ou deixe vazio."
                            valid = false
                        }
                        if (valid) {
                            onSalvarContato(trimmedName, trimmedPhone)
                            editingContact = false
                        }
                    },
                )
            },
            dismissButton = {
                BotaoContorno("Cancelar", { editingContact = false })
            },
        )
    }

    if (confirmingErase) {
        AlertDialog(
            onDismissRequest = { confirmingErase = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Apagar os dados de ${ficha.nome}?",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MotoCores.Texto,
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Some nome, telefone e endereço. As corridas ficam na conta sem nome. Não tem volta.",
                        fontSize = 15.sp,
                        color = MotoCores.Texto,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmingErase = false
                        onApagar()
                    },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MotoCores.Erro, contentColor = Color.White),
                ) {
                    Text("Apagar os dados", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                BotaoContorno("Cancelar", { confirmingErase = false })
            },
        )
    }
}

@Composable
private fun WaitingReplyCard(
    item: EsperandoResposta,
    now: Long,
    onWhats: () -> Unit,
    onReplied: () -> Unit,
) {
    val whatsLabel = "WhatsApp de ${item.nome}"
    val repliedLabel = "Já respondi"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(2.5.dp, MotoCores.Amarelo),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AoLadoOuEmbaixo(
                principal = {
                    Text(
                        text = item.nome,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MotoCores.Texto,
                    )
                },
                lateral = {
                    Text(
                        text = formatElapsed(item.desdeMs, now),
                        fontSize = 13.sp,
                        color = MotoCores.Cinza,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                vao = 8.dp,
                vaoEmbaixo = 2.dp,
            )
            Text(
                text = item.motivo,
                fontSize = 13.sp,
                color = MotoCores.Cinza,
            )
            ResponsiveButtonPair(
                firstLabel = whatsLabel,
                secondLabel = repliedLabel,
                first = { modifier -> BotaoPrincipal(whatsLabel, onWhats, modifier) },
                second = { modifier -> BotaoContorno(repliedLabel, onReplied, modifier) },
            )
        }
    }
}

/** Mantém os dois botões lado a lado quando os rótulos cabem; em letra grande empilha para nada cortar. */
@Composable
internal fun ResponsiveButtonPair(
    firstLabel: String,
    secondLabel: String,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val halfAvailablePx = with(density) { ((maxWidth - 8.dp) / 2 - 28.dp).toPx() }
        val w1 = measurer.measure(firstLabel, style, softWrap = false, maxLines = 1).size.width
        val w2 = measurer.measure(secondLabel, style, softWrap = false, maxLines = 1).size.width
        val stack = density.fontScale >= 1.5f || w1 > halfAvailablePx || w2 > halfAvailablePx
        if (stack) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

internal fun isValidOptionalPhone(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return true
    if (trimmed.any { it.isLetter() }) return false
    val digits = trimmed.count { it in '0'..'9' }
    return digits in 8..15
}

private fun formatPassengerDetail(item: LinhaPassageiro, zoneId: String, now: Long): String {
    val base = if (item.corridas <= 0) {
        "Ainda sem corridas"
    } else {
        val count = if (item.corridas == 1) "1 corrida" else "${item.corridas} corridas"
        val last = item.ultimaCorridaEm?.let { formatLastRideSuffix(it, zoneId, now) }
        if (last != null) "$count, $last" else count
    }
    return if (item.roboDesligado) "$base. Robô desligado" else base
}

private fun formatLastRideSuffix(atMs: Long, zoneId: String, now: Long): String {
    val zone = safeZoneId(zoneId)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()
    return when (day) {
        today -> "última hoje"
        today.minusDays(1) -> "última ontem"
        else -> "última em ${formatShortDate(day, today)}"
    }
}

private fun formatRideDayWord(atMs: Long, zoneId: String, now: Long): String {
    val zone = safeZoneId(zoneId)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()
    return when (day) {
        today -> "Hoje"
        today.minusDays(1) -> "Ontem"
        else -> formatShortDate(day, today)
    }
}

private fun formatShortDate(day: LocalDate, today: LocalDate): String {
    val d = day.dayOfMonth.toString().padStart(2, '0')
    val m = day.monthValue.toString().padStart(2, '0')
    return if (day.year == today.year) "$d/$m" else "$d/$m/${day.year}"
}

private fun formatElapsed(sinceMs: Long, now: Long): String {
    val diffMin = ((now - sinceMs) / 60_000L).coerceAtLeast(0L)
    return when {
        diffMin < 1L -> "agora"
        diffMin < 60L -> "há $diffMin min"
        diffMin < 24L * 60L -> "há ${diffMin / 60L} h"
        else -> "há ${diffMin / (24L * 60L)} d"
    }
}
