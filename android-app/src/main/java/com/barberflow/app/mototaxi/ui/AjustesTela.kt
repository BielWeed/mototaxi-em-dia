package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.ui.safeBottomBarOrImePadding
import com.barberflow.app.ui.shell.SubHeader
import com.mototaxiemdia.core.DayHours
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState

private const val DEFAULT_OPEN_MINUTE = 6 * 60
private const val DEFAULT_CLOSE_MINUTE = 23 * 60
private const val ALL_DAY_CLOSE_MINUTE = 24 * 60

private val DayHoursListSaver = listSaver<List<DayHours>, Int>(
    save = { list ->
        list.flatMap { listOf(it.dayOfWeek, if (it.open) 1 else 0, it.openMinute, it.closeMinute) }
    },
    restore = { flat ->
        flat.chunked(4).mapNotNull { chunk ->
            if (chunk.size == 4) DayHours(chunk[0], chunk[1] == 1, chunk[2], chunk[3]) else null
        }
    },
)

data class AjustesUi(
    val roboLigado: Boolean,
    val resumoRobo: String = if (roboLigado) "Ligado" else "Desligado",
    val motoqueiros: Int,
    val lugares: Int,
    val resumoHorario: String,
    val encomendas: Boolean,
    val aceitaDinheiro: Boolean,
    val aceitaPix: Boolean,
    val diariaCents: Long,
    val nomeDaBase: String = "",
    val cidade: String = "",
    /** Primeiros passos que ainda faltam; 0 esconde a linha. */
    val passosFaltando: Int = 0,
)

data class AjustesToques(
    val onRobo: (Boolean) -> Unit,
    val onMotoqueiros: () -> Unit,
    val onPrecos: () -> Unit,
    val onHorario: () -> Unit,
    val onEncomendas: (Boolean) -> Unit,
    val onPagamento: () -> Unit,
    val onDiaria: () -> Unit,
    val onRoboParou: () -> Unit,
    val onNomeDaBase: () -> Unit,
    val onContatos: () -> Unit,
    val onMaisAjustes: () -> Unit,
    val onPassos: () -> Unit = {},
)

@Composable
fun AjustesTela(
    ui: AjustesUi,
    toques: AjustesToques,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        CabecalhoDeAba("Ajustes", null, {}, Modifier.padding(horizontal = 24.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (ui.passosFaltando > 0) {
                Cartao(fundo = MotoCores.AmareloClaro) {
                    LinhaDeMenu(
                        "Primeiros passos",
                        if (ui.passosFaltando == 1) "Falta 1 passo" else "Faltam ${ui.passosFaltando} passos",
                        toques.onPassos,
                    )
                }
            }
            Cartao {
                LinhaComChave("Robô responde no WhatsApp", ui.resumoRobo, ui.roboLigado, toques.onRobo)
            }

            Cartao {
                LinhaDeMenu("Motoqueiros", formatDriversCount(ui.motoqueiros), toques.onMotoqueiros)
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu("Bairros e preços", formatPlacesCount(ui.lugares), toques.onPrecos)
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu("Horário da base", ui.resumoHorario, toques.onHorario)
                HorizontalDivider(color = MotoCores.Borda)
                LinhaComChave(
                    "Encomendas",
                    if (ui.encomendas) "O robô aceita" else "Desligado",
                    ui.encomendas,
                    toques.onEncomendas,
                )
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu(
                    "Pagamento da corrida",
                    formatPaymentSummary(ui.aceitaDinheiro, ui.aceitaPix),
                    toques.onPagamento,
                )
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu(
                    "Diária que o motoqueiro paga",
                    if (ui.diariaCents > 0L) dinheiro(ui.diariaCents) else "Não cobra",
                    toques.onDiaria,
                )
            }

            Cartao {
                LinhaDeMenu(
                    "Nome da base e cidade",
                    formatBaseNameAndCity(ui.nomeDaBase, ui.cidade),
                    toques.onNomeDaBase,
                )
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu("Quem o robô não atende", "Família, amigos e contatos bloqueados", toques.onContatos)
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu("O robô parou?", "Veja o que falta para ele voltar", toques.onRoboParou)
                HorizontalDivider(color = MotoCores.Borda)
                LinhaDeMenu("Mais ajustes", "Guardar os dados, ajuda", toques.onMaisAjustes)
            }
        }
    }
}

@Composable
fun DiariaTela(
    cents: Long,
    onSalvar: (Long) -> Unit,
    onVoltar: () -> Unit,
) {
    var chargesFee by rememberSaveable(cents) { mutableStateOf(cents > 0L) }
    var amountText by rememberSaveable(cents) { mutableStateOf(formatCentsForInput(cents)) }
    var amountError by rememberSaveable(cents) { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Diária do motoqueiro", onBack = onVoltar)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Cartao {
                LinhaComChave(
                    "A base cobra diária do motoqueiro",
                    "Se desligar, a diária some das telas do dia",
                    chargesFee,
                    { checked ->
                        chargesFee = checked
                        amountError = null
                    },
                )
            }
            if (chargesFee) {
                Campo(
                    "Valor da diária",
                    amountText,
                    {
                        amountText = it
                        amountError = null
                    },
                    "Ex.: 20 ou 20,00",
                    amountError,
                    KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        }
        BottomActionBar("Salvar") {
            if (!chargesFee) {
                onSalvar(0L)
            } else {
                val parsed = lerCentavos(amountText)
                when {
                    parsed == null -> amountError = "Valor inválido. Ex.: 20 ou 20,00"
                    parsed <= 0L -> amountError = "Digite um valor maior que zero."
                    else -> onSalvar(parsed)
                }
            }
        }
    }
}

@Composable
fun HorarioTela(
    hours: List<DayHours>,
    onSalvar: (List<DayHours>) -> Unit,
    onVoltar: () -> Unit,
) {
    var days by rememberSaveable(hours, stateSaver = DayHoursListSaver) {
        mutableStateOf(normalizeWeekHours(hours))
    }
    var editingDay by rememberSaveable { mutableStateOf<Int?>(null) }
    var editOpen by rememberSaveable { mutableStateOf(true) }
    var editAllDay by rememberSaveable { mutableStateOf(false) }
    var editOpenText by rememberSaveable { mutableStateOf("") }
    var editCloseText by rememberSaveable { mutableStateOf("") }
    var openError by rememberSaveable { mutableStateOf<String?>(null) }
    var closeError by rememberSaveable { mutableStateOf<String?>(null) }

    fun openEditor(day: DayHours) {
        val allDay = day.open && day.openMinute == 0 && day.closeMinute == ALL_DAY_CLOSE_MINUTE
        editingDay = day.dayOfWeek
        editOpen = day.open
        editAllDay = allDay
        editOpenText = formatClockMinute(if (allDay) DEFAULT_OPEN_MINUTE else day.openMinute)
        editCloseText = formatClockMinute(if (allDay) DEFAULT_CLOSE_MINUTE else day.closeMinute)
        openError = null
        closeError = null
    }

    fun buildValidatedDay(dayOfWeek: Int): DayHours? {
        if (!editOpen) {
            val prev = days.firstOrNull { it.dayOfWeek == dayOfWeek }
            return DayHours(
                dayOfWeek = dayOfWeek,
                open = false,
                openMinute = prev?.openMinute ?: DEFAULT_OPEN_MINUTE,
                closeMinute = prev?.closeMinute ?: DEFAULT_CLOSE_MINUTE,
            )
        }
        if (editAllDay) {
            return DayHours(dayOfWeek = dayOfWeek, open = true, openMinute = 0, closeMinute = ALL_DAY_CLOSE_MINUTE)
        }
        val openMin = parseClockMinute(editOpenText)
        val closeMin = parseClockMinute(editCloseText)
        var valid = true
        if (openMin == null) {
            openError = "Hora inválida. Ex.: 06:00"
            valid = false
        }
        if (closeMin == null) {
            closeError = "Hora inválida. Ex.: 23:00"
            valid = false
        }
        if (!valid || openMin == null || closeMin == null) return null
        return DayHours(dayOfWeek = dayOfWeek, open = true, openMinute = openMin, closeMinute = closeMin)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Horário da base", onBack = onVoltar)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Toque num dia para mudar quando a base abre e fecha.",
                fontSize = 14.sp,
                color = MotoCores.Cinza,
            )
            Cartao {
                days.forEachIndexed { index, day ->
                    if (index > 0) HorizontalDivider(color = MotoCores.Borda)
                    LinhaDeMenu(weekdayName(day.dayOfWeek), formatDayHoursDetail(day), { openEditor(day) })
                }
            }
        }
        BottomActionBar("Pronto") {
            onSalvar(days.sortedBy { it.dayOfWeek })
            onVoltar()
        }
    }

    val targetDay = editingDay
    if (targetDay != null) {
        val openPreview = if (editOpen && !editAllDay) parseClockMinute(editOpenText) else null
        val closePreview = if (editOpen && !editAllDay) parseClockMinute(editCloseText) else null
        val crossesMidnight = openPreview != null && closePreview != null && closePreview <= openPreview

        AlertDialog(
            onDismissRequest = { editingDay = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = weekdayName(targetDay),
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
                    LinhaComChave(
                        "Aberto",
                        if (editOpen) "A base atende neste dia" else "Fechado neste dia",
                        editOpen,
                        { checked ->
                            editOpen = checked
                            openError = null
                            closeError = null
                        },
                    )
                    if (editOpen) {
                        LinhaComChave(
                            "24 horas",
                            "Aberto o dia e a noite inteiros",
                            editAllDay,
                            { checked ->
                                editAllDay = checked
                                openError = null
                                closeError = null
                            },
                        )
                        if (!editAllDay) {
                            Campo(
                                "Abre",
                                editOpenText,
                                {
                                    editOpenText = it
                                    openError = null
                                },
                                "Ex.: 06:00",
                                openError,
                                KeyboardOptions(keyboardType = KeyboardType.Text),
                            )
                            Campo(
                                "Fecha",
                                editCloseText,
                                {
                                    editCloseText = it
                                    closeError = null
                                },
                                "Ex.: 23:00",
                                closeError,
                                KeyboardOptions(keyboardType = KeyboardType.Text),
                            )
                            if (crossesMidnight) {
                                Text(
                                    text = "Esse horário fecha no dia seguinte.",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MotoCores.Cinza,
                                )
                            }
                        }
                    }
                    BotaoContorno(
                        "Copiar para todos os dias",
                        {
                            val validated = buildValidatedDay(targetDay)
                            if (validated != null) {
                                days = (1..7).map { dow -> validated.copy(dayOfWeek = dow) }
                                editingDay = null
                                onSalvar(days)
                            }
                        },
                        Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                BotaoPrincipal(
                    "Salvar",
                    {
                        val validated = buildValidatedDay(targetDay)
                        if (validated != null) {
                            days = days.map { if (it.dayOfWeek == targetDay) validated else it }
                            editingDay = null
                            onSalvar(days.sortedBy { it.dayOfWeek })
                        }
                    },
                )
            },
            dismissButton = {
                BotaoContorno("Cancelar", { editingDay = null })
            },
        )
    }
}

@Composable
fun PagamentoTela(
    dinheiro: Boolean,
    pix: Boolean,
    onSalvar: (Boolean, Boolean) -> Unit,
    onVoltar: () -> Unit,
) {
    var acceptsCash by rememberSaveable(dinheiro, pix) { mutableStateOf(dinheiro) }
    var acceptsPix by rememberSaveable(dinheiro, pix) { mutableStateOf(pix) }
    var errorMessage by rememberSaveable(dinheiro, pix) { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Pagamento da corrida", onBack = onVoltar)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "O passageiro paga direto ao motoqueiro.",
                fontSize = 14.sp,
                color = MotoCores.Cinza,
            )
            Cartao {
                LinhaComChave(
                    "Dinheiro",
                    "O robô pergunta se precisa de troco",
                    acceptsCash,
                    { checked ->
                        if (!checked && !acceptsPix) {
                            errorMessage = "Deixe pelo menos uma forma de pagamento ligada."
                        } else {
                            acceptsCash = checked
                            errorMessage = null
                        }
                    },
                )
                HorizontalDivider(color = MotoCores.Borda)
                LinhaComChave(
                    "Pix",
                    "Pago ao motoqueiro",
                    acceptsPix,
                    { checked ->
                        if (!checked && !acceptsCash) {
                            errorMessage = "Deixe pelo menos uma forma de pagamento ligada."
                        } else {
                            acceptsPix = checked
                            errorMessage = null
                        }
                    },
                )
            }
            if (errorMessage != null) {
                Text(
                    text = errorMessage!!,
                    fontSize = 14.sp,
                    color = MotoCores.Erro,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        BottomActionBar("Salvar") {
            if (!acceptsCash && !acceptsPix) {
                errorMessage = "Deixe pelo menos uma forma de pagamento ligada."
            } else {
                onSalvar(acceptsCash, acceptsPix)
            }
        }
    }
}

@Composable
fun MotoqueirosTela(
    drivers: List<Driver>,
    onAbrir: (String) -> Unit,
    onNovo: (String, String) -> Unit,
    onVoltar: () -> Unit,
) {
    val activeDrivers = remember(drivers) { drivers.filter { !it.archived } }
    var dialogOpen by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newPhone by rememberSaveable { mutableStateOf("") }
    var nameError by rememberSaveable { mutableStateOf<String?>(null) }
    var phoneError by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Motoqueiros", onBack = onVoltar)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Cartao {
                if (activeDrivers.isEmpty()) {
                    Text(
                        text = "Nenhum motoqueiro cadastrado ainda.",
                        fontSize = 14.sp,
                        color = MotoCores.Cinza,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    activeDrivers.forEachIndexed { index, driver ->
                        if (index > 0) HorizontalDivider(color = MotoCores.Borda)
                        LinhaDeMenu(driver.name, formatDriverDetail(driver), { onAbrir(driver.id) })
                    }
                }
            }
        }
        BottomActionBar("+ Novo motoqueiro") {
            newName = ""
            newPhone = ""
            nameError = null
            phoneError = null
            dialogOpen = true
        }
    }

    if (dialogOpen) {
        AlertDialog(
            onDismissRequest = { dialogOpen = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Novo motoqueiro",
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
                        newName,
                        {
                            newName = it
                            nameError = null
                        },
                        null,
                        nameError,
                        KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    Campo(
                        "Telefone",
                        newPhone,
                        {
                            newPhone = it
                            phoneError = null
                        },
                        "Com DDD, para mandar corridas no WhatsApp",
                        phoneError,
                        KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                }
            },
            confirmButton = {
                BotaoPrincipal(
                    "Salvar",
                    {
                        val trimmedName = newName.trim()
                        val trimmedPhone = newPhone.trim()
                        var valid = true
                        if (trimmedName.isEmpty()) {
                            nameError = "Digite o nome do motoqueiro."
                            valid = false
                        }
                        if (!isValidOptionalPhone(trimmedPhone)) {
                            phoneError = "Digite um telefone válido ou deixe vazio."
                            valid = false
                        }
                        if (valid) {
                            dialogOpen = false
                            onNovo(trimmedName, trimmedPhone)
                        }
                    },
                )
            },
            dismissButton = {
                BotaoContorno("Cancelar", { dialogOpen = false })
            },
        )
    }
}

@Composable
fun NomeDaBaseTela(
    nome: String,
    cidade: String,
    onSalvar: (String, String) -> Unit,
    onVoltar: () -> Unit,
) {
    var nameText by rememberSaveable(nome) { mutableStateOf(nome) }
    var cityText by rememberSaveable(cidade) { mutableStateOf(cidade) }
    var nameError by rememberSaveable(nome) { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Nome da base", onBack = onVoltar)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Campo(
                "Nome da base",
                nameText,
                {
                    nameText = it
                    nameError = null
                },
                "Aparece nas mensagens do robô no WhatsApp",
                nameError,
                KeyboardOptions(keyboardType = KeyboardType.Text),
            )
            Campo(
                "Cidade",
                cityText,
                { cityText = it },
                "Serve para o mapa abrir na cidade certa",
                null,
                KeyboardOptions(keyboardType = KeyboardType.Text),
            )
        }
        BottomActionBar("Salvar") {
            val trimmedName = nameText.trim()
            if (trimmedName.isEmpty()) {
                nameError = "Digite o nome da base."
            } else {
                onSalvar(trimmedName, cityText.trim())
            }
        }
    }
}

@Composable
private fun BottomActionBar(label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MotoCores.Fundo)
            .safeBottomBarOrImePadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        BotaoPrincipal(label, onClick, Modifier.fillMaxWidth())
    }
}

private fun normalizeWeekHours(hours: List<DayHours>): List<DayHours> {
    val byDay = hours.associateBy { it.dayOfWeek }
    val defaultOpen = hours.isEmpty()
    return (1..7).map { dow ->
        byDay[dow] ?: DayHours(
            dayOfWeek = dow,
            open = defaultOpen,
            openMinute = DEFAULT_OPEN_MINUTE,
            closeMinute = DEFAULT_CLOSE_MINUTE,
        )
    }
}

private fun weekdayName(dayOfWeek: Int): String = when (dayOfWeek) {
    1 -> "Segunda"
    2 -> "Terça"
    3 -> "Quarta"
    4 -> "Quinta"
    5 -> "Sexta"
    6 -> "Sábado"
    7 -> "Domingo"
    else -> "Dia $dayOfWeek"
}

private fun formatDayHoursDetail(day: DayHours): String = when {
    !day.open -> "Fechado"
    day.openMinute == 0 && day.closeMinute == ALL_DAY_CLOSE_MINUTE -> "24 horas"
    day.closeMinute <= day.openMinute ->
        "${formatClockMinute(day.openMinute)} às ${formatClockMinute(day.closeMinute)} (fecha no dia seguinte)"
    else -> "${formatClockMinute(day.openMinute)} às ${formatClockMinute(day.closeMinute)}"
}

private fun formatDriversCount(count: Int): String = when (count) {
    0 -> "Nenhum cadastrado"
    1 -> "1 cadastrado"
    else -> "$count cadastrados"
}

private fun formatPlacesCount(count: Int): String = when (count) {
    0 -> "Nenhum lugar"
    1 -> "1 lugar"
    else -> "$count lugares"
}

private fun formatPaymentSummary(cash: Boolean, pix: Boolean): String = when {
    cash && pix -> "Dinheiro e Pix"
    cash -> "Só dinheiro"
    pix -> "Só Pix"
    else -> "Nenhum escolhido"
}

private fun formatBaseNameAndCity(name: String, city: String): String {
    val cleanName = name.trim()
    val cleanCity = city.trim()
    return when {
        cleanName.isNotEmpty() && cleanCity.isNotEmpty() -> "$cleanName, $cleanCity"
        cleanName.isNotEmpty() -> "$cleanName · falta a cidade"
        cleanCity.isNotEmpty() -> "Falta o nome · $cleanCity"
        else -> "Toque para preencher"
    }
}

private fun formatDriverDetail(driver: Driver): String {
    val stateLabel = when (driver.state) {
        DriverState.AT_BASE -> driver.place?.let { "${it}º da fila" } ?: "Na base"
        DriverState.ON_ROAD -> "Na rua"
        DriverState.AWAY -> "Fora do ponto"
    }
    return if (driver.phone.isNotBlank()) "$stateLabel · ${telefoneBonito(driver.phone)}" else stateLabel
}
