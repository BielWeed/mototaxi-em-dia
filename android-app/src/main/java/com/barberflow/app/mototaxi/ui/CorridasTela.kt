package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.shell.SubHeader
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val GreenPaidText = Color(0xFF1E6B47)
private val DarkCardSubtext = Color(0xFFCFCBC0)

data class LinhaMotoqueiro(
    val driver: Driver,
    val corridas: Int,
    val totalCents: Long,
    val diariaPaga: Boolean?,
)

data class CorridasUi(
    val totalHoje: Int,
    val diariasHojeCents: Long?,
    val marcadas: List<Ride>,
    val porMotoqueiro: List<LinhaMotoqueiro>,
    val avisoMinutos: Int,
    val zoneId: String,
    val agora: Long,
)

@Composable
fun CorridasTela(
    ui: CorridasUi,
    onAbrirCorrida: (String) -> Unit,
    onAbrirMotoqueiro: (String) -> Unit,
    onReceberDiaria: (String) -> Unit,
    onDesfazerDiaria: (String) -> Unit,
    onVerTodas: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        CabecalhoDeAba("Corridas", null, {}, Modifier.padding(horizontal = 24.dp))
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") {
                SummaryDarkCard(totalToday = ui.totalHoje, feesTodayCents = ui.diariasHojeCents)
            }
            if (ui.marcadas.isNotEmpty()) {
                item(key = "scheduled-label") {
                    Rotulo("COM HORA MARCADA")
                }
                items(ui.marcadas, key = { "sched-${it.id}" }) { ride ->
                    ScheduledRideCard(
                        ride = ride,
                        alertMinutes = ui.avisoMinutos,
                        zoneId = ui.zoneId,
                        now = ui.agora,
                        onClick = { onAbrirCorrida(ride.id) },
                    )
                }
            }
            item(key = "drivers-label") {
                Rotulo("HOJE, POR MOTOQUEIRO")
            }
            if (ui.porMotoqueiro.isEmpty()) {
                item(key = "drivers-empty") {
                    Cartao {
                        Text(
                            text = "Nenhuma corrida feita hoje.",
                            fontSize = 14.sp,
                            color = MotoCores.Cinza,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(ui.porMotoqueiro, key = { "driver-${it.driver.id}" }) { row ->
                    DriverTodayCard(
                        row = row,
                        onOpenDriver = { onAbrirMotoqueiro(row.driver.id) },
                        onReceiveFee = { onReceberDiaria(row.driver.id) },
                        onUndoFee = { onDesfazerDiaria(row.driver.id) },
                    )
                }
            }
            item(key = "all-rides") {
                Cartao {
                    LinhaDeMenu("Ver todas as corridas", null, onVerTodas)
                }
            }
        }
    }
}

@Composable
fun TodasCorridasTela(
    corridas: List<Ride>,
    nomes: Map<String, String>,
    zoneId: String,
    agora: Long,
    onAbrir: (String) -> Unit,
    onVoltar: () -> Unit,
) {
    val zone = remember(zoneId) { safeZoneId(zoneId) }
    val today = remember(agora, zone) { Instant.ofEpochMilli(agora).atZone(zone).toLocalDate() }
    val grouped = remember(corridas, zone) {
        corridas
            .groupBy { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() }
            .entries
            .sortedByDescending { it.key }
            .map { (day, list) -> day to list.sortedWith(compareByDescending<Ride> { it.createdAt }.thenByDescending { it.number }) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = "Todas as corridas", onBack = onVoltar)
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (grouped.isEmpty()) {
                item(key = "empty") {
                    Cartao {
                        Text(
                            text = "Nenhuma corrida registrada ainda.",
                            fontSize = 14.sp,
                            color = MotoCores.Cinza,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                grouped.forEach { (day, dayRides) ->
                    item(key = "header-$day") {
                        Rotulo(formatDaySectionLabel(day, today))
                    }
                    item(key = "group-$day") {
                        Cartao {
                            dayRides.forEachIndexed { index, ride ->
                                if (index > 0) HorizontalDivider(color = MotoCores.Borda)
                                HistoryRideRow(
                                    ride = ride,
                                    driverName = ride.driverId?.let { nomes[it] },
                                    zoneId = zoneId,
                                    onClick = { onAbrir(ride.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryDarkCard(totalToday: Int, feesTodayCents: Long?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MotoCores.Texto,
    ) {
        val ridesLabel = if (totalToday == 1) "corrida hoje" else "corridas hoje"
        AoLadoOuEmbaixo(
            principal = {
                Column {
                    Text(
                        text = totalToday.toString(),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = ridesLabel,
                        fontSize = 12.sp,
                        color = DarkCardSubtext,
                    )
                }
            },
            lateral = {
                if (feesTodayCents != null) {
                    Column {
                        Text(
                            text = dinheiro(feesTodayCents),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = "de diárias recebidas",
                            fontSize = 12.sp,
                            color = DarkCardSubtext,
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            vao = 16.dp,
            vaoEmbaixo = 12.dp,
        )
    }
}

@Composable
private fun ScheduledRideCard(
    ride: Ride,
    alertMinutes: Int,
    zoneId: String,
    now: Long,
    onClick: () -> Unit,
) {
    val scheduledAt = ride.scheduledAt
    val timeText = scheduledAt?.let { hora(it, zoneId) } ?: "--:--"
    val alertText = scheduledAt?.let {
        val ringAt = it - alertMinutes.coerceAtLeast(0) * 60_000L
        val prefix = scheduledDayPrefix(it, zoneId, now)
        if (prefix != null) "$prefix · O celular toca às ${hora(ringAt, zoneId)}" else "O celular toca às ${hora(ringAt, zoneId)}"
    }
    val routeText = formatRouteLine(ride.pickup, ride.dropoff)
    val largeFont = LocalDensity.current.fontScale >= 1.5f

    Cartao(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        AoLadoOuEmbaixo(
            principal = {
                val details: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = rideTitle(ride),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MotoCores.Texto,
                        )
                        if (routeText.isNotEmpty()) {
                            Text(
                                text = routeText,
                                fontSize = 13.sp,
                                color = MotoCores.Cinza,
                            )
                        }
                        if (alertText != null) {
                            Text(
                                text = alertText,
                                fontSize = 13.sp,
                                color = MotoCores.Cinza,
                            )
                        }
                    }
                }
                if (largeFont) {
                    Column(
                        modifier = Modifier
                            .heightIn(min = 56.dp)
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = timeText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MotoCores.Texto,
                        )
                        details()
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 56.dp)
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = timeText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MotoCores.Texto,
                        )
                        details()
                    }
                }
            },
            lateral = {
                Text(
                    text = "›",
                    fontSize = 22.sp,
                    color = MotoCores.Cinza,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            sempreAoLado = true,
            vao = 8.dp,
        )
    }
}

@Composable
private fun DriverTodayCard(
    row: LinhaMotoqueiro,
    onOpenDriver: () -> Unit,
    onReceiveFee: () -> Unit,
    onUndoFee: () -> Unit,
) {
    val ridesCount = if (row.corridas == 1) "1 corrida" else "${row.corridas} corridas"
    val summary = "$ridesCount, ${dinheiro(row.totalCents)}"
    val largeFont = LocalDensity.current.fontScale >= 1.5f

    Cartao {
        AoLadoOuEmbaixo(
            principal = {
                Column(
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onOpenDriver)
                        .heightIn(min = 48.dp)
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = row.driver.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MotoCores.Texto,
                    )
                    Text(
                        text = summary,
                        fontSize = 13.sp,
                        color = MotoCores.Cinza,
                    )
                }
            },
            lateral = {
                when (row.diariaPaga) {
                    null -> Unit
                    false -> BotaoContorno("Receber diária", onReceiveFee)
                    true -> {
                        if (largeFont) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Recebida",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = GreenPaidText,
                                )
                                UndoFeeButton(onUndoFee)
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Recebida",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = GreenPaidText,
                                )
                                UndoFeeButton(onUndoFee)
                            }
                        }
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            vao = 12.dp,
            vaoEmbaixo = 8.dp,
        )
    }
}

@Composable
private fun UndoFeeButton(onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
    ) {
        Text(
            text = "Desfazer",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MotoCores.Texto,
        )
    }
}

@Composable
private fun HistoryRideRow(
    ride: Ride,
    driverName: String?,
    zoneId: String,
    onClick: () -> Unit,
) {
    val route = formatRouteLine(ride.pickup, ride.dropoff)
    val priceText = ride.priceCents?.let { dinheiro(it) } ?: "A combinar"
    val statusText = rideStatusLabel(ride.status)
    val statusColor = when (ride.status) {
        RideStatus.DONE -> GreenPaidText
        RideStatus.CANCELLED -> MotoCores.Erro
        RideStatus.ON_ROAD -> MotoCores.Texto
        RideStatus.WAITING, RideStatus.QUOTE, RideStatus.SCHEDULED -> MotoCores.Cinza
    }
    val metaParts = buildList {
        add(hora(ride.createdAt, zoneId))
        if (!driverName.isNullOrBlank()) add("com $driverName")
    }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AoLadoOuEmbaixo(
            principal = {
                Text(
                    text = rideTitle(ride),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MotoCores.Texto,
                )
            },
            lateral = {
                Text(
                    text = priceText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MotoCores.Texto,
                )
            },
            modifier = Modifier.fillMaxWidth(),
            vao = 8.dp,
            vaoEmbaixo = 2.dp,
        )
        if (route.isNotEmpty()) {
            Text(
                text = route,
                fontSize = 14.sp,
                color = MotoCores.Cinza,
            )
        }
        // "01:30" não parte no meio: sem lugar para a hora inteira, a situação desce para a linha de baixo.
        val medidor = rememberTextMeasurer()
        val larguraDaHora = medidor.measure(hora(ride.createdAt, zoneId), LocalTextStyle.current.copy(fontSize = 13.sp)).size.width + 2
        AoLadoOuEmbaixo(
            larguraMinima = larguraDaHora,
            principal = {
                Text(
                    text = metaParts,
                    fontSize = 13.sp,
                    color = MotoCores.Cinza,
                )
            },
            lateral = {
                Text(
                    text = statusText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusColor,
                )
            },
            modifier = Modifier.fillMaxWidth(),
            vao = 8.dp,
            vaoEmbaixo = 2.dp,
        )
    }
}

private fun rideTitle(ride: Ride): String {
    val name = ride.passengerName.trim()
    return when {
        ride.kind == RideKind.PARCEL && name.isNotEmpty() -> "Encomenda de $name"
        ride.kind == RideKind.PARCEL -> "Encomenda"
        name.isNotEmpty() -> name
        else -> "Corrida ${ride.number}"
    }
}

private fun rideStatusLabel(status: RideStatus): String = when (status) {
    RideStatus.DONE -> "Feita"
    RideStatus.CANCELLED -> "Cancelada"
    RideStatus.ON_ROAD -> "Na rua"
    RideStatus.WAITING -> "Precisando de moto"
    RideStatus.QUOTE -> "Combinar valor"
    RideStatus.SCHEDULED -> "Marcada"
}

private fun formatRouteLine(pickup: String, dropoff: String): String {
    val from = pickup.trim()
    val to = dropoff.trim()
    return when {
        from.isNotEmpty() && to.isNotEmpty() -> "$from para $to"
        from.isNotEmpty() -> from
        to.isNotEmpty() -> to
        else -> ""
    }
}

private fun formatDaySectionLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "HOJE"
    today.minusDays(1) -> "ONTEM"
    else -> {
        val d = day.dayOfMonth.toString().padStart(2, '0')
        val m = day.monthValue.toString().padStart(2, '0')
        if (day.year == today.year) "$d/$m" else "$d/$m/${day.year}"
    }
}

private fun scheduledDayPrefix(atMs: Long, zoneId: String, now: Long): String? {
    val zone = safeZoneId(zoneId)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()
    return when (day) {
        today -> null
        today.plusDays(1) -> "Amanhã"
        else -> {
            val d = day.dayOfMonth.toString().padStart(2, '0')
            val m = day.monthValue.toString().padStart(2, '0')
            "$d/$m"
        }
    }
}

internal fun safeZoneId(zoneId: String): ZoneId =
    runCatching { ZoneId.of(zoneId) }.getOrElse { ZoneId.of("America/Sao_Paulo") }
