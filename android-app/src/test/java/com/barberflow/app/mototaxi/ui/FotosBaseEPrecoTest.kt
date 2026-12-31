package com.barberflow.app.mototaxi.ui

import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import com.mototaxiemdia.core.BaseSettings
import com.mototaxiemdia.core.BaseSnapshot
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.Place
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneId

/** Desenha de verdade as telas que o dono confere. As fotos só saem com `BF_CAPTURAS`; sem ela, garante que as telas abrem. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1300dp-xhdpi")
class FotosBaseEPrecoTest : ClientesHarness() {
    private val zoneId = "America/Sao_Paulo"
    private fun ms(hour: Int, minute: Int) = LocalDateTime.of(2026, 12, 31, hour, minute).atZone(ZoneId.of(zoneId)).toInstant().toEpochMilli()

    private val drivers = listOf(
        Driver("d1", "Carlos", "34900000901", DriverState.AT_BASE, place = 1, since = ms(15, 0)),
        Driver("d2", "Pedro", "34900000902", DriverState.AT_BASE, place = 2, since = ms(15, 10)),
        Driver("d3", "João", "34900000903", DriverState.ON_ROAD, since = ms(15, 41)),
    )

    private fun ride(number: Int, name: String, pickup: String, dropoff: String, cents: Long, minute: Int, what: String? = null) = Ride(
        id = "r$number", number = number, status = RideStatus.WAITING, groupKey = "g$number", passengerName = name, pickup = pickup, dropoff = dropoff, priceCents = cents,
        createdAt = ms(15, minute), kind = if (what == null) RideKind.PASSENGER else RideKind.PARCEL, parcelWhat = what.orEmpty(),
    )

    private val esperando = listOf(
        ride(10, "Clara Alves", "Avenida Brasil, 900, Boa Vista", "Centro", 1_000, 44),
        ride(11, "Davi Rocha", "Rua Minas, 33, Centro", "Rua B, 10, Bairro Vila Nova", 800, 47, what = "Documentos"),
        ride(12, "Ana Souza", "Rua Goiás, 120, Centro", "Rodoviária", 1_000, 49),
        ride(13, "Bruno Lima", "Rua das Flores, 45, Santa Rita", "Hospital", 1_000, 50),
    )

    private fun base(rides: List<Ride>, faltaPreco: Boolean = false) = BaseUi(
        robo = RoboFaixa("Robô respondendo no WhatsApp", ligado = true), precisando = rides, naRua = listOf(drivers[2] to null),
        livres = drivers.take(2), drivers = drivers, vezDe = QueueRules.turns(BaseSnapshot(rides, drivers)), avisos = emptyList(),
        correcoes = emptyList(), cancelamentos = emptyList(), esperandoResposta = 0, agora = ms(15, 50), zoneId = zoneId, faltaPreco = faltaPreco,
    )

    private fun precos(normal: Long) = BaseSettings(name = "Base", city = "Monte Carmelo, MG", nightExtraCents = 300, normalPriceCents = normal)
    private val lugares = listOf(Place("a", "Distrito Industrial", 1_500), Place("b", "Rodoviária", 1_000))

    @Test
    fun `base com duas corridas`() {
        mostrar { BaseTela(base(esperando.take(2)), BaseToques()) }
        mostra("1ª da espera", "2ª da espera", "📦 Encomenda: Documentos")
        capturar("base-duas")
    }

    @Test
    fun `base com quatro corridas e sem preco`() {
        mostrar { BaseTela(base(esperando, faltaPreco = true), BaseToques()) }
        mostra("Falta o preço da corrida. Toque para colocar", "Ver livres (2)")
        capturar("base-quatro")
    }

    @Test
    fun `preco normal cadastrado e faltando`() {
        mostrar { PrecosTela(lugares, precos(800), { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}) }
        mostra("Preço normal da corrida", "R$ 8")
        capturar("preco-cadastrado")
        fechaHarness()
        mostrar { PrecosTela(emptyList(), precos(0), { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}) }
        mostra("Falta colocar")
        capturar("preco-faltando")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h2600dp-xhdpi")
    fun `letra dobrada em celular estreito`() {
        mostrar(fontScale = 2f) { BaseTela(base(esperando), BaseToques()) }
        mostra("1ª da espera", "Ver na rua (1)")
        capturar("base-letra-2x")
    }
}
