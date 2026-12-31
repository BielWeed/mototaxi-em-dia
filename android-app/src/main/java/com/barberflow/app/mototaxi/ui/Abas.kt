package com.barberflow.app.mototaxi.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.clientes.digitsOnly
import com.barberflow.app.clientes.hasSearchTextLetter
import com.barberflow.app.clientes.normalizeSearchText
import com.barberflow.app.clientes.phoneMatchesDigitQuery
import com.barberflow.app.clientesconversas.ClienteLinhaModelo
import com.barberflow.app.clientesconversas.FiltroClientes
import com.barberflow.app.clientesconversas.prepararIndiceClientes
import com.barberflow.app.conversas.WaitingForStore
import com.barberflow.app.conversas.waitingForStore
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.desligarRobo
import com.barberflow.app.messaging.ligarRobo
import com.barberflow.app.messaging.rememberEnableAlerts
import com.barberflow.app.messaging.rememberRobotStatus
import com.barberflow.app.mototaxi.data.PassengerRow
import com.barberflow.app.mototaxi.data.toDriver
import com.barberflow.app.mototaxi.data.toRide
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.ClientesScreen
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.screens.rememberConversasDaEquipe
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.update.rememberAvailableUpdate
import com.mototaxiemdia.core.DayHours
import kotlinx.coroutines.flow.map

/** Histórico que a tela mostra de uma vez; o que é mais antigo continua guardado e entra na cópia de segurança. */
private const val HISTORY_LIMIT = 300
private const val RECENT_LIMIT = 3

private const val ROTA_TODAS = "todas"
private const val ROTA_PASSOS = "passos"
private const val ROTA_CONTATOS = "contatos"
private const val ROTA_SEM_CADASTRO = "sem-cadastro"
private const val ROTA_NOME = "nome"
private const val ROTA_HORARIO = "horario"
private const val ROTA_MOTOQUEIROS = "motoqueiros"
private const val ROTA_PRECOS = "precos"
private const val ROTA_PAGAMENTO = "pagamento"
private const val ROTA_DIARIA = "diaria"

private fun esperandoResposta(data: AppData, agora: Long): List<WaitingForStore> =
    if (data.conversationsFailed) emptyList() else waitingForStore(data.messagingBindings, data.conversations, data.clients, agora)

private fun alternarRobo(moto: Moto, context: Context, ligar: Boolean) = moto.host.execute {
    val result = finishDespiteRotation { if (ligar) ligarRobo(context, moto.db) else desligarRobo(context) }
    if (result.aviso) throw FeedbackNotice(result.mensagem)
    if (ligar) result.mensagem else "Robô desligado."
}

@Composable
internal fun BaseAba(db: AppDatabase, data: AppData, host: ScreenHost) {
    val moto = rememberMoto(db, host)
    val context = LocalContext.current.applicationContext
    val robot by rememberRobotStatus(db)
    val passos = passosFeitos(moto, robot)
    val ligarAvisos = rememberEnableAlerts()
    val versaoNova by rememberAvailableUpdate()
    AbaMoto(moto, mostraDesfazerSozinha = true, outraTela = { rota, pilha -> telaDeAjuste(rota, moto, robot, pilha) }) { pilha ->
        when {
            !moto.lido -> Box(Modifier.fillMaxSize().background(MotoCores.Fundo))
            // Sem nome o robô não responde, e sem motoqueiro não há quem mandar: a base começa por aqui.
            Passo.NOME !in passos || Passo.MOTOQUEIROS !in passos -> PrimeirosPassosTela(passos) { abrirPasso(it, moto, pilha) }
            else -> BaseTela(
                ui = baseUi(moto, robot, esperandoResposta(data, moto.agora).size, versaoNova = versaoNova != null),
                toques = toquesDaBase(moto, pilha, ligarAvisos) {
                    when {
                        robot?.isActive == true -> host.navigate(Destination.Tab(MainTab.AJUSTES))
                        robot?.soFaltaLigar == true -> alternarRobo(moto, context, ligar = true)
                        else -> host.openInstalacao()
                    }
                },
            )
        }
    }
}

private fun toquesDaBase(moto: Moto, pilha: Pilha, onLigarAvisos: () -> Unit, onRobo: () -> Unit): BaseToques {
    val acoes = moto.acoes
    return BaseToques(
        onRobo = onRobo,
        onLigarAvisos = onLigarAvisos,
        onFaltaPreco = { pilha.abrir(ROTA_PRECOS) },
        onVersaoNova = { moto.host.navigate(Destination.InstalacaoItem(InstallItem.ATUALIZACOES)) },
        onNovaCorrida = { pilha.abrir(rotaNovaCorrida()) },
        onAbrirCorrida = { pilha.abrir(rotaCorrida(it)) },
        onWhatsMotoqueiro = acoes::messageDriver,
        onJaFalei = acoes::called,
        onFoiChamado = acoes::called,
        onAindaNao = acoes::notYet,
        onMandarOutro = { pilha.abrir("quem:$it") },
        onAvisarPassageiro = acoes::tellPassenger,
        onNaoPrecisaAvisar = acoes::skipNotice,
        onCorrigir = acoes::correctPassenger,
        onCorrigido = acoes::corrected,
        onCancelarPedido = acoes::acceptCancel,
        onManterCorrida = acoes::keep,
        onVoltou = acoes::back,
        onAbrirMotoqueiro = { pilha.abrir(rotaMotoqueiro(it)) },
        onChegou = { pilha.abrir(ROTA_CHEGOU) },
        onResponder = { moto.host.openClientesComVoce() },
        onDesfazer = acoes::undo,
    )
}

@Composable
internal fun CorridasAba(db: AppDatabase, host: ScreenHost) {
    val moto = rememberMoto(db, host)
    val (from, to) = limitesDoDia(moto.hoje, moto.zoneId)
    val done by remember(from) { db.rides().doneCount(from, to) }.collectAsState(initial = 0)
    val totals by remember(from) { db.rides().totals(from, to) }.collectAsState(initial = emptyList())
    val fees by remember(from) { db.rides().fees(moto.hoje.toString()) }.collectAsState(initial = emptyList())
    val scheduled by remember(db) { db.rides().scheduledFlow().map { rows -> rows.map { it.toRide() } } }.collectAsState(initial = emptyList())
    val gone by remember(db) { db.rides().allDriversFlow().map { rows -> rows.filter { it.archived }.map { it.toDriver() } } }.collectAsState(initial = emptyList())
    val charges = moto.settings.dailyFeeCents > 0
    AbaMoto(moto, outraTela = { rota, pilha -> todasAsCorridas(rota, null, moto, pilha) }) { pilha ->
        CorridasTela(
            ui = CorridasUi(
                totalHoje = done,
                diariasHojeCents = if (charges) fees.sumOf { it.cents } else null,
                marcadas = scheduled,
                // Quem saiu da lista hoje, mas rodou hoje, ainda precisa acertar.
                porMotoqueiro = (moto.drivers + gone.filter { driver -> totals.any { it.driverId == driver.id } }).map { driver ->
                    val total = totals.firstOrNull { it.driverId == driver.id }
                    LinhaMotoqueiro(
                        driver = driver,
                        corridas = total?.rides ?: 0,
                        totalCents = total?.totalCents ?: 0,
                        diariaPaga = if (charges) fees.any { it.driverId == driver.id } else null,
                    )
                }.sortedByDescending { it.corridas },
                avisoMinutos = moto.settings.scheduledAlertMinutes,
                zoneId = moto.zoneId,
                agora = moto.agora,
            ),
            onAbrirCorrida = { pilha.abrir(rotaCorrida(it)) },
            onAbrirMotoqueiro = { pilha.abrir(rotaMotoqueiro(it)) },
            onReceberDiaria = { moto.acoes.receiveFee(it, moto.settings.dailyFeeCents) },
            onDesfazerDiaria = moto.acoes::undoFee,
            onVerTodas = { pilha.abrir(ROTA_TODAS) },
        )
    }
}

/** Todas as corridas, ou só as de um passageiro ("todas:id"). Devolve `false` se a rota é de outra tela. */
@Composable
private fun todasAsCorridas(rota: String, passengerId: String?, moto: Moto, pilha: Pilha): Boolean {
    if (rota.substringBefore(':') != ROTA_TODAS) return false
    val rides by remember(passengerId, moto.db) {
        val source = if (passengerId == null) moto.db.rides().latest(HISTORY_LIMIT) else moto.db.rides().ofPassenger(passengerId, HISTORY_LIMIT)
        source.map { rows -> rows.map { it.toRide() } }
    }.collectAsState(initial = null)
    val list = rides
    if (list == null) {
        Box(Modifier.fillMaxSize().background(MotoCores.Fundo))
    } else {
        TodasCorridasTela(
            corridas = list,
            nomes = rememberNomes(moto),
            zoneId = moto.zoneId,
            agora = moto.agora,
            onAbrir = { pilha.abrir(rotaCorrida(it)) },
            onVoltar = pilha::voltar,
        )
    }
    return true
}

/** Também quem já saiu da lista: a corrida antiga continua dizendo com quem foi. */
@Composable
private fun rememberNomes(moto: Moto): Map<String, String> {
    val names by remember(moto.db) { moto.db.rides().allDriversFlow().map { rows -> rows.associate { it.id to it.name } } }
        .collectAsState(initial = emptyMap())
    return names
}

@Composable
internal fun PassageirosAba(
    db: AppDatabase,
    data: AppData,
    host: ScreenHost,
    onEsperandoAtendido: () -> Unit,
    esperandoPedido: Boolean,
    onTentarDeNovo: () -> Unit,
) {
    val moto = rememberMoto(db, host)
    val context = LocalContext.current.applicationContext
    val pessoas = remember(db, context) { PassageiroAcoes(db, context) }
    val rows by remember(db) { db.passengers().passengers() }.collectAsState(initial = emptyList())
    // Lida aqui, por fora das telas da aba: fechar uma ficha não faz o cartão "Pessoas sem cadastro" piscar.
    val equipe = rememberConversasDaEquipe(db, data.messagingBindings)
    var busca by rememberSaveable { mutableStateOf("") }
    val esperando = remember(data.messagingBindings, data.conversations, data.clients, moto.agora) { esperandoResposta(data, moto.agora) }
    AbaMoto(
        moto,
        raizPedida = esperandoPedido,
        // Quem está esperando aparece no alto da lista, e a busca o esconderia.
        onRaiz = {
            busca = ""
            onEsperandoAtendido()
        },
        outraTela = { rota, pilha ->
            when (rota.substringBefore(':')) {
                "passageiro" -> {
                    Ficha(rota.substringAfter(':'), data, moto, pessoas, pilha)
                    true
                }
                ROTA_SEM_CADASTRO -> {
                    ClientesScreen(
                        db, data, host,
                        onTentarDeNovo = onTentarDeNovo, onVoltar = pilha::voltar,
                        soSemCadastro = true, pessoaInicial = rota.substringAfter(':', "").ifEmpty { null },
                    )
                    true
                }
                else -> todasAsCorridas(rota, rota.substringAfter(':'), moto, pilha)
            }
        },
    ) { pilha ->
        val bloqueados = remember(data.messagingBindings) { data.messagingBindings.filter { it.blocked }.mapNotNull { it.clientId }.toSet() }
        val lista = remember(rows, busca, bloqueados) {
            procurar(rows, busca).map { LinhaPassageiro(it.id, it.name, it.rides, it.lastAt, roboDesligado = it.id in bloqueados) }
        }
        val semCadastro = pessoasSemCadastro(equipe, data, moto.agora, busca)
        PassageirosTela(
            ui = PassageirosUi(
                busca = busca,
                esperando = esperando.map { EsperandoResposta(it.conversationId, it.name, it.requestedAt ?: moto.agora) },
                lista = lista,
                zoneId = moto.zoneId,
                agora = moto.agora,
                semCadastro = semCadastro.map { LinhaSemCadastro(it.chave, it.nome, listOfNotNull(it.segundaLinha, it.terceiraLinha).joinToString(". ")) },
            ),
            onBuscar = { busca = it },
            onAbrir = { pilha.abrir("passageiro:$it") },
            onNovaCorrida = { pilha.abrir(rotaNovaCorrida()) },
            onWhats = { conversation ->
                val clientId = data.messagingBindings.firstOrNull { it.conversationId == conversation }?.clientId
                moto.acoes.chat(data.clients.firstOrNull { it.id == clientId }?.phone.orEmpty(), conversation)
            },
            onJaRespondi = { conversation -> moto.acoes.run(conversation) { pessoas.answered(conversation) } },
            onSemCadastro = { pessoa -> pilha.abrir(if (pessoa == null) ROTA_SEM_CADASTRO else "$ROTA_SEM_CADASTRO:$pessoa") },
        )
    }
}

/** Quem escreveu e não é passageiro, pela mesma conta da página que o cartão abre: os dois nunca discordam. */
@Composable
private fun pessoasSemCadastro(equipe: Set<String>?, data: AppData, agora: Long, busca: String): List<ClienteLinhaModelo> {
    val lidas = data.conversationsLoaded && !data.conversationsFailed
    // Antes de ler os passageiros, a conversa de cada um deles pareceria de alguém sem cadastro.
    val pronto = data.clientsLoaded && data.messagingBindingsLoaded && equipe != null
    val indice = remember(pronto, data.clients, data.messagingBindings, data.conversations, data.zone, lidas, data.conversationsFailed, equipe) {
        if (!pronto) null else prepararIndiceClientes(data.clients, data.messagingBindings, data.conversations, data.zone, data.conversationsFailed, lidas, equipe.orEmpty())
    }
    val base = remember(indice, agora) { indice?.paraInstante(agora) }
    return remember(base, busca) { base?.montar(FiltroClientes.TODOS, busca)?.queEscreveram.orEmpty() }
}

/** Por nome, sem diferenciar acento, ou por qualquer pedaço do telefone. */
internal fun procurar(rows: List<PassengerRow>, busca: String): List<PassengerRow> {
    val query = normalizeSearchText(busca.trim())
    if (query.isEmpty()) return rows
    val byPhone = digitsOnly(busca).isNotEmpty() and !hasSearchTextLetter(query)
    return rows.filter { row ->
        if (byPhone) phoneMatchesDigitQuery(row.phone, busca.trim()) else normalizeSearchText(row.name).contains(query)
    }
}

@Composable
private fun Ficha(id: String, data: AppData, moto: Moto, pessoas: PassageiroAcoes, pilha: Pilha) {
    val client = data.clients.firstOrNull { it.id == id }
    if (client == null || client.anonymizedAt != null) {
        // Apagado (por ela ou a pedido da pessoa) enquanto a ficha estava aberta.
        if (data.clientsLoaded) LaunchedEffect(id) { pilha.voltar() }
        Box(Modifier.fillMaxSize().background(MotoCores.Fundo))
        return
    }
    val count by remember(id) { moto.db.rides().countOfPassenger(id) }.collectAsState(initial = 0)
    val recent by remember(id) { moto.db.rides().ofPassenger(id, RECENT_LIMIT).map { rows -> rows.map { it.toRide() } } }
        .collectAsState(initial = emptyList())
    val conversations = data.messagingBindings.filter { it.clientId == id }
    val acoes = moto.acoes
    FichaPassageiroTela(
        ficha = FichaUi(
            id = id,
            nome = client.name,
            telefone = client.phone,
            endereco = client.savedAddress.orEmpty(),
            totalCorridas = count,
            recentes = recent,
            nomesMotoqueiros = rememberNomes(moto),
            roboLigado = conversations.none { it.blocked },
            zoneId = moto.zoneId,
            agora = moto.agora,
            temConversa = conversations.isNotEmpty(),
        ),
        onNovaCorrida = { pilha.abrir(rotaNovaCorrida(id)) },
        onWhats = { acoes.chat(client.phone, conversations.maxByOrNull { it.lastSeenAt }?.conversationId) },
        onLigar = { acoes.call(client.phone) },
        onAbrirCorrida = { pilha.abrir(rotaCorrida(it)) },
        onVerTodas = { pilha.abrir("$ROTA_TODAS:$id") },
        onRobo = { answers -> acoes.run(id) { pessoas.robotAnswers(id, answers) } },
        onSalvarEndereco = { address -> acoes.run(id) { pessoas.address(id, address) } },
        onSalvarContato = { name, phone -> acoes.run(id) { pessoas.contact(id, name, phone) } },
        onApagar = {
            moto.host.execute {
                pessoas.erase(id)
                "Dados apagados."
            }
        },
        onVoltar = pilha::voltar,
    )
}

@Composable
internal fun AjustesAba(db: AppDatabase, data: AppData, host: ScreenHost, onTentarDeNovo: () -> Unit) {
    val moto = rememberMoto(db, host)
    val context = LocalContext.current.applicationContext
    val robot by rememberRobotStatus(db)
    AbaMoto(
        moto,
        outraTela = { rota, pilha ->
            if (rota == ROTA_CONTATOS) {
                ClientesScreen(db, data, host, onTentarDeNovo = onTentarDeNovo, onVoltar = pilha::voltar)
                true
            } else {
                telaDeAjuste(rota, moto, robot, pilha)
            }
        },
    ) { pilha ->
        val settings = moto.settings
        AjustesTela(
            ui = AjustesUi(
                roboLigado = robot?.isActive == true,
                resumoRobo = resumoDoRobo(robot),
                motoqueiros = moto.drivers.size,
                lugares = moto.places.size,
                resumoHorario = resumoDoHorario(moto.hours),
                encomendas = settings.acceptsParcels,
                aceitaDinheiro = settings.acceptsCash,
                aceitaPix = settings.acceptsPix,
                diariaCents = settings.dailyFeeCents,
                nomeDaBase = settings.name,
                cidade = settings.city,
                passosFaltando = if (moto.lido) Passo.entries.size - passosFeitos(moto, robot).size else 0,
            ),
            toques = AjustesToques(
                onRobo = { alternarRobo(moto, context, it) },
                onMotoqueiros = { pilha.abrir(ROTA_MOTOQUEIROS) },
                onPrecos = { pilha.abrir(ROTA_PRECOS) },
                onHorario = { pilha.abrir(ROTA_HORARIO) },
                onEncomendas = { on -> moto.acoes.write("encomendas") { store -> store.saveSettings { it.copy(acceptsParcels = on) } } },
                onPagamento = { pilha.abrir(ROTA_PAGAMENTO) },
                onDiaria = { pilha.abrir(ROTA_DIARIA) },
                onRoboParou = host::openInstalacao,
                onNomeDaBase = { pilha.abrir(ROTA_NOME) },
                onContatos = { pilha.abrir(ROTA_CONTATOS) },
                onMaisAjustes = host::openInstalacao,
                onPassos = { pilha.abrir(ROTA_PASSOS) },
            ),
        )
    }
}

private fun resumoDoRobo(robot: RobotStatus?): String = when {
    robot == null -> "Conferindo…"
    robot.isActive -> "Ligado"
    robot.soFaltaLigar -> "Desligado"
    else -> "Falta terminar de ligar"
}

/** Telas de cadastro: abrem de Ajustes e dos primeiros passos. Devolve `false` se a rota é de outra tela. */
@Composable
private fun telaDeAjuste(rota: String, moto: Moto, robot: RobotStatus?, pilha: Pilha): Boolean {
    val acoes = moto.acoes
    val settings = moto.settings
    // O campo guarda o que leu ao abrir: sem ter lido o banco, ele abriria vazio.
    if (!moto.lido) {
        Box(Modifier.fillMaxSize().background(MotoCores.Fundo))
        return true
    }
    when (rota) {
        ROTA_PASSOS -> PrimeirosPassosTela(passosFeitos(moto, robot), onVoltar = pilha::voltar) { abrirPasso(it, moto, pilha) }
        ROTA_NOME -> NomeDaBaseTela(
            nome = settings.name,
            cidade = settings.city,
            onSalvar = { name, city ->
                acoes.write(ROTA_NOME, pilha::voltar) { store -> store.saveSettings { it.copy(name = name, city = city) } }
            },
            onVoltar = pilha::voltar,
        )
        ROTA_HORARIO -> HorarioTela(
            hours = moto.hours,
            onSalvar = { hours -> acoes.write(ROTA_HORARIO) { it.saveHours(hours) } },
            onVoltar = pilha::voltar,
        )
        ROTA_MOTOQUEIROS -> MotoqueirosTela(
            drivers = moto.drivers,
            onAbrir = { pilha.abrir(rotaMotoqueiro(it)) },
            onNovo = { name, phone -> acoes.saveDriver(null, name, phone) },
            onVoltar = pilha::voltar,
        )
        ROTA_PRECOS -> PrecosTela(
            places = moto.places,
            settings = settings,
            onSalvarLugar = { id, name, cents -> acoes.write(ROTA_PRECOS) { it.savePlace(id, name, cents) } },
            onTirarLugar = { id -> acoes.write(ROTA_PRECOS) { it.archivePlace(id) } },
            onPrecoNormal = { cents -> acoes.write(ROTA_PRECOS) { store -> store.saveSettings { it.copy(normalPriceCents = cents) } } },
            onRegra = { rule -> acoes.write(ROTA_PRECOS) { store -> store.saveSettings { it.copy(priceRule = rule) } } },
            onNoite = { extra, start, end ->
                acoes.write(ROTA_PRECOS) { store ->
                    store.saveSettings { it.copy(nightExtraCents = extra, nightStartMinute = start, nightEndMinute = end) }
                }
            },
            onVoltar = pilha::voltar,
        )
        ROTA_PAGAMENTO -> PagamentoTela(
            dinheiro = settings.acceptsCash,
            pix = settings.acceptsPix,
            onSalvar = { cash, pix ->
                acoes.write(ROTA_PAGAMENTO, pilha::voltar) { store -> store.saveSettings { it.copy(acceptsCash = cash, acceptsPix = pix) } }
            },
            onVoltar = pilha::voltar,
        )
        ROTA_DIARIA -> DiariaTela(
            cents = settings.dailyFeeCents,
            onSalvar = { cents -> acoes.write(ROTA_DIARIA, pilha::voltar) { store -> store.saveSettings { it.copy(dailyFeeCents = cents) } } },
            onVoltar = pilha::voltar,
        )
        else -> return false
    }
    return true
}

internal fun passosFeitos(moto: Moto, robot: RobotStatus?): Set<Passo> = buildSet {
    if (moto.settings.name.isNotBlank()) add(Passo.NOME)
    if (moto.hours.isNotEmpty()) add(Passo.HORARIO)
    if (moto.drivers.isNotEmpty()) add(Passo.MOTOQUEIROS)
    if (moto.settings.normalPriceCents > 0) add(Passo.PRECOS)
    if (robot?.isActive == true) add(Passo.ROBO)
}

private fun abrirPasso(passo: Passo, moto: Moto, pilha: Pilha) = when (passo) {
    Passo.NOME -> pilha.abrir(ROTA_NOME)
    Passo.HORARIO -> pilha.abrir(ROTA_HORARIO)
    Passo.MOTOQUEIROS -> pilha.abrir(ROTA_MOTOQUEIROS)
    Passo.PRECOS -> pilha.abrir(ROTA_PRECOS)
    Passo.ROBO -> moto.host.openInstalacao()
}

/** O item Ajuda da Instalação. Lá a tela já rola: aqui vai só o caminho, sem a lista inteira. */
@Composable
internal fun PrimeirosPassosPainel(onNavigate: (Destination) -> Unit) {
    Cartao {
        Text(
            text = "Nome da base, horário, motoqueiros e preços ficam em Ajustes.",
            color = MotoCores.Cinza,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        )
        LinhaDeMenu("Abrir Ajustes", null, { onNavigate(Destination.Tab(MainTab.AJUSTES)) }, comDivisoria = true)
        LinhaDeMenu("Ligar o robô", "Passo a passo do WhatsApp", { onNavigate(Destination.RoboGuia) }, comDivisoria = true)
    }
}

/** "Todo dia, das 6h às 23h", ou "Cada dia tem o seu" quando os dias são diferentes. */
internal fun resumoDoHorario(hours: List<DayHours>): String {
    if (hours.isEmpty()) return "Sempre aberta"
    val open = hours.filter { it.open }
    if (open.isEmpty()) return "Fechada todos os dias"
    val first = open.first()
    if (open.any { it.openMinute != first.openMinute || it.closeMinute != first.closeMinute }) return "Cada dia tem o seu horário"
    val time = if (first.openMinute == 0 && first.closeMinute == 24 * 60) {
        "24 horas"
    } else {
        "das ${formatShortClock(first.openMinute)} às ${formatShortClock(first.closeMinute % (24 * 60))}"
    }
    return if (open.size == 7) "Todo dia, $time" else "${open.size} dias na semana, $time"
}
