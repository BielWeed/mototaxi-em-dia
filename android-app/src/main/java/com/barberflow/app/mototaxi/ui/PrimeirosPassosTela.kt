package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.ui.estiloSemPartirPalavra
import com.barberflow.app.ui.safeBottomBarPadding
import com.barberflow.app.ui.shell.SubHeader

private val StepDoneCircle = Color(0xFF2E8B57)
private val StepDoneText = Color(0xFF1E6B47)
private val StepDoneBannerBg = Color(0xFFE1F1E7)
private val StepPendingCircle = Color(0xFFEFECE4)

enum class Passo {
    NOME,
    HORARIO,
    MOTOQUEIROS,
    PRECOS,
    ROBO,
}

@Composable
fun PrimeirosPassosTela(
    feitos: Set<Passo>,
    /** Aberta de Ajustes tem volta; no começo ela é a própria aba. */
    onVoltar: (() -> Unit)? = null,
    onAbrir: (Passo) -> Unit,
) {
    val allSteps = Passo.entries
    val doneCount = allSteps.count { it in feitos }
    val nextStep = allSteps.firstOrNull { it !in feitos }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        if (onVoltar != null) SubHeader(title = "Primeiros passos", onBack = onVoltar)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onVoltar == null) {
                Text(
                    text = "Primeiros passos",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = MotoCores.Texto,
                    modifier = Modifier.semantics { heading() },
                )
            }

            if (nextStep == null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = StepDoneBannerBg,
                    border = BorderStroke(1.dp, StepDoneCircle),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Tudo pronto para atender",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = StepDoneText,
                        )
                        Text(
                            text = "A base já pode receber corridas no WhatsApp.",
                            fontSize = 14.sp,
                            color = MotoCores.Texto,
                        )
                    }
                }
            } else {
                Text(
                    text = "$doneCount de ${allSteps.size} passos feitos. Toque para configurar.",
                    fontSize = 14.sp,
                    color = MotoCores.Cinza,
                )
            }

            Cartao {
                allSteps.forEachIndexed { index, step ->
                    if (index > 0) HorizontalDivider(color = MotoCores.Borda)
                    StepRow(
                        number = index + 1,
                        step = step,
                        done = step in feitos,
                        isNext = step == nextStep,
                        onClick = { onAbrir(step) },
                    )
                }
            }
        }

        if (nextStep != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MotoCores.Fundo)
                    .safeBottomBarPadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                BotaoPrincipal(nextStep.actionLabel(), { onAbrir(nextStep) }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun StepRow(
    number: Int,
    step: Passo,
    done: Boolean,
    isNext: Boolean,
    onClick: () -> Unit,
) {
    val circleBg = when {
        done -> StepDoneCircle
        isNext -> MotoCores.Amarelo
        else -> StepPendingCircle
    }
    val circleTextColor = if (done) Color.White else MotoCores.Texto
    val circleSize = (28f * maxOf(1f, LocalDensity.current.fontScale * 0.75f)).dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = if (done) "Feito" else "Falta fazer" }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(circleSize)
                .clip(CircleShape)
                .background(circleBg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (done) "✓" else number.toString(),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = circleTextColor,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val estilo = LocalTextStyle.current.copy(
                    fontSize = 16.sp,
                    fontWeight = if (isNext) FontWeight.Bold else FontWeight.Medium,
                    color = MotoCores.Texto,
                )
                Text(text = step.title(), style = estiloSemPartirPalavra(step.title(), estilo, constraints.maxWidth, rememberTextMeasurer()))
            }
            Text(
                text = if (done) "Feito" else step.hint(),
                fontSize = 13.sp,
                color = if (done) StepDoneText else MotoCores.Cinza,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "›",
            fontSize = 22.sp,
            color = MotoCores.Cinza,
        )
    }
}

private fun Passo.title(): String = when (this) {
    Passo.NOME -> "Nome da base e cidade"
    Passo.HORARIO -> "Horário da base"
    Passo.MOTOQUEIROS -> "Motoqueiros"
    Passo.PRECOS -> "Preço da corrida"
    Passo.ROBO -> "Ligar o robô"
}

private fun Passo.hint(): String = when (this) {
    Passo.NOME -> "Aparece nas mensagens e abre o mapa certo"
    Passo.HORARIO -> "Quando a base aceita corridas"
    Passo.MOTOQUEIROS -> "Quem trabalha na base"
    Passo.PRECOS -> "Sem ele o robô não diz o valor ao passageiro"
    Passo.ROBO -> "Responder passageiros no WhatsApp"
}

private fun Passo.actionLabel(): String = when (this) {
    Passo.NOME -> "Informar nome da base"
    Passo.HORARIO -> "Definir horário"
    Passo.MOTOQUEIROS -> "Cadastrar motoqueiros"
    Passo.PRECOS -> "Colocar o preço da corrida"
    Passo.ROBO -> "Ligar o robô"
}
