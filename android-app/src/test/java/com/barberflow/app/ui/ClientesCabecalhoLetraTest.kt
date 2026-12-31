package com.barberflow.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** O cabeçalho de "Quem o robô não atende" com a letra grande: título inteiro, com a seta de voltar ao lado sem encostar. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class ClientesCabecalhoLetraTest : ClientesTelaHarness() {
    @Test
    fun `header keeps every word whole at 1_0x`() = confere(1.0f)

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun `header keeps every word whole at 1_0x on a narrow screen`() = confere(1.0f)

    @Test
    fun `header keeps every word whole at 1_3x`() = confere(1.3f)

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun `header keeps every word whole at 1_3x on a narrow screen`() = confere(1.3f)

    @Test
    fun `header keeps every word whole at 2_0x`() = confere(2.0f)

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun `header keeps every word whole at 2_0x on a narrow screen`() = confere(2.0f)

    private fun confere(escala: Float) {
        semearElenco()
        abrirTela(escala = escala)
        val titulo = textoSolto("Quem o robô não atende")
        confereInteiro(titulo, "cabeçalho ${escala}x")
        val volta = roots().flatMap { it.walk() }.first { no ->
            no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == "Voltar" }
        }
        val seta = volta.boundsInRoot
        assertTrue("a seta sai da tela: $seta", seta.left >= 0f && seta.right <= roots().first().boundsInRoot.right)
        assertTrue("a seta cobre o título: $seta x ${titulo.boundsInRoot}", !seta.overlaps(titulo.boundsInRoot))
    }
}
