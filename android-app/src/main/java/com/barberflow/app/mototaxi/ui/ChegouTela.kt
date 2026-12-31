package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import com.barberflow.app.ui.safeBottomBarPadding
import com.barberflow.app.ui.shell.SubHeader
import com.mototaxiemdia.core.Driver

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChegouTela(
    fora: List<Driver>,
    agora: Long,
    zoneId: String,
    onChegou: (String) -> Unit,
    onNovo: (String, String) -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var abrirNovo by rememberSaveable { mutableStateOf(false) }
    var nomeNovo by rememberSaveable { mutableStateOf("") }
    var telefoneNovo by rememberSaveable { mutableStateOf("") }
    var erroNome by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Quem chegou?", onBack = onVoltar)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "subtitulo") {
                Text(
                    text = "Entra no fim da fila.",
                    color = MotoCores.Cinza,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
            if (fora.isEmpty()) {
                item(key = "vazio") {
                    Cartao {
                        Text(
                            text = "Todos os motoqueiros cadastrados já estão na base ou na rua. Toque em + Novo motoqueiro se chegou alguém novo.",
                            color = MotoCores.Cinza,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            } else {
                items(fora, key = { it.id }) { driver ->
                    val detalhe = if (driver.since > 0L && mesmoDia(driver.since, agora, zoneId)) {
                        "saiu ${hora(driver.since, zoneId)}"
                    } else {
                        "não veio hoje"
                    }
                    Cartao {
                        AoLadoOuEmbaixo(
                            principal = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = driver.name,
                                        color = MotoCores.Texto,
                                        fontSize = 16.sp,
                                        lineHeight = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = detalhe,
                                        color = MotoCores.Cinza,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                    )
                                }
                            },
                            lateral = {
                                BotaoPrincipal(
                                    texto = "Chegou",
                                    onClick = { onChegou(driver.id) },
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            vao = 12.dp,
                            vaoEmbaixo = 8.dp,
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MotoCores.Fundo)
                .safeBottomBarPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            BotaoPrincipal(
                texto = "+ Novo motoqueiro",
                onClick = {
                    nomeNovo = ""
                    telefoneNovo = ""
                    erroNome = null
                    abrirNovo = true
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (abrirNovo) {
        BasicAlertDialog(
            onDismissRequest = { abrirNovo = false },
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
                        text = "Novo motoqueiro",
                        color = MotoCores.Texto,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Campo(
                        rotulo = "Nome",
                        valor = nomeNovo,
                        onMudar = {
                            nomeNovo = it
                            erroNome = null
                        },
                        erro = erroNome,
                        teclado = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    )
                    Campo(
                        rotulo = "Telefone (se quiser)",
                        valor = telefoneNovo,
                        onMudar = { telefoneNovo = it },
                        teclado = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                    BotoesResponsivos(
                        primeiro = { mod ->
                            BotaoContorno(
                                texto = "Cancelar",
                                onClick = { abrirNovo = false },
                                modifier = mod,
                            )
                        },
                        segundo = { mod ->
                            BotaoPrincipal(
                                texto = "Salvar",
                                onClick = {
                                    val limpo = nomeNovo.trim()
                                    if (limpo.isEmpty()) {
                                        erroNome = "Escreva o nome"
                                    } else {
                                        abrirNovo = false
                                        onNovo(limpo, telefoneNovo.trim())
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
