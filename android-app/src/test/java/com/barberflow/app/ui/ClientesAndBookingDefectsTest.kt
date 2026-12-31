package com.barberflow.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Testes de tela em Robolectric/Compose para os defeitos K1, K3, K4 e K5
 * em Clientes, Novo agendamento, Agenda e Remarcar.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class ClientesAndBookingDefectsTest : ShellHarness() {

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.findTextField(label: String): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = findTextField(label)
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.clickByContentDescription(description: String) {
        fun SemanticsNode.isMatch() = config.contains(SemanticsActions.OnClick) &&
            walk().any { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description) }
        // O botão mais interno: o campo de busca também é clicável e contém o ícone de limpar.
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.isMatch() && node.walk().none { it !== node && it.isMatch() }
        } ?: error("nenhum botão com descrição '$description' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$description' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.isSelected(label: String): Boolean =
        roots(this).asReversed().flatMap { it.walk().toList() }.any { node ->
            node.config.getOrNull(SemanticsProperties.Selected) == true &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.scrollHorizontallyUntilShown(label: String) {
        var tries = 0
        while (texts(this).none { it == label } && tries++ < 20) {
            val row = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
                node.config.contains(SemanticsProperties.HorizontalScrollAxisRange) &&
                    node.config.contains(SemanticsActions.ScrollBy)
            } ?: break
            row.config[SemanticsActions.ScrollBy].action!!.invoke(600f, 0f)
            settle()
        }
    }

    private fun ShellTestActivity.awaitDatePickerDay(dayOfMonth: Int, year: Int): SemanticsNode {
        val dayRegex = Regex("(?<!\\d)$dayOfMonth(?!\\d)")
        val yearText = year.toString()
        fun find(): SemanticsNode? {
            val dialogRoot = roots(this).lastOrNull() ?: return null
            return dialogRoot.walk().firstOrNull { node ->
                if (!node.config.contains(SemanticsProperties.Selected)) return@firstOrNull false
                val labels = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                labels.any { label -> yearText in label && dayRegex.containsMatchIn(label) }
            }
        }
        var found = find()
        var tries = 0
        while (found == null && tries++ < 40) {
            Thread.sleep(25)
            settle()
            found = find()
        }
        return found ?: error(
            "dia $dayOfMonth/$year não encontrado no DatePicker; nós selecionáveis: ${
                roots(this).lastOrNull()?.walk()?.filter { it.config.contains(SemanticsProperties.Selected) }?.map { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } to
                        node.config.getOrNull(SemanticsProperties.ContentDescription)
                }?.toList()
            }",
        )
    }

    private fun ShellTestActivity.assertTopWindowClientOrder(expectedNames: List<String>) {
        shows(*expectedNames.toTypedArray())
        val topTexts = roots(this).last().walk().toList()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        val visible = topTexts.filter { it in expectedNames }
        assertEquals("esperava passageiros em ordem alfabética pt-BR", expectedNames, visible)
    }

    @Test
    fun `duplicate phone in ClientesScreen warns without saving and supports Usar esse cliente and Salvar mesmo assim`() {
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Maria", "(34) 90000-4567"))
            db.dao().saveClient(ClientEntity("c2", "Carlos", "(34) 90001-0000"))
        }

        val activity = launchContatos()
        activity.shows("Maria", "Carlos")

        // 1) Novo cliente com o mesmo telefone (+55) não salva de primeira e mostra o aviso
        activity.click("Novo passageiro")
        activity.shows("Adicionar passageiro")
        activity.setText("Nome", "João")
        activity.setText("Telefone", "+55 34 90000-4567")
        activity.click("Adicionar passageiro")
        activity.shows(
            "Já existe um passageiro com esse telefone: Maria.",
            "Usar esse passageiro",
            "Salvar mesmo assim",
        )
        Thread.sleep(100)
        settle()
        assertEquals(2, runBlocking { db.dao().clients().first() }.size)

        // 2) "Usar esse cliente" fecha o formulário e volta à lista com Maria visível
        activity.click("Usar esse passageiro")
        activity.doesNotShow(
            "Já existe um passageiro com esse telefone: Maria.",
            "Usar esse passageiro",
            "Salvar mesmo assim",
            "Adicionar passageiro",
        )
        activity.shows("Maria", "(34) 90000-4567")
        assertEquals(2, runBlocking { db.dao().clients().first() }.size)
        activity.clickByContentDescription("Limpar busca")
        activity.shows("Carlos", "Maria")

        // 3) "Salvar mesmo assim" permite dividir telefone (ex.: pai e filho)
        activity.click("Novo passageiro")
        activity.setText("Nome", "João Filho")
        activity.setText("Telefone", "+5534900004567")
        activity.click("Adicionar passageiro")
        activity.shows("Já existe um passageiro com esse telefone: Maria.", "Salvar mesmo assim")
        activity.click("Salvar mesmo assim")
        activity.shows("Passageiro salvo.")
        val afterSave = awaitDb({ db.dao().clients().first() }, { it.size == 3 })
        assertTrue(afterSave.any { it.name == "João Filho" })

        // 4) Editar cliente trocando o telefone para um já existente também avisa sem salvar
        activity.click("Carlos")
        activity.click("Editar")
        activity.shows("Editar passageiro", "Salvar passageiro")
        activity.setText("Telefone", "34900004567")
        activity.click("Salvar passageiro")
        activity.shows(
            "Já existe um passageiro com esse telefone: João Filho.",
            "Usar esse passageiro",
            "Salvar mesmo assim",
        )
        Thread.sleep(100)
        settle()
        assertEquals("(34) 90001-0000", runBlocking { db.dao().client("c2")?.phone })
        activity.click("Cancelar")
        activity.doesNotShow("Editar passageiro")
    }

    @Test
    fun `Clientes displays clients in pt-BR alphabetical order`() {
        val expectedOrder = listOf("ana", "Átila", "Carlos", "Érico", "Zélia")
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Carlos", ""))
            db.dao().saveClient(ClientEntity("c2", "Zélia", ""))
            db.dao().saveClient(ClientEntity("c3", "ana", ""))
            db.dao().saveClient(ClientEntity("c4", "Átila", ""))
            db.dao().saveClient(ClientEntity("c5", "Érico", ""))
        }
        val clientes = launchContatos()
        clientes.assertTopWindowClientOrder(expectedOrder)
    }

    @Test
    fun `editing only phone of provisional WhatsApp client keeps nameConfirmed false and renaming confirms it`() {
        runBlocking {
            db.dao().saveClient(
                ClientEntity(
                    id = "wa-provisional",
                    name = "Caloteiro",
                    phone = "",
                    source = "whatsapp",
                    nameConfirmed = false,
                ),
            )
        }

        val activity = launchContatos()
        activity.shows("Caloteiro", "Cadastrado pelo robô")

        // 1) Editar somente o telefone preserva source="whatsapp" e nameConfirmed=false.
        activity.click("Caloteiro")
        activity.click("Editar")
        activity.shows("Editar passageiro", "Salvar passageiro")
        activity.setText("Telefone", "(34) 90000-4567")
        activity.click("Salvar passageiro")
        activity.shows("Passageiro salvo.", "(34) 90000-4567")
        activity.doesNotShow("Editar passageiro")
        val afterPhoneEdit = awaitDb({ db.dao().client("wa-provisional") }, { it?.phone == "(34) 90000-4567" })
        assertEquals("Caloteiro", afterPhoneEdit?.name)
        assertEquals("whatsapp", afterPhoneEdit?.source)
        assertFalse("editar só o telefone não pode marcar nameConfirmed=true", afterPhoneEdit?.nameConfirmed == true)

        // 2) Salvar com espaços extras em volta do mesmo nome (trim igual) também preserva nameConfirmed=false.
        activity.click("Passageiro salvo.")
        activity.doesNotShow("Passageiro salvo.")
        activity.click("Caloteiro")
        activity.click("Editar")
        activity.shows("Editar passageiro", "Salvar passageiro")
        activity.setText("Nome", "  Caloteiro  ")
        activity.setText("Telefone", "(34) 90000-7777")
        activity.click("Salvar passageiro")
        activity.shows("Passageiro salvo.", "(34) 90000-7777")
        activity.doesNotShow("Editar passageiro")
        val afterTrimSameName = awaitDb({ db.dao().client("wa-provisional") }, { it?.phone == "(34) 90000-7777" })
        assertEquals("Caloteiro", afterTrimSameName?.name)
        assertEquals("whatsapp", afterTrimSameName?.source)
        assertFalse("trim igual ao nome salvo não pode marcar nameConfirmed=true", afterTrimSameName?.nameConfirmed == true)

        // 3) Alterar o nome de fato confirma nameConfirmed=true mantendo source="whatsapp".
        activity.click("Passageiro salvo.")
        activity.doesNotShow("Passageiro salvo.")
        activity.click("Caloteiro")
        activity.click("Editar")
        activity.shows("Editar passageiro", "Salvar passageiro")
        activity.setText("Nome", "Carlos Silva")
        activity.click("Salvar passageiro")
        activity.shows("Passageiro salvo.", "Carlos Silva")
        activity.doesNotShow("Editar passageiro")
        val afterRename = awaitDb({ db.dao().client("wa-provisional") }, { it?.name == "Carlos Silva" })
        assertEquals("whatsapp", afterRename?.source)
        assertTrue("alterar o nome deve marcar nameConfirmed=true", afterRename?.nameConfirmed == true)

        // 4) Novo cliente manual nasce com nameConfirmed=true e source=null.
        activity.click("Passageiro salvo.")
        activity.doesNotShow("Passageiro salvo.")
        activity.click("Novo passageiro")
        activity.shows("Adicionar passageiro")
        activity.setText("Nome", "Maria")
        activity.click("Adicionar passageiro")
        activity.shows("Passageiro salvo.", "Maria")
        val created = awaitDb({ db.dao().clients().first() }, { list -> list.any { it.name == "Maria" } })
            .single { it.name == "Maria" }
        assertEquals(null, created.source)
        assertTrue("passageiro novo manual deve nascer com nameConfirmed=true", created.nameConfirmed)
    }
}
