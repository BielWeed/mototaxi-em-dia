package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.ui.safeBottomBarPadding
import com.barberflow.app.ui.shell.SubHeader
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.Place
import com.mototaxiemdia.core.PriceRule
import java.text.Normalizer
import java.util.Locale

private val CLOCK_REGEX = Regex("^([0-9]{1,2})(?:[:hH]?([0-9]{2})|[hH])?$")
private val COMBINING_DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
private val MULTI_WHITESPACE = Regex("\\s+")

@Composable
fun PrecosTela(
    places: List<Place>,
    settings: BaseSettings,
    onSalvarLugar: (String?, String, Long) -> Unit,
    onTirarLugar: (String) -> Unit,
    onPrecoNormal: (Long) -> Unit,
    onRegra: (PriceRule) -> Unit,
    onNoite: (Long, Int, Int) -> Unit,
    onVoltar: () -> Unit,
) {
    val activePlaces = remember(places) { places.filter { !it.archived } }

    var placeDialogOpen by rememberSaveable { mutableStateOf(false) }
    var editingPlaceId by rememberSaveable { mutableStateOf<String?>(null) }
    var placeName by rememberSaveable { mutableStateOf("") }
    var placePrice by rememberSaveable { mutableStateOf("") }
    var placeNameError by rememberSaveable { mutableStateOf<String?>(null) }
    var placePriceError by rememberSaveable { mutableStateOf<String?>(null) }

    var normalDialogOpen by rememberSaveable { mutableStateOf(false) }
    var normalText by rememberSaveable { mutableStateOf("") }
    var normalError by rememberSaveable { mutableStateOf<String?>(null) }

    var nightDialogOpen by rememberSaveable { mutableStateOf(false) }
    var nightOn by rememberSaveable { mutableStateOf(settings.nightExtraCents > 0L) }
    var nightExtraText by rememberSaveable { mutableStateOf(formatCentsForInput(settings.nightExtraCents)) }
    var nightStartText by rememberSaveable { mutableStateOf(formatClockMinute(settings.nightStartMinute)) }
    var nightEndText by rememberSaveable { mutableStateOf(formatClockMinute(settings.nightEndMinute)) }
    var nightExtraError by rememberSaveable { mutableStateOf<String?>(null) }
    var nightStartError by rememberSaveable { mutableStateOf<String?>(null) }
    var nightEndError by rememberSaveable { mutableStateOf<String?>(null) }

    fun openNewPlace() {
        editingPlaceId = null
        placeName = ""
        placePrice = ""
        placeNameError = null
        placePriceError = null
        placeDialogOpen = true
    }

    fun openEditPlace(place: Place) {
        editingPlaceId = place.id
        placeName = place.name
        placePrice = formatCentsForInput(place.priceCents)
        placeNameError = null
        placePriceError = null
        placeDialogOpen = true
    }

    fun openNormalDialog() {
        normalText = formatCentsForInput(settings.normalPriceCents)
        normalError = null
        normalDialogOpen = true
    }

    fun openNightDialog() {
        nightOn = settings.nightExtraCents > 0L
        nightExtraText = formatCentsForInput(settings.nightExtraCents)
        nightStartText = formatClockMinute(settings.nightStartMinute)
        nightEndText = formatClockMinute(settings.nightEndMinute)
        nightExtraError = null
        nightStartError = null
        nightEndError = null
        nightDialogOpen = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Bairros e preços", onBack = onVoltar)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val faltaPreco = settings.normalPriceCents <= 0L
            Cartao {
                LinhaDeMenu(
                    "Preço normal da corrida",
                    if (faltaPreco) "Falta colocar" else dinheiro(settings.normalPriceCents),
                    { openNormalDialog() },
                )
                Text(
                    text = if (faltaPreco) {
                        "Sem ele o robô não diz o valor para bairro fora da lista."
                    } else {
                        "Vale para todo bairro da cidade que não está na lista abaixo."
                    },
                    fontSize = 13.sp,
                    color = if (faltaPreco) MotoCores.Erro else MotoCores.Cinza,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }

            Rotulo("BAIRROS E LUGARES COM OUTRO PREÇO")
            Cartao {
                if (activePlaces.isEmpty()) {
                    Text(
                        text = "Nenhum. Coloque aqui só o que custa diferente do preço normal.",
                        fontSize = 14.sp,
                        color = MotoCores.Cinza,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    activePlaces.forEachIndexed { index, place ->
                        if (index > 0) HorizontalDivider(color = MotoCores.Borda)
                        LinhaDeMenu(place.name, dinheiro(place.priceCents), { openEditPlace(place) })
                    }
                }
            }

            Rotulo("REGRA ENTRE DOIS LUGARES")
            Cartao {
                Column(modifier = Modifier.selectableGroup()) {
                    PriceRuleOption(
                        label = "O mais caro dos dois",
                        selected = settings.priceRule == PriceRule.HIGHEST,
                        onSelect = { onRegra(PriceRule.HIGHEST) },
                    )
                    HorizontalDivider(color = MotoCores.Borda)
                    PriceRuleOption(
                        label = "O preço do lugar para onde vai",
                        selected = settings.priceRule == PriceRule.DESTINATION,
                        onSelect = { onRegra(PriceRule.DESTINATION) },
                    )
                }
            }

            Cartao {
                LinhaDeMenu("Preço da noite", formatNightSummary(settings), { openNightDialog() })
                HorizontalDivider(color = MotoCores.Borda)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Outra cidade, roça ou viagem",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MotoCores.Texto,
                    )
                    Text(
                        text = "A atendente combina o valor",
                        fontSize = 13.sp,
                        color = MotoCores.Cinza,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MotoCores.Fundo)
                .safeBottomBarPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            BotaoPrincipal("+ Novo bairro ou lugar", { openNewPlace() }, Modifier.fillMaxWidth())
        }
    }

    if (placeDialogOpen) {
        val currentId = editingPlaceId
        AlertDialog(
            onDismissRequest = { placeDialogOpen = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = if (currentId == null) "Novo bairro ou lugar" else "Editar bairro ou lugar",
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
                        "Nome do bairro ou lugar",
                        placeName,
                        {
                            placeName = it
                            placeNameError = null
                        },
                        null,
                        placeNameError,
                        KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    Campo(
                        "Preço",
                        placePrice,
                        {
                            placePrice = it
                            placePriceError = null
                        },
                        "Ex.: 10 ou 10,00",
                        placePriceError,
                        KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    if (currentId != null) {
                        TextButton(
                            onClick = {
                                placeDialogOpen = false
                                onTirarLugar(currentId)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Text(
                                text = "Tirar da lista",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MotoCores.Erro,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                BotaoPrincipal(
                    "Salvar",
                    {
                        val trimmedName = placeName.trim()
                        val normalizedName = normalizePlaceName(trimmedName)
                        val duplicated = normalizedName.isNotEmpty() && activePlaces.any {
                            it.id != currentId && normalizePlaceName(it.name) == normalizedName
                        }
                        val cents = lerCentavos(placePrice)
                        var valid = true
                        when {
                            trimmedName.isEmpty() -> {
                                placeNameError = "Digite o nome do bairro ou lugar."
                                valid = false
                            }
                            duplicated -> {
                                placeNameError = "Já existe um lugar com esse nome."
                                valid = false
                            }
                        }
                        when {
                            cents == null -> {
                                placePriceError = "Valor inválido. Ex.: 10 ou 10,00"
                                valid = false
                            }
                            cents <= 0L -> {
                                placePriceError = "Digite um valor maior que zero."
                                valid = false
                            }
                        }
                        if (valid && cents != null) {
                            placeDialogOpen = false
                            onSalvarLugar(currentId, trimmedName, cents)
                        }
                    },
                )
            },
            dismissButton = {
                BotaoContorno("Cancelar", { placeDialogOpen = false })
            },
        )
    }

    if (normalDialogOpen) {
        AlertDialog(
            onDismissRequest = { normalDialogOpen = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Preço normal da corrida",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MotoCores.Texto,
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Campo(
                        "Preço",
                        normalText,
                        {
                            normalText = it
                            normalError = null
                        },
                        "Ex.: 10 ou 10,00",
                        normalError,
                        KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            },
            confirmButton = {
                BotaoPrincipal(
                    "Salvar",
                    {
                        val cents = lerCentavos(normalText)
                        when {
                            cents == null -> normalError = "Valor inválido. Ex.: 10 ou 10,00"
                            cents <= 0L -> normalError = "Digite um valor maior que zero."
                            else -> {
                                normalDialogOpen = false
                                onPrecoNormal(cents)
                            }
                        }
                    },
                )
            },
            dismissButton = {
                BotaoContorno("Cancelar", { normalDialogOpen = false })
            },
        )
    }

    if (nightDialogOpen) {
        val parsedStartPreview = parseClockMinute(nightStartText)
        val parsedEndPreview = parseClockMinute(nightEndText)
        AlertDialog(
            onDismissRequest = { nightDialogOpen = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Preço da noite",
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
                        "Cobrar a mais à noite",
                        "Soma esse valor nas corridas desse horário",
                        nightOn,
                        { checked ->
                            nightOn = checked
                            nightExtraError = null
                            nightStartError = null
                            nightEndError = null
                        },
                    )
                    if (nightOn) {
                        Campo(
                            "Valor a mais",
                            nightExtraText,
                            {
                                nightExtraText = it
                                nightExtraError = null
                            },
                            "Ex.: 3 ou 3,50",
                            nightExtraError,
                            KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                        Campo(
                            "Começa",
                            nightStartText,
                            {
                                nightStartText = it
                                nightStartError = null
                            },
                            "Ex.: 22:00",
                            nightStartError,
                            KeyboardOptions(keyboardType = KeyboardType.Text),
                        )
                        Campo(
                            "Termina",
                            nightEndText,
                            {
                                nightEndText = it
                                nightEndError = null
                            },
                            "Ex.: 06:00",
                            nightEndError,
                            KeyboardOptions(keyboardType = KeyboardType.Text),
                        )
                        if (parsedStartPreview != null && parsedEndPreview != null && parsedEndPreview < parsedStartPreview) {
                            Text(
                                text = "Termina no dia seguinte",
                                fontSize = 13.sp,
                                color = MotoCores.Cinza,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                BotaoPrincipal(
                    "Salvar",
                    {
                        if (!nightOn) {
                            nightDialogOpen = false
                            onNoite(0L, settings.nightStartMinute, settings.nightEndMinute)
                        } else {
                            val extra = lerCentavos(nightExtraText)
                            val startMin = parseClockMinute(nightStartText)
                            val endMin = parseClockMinute(nightEndText)
                            var valid = true
                            when {
                                extra == null -> {
                                    nightExtraError = "Valor inválido. Ex.: 3 ou 3,50"
                                    valid = false
                                }
                                extra <= 0L -> {
                                    nightExtraError = "Digite um valor maior que zero."
                                    valid = false
                                }
                            }
                            if (startMin == null) {
                                nightStartError = "Hora inválida. Ex.: 22:00"
                                valid = false
                            }
                            if (endMin == null) {
                                nightEndError = "Hora inválida. Ex.: 06:00"
                                valid = false
                            } else if (startMin != null && startMin == endMin) {
                                nightEndError = "A hora de terminar precisa ser diferente da de começar."
                                valid = false
                            }
                            if (valid && extra != null && startMin != null && endMin != null) {
                                nightDialogOpen = false
                                onNoite(extra, startMin, endMin)
                            }
                        }
                    },
                )
            },
            dismissButton = {
                BotaoContorno("Cancelar", { nightDialogOpen = false })
            },
        )
    }
}

@Composable
private fun PriceRuleOption(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = MotoCores.Texto,
                unselectedColor = MotoCores.Contorno,
            ),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = MotoCores.Texto,
        )
    }
}

private fun formatNightSummary(settings: BaseSettings): String {
    if (settings.nightExtraCents <= 0L) return "Desligado"
    val start = formatShortClock(settings.nightStartMinute)
    val end = formatShortClock(settings.nightEndMinute)
    return "Mais ${dinheiro(settings.nightExtraCents)}, das $start às $end"
}

private fun normalizePlaceName(raw: String): String {
    val collapsed = MULTI_WHITESPACE.replace(raw.trim(), " ")
    val decomposed = Normalizer.normalize(collapsed, Normalizer.Form.NFD)
    return COMBINING_DIACRITICS.replace(decomposed, "").lowercase(Locale.ROOT)
}

/** Zero aparece como campo vazio: quem vai escrever não precisa apagar antes. */
internal fun formatCentsForInput(cents: Long): String = if (cents <= 0L) "" else textoParaCampoDinheiro(cents)

/** Lê hora digitada ("6", "06:00", "0600", "22h", "17:30") em minutos desde 00:00 (0..1439). */
internal fun parseClockMinute(raw: String): Int? {
    val clean = raw.trim()
    val match = CLOCK_REGEX.matchEntire(clean) ?: return null
    val hour = match.groupValues[1].toIntOrNull() ?: return null
    val minuteText = match.groupValues[2]
    // Exige 2 dígitos quando há minutos para não confundir "6:5" ou "6h5" com "06:05" ou "06:50".
    if (clean.contains(':') && minuteText.isEmpty()) return null
    if (minuteText.isNotEmpty() && minuteText.length != 2) return null
    val minute = if (minuteText.isEmpty()) 0 else minuteText.toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

internal fun formatClockMinute(minute: Int): String {
    val clamped = minute.coerceIn(0, 1439)
    val h = (clamped / 60).toString().padStart(2, '0')
    val m = (clamped % 60).toString().padStart(2, '0')
    return "$h:$m"
}

internal fun formatShortClock(minute: Int): String {
    val clamped = minute.coerceIn(0, 1439)
    val h = clamped / 60
    val m = clamped % 60
    return if (m == 0) "${h}h" else "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
}
