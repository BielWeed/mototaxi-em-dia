package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.ui.safeBottomBarPadding
import com.barberflow.app.ui.shell.ScreenColumn
import com.barberflow.app.ui.shell.SubHeader
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.Place

data class NovaCorridaForm(
    val pickup: String = "",
    val dropoff: String = "",
    val priceCents: Long? = null,
    val passengerName: String = "",
    val passengerPhone: String = "",
    val isParcel: Boolean = false,
    val parcelWhat: String = "",
    val parcelReceiver: String = "",
    val parcelPayer: ParcelPayer? = null,
    val scheduledAt: Long? = null,
    val changeForCents: Long? = null,
    val note: String = "",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NovaCorridaTela(
    places: List<Place>,
    sugestaoDePreco: (origem: String, destino: String, quando: Long?) -> Long?,
    inicial: NovaCorridaForm = NovaCorridaForm(),
    agora: Long,
    zoneId: String,
    aceitaEncomenda: Boolean,
    onPronto: (NovaCorridaForm) -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val inicialSugerido = remember {
        if (inicial.priceCents == null && (inicial.pickup.isNotBlank() || inicial.dropoff.isNotBlank())) {
            sugestaoDePreco(inicial.pickup, inicial.dropoff, inicial.scheduledAt)
        } else {
            null
        }
    }
    var pickup by rememberSaveable { mutableStateOf(inicial.pickup) }
    var dropoff by rememberSaveable { mutableStateOf(inicial.dropoff) }
    var valorTexto by rememberSaveable {
        mutableStateOf((inicial.priceCents ?: inicialSugerido)?.let(::textoParaCampoDinheiro).orEmpty())
    }
    var mexeuNoValor by rememberSaveable { mutableStateOf(inicial.priceCents != null) }
    var nome by rememberSaveable { mutableStateOf(inicial.passengerName) }
    var telefone by rememberSaveable { mutableStateOf(inicial.passengerPhone) }
    var encomenda by rememberSaveable { mutableStateOf(aceitaEncomenda && inicial.isParcel) }
    var oQueE by rememberSaveable { mutableStateOf(inicial.parcelWhat) }
    var quemRecebe by rememberSaveable { mutableStateOf(inicial.parcelReceiver) }
    var quemPagaNome by rememberSaveable {
        mutableStateOf(inicial.parcelPayer?.name ?: ParcelPayer.SENDER.name)
    }
    var outraHora by rememberSaveable { mutableStateOf(inicial.scheduledAt != null) }
    var diaAmanha by rememberSaveable { mutableStateOf(isAmanha(inicial.scheduledAt, agora, zoneId)) }
    var horaTexto by rememberSaveable {
        mutableStateOf(inicial.scheduledAt?.let { hora(it, zoneId) } ?: horaSugeridaPadrao(agora, zoneId))
    }
    var trocoTexto by rememberSaveable {
        mutableStateOf(inicial.changeForCents?.let(::textoParaCampoDinheiro).orEmpty())
    }
    var observacao by rememberSaveable { mutableStateOf(inicial.note) }

    var erroPickup by rememberSaveable { mutableStateOf<String?>(null) }
    var erroDropoff by rememberSaveable { mutableStateOf<String?>(null) }
    var erroValor by rememberSaveable { mutableStateOf<String?>(null) }
    var erroHora by rememberSaveable { mutableStateOf<String?>(null) }
    var erroTroco by rememberSaveable { mutableStateOf<String?>(null) }

    val activePlaces = remember(places) { places.filter { !it.archived } }
    val scheduledMsAtual = if (outraHora) parseHorarioNoDia(horaTexto, diaAmanha, agora, zoneId) else null
    val sugeridoAtual = remember(places, pickup, dropoff, scheduledMsAtual) { sugestaoDePreco(pickup, dropoff, scheduledMsAtual) }

    fun recalcularSeLivre(novoDe: String, novoPara: String, novaOutraHora: Boolean, novoAmanha: Boolean, novaHora: String) {
        if (mexeuNoValor) return
        val quando = if (novaOutraHora) parseHorarioNoDia(novaHora, novoAmanha, agora, zoneId) else null
        val preco = sugestaoDePreco(novoDe, novoPara, quando)
        valorTexto = preco?.let(::textoParaCampoDinheiro).orEmpty()
        erroValor = null
    }

    val ajudaValor = if (!mexeuNoValor && sugeridoAtual != null) {
        "Já veio dos seus preços. Pode mudar. Valor por moto."
    } else {
        "Valor por moto. Deixe vazio para combinar."
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Nova corrida", onBack = onVoltar)
        ScreenColumn(modifier = Modifier.weight(1f)) {
            Text(
                text = "Para quem ligou ou veio até o ponto.",
                color = MotoCores.Cinza,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )

            Campo(
                rotulo = "Onde buscar",
                valor = pickup,
                onMudar = {
                    pickup = it
                    erroPickup = null
                    recalcularSeLivre(it, dropoff, outraHora, diaAmanha, horaTexto)
                },
                erro = erroPickup,
                teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            Campo(
                rotulo = "Para onde vai",
                valor = dropoff,
                onMudar = {
                    dropoff = it
                    erroDropoff = null
                    recalcularSeLivre(pickup, it, outraHora, diaAmanha, horaTexto)
                },
                erro = erroDropoff,
                teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            if (activePlaces.isNotEmpty()) {
                val query = dropoff.trim()
                val exato = activePlaces.any { it.name.equals(query, ignoreCase = true) }
                if (!exato) {
                    val candidatos = if (query.isEmpty()) {
                        activePlaces.take(8)
                    } else {
                        activePlaces.filter { it.name.contains(query, ignoreCase = true) }.take(8)
                    }
                    if (candidatos.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            candidatos.forEach { place ->
                                ChipLugar(
                                    nome = place.name,
                                    onClick = {
                                        dropoff = place.name
                                        erroDropoff = null
                                        recalcularSeLivre(pickup, place.name, outraHora, diaAmanha, horaTexto)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Campo(
                rotulo = "Valor",
                valor = valorTexto,
                onMudar = {
                    valorTexto = it
                    mexeuNoValor = true
                    erroValor = null
                },
                ajuda = ajudaValor,
                erro = erroValor,
                teclado = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )

            Campo(
                rotulo = "Nome (se quiser)",
                valor = nome,
                onMudar = { nome = it },
                teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )

            Campo(
                rotulo = "Telefone (se quiser)",
                valor = telefone,
                onMudar = { telefone = it },
                teclado = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )

            Cartao {
                if (aceitaEncomenda) {
                    LinhaComChave(
                        titulo = "É encomenda",
                        detalhe = null,
                        ligado = encomenda,
                        onMudar = { encomenda = it },
                    )
                }
                LinhaComChave(
                    titulo = "É para outra hora",
                    detalhe = null,
                    ligado = outraHora,
                    onMudar = { ligada ->
                        outraHora = ligada
                        erroHora = null
                        recalcularSeLivre(pickup, dropoff, ligada, diaAmanha, horaTexto)
                    },
                    comDivisoria = aceitaEncomenda,
                )
            }

            if (aceitaEncomenda && encomenda) {
                Cartao {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Rotulo("ENCOMENDA")
                        Campo(
                            rotulo = "O que é a encomenda",
                            valor = oQueE,
                            onMudar = { oQueE = it },
                            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )
                        Campo(
                            rotulo = "Quem vai receber",
                            valor = quemRecebe,
                            onMudar = { quemRecebe = it },
                            teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        )
                        Text(
                            text = "Quem paga o motoqueiro?",
                            color = MotoCores.Cinza,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        BotoesResponsivos(
                            primeiro = { mod ->
                                OpcaoBotao(
                                    texto = "Quem manda",
                                    selecionado = quemPagaNome == ParcelPayer.SENDER.name,
                                    onClick = { quemPagaNome = ParcelPayer.SENDER.name },
                                    modifier = mod,
                                )
                            },
                            segundo = { mod ->
                                OpcaoBotao(
                                    texto = "Quem recebe",
                                    selecionado = quemPagaNome == ParcelPayer.RECEIVER.name,
                                    onClick = { quemPagaNome = ParcelPayer.RECEIVER.name },
                                    modifier = mod,
                                )
                            },
                            modifier = Modifier.selectableGroup(),
                        )
                    }
                }
            }

            if (outraHora) {
                Cartao {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Rotulo("HORA MARCADA")
                        BotoesResponsivos(
                            primeiro = { mod ->
                                OpcaoBotao(
                                    texto = "Hoje",
                                    selecionado = !diaAmanha,
                                    onClick = {
                                        diaAmanha = false
                                        erroHora = null
                                        recalcularSeLivre(pickup, dropoff, outraHora, false, horaTexto)
                                    },
                                    modifier = mod,
                                )
                            },
                            segundo = { mod ->
                                OpcaoBotao(
                                    texto = "Amanhã",
                                    selecionado = diaAmanha,
                                    onClick = {
                                        diaAmanha = true
                                        erroHora = null
                                        recalcularSeLivre(pickup, dropoff, outraHora, true, horaTexto)
                                    },
                                    modifier = mod,
                                )
                            },
                            modifier = Modifier.selectableGroup(),
                        )
                        Campo(
                            rotulo = "Hora marcada",
                            valor = horaTexto,
                            onMudar = { novaHora ->
                                horaTexto = novaHora
                                erroHora = null
                                recalcularSeLivre(pickup, dropoff, outraHora, diaAmanha, novaHora)
                            },
                            ajuda = "Ex.: 17:30",
                            erro = erroHora,
                            teclado = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                }
            }

            Campo(
                rotulo = "Troco para (se precisar)",
                valor = trocoTexto,
                onMudar = {
                    trocoTexto = it
                    erroTroco = null
                },
                erro = erroTroco,
                teclado = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )

            Campo(
                rotulo = "Observação (se quiser)",
                valor = observacao,
                onMudar = { observacao = it },
                umaLinha = false,
                teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            Spacer(Modifier.height(16.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MotoCores.Fundo)
                .safeBottomBarPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            BotaoPrincipal(
                texto = "Pronto, escolher a moto",
                onClick = {
                    val de = pickup.trim()
                    val para = dropoff.trim()
                    val valorLimpo = valorTexto.trim()
                    val cents = if (valorLimpo.isEmpty()) null else lerCentavos(valorLimpo)
                    val trocoLimpo = trocoTexto.trim()
                    val trocoCents = if (trocoLimpo.isEmpty()) null else lerCentavos(trocoLimpo)
                    val scheduled = if (outraHora) parseHorarioNoDia(horaTexto, diaAmanha, agora, zoneId) else null

                    var ok = true
                    if (de.isEmpty()) {
                        erroPickup = "Escreva onde buscar"
                        ok = false
                    }
                    if (para.isEmpty()) {
                        erroDropoff = "Escreva para onde vai"
                        ok = false
                    }
                    if (valorLimpo.isNotEmpty() && (cents == null || cents <= 0L)) {
                        erroValor = "Valor inválido. Ex.: 10 ou 12,50"
                        ok = false
                    }
                    if (outraHora && scheduled == null) {
                        erroHora = "Digite a hora assim: 17:30"
                        ok = false
                    } else if (scheduled != null && scheduled <= agora) {
                        erroHora = "Essa hora já passou. Escolha outra ou toque em Amanhã"
                        ok = false
                    }
                    if (trocoLimpo.isNotEmpty() && (trocoCents == null || trocoCents <= 0L)) {
                        erroTroco = "Troco inválido. Ex.: 50"
                        ok = false
                    }
                    if (ok) {
                        val ehEncomenda = aceitaEncomenda && encomenda
                        onPronto(
                            NovaCorridaForm(
                                pickup = de,
                                dropoff = para,
                                priceCents = cents,
                                passengerName = nome.trim(),
                                passengerPhone = telefone.trim(),
                                isParcel = ehEncomenda,
                                parcelWhat = if (ehEncomenda) oQueE.trim() else "",
                                parcelReceiver = if (ehEncomenda) quemRecebe.trim() else "",
                                parcelPayer = if (ehEncomenda) {
                                    ParcelPayer.entries.firstOrNull { it.name == quemPagaNome } ?: ParcelPayer.SENDER
                                } else {
                                    null
                                },
                                scheduledAt = scheduled,
                                changeForCents = trocoCents,
                                note = observacao.trim(),
                            ),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ChipLugar(nome: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MotoCores.Branco,
        border = BorderStroke(1.dp, MotoCores.Borda),
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = nome,
                color = MotoCores.Texto,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun OpcaoBotao(
    texto: String,
    selecionado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = if (selecionado) MotoCores.Amarelo else MotoCores.Branco,
        border = if (selecionado) null else BorderStroke(1.dp, MotoCores.Contorno),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .selectable(
                selected = selecionado,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = texto,
                color = MotoCores.Texto,
                fontSize = 14.sp,
                fontWeight = if (selecionado) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}
