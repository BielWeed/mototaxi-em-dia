package com.barberflow.app.mototaxi.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.theme.BarberTheme
import com.mototaxiemdia.core.Driver
import com.mototaxiemdia.core.DriverState
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/** Activity mínima para montar as telas do mototáxi sem banco nem ViewModel. */
class MototaxiUiTestActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val scale = fontScale
        if (scale != null) {
            applyOverrideConfiguration(Configuration(newBase.resources.configuration).apply { fontScale = scale })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = requireNotNull(contentProvider)
        val scale = fontScale
        setContent {
            BarberTheme {
                val density = LocalDensity.current
                val config = LocalConfiguration.current
                if (scale != null && density.fontScale != scale) {
                    CompositionLocalProvider(
                        LocalConfiguration provides Configuration(config).apply { fontScale = scale },
                        LocalDensity provides Density(density.density, scale),
                    ) { content() }
                } else {
                    content()
                }
            }
        }
    }

    companion object {
        var contentProvider: (@Composable () -> Unit)? = null
        var fontScale: Float? = null
    }
}

internal abstract class MototaxiUiTestBase {
    protected val testZoneId = "America/Sao_Paulo"
    private val testZone = ZoneId.of(testZoneId)
    protected lateinit var activity: MototaxiUiTestActivity
    private var controller: ActivityController<MototaxiUiTestActivity>? = null

    protected fun epochMs(hhmm: String, day: String = "2026-12-30"): Long =
        LocalDateTime.parse("${day}T$hhmm:00").atZone(testZone).toInstant().toEpochMilli()

    @Before
    fun resetActivityHolder() {
        MototaxiUiTestActivity.contentProvider = null
        MototaxiUiTestActivity.fontScale = null
    }

    @After
    fun destroyActivity() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        shadowOf(Looper.getMainLooper()).idle()
        controller = null
        MototaxiUiTestActivity.contentProvider = null
        MototaxiUiTestActivity.fontScale = null
    }

    protected fun show(fontScale: Float? = null, content: @Composable () -> Unit) {
        MototaxiUiTestActivity.fontScale = fontScale
        MototaxiUiTestActivity.contentProvider = content
        val started = Robolectric.buildActivity(MototaxiUiTestActivity::class.java).setup()
        controller = started
        activity = started.get()
        settle()
    }

    protected fun rotate() {
        val active = requireNotNull(controller) { "mostre a tela antes de girar" }
        active.recreate()
        activity = active.get()
        settle()
    }

    protected fun settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            flushPendingLayout()
        }
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun flushPendingLayout() {
        windows().mapNotNull { findRoot(it) }.forEach { it.measureAndLayoutForTest() }
    }

    private fun windows(): List<View> =
        (listOf(activity.window.decorView) + ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView })
            .filter { it.isAttachedToWindow }

    @OptIn(InternalComposeUiApi::class)
    private fun findRoot(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findRoot(view.getChildAt(i))?.let { return it }
        return null
    }

    @OptIn(InternalComposeUiApi::class)
    protected fun roots(): List<SemanticsNode> =
        windows().mapNotNull { findRoot(it)?.semanticsOwner?.rootSemanticsNode }.also { check(it.isNotEmpty()) { "Compose não montou" } }

    protected fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    protected fun texts(): List<String> =
        roots().flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { item -> item.text } }

    protected fun shows(vararg expected: String) {
        val onScreen = texts()
        for (item in expected) {
            assertTrue("esperava '$item' na tela; tem: $onScreen", onScreen.any { it.contains(item) })
        }
    }

    protected fun doesNotShow(vararg unexpected: String) {
        val onScreen = texts()
        for (item in unexpected) {
            assertFalse("não esperava '$item' na tela; tem: $onScreen", onScreen.any { it.contains(item) })
        }
    }

    protected fun click(label: String) {
        val node = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.OnClick) &&
                candidate.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        } ?: error("nenhum botão '$label' na tela; tem: ${texts()}")
        check(node.config[SemanticsActions.OnClick].action!!.invoke()) { "o botão '$label' recusou o toque" }
        settle()
    }

    protected fun clickByDescription(description: String) {
        val node = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.OnClick) &&
                candidate.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
                }
        } ?: error("nenhum controle '$description' na tela; tem: ${texts()}")
        check(node.config[SemanticsActions.OnClick].action!!.invoke()) { "o controle '$description' recusou o toque" }
        settle()
    }

    /** Aceita LinhaComChave tanto com toggleable na linha inteira quanto com Switch irmão do rótulo. */
    protected fun toggleSwitch(label: String) {
        val direct = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.OnClick) &&
                candidate.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        }
        if (direct != null) {
            check(direct.config[SemanticsActions.OnClick].action!!.invoke()) { "a chave '$label' recusou o toque" }
            settle()
            return
        }
        val textNode = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
        } ?: error("nenhuma chave '$label' na tela; tem: ${texts()}")
        var container = textNode.parent
        var switchNode: SemanticsNode? = null
        var depth = 0
        while (container != null && switchNode == null && depth++ < 3) {
            switchNode = container.walk().firstOrNull {
                it.config.contains(SemanticsProperties.ToggleableState) && it.config.contains(SemanticsActions.OnClick)
            }
            container = container.parent
        }
        val target = switchNode ?: error("nenhum Switch ao lado de '$label'; tem: ${texts()}")
        check(target.config[SemanticsActions.OnClick].action!!.invoke()) { "o Switch '$label' recusou o toque" }
        settle()
    }

    /** Aceita Campo tanto com OutlinedTextField(label = ...) quanto com Text(rotulo) acima do campo. */
    protected fun typeInto(label: String, value: String) {
        val direct = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.SetText) &&
                candidate.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } ||
                        child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(label)
                }
        }
        val field = direct ?: run {
            val textNode = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
                candidate.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
            } ?: error("nenhum campo '$label' na tela; tem: ${texts()}")
            var container = textNode.parent
            var found: SemanticsNode? = null
            var depth = 0
            while (container != null && found == null && depth++ < 3) {
                val children = container.children
                val startIndex = children.indexOfFirst { child -> child.walk().any { it.id == textNode.id } }
                found = children.drop(if (startIndex >= 0) startIndex else 0)
                    .flatMap { it.walk().toList() }
                    .firstOrNull { it.config.contains(SemanticsActions.SetText) }
                container = container.parent
            }
            found ?: error("nenhum campo editável para '$label'; tem: ${texts()}")
        }
        check(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))) {
            "o campo '$label' recusou '$value'"
        }
        settle()
    }

    protected fun scrollUntilVisible(text: String) {
        var tries = 0
        while (texts().none { it.contains(text) } && tries++ < 12) {
            val scrollable = roots().asReversed().flatMap { it.walk().toList() }.firstOrNull {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            } ?: break
            scrollable.config[SemanticsActions.ScrollBy].action?.invoke(0f, 300f)
            settle()
        }
    }
}

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
internal class CorridasTelaTest : MototaxiUiTestBase() {
    private val driverJoao = Driver("d1", "João", "34900000001", DriverState.AT_BASE, place = 1)
    private val driverBia = Driver("d2", "Bia", "34900000002", DriverState.ON_ROAD)

    private fun sampleRide(
        id: String,
        number: Int,
        status: RideStatus,
        createdAt: Long = epochMs("14:09"),
        scheduledAt: Long? = null,
        driverId: String? = "d1",
    ) = Ride(
        id = id,
        number = number,
        status = status,
        groupKey = "g-$id",
        passengerName = "Dona Lúcia",
        pickup = "Rua Bahia",
        dropoff = "Hospital",
        priceCents = 1000L,
        scheduledAt = scheduledAt,
        createdAt = createdAt,
        driverId = driverId,
    )

    @Test
    fun `cartao preto mostra corridas e diarias quando a base cobra diaria`() {
        val ui = CorridasUi(
            totalHoje = 23,
            diariasHojeCents = 4000L,
            marcadas = emptyList(),
            porMotoqueiro = listOf(LinhaMotoqueiro(driverJoao, 8, 8400L, diariaPaga = true)),
            avisoMinutos = 15,
            zoneId = testZoneId,
            agora = epochMs("15:00"),
        )
        show { CorridasTela(ui, {}, {}, {}, {}, {}) }

        shows("23", "corridas hoje", "R$ 40", "de diárias recebidas", "João", "8 corridas, R$ 84")
    }

    @Test
    fun `diaria desligada some do cartao preto e das linhas dos motoqueiros`() {
        val ui = CorridasUi(
            totalHoje = 12,
            diariasHojeCents = null,
            marcadas = emptyList(),
            porMotoqueiro = listOf(
                LinhaMotoqueiro(driverJoao, 8, 8400L, diariaPaga = null),
                LinhaMotoqueiro(driverBia, 4, 4200L, diariaPaga = null),
            ),
            avisoMinutos = 15,
            zoneId = testZoneId,
            agora = epochMs("15:00"),
        )
        show { CorridasTela(ui, {}, {}, {}, {}, {}) }

        shows("12", "corridas hoje", "João", "Bia")
        doesNotShow("de diárias recebidas", "Receber diária", "Recebida", "Desfazer")
    }

    @Test
    fun `diaria pendente chama onReceberDiaria com o id do motoqueiro`() {
        val received = mutableListOf<String>()
        val ui = CorridasUi(
            totalHoje = 5,
            diariasHojeCents = 0L,
            marcadas = emptyList(),
            porMotoqueiro = listOf(LinhaMotoqueiro(driverBia, 5, 5200L, diariaPaga = false)),
            avisoMinutos = 15,
            zoneId = testZoneId,
            agora = epochMs("15:00"),
        )
        show { CorridasTela(ui, {}, {}, { received += it }, {}, {}) }

        click("Receber diária")
        assertEquals(listOf("d2"), received)
    }

    @Test
    fun `diaria recebida mostra Recebida e Desfazer chama onDesfazerDiaria`() {
        val undone = mutableListOf<String>()
        val ui = CorridasUi(
            totalHoje = 8,
            diariasHojeCents = 2000L,
            marcadas = emptyList(),
            porMotoqueiro = listOf(LinhaMotoqueiro(driverJoao, 8, 8400L, diariaPaga = true)),
            avisoMinutos = 15,
            zoneId = testZoneId,
            agora = epochMs("15:00"),
        )
        show { CorridasTela(ui, {}, {}, {}, { undone += it }, {}) }

        shows("Recebida", "Desfazer")
        click("Desfazer")
        assertEquals(listOf("d1"), undone)
    }

    @Test
    fun `corrida marcada mostra hora trajeto e hora que o celular toca`() {
        val opened = mutableListOf<String>()
        val scheduled = sampleRide("r-sched", 14, RideStatus.SCHEDULED, scheduledAt = epochMs("17:30"), driverId = null)
        val ui = CorridasUi(
            totalHoje = 1,
            diariasHojeCents = null,
            marcadas = listOf(scheduled),
            porMotoqueiro = emptyList(),
            avisoMinutos = 15,
            zoneId = testZoneId,
            agora = epochMs("15:00"),
        )
        show { CorridasTela(ui, { opened += it }, {}, {}, {}, {}) }

        shows("COM HORA MARCADA", "17:30", "Dona Lúcia", "Rua Bahia para Hospital", "O celular toca às 17:15")
        click("Dona Lúcia")
        assertEquals(listOf("r-sched"), opened)
    }

    @Test
    fun `tocar no motoqueiro e em ver todas dispara as acoes certas`() {
        val openedDriver = mutableListOf<String>()
        var sawAll = 0
        val ui = CorridasUi(
            totalHoje = 8,
            diariasHojeCents = null,
            marcadas = emptyList(),
            porMotoqueiro = listOf(LinhaMotoqueiro(driverJoao, 8, 8400L, diariaPaga = null)),
            avisoMinutos = 15,
            zoneId = testZoneId,
            agora = epochMs("15:00"),
        )
        show { CorridasTela(ui, {}, { openedDriver += it }, {}, {}, { sawAll++ }) }

        click("João")
        click("Ver todas as corridas")
        assertEquals(listOf("d1"), openedDriver)
        assertEquals(1, sawAll)
    }

    @Test
    fun `todas corridas agrupa por dia e escreve Feita Cancelada e Na rua`() {
        val opened = mutableListOf<String>()
        var wentBack = 0
        val rides = listOf(
            sampleRide("r1", 1, RideStatus.ON_ROAD, createdAt = epochMs("14:20", "2026-12-30"), driverId = "d1"),
            sampleRide("r2", 2, RideStatus.DONE, createdAt = epochMs("10:05", "2026-12-30"), driverId = "d2"),
            sampleRide("r3", 3, RideStatus.CANCELLED, createdAt = epochMs("18:30", "2026-12-29"), driverId = null),
        )
        show {
            TodasCorridasTela(
                corridas = rides,
                nomes = mapOf("d1" to "João", "d2" to "Bia"),
                zoneId = testZoneId,
                agora = epochMs("15:00", "2026-12-30"),
                onAbrir = { opened += it },
                onVoltar = { wentBack++ },
            )
        }

        shows("Todas as corridas", "HOJE", "ONTEM", "Na rua", "Feita", "Cancelada", "com João", "com Bia")
        click("Na rua")
        assertEquals(listOf("r1"), opened)
        clickByDescription("Voltar")
        assertEquals(1, wentBack)
    }

    @Test
    fun `corridas tela com letra em 200 por cento mantem botoes clicaveis`() {
        val received = mutableListOf<String>()
        val ui = CorridasUi(
            totalHoje = 23,
            diariasHojeCents = 4000L,
            marcadas = listOf(sampleRide("r-s", 5, RideStatus.SCHEDULED, scheduledAt = epochMs("17:30"), driverId = null)),
            porMotoqueiro = listOf(LinhaMotoqueiro(driverBia, 5, 5200L, diariaPaga = false)),
            avisoMinutos = 15,
            zoneId = testZoneId,
            agora = epochMs("15:00"),
        )
        show(fontScale = 2f) { CorridasTela(ui, {}, {}, { received += it }, {}, {}) }

        shows("23", "R$ 40", "Dona Lúcia")
        scrollUntilVisible("Receber diária")
        shows("Bia", "Receber diária")
        click("Receber diária")
        assertEquals(listOf("d2"), received)
    }
}
