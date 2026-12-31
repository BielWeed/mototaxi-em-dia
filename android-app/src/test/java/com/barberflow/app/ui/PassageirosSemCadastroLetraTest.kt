package com.barberflow.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.mototaxi.ui.EsperandoResposta
import com.barberflow.app.mototaxi.ui.LinhaPassageiro
import com.barberflow.app.mototaxi.ui.LinhaSemCadastro
import com.barberflow.app.mototaxi.ui.PassageirosTela
import com.barberflow.app.mototaxi.ui.PassageirosUi
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** O cartão "Pessoas sem cadastro" na aba Passageiros, desenhado de verdade: nada cortado, com fotos quando `BF_CAPTURAS` pede. */
@RunWith(FreshSandboxRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PassageirosSemCadastroLetraTest : ClientesHarness() {
    private val agora = 1_798_639_200_000L
    private val abertos = mutableListOf<String?>()

    private fun abrir(escala: Float?, busca: String = "", esperando: Boolean = false, comCartao: Boolean = true) {
        val pessoas = listOf(LinhaSemCadastro("a", "Maximiliano Distribuidora", "Escreveu há 5 min"), LinhaSemCadastro("b", "+55 34 90000-7744", "Escreveu ontem"))
        val ui = PassageirosUi(
            busca = busca,
            esperando = if (esperando) listOf(EsperandoResposta("c", "Marta", agora - 120_000L)) else emptyList(),
            lista = if (busca.isEmpty()) listOf(LinhaPassageiro("p1", "Ana Paula", 12, agora - 3_600_000L), LinhaPassageiro("p2", "Bruno Lima", 0, null)) else emptyList(),
            zoneId = "America/Sao_Paulo",
            agora = agora,
            semCadastro = if (!comCartao) emptyList() else if (busca.isEmpty()) pessoas else pessoas.take(1),
        )
        mostrar(escala) { PassageirosTela(ui, {}, {}, {}, {}, {}, { abertos += it }) }
    }

    private fun confere(escala: Float, onde: String) {
        abrir(escala)
        confereInteiro(textoSolto("Pessoas sem cadastro"), onde)
        confereInteiro(textoSolto("2 escreveram no WhatsApp"), onde)
        clicar("Pessoas sem cadastro")
        assertEquals(listOf<String?>(null), abertos)
        capturar("aba-1-cartao-$onde")
    }

    @Test
    fun `the card is whole with normal letters`() = confere(1f, "letra-normal")

    @Test
    fun `the card is whole with letters twice as big`() = confere(2f, "letra-2x")

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h533dp-xhdpi")
    fun `the card is whole on a small phone`() = confere(1f, "pequeno")

    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h360dp-land-xhdpi")
    fun `the card is whole lying down`() = confere(1f, "deitado")

    @Test
    fun `without anybody the tab is the approved one, with no card`() {
        abrir(1f, comCartao = false)
        mostra("TODOS, DO MAIS RECENTE", "Ana Paula")
        naoMostra("Pessoas sem cadastro")
        capturar("aba-0-sem-ninguem")
    }

    @Test
    fun `search shows the title, the person and no empty message`() {
        abrir(1f, busca = "maxi")
        mostra("PESSOAS SEM CADASTRO: 1", "Maximiliano Distribuidora", "Escreveu há 5 min")
        naoMostra("Ninguém com esse nome ou telefone", "Pessoas sem cadastro")
        clicar("Maximiliano Distribuidora")
        assertEquals(listOf<String?>("a"), abertos)
        capturar("aba-2-busca")
    }

    @Test
    fun `the search label is whole with letters twice as big and the typed text can still be read aloud`() {
        abrir(2f, busca = "maxi")
        confereInteiro(textoSolto("Procurar nome ou telefone"), "rotulo da busca")
        val campo = allNodes().single { it.config.getOrNull(SemanticsProperties.EditableText) != null }
        assertEquals("maxi", campo.config[SemanticsProperties.EditableText].text)
        assertEquals(null, campo.config.getOrNull(SemanticsProperties.ContentDescription))
        capturar("aba-4-busca-letra-2x")
    }

    @Test
    fun `whoever waits for the owner still comes first`() {
        abrir(1f, esperando = true)
        mostra("ESPERANDO VOCÊ RESPONDER: 1", "Marta", "Pessoas sem cadastro")
        assertEquals(true, textoSolto("Marta").boundsInRoot.top < textoSolto("Pessoas sem cadastro").boundsInRoot.top)
        capturar("aba-3-com-espera")
    }
}
