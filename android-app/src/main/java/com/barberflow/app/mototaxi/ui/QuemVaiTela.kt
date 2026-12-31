package com.barberflow.app.mototaxi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.ui.shell.SubHeader
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind

@Composable
fun QuemVaiTela(
    ride: Ride,
    primeiro: Driver?,
    livres: List<Driver>,
    naRua: List<Pair<Driver, Ride?>>,
    onEscolher: (String) -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
    zoneId: String = "America/Sao_Paulo",
    /** Troca no meio da corrida só vale com quem está livre agora. */
    mostrarNaRua: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MotoCores.Fundo),
    ) {
        SubHeader(title = tituloQuemVai(ride), onBack = onVoltar)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (primeiro != null) {
                item(key = "aviso_primeiro") {
                    Cartao(fundo = MotoCores.AmareloClaro, borda = null) {
                        Text(
                            text = "${primeiro.name} continua sendo o primeiro da fila. Fica anotado que foi fora da vez.",
                            color = MotoCores.Texto,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            item(key = "rotulo_livres") {
                Rotulo("LIVRES", modifier = Modifier.padding(top = 6.dp))
            }
            if (livres.isEmpty()) {
                item(key = "livres_vazio") {
                    Cartao {
                        Text(
                            text = "Nenhum motoqueiro livre no ponto agora.",
                            color = MotoCores.Cinza,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            } else {
                item(key = "grupo_livres") {
                    Cartao {
                        livres.forEachIndexed { index, driver ->
                            LinhaDeMenu(
                                titulo = driver.name,
                                detalhe = driver.place?.let { "${it}º da fila" },
                                onClick = { onEscolher(driver.id) },
                                comDivisoria = index > 0,
                            )
                        }
                    }
                }
            }

            if (mostrarNaRua) item(key = "rotulo_na_rua") {
                Rotulo("NA RUA, VÃO QUANDO TERMINAR", modifier = Modifier.padding(top = 6.dp))
            }
            if (mostrarNaRua && naRua.isEmpty()) {
                item(key = "na_rua_vazio") {
                    Cartao {
                        Text(
                            text = "Nenhum motoqueiro na rua agora.",
                            color = MotoCores.Cinza,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            } else if (mostrarNaRua) {
                item(key = "grupo_na_rua") {
                    Cartao {
                        naRua.forEachIndexed { index, (driver, currentRide) ->
                            val saiu = "saiu ${hora(currentRide?.calledAt ?: driver.since, zoneId)}"
                            val detalhe = if (currentRide != null && currentRide.dropoff.isNotBlank()) {
                                "$saiu, ${currentRide.dropoff}"
                            } else {
                                saiu
                            }
                            LinhaDeMenu(
                                titulo = driver.name,
                                detalhe = detalhe,
                                onClick = { onEscolher(driver.id) },
                                comDivisoria = index > 0,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun tituloQuemVai(ride: Ride): String {
    val nome = ride.passengerName.trim()
    return when (ride.kind) {
        RideKind.PASSENGER -> if (nome.isNotEmpty()) "Quem vai buscar $nome?" else "Quem vai buscar?"
        RideKind.PARCEL -> if (nome.isNotEmpty()) "Quem leva a encomenda de $nome?" else "Quem leva a encomenda?"
    }
}
