package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.RapidTapGuard
import com.barberflow.app.ui.estiloSemPartirPalavra
import com.mototaxiemdia.core.ParcelPayer
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import java.util.Locale

private val PT_BR: Locale = Locale.forLanguageTag("pt-BR")
private val SHAPE_BOTAO = RoundedCornerShape(14.dp)
private val SHAPE_CARTAO = RoundedCornerShape(16.dp)
private val SHAPE_CAMPO = RoundedCornerShape(12.dp)
private const val ESCALA_EMPILHAR = 1.35f

/** Paleta exata do desenho (docs/desenho/base_tela.py e telas.py). */
object MotoCores {
    val Texto = Color(0xFF17181A)
    val Cinza = Color(0xFF5F6166)
    val Amarelo = Color(0xFFFFC629)
    val AmareloClaro = Color(0xFFFFF3CC)
    val Borda = Color(0xFFE6E3DB)
    val Contorno = Color(0xFF8B8A85)
    val Fundo = Color(0xFFF8F6F0)
    val Erro = Color(0xFFB3261E)
    val ErroFundo = Color(0xFFF9DEDC)
    val Branco = Color(0xFFFFFFFF)
    val Preto = Color(0xFF17181A)
    val VerdeFundo = Color(0xFFE1F1E7)
    val VerdePonto = Color(0xFF2E8B57)
    val VerdeTexto = Color(0xFF1E6B47)
    val ChaveDesligada = Color(0xFFD9D3C9)
    val Neutro = Color(0xFFEFECE4)
    val Dica = Color(0xFF8E877D)
    val TextoSobreEscuro = Color(0xFFCFCBC0)
    val TopoStatus = Color(0xFFEDEAE1)
}

@Composable
internal fun BotaoPrincipal(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    BotaoBase(
        texto = texto,
        onClick = onClick,
        fundo = MotoCores.Amarelo,
        corTexto = MotoCores.Texto,
        borda = null,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
internal fun BotaoContorno(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    BotaoBase(
        texto = texto,
        onClick = onClick,
        fundo = MotoCores.Branco,
        corTexto = MotoCores.Texto,
        borda = BorderStroke(1.dp, if (enabled) MotoCores.Contorno else MotoCores.Borda),
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
internal fun BotaoPreto(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    BotaoBase(
        texto = texto,
        onClick = onClick,
        fundo = MotoCores.Preto,
        corTexto = MotoCores.Branco,
        borda = null,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
internal fun BotaoPerigo(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    BotaoBase(
        texto = texto,
        onClick = onClick,
        fundo = MotoCores.Erro,
        corTexto = MotoCores.Branco,
        borda = null,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
private fun BotaoBase(
    texto: String,
    onClick: () -> Unit,
    fundo: Color,
    corTexto: Color,
    borda: BorderStroke?,
    modifier: Modifier,
    enabled: Boolean,
) {
    // Guarda próprio por botão: bloqueia toque duplo rápido no mesmo controle sem travar toques em botões diferentes.
    val tapGuard = remember { RapidTapGuard() }
    val bg = if (enabled) fundo else fundo.copy(alpha = 0.48f)
    val fg = if (enabled) corTexto else corTexto.copy(alpha = 0.58f)
    Surface(
        onClick = { if (enabled) tapGuard.tap(onClick) },
        enabled = enabled,
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        shape = SHAPE_BOTAO,
        color = bg,
        contentColor = fg,
        border = borda,
    ) {
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = texto,
                color = fg,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun Cartao(
    modifier: Modifier = Modifier,
    fundo: Color = MotoCores.Branco,
    borda: Color? = MotoCores.Borda,
    larguraBorda: Dp = 1.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SHAPE_CARTAO,
        color = fundo,
        border = borda?.let { BorderStroke(larguraBorda, it) },
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun Rotulo(
    texto: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = texto.uppercase(PT_BR),
        color = MotoCores.Cinza,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.2.sp,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
internal fun LinhaDeMenu(
    titulo: String,
    detalhe: String?,
    onClick: () -> Unit,
    perigo: Boolean = false,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    comDivisoria: Boolean = false,
) {
    val tapGuard = remember { RapidTapGuard() }
    Column(modifier = modifier.fillMaxWidth()) {
        if (comDivisoria) {
            HorizontalDivider(thickness = 1.dp, color = MotoCores.Borda)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(enabled = enabled, role = Role.Button) {
                    if (enabled) tapGuard.tap(onClick)
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = titulo,
                    color = if (perigo) MotoCores.Erro else MotoCores.Texto,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (!detalhe.isNullOrBlank()) {
                    Text(
                        text = detalhe,
                        color = MotoCores.Cinza,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (perigo) MotoCores.Erro else MotoCores.Cinza,
            )
        }
    }
}

@Composable
internal fun LinhaComChave(
    titulo: String,
    detalhe: String?,
    ligado: Boolean,
    onMudar: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    comDivisoria: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (comDivisoria) {
            HorizontalDivider(thickness = 1.dp, color = MotoCores.Borda)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .toggleable(
                    value = ligado,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onMudar,
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = titulo,
                    color = MotoCores.Texto,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (!detalhe.isNullOrBlank()) {
                    Text(
                        text = detalhe,
                        color = MotoCores.Cinza,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = ligado,
                onCheckedChange = null,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MotoCores.Branco,
                    checkedTrackColor = MotoCores.VerdePonto,
                    checkedBorderColor = MotoCores.VerdePonto,
                    uncheckedThumbColor = MotoCores.Branco,
                    uncheckedTrackColor = MotoCores.ChaveDesligada,
                    uncheckedBorderColor = MotoCores.ChaveDesligada,
                ),
            )
        }
    }
}

@Composable
internal fun Rota(
    de: String,
    para: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Column(
                modifier = Modifier
                    .width(12.dp)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .border(2.5.dp, MotoCores.Texto, CircleShape),
                )
                // O traço cresce junto com o endereço de origem quando a letra aumenta para 200%.
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .weight(1f, fill = true)
                        .padding(top = 2.dp)
                        .background(MotoCores.Contorno),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = de,
                color = MotoCores.Texto,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 8.dp),
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.width(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(MotoCores.Texto, RoundedCornerShape(2.dp)),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = para,
                color = MotoCores.Texto,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun CabecalhoDeAba(
    titulo: String,
    botao: String?,
    onBotao: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // BoxWithConstraints fica por fora de AoLadoOuEmbaixo (que consulta minIntrinsicWidth).
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp),
    ) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val baseStyle = MaterialTheme.typography.headlineMedium.copy(
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            color = MotoCores.Texto,
        )
        val style = remember(titulo, baseStyle, constraints.maxWidth, density, measurer) {
            estiloSemPartirPalavra(titulo, baseStyle, constraints.maxWidth, measurer)
        }
        AoLadoOuEmbaixo(
            principal = {
                Text(
                    text = titulo,
                    style = style,
                    color = MotoCores.Texto,
                    modifier = Modifier.semantics { heading() },
                )
            },
            lateral = {
                if (!botao.isNullOrBlank()) {
                    BotaoContorno(texto = botao, onClick = onBotao)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            vao = 12.dp,
            vaoEmbaixo = 8.dp,
        )
    }
}

/** O que sobra dos lados do rótulo no campo mais apertado, o de dentro de uma janela (320 dp de tela deixam 200 para ele). */
private const val MARGEM_DO_ROTULO = 130

@Composable
internal fun Campo(
    rotulo: String,
    valor: String,
    onMudar: (String) -> Unit,
    ajuda: String? = null,
    erro: String? = null,
    teclado: KeyboardOptions = KeyboardOptions.Default,
    modifier: Modifier = Modifier,
    dica: String? = null,
    umaLinha: Boolean = true,
    enabled: Boolean = true,
) {
    // O rótulo que flutua na borda só tem lugar para uma linha: com a letra grande ele invadiria o que está acima. Aí ele fica por cima do campo.
    val estiloFlutuante = MaterialTheme.typography.bodySmall
    val larguraDoRotulo = rememberTextMeasurer().measure(rotulo, estiloFlutuante, softWrap = false, maxLines = 1).size.width
    val cabeNaBorda = with(LocalDensity.current) { larguraDoRotulo.toDp() } <= (LocalConfiguration.current.screenWidthDp - MARGEM_DO_ROTULO).dp
    if (!cabeNaBorda) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(rotulo, style = estiloFlutuante, color = MotoCores.Cinza)
            CampoDesenhado(null, valor, onMudar, ajuda, erro, teclado, Modifier.semantics { if (valor.isEmpty()) contentDescription = rotulo }, dica, umaLinha, enabled)
        }
    } else {
        CampoDesenhado(rotulo, valor, onMudar, ajuda, erro, teclado, modifier, dica, umaLinha, enabled)
    }
}

@Composable
private fun CampoDesenhado(
    rotulo: String?,
    valor: String,
    onMudar: (String) -> Unit,
    ajuda: String?,
    erro: String?,
    teclado: KeyboardOptions,
    modifier: Modifier,
    dica: String?,
    umaLinha: Boolean,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = valor,
        onValueChange = onMudar,
        label = rotulo?.let { { Text(it) } },
        placeholder = dica?.let { { Text(it, color = MotoCores.Dica) } },
        isError = !erro.isNullOrBlank(),
        supportingText = when {
            !erro.isNullOrBlank() -> {
                {
                    Text(
                        text = erro,
                        color = MotoCores.Erro,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            }
            !ajuda.isNullOrBlank() -> {
                { Text(text = ajuda, color = MotoCores.Cinza) }
            }
            else -> null
        },
        keyboardOptions = teclado,
        singleLine = umaLinha,
        enabled = enabled,
        shape = SHAPE_CAMPO,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MotoCores.Branco,
            unfocusedContainerColor = MotoCores.Branco,
            disabledContainerColor = MotoCores.Neutro,
            focusedBorderColor = MotoCores.Texto,
            unfocusedBorderColor = MotoCores.Contorno,
            errorBorderColor = MotoCores.Erro,
            focusedLabelColor = MotoCores.Texto,
            unfocusedLabelColor = MotoCores.Cinza,
            errorLabelColor = MotoCores.Erro,
            focusedTextColor = MotoCores.Texto,
            unfocusedTextColor = MotoCores.Texto,
            cursorColor = MotoCores.Texto,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun BarraDesfazer(
    mensagem: String,
    onDesfazer: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tapGuard = remember { RapidTapGuard() }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SHAPE_BOTAO,
        color = MotoCores.Preto,
        contentColor = MotoCores.Branco,
    ) {
        AoLadoOuEmbaixo(
            principal = {
                Text(
                    text = mensagem,
                    color = MotoCores.Branco,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            },
            lateral = {
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(enabled = enabled, role = Role.Button) {
                            if (enabled) tapGuard.tap(onDesfazer)
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Desfazer",
                        color = if (enabled) MotoCores.Amarelo else MotoCores.Amarelo.copy(alpha = 0.5f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            vao = 8.dp,
            vaoEmbaixo = 4.dp,
        )
    }
}

/** Coloca dois botões lado a lado na letra comum e empilha quando a letra cresce (200%) ou a tela estreita. */
@Composable
internal fun BotoesResponsivos(
    primeiro: @Composable (Modifier) -> Unit,
    segundo: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    pesoPrimeiro: Float = 1f,
    pesoSegundo: Float = 1f,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        if (density.fontScale >= ESCALA_EMPILHAR || maxWidth < 260.dp) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                primeiro(Modifier.fillMaxWidth())
                segundo(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                primeiro(Modifier.weight(pesoPrimeiro).fillMaxHeight())
                segundo(Modifier.weight(pesoSegundo).fillMaxHeight())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConfirmacaoMoto(
    titulo: String,
    mensagem: String,
    confirmar: String,
    perigo: Boolean,
    onConfirmar: () -> Unit,
    onCancelar: () -> Unit,
) {
    BasicAlertDialog(
        onDismissRequest = onCancelar,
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
                    text = titulo,
                    color = MotoCores.Texto,
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = mensagem,
                    color = MotoCores.Cinza,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                )
                Spacer(Modifier.height(4.dp))
                BotoesResponsivos(
                    primeiro = { mod ->
                        BotaoContorno(texto = "Voltar", onClick = onCancelar, modifier = mod)
                    },
                    segundo = { mod ->
                        if (perigo) {
                            BotaoPerigo(texto = confirmar, onClick = onConfirmar, modifier = mod)
                        } else {
                            BotaoPrincipal(texto = confirmar, onClick = onConfirmar, modifier = mod)
                        }
                    },
                )
            }
        }
    }
}

internal fun nomePassageiro(ride: Ride): String = ride.passengerName.trim().ifBlank { "passageiro" }

internal fun tituloCorridaNaLista(ride: Ride): String {
    val nome = ride.passengerName.trim()
    return when (ride.kind) {
        RideKind.PARCEL -> if (nome.isNotEmpty()) "Encomenda de $nome" else "Encomenda"
        RideKind.PASSENGER -> nome.ifEmpty { "Corrida ${ride.number}" }
    }
}

internal fun quemPagaTexto(payer: ParcelPayer): String = when (payer) {
    ParcelPayer.SENDER -> "quem manda"
    ParcelPayer.RECEIVER -> "quem recebe"
}
