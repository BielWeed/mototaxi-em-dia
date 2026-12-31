package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState

data class DiariaUi(
    val valorCents: Long,
    val paga: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MotoqueiroTela(
    driver: Driver,
    corridasHoje: Int,
    totalHojeCents: Long,
    diaria: DiariaUi?,
    zoneId: String,
    tamanhoDaFila: Int,
    onPassarVez: () -> Unit,
    onSaiuDoPonto: () -> Unit,
    onChegou: () -> Unit,
    onVoltou: () -> Unit,
    onMoverPara: (Int) -> Unit,
    onReceberDiaria: () -> Unit,
    onLigar: () -> Unit,
    onSalvar: (String, String) -> Unit,
    onTirarDaLista: () -> Unit,
    onVoltar: () -> Unit,
    onDesfazerDiaria: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var abrirMudarLugar by rememberSaveable(driver.id) { mutableStateOf(false) }
    var abrirEditar by rememberSaveable(driver.id) { mutableStateOf(false) }
    var abrirConfirmarTirar by rememberSaveable(driver.id) { mutableStateOf(false) }
    var nomeEdit by rememberSaveable(driver.id) { mutableStateOf(driver.name) }
    var telefoneEdit by rememberSaveable(driver.id) { mutableStateOf(driver.phone) }
    var erroNome by rememberSaveable(driver.id) { mutableStateOf<String?>(null) }

    val situacaoTexto = when (driver.state) {
        DriverState.AT_BASE -> {
            val pos = "${driver.place ?: 1}º da fila"
            if (driver.since > 0L) "$pos, desde ${hora(driver.since, zoneId)}" else pos
        }
        DriverState.ON_ROAD -> {
            if (driver.since > 0L) "Na rua, desde ${hora(driver.since, zoneId)}" else "Na rua"
        }
        DriverState.AWAY -> {
            if (driver.since > 0L) "Fora do ponto, desde ${hora(driver.since, zoneId)}" else "Fora do ponto"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = driver.name, onBack = onVoltar)
        ScreenColumn(modifier = Modifier.weight(1f)) {
            Cartao(fundo = MotoCores.AmareloClaro, borda = null) {
                Text(
                    text = situacaoTexto,
                    color = MotoCores.Texto,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            when (driver.state) {
                DriverState.AT_BASE -> {
                    Cartao {
                        val podeMover = tamanhoDaFila > 1
                        if (podeMover) {
                            LinhaDeMenu(
                                titulo = "Passar a vez",
                                detalhe = "Vai para o fim da fila",
                                onClick = onPassarVez,
                            )
                        }
                        LinhaDeMenu(
                            titulo = "Saiu do ponto",
                            detalhe = "Almoço, oficina, foi embora. Volta quando você tocar em Chegou",
                            onClick = onSaiuDoPonto,
                            comDivisoria = podeMover,
                        )
                        if (podeMover) {
                            LinhaDeMenu(
                                titulo = "Mudar o lugar na fila",
                                detalhe = "Você escolhe a posição",
                                onClick = { abrirMudarLugar = true },
                                comDivisoria = true,
                            )
                        }
                    }
                }
                DriverState.ON_ROAD -> {
                    BotaoPreto(
                        texto = "${driver.name} voltou",
                        onClick = onVoltou,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                DriverState.AWAY -> {
                    BotaoPrincipal(
                        texto = "Chegou",
                        onClick = onChegou,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Rotulo("HOJE", modifier = Modifier.padding(top = 4.dp))
            Cartao {
                val corridasTexto = if (corridasHoje == 1) "1 corrida" else "$corridasHoje corridas"
                Text(
                    text = "$corridasTexto, ${dinheiro(totalHojeCents)}",
                    color = MotoCores.Texto,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
                if (diaria != null) {
                    if (!diaria.paga) {
                        LinhaDeMenu(
                            titulo = "Diária: falta receber ${dinheiro(diaria.valorCents)}",
                            detalhe = "Toque para marcar como recebida",
                            onClick = onReceberDiaria,
                            comDivisoria = true,
                        )
                    } else {
                        HorizontalDivider(thickness = 1.dp, color = MotoCores.Borda)
                        AoLadoOuEmbaixo(
                            principal = {
                                Text(
                                    text = "Diária paga: ${dinheiro(diaria.valorCents)}",
                                    color = MotoCores.VerdeTexto,
                                    fontSize = 15.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            },
                            lateral = {
                                BotaoContorno(
                                    texto = "Desfazer",
                                    onClick = onDesfazerDiaria,
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            vao = 8.dp,
                            vaoEmbaixo = 8.dp,
                        )
                    }
                }
            }

            Cartao {
                val temTelefone = driver.phone.isNotBlank()
                if (temTelefone) {
                    LinhaDeMenu(
                        titulo = "Ligar para ${driver.name}",
                        detalhe = telefoneBonito(driver.phone),
                        onClick = onLigar,
                    )
                }
                LinhaDeMenu(
                    titulo = "Mudar nome ou telefone",
                    detalhe = if (temTelefone) telefoneBonito(driver.phone) else null,
                    onClick = {
                        nomeEdit = driver.name
                        telefoneEdit = driver.phone
                        erroNome = null
                        abrirEditar = true
                    },
                    comDivisoria = temTelefone,
                )
                if (driver.state != DriverState.ON_ROAD) {
                    LinhaDeMenu(
                        titulo = "Tirar da lista",
                        detalhe = "Sai da fila. As corridas antigas ficam guardadas",
                        onClick = { abrirConfirmarTirar = true },
                        perigo = true,
                        comDivisoria = true,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (abrirMudarLugar && tamanhoDaFila > 1) {
        BasicAlertDialog(
            onDismissRequest = { abrirMudarLugar = false },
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
                        text = "Qual lugar na fila?",
                        color = MotoCores.Texto,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (lugar in 1..tamanhoDaFila) {
                            val atual = driver.place == lugar
                            if (atual) {
                                BotaoPrincipal(
                                    texto = "${lugar}º",
                                    onClick = {
                                        abrirMudarLugar = false
                                        onMoverPara(lugar)
                                    },
                                    modifier = Modifier.sizeIn(minWidth = 56.dp, minHeight = 48.dp),
                                )
                            } else {
                                BotaoContorno(
                                    texto = "${lugar}º",
                                    onClick = {
                                        abrirMudarLugar = false
                                        onMoverPara(lugar)
                                    },
                                    modifier = Modifier.sizeIn(minWidth = 56.dp, minHeight = 48.dp),
                                )
                            }
                        }
                    }
                    BotaoContorno(
                        texto = "Voltar",
                        onClick = { abrirMudarLugar = false },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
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
                        text = "Mudar nome ou telefone",
                        color = MotoCores.Texto,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Campo(
                        rotulo = "Nome",
                        valor = nomeEdit,
                        onMudar = {
                            nomeEdit = it
                            erroNome = null
                        },
                        erro = erroNome,
                        teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    )
                    Campo(
                        rotulo = "Telefone (se quiser)",
                        valor = telefoneEdit,
                        onMudar = { telefoneEdit = it },
                        teclado = KeyboardOptions(keyboardType = KeyboardType.Phone),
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
                                    val limpo = nomeEdit.trim()
                                    if (limpo.isEmpty()) {
                                        erroNome = "Escreva o nome"
                                    } else {
                                        abrirEditar = false
                                        onSalvar(limpo, telefoneEdit.trim())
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

    if (abrirConfirmarTirar) {
        ConfirmacaoMoto(
            titulo = "Tirar ${driver.name} da lista?",
            mensagem = "${driver.name} sai da lista de motoqueiros. As corridas antigas ficam guardadas.",
            confirmar = "Tirar da lista",
            perigo = true,
            onConfirmar = {
                abrirConfirmarTirar = false
                onTirarDaLista()
            },
            onCancelar = { abrirConfirmarTirar = false },
        )
    }
}
