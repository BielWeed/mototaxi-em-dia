package com.mototaxiemdia.core

/*
 * A conferência antes do preço. O robô lê pedaços de endereço na frase, e o pedaço que sobrava sumia calado, com o preço de outro lugar.
 * Agora o que a pessoa escreveu fica guardado no pedido: antes de o resumo mostrar um valor, toda palavra de lugar tem que estar num
 * endereço, ter sido trocada por ela mesma ou não dizer lugar nenhum. Falhou, o resumo aparece sem preço e a atendente combina.
 */

/** Passos em que o pedido está sendo montado: só neles o que a pessoa escreve é guardado. */
internal val DRAFT_STEPS = setOf(
    TalkStep.ASK_NAME, TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA, TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA, TalkStep.PARCEL_WHAT,
    TalkStep.PARCEL_RECEIVER, TalkStep.PARCEL_PAYER, TalkStep.ASK_WHEN, TalkStep.REVIEW, TalkStep.EDIT_MENU, TalkStep.ROUND_TRIP, TalkStep.ASK_WHICH,
    TalkStep.CONFIRM_AREA,
)

/** Respondendo a estas perguntas a pessoa diz nome, item ou quem paga, e não um lugar. */
private val NOT_ABOUT_PLACE = setOf(TalkStep.ASK_NAME, TalkStep.PARCEL_WHAT, TalkStep.PARCEL_RECEIVER, TalkStep.PARCEL_PAYER)

/** Acima disto o pedido virou conversa longa: em vez de esquecer o começo, o valor fica com a atendente. */
private const val MOST_SAID = 2000

/** Não dizem lugar e não separam um nome do outro: saem da comparação dos dois lados. */
private val CONNECTORS = setOf("da", "do", "de", "das", "dos", "a", "o", "as", "os", "bairro", "numero")

/** Lista FECHADA de palavras que não dizem lugar. O que não está aqui conta como parte de um endereço. */
private val NOT_PLACE = setOf(
    "oi", "ola", "e", "eh", "mas", "entao", "ah", "ai", "eu", "ja", "agora", "hoje", "amanha", "na", "no", "nas", "nos", "em", "num", "numa",
    "ao", "aos", "pra", "para", "pro", "ate", "que", "como", "verdade", "por", "favor", "pf", "pfv", "gentileza", "pode", "ser", "tem",
    "quero", "quer", "queria", "queremos", "preciso", "precisa", "precisamos", "gostaria", "manda", "mandar", "mande", "chama", "chamar",
    "vir", "vem", "vim", "uma", "um", "moto", "motos", "mototaxi", "corrida", "viagem", "pedir", "marcar", "agendar", "outra", "outro",
    "me", "te", "to", "tou", "ta", "tao", "estou", "esta", "estao", "estamos", "aqui", "la", "ali", "ca", "daqui", "so", "somente",
    "busca", "buscar", "busque", "pega", "pegar", "pegue", "vou", "vai", "vamos", "ir", "indo", "leva", "levar", "leve", "levando",
    "deixa", "deixar", "deixe", "deixando", "entrega", "entregar", "entregue", "traz", "trazer", "traga", "levasse",
    "saindo", "saio", "sair", "partindo", "chego", "chegar", "chega", "esperando", "espero", "aguardando", "quando", "depois",
    "quanto", "qual", "custa", "cobra", "fica", "valor", "preco", "reais", "real", "troco", "pagar", "pago", "pagamento", "aceita", "aceitam",
    "pix", "cartao", "credito", "debito", "dinheiro", "maquininha", "maquina", "rapido", "urgente", "pressa", "demora", "demorar", "muito",
    "liga", "ligar", "buzina", "buzinar", "ela", "ele", "elas", "eles", "gente", "isso", "essa", "esse", "mesmo", "mesma", "lugar",
    "voce", "vc", "com", "comigo", "junto", "obrigado", "obrigada", "obg", "valeu", "vlw", "ok", "blz", "beleza", "certo", "certinho",
    "tudo", "bem", "sim", "nao", "n", "sem", "parar", "precisar", "moco", "moca", "motoqueiro", "motofrete", "amigo", "amiga",
    "querida", "querido", "opa", "uai", "min", "minutos", "hora", "horas", "vez", "mais", "novo", "passa", "passar", "passo", "passe",
    "passando", "paro", "pare", "parando", "ver", "pensar", "olhar", "falar", "perguntar", "saber", "avisa", "avisar", "confirmar",
    "pera", "perai", "calma", "momento", "instante", "aguarda", "aguarde", "aguardar", "demorando", "cade", "bora", "otimo", "perfeito",
    "show", "joia", "fechado", "fechou", "combinado", "bom", "dia", "tarde", "noite", "manha", "cedo", "logo", "pouco", "pouquinho",
    "minutinho", "minutinhos", "tambem", "tbm", "aki", "mt", "mto", "msm", "ne", "viajar", "sou", "somos", "pessoa", "pessoas", "passageiro", "passageiros",
    "moro", "cheguei", "tenho", "temos", "descer", "visitar", "trabalhar", "muda", "mudar", "troca", "trocar", "destino", "mulher", "caro", "vcs", "quantos",
)

/** "Rua E", "rua Vinte": a palavra depois do tipo de via é o nome dela, mesmo que em outra frase fosse só conversa. */
private val WAYS = setOf("rua", "r", "av", "avenida", "travessa", "alameda", "praca", "beco", "viela", "quadra", "bloco", "lote")
private val NOT_A_NAME = setOf("aqui", "esperando", "ja", "agora", "te", "ta", "de", "da", "do", "das", "dos")

private val SHORT_FORMS = mapOf("sta" to "santa", "sto" to "santo", "jd" to "jardim", "vl" to "vila", "pq" to "parque", "av" to "avenida", "r" to "rua")

private const val KIN = "(?:mae|pai|pais|filha|filho|filhos|irma|irmao|esposa|esposo|mulher|marido|tia|tio|vo|avo|prima|primo|sogra|sogro|neta|neto|amiga|amigo|namorada|namorado|sobrinha|sobrinho|vizinha|vizinho|colega|cunhada|cunhado)"
private const val THING = "(?:encomenda|entrega|documento|documentos|pacote|caixa|sacola|envelope|remedio|remedios|marmita|chave|mercadoria|compra|compras|mala|carregador|oculos|lanche|presente|bolo|chaves|sacolas|caixas|exame|exames)"

/** "Busca minha mãe", "tem uma encomenda": quem ou o que vai não é lugar. "Casa da minha mãe" e "ponto de entrega" são. */
private val WHO_RIDES = Regex(
    "(?<!\\b(?:na|no|da|do|de|em|ao|pra|para|pro|ate|frente a) )\\b(?:(?:a|o|as|os|um|uma|essa|esse|minha|meu|minhas|meus) )*(?:(?:minha|meu|minhas|meus) $KIN|(?:um|uma|essa|esse|o|a|minha|meu) $THING)\\b",
)
/** "É pro meu pai", a mensagem inteira: diz quem vai. */
private val FOR_WHOM = Regex("^(?:(?:e|eh|a|corrida|moto|vai|ser) )*(?:pra|para|pro) (?:(?:o |a )?(?:meu|minha) $KIN|uma? (?:amiga|amigo|colega|pessoa|senhora|senhor|conhecido|conhecida)|outra pessoa)$")
/** "Vo pra boa vista" é "vou"; "casa da vo" continua sendo a casa da avó. */
private val VO_IS_VOU = Regex("(?<!\\b(?:da|do|minha|meu|sua|a|pra|de) )\\bvo (?=(?:pra|pro|para|na|no)\\b)")
private val GREETING = Regex("\\b(?:bom dia|boa tarde|boa noite)\\b")
private val COUNTED = Regex(
    "\\b(?:somos(?: em)? (?:\\d+|dois|duas|tres|quatro)|(?:(?:sao|vao ser|seremos) )?(?:\\d+|um|uma|dois|duas|tres|quatro|cinco) " +
        "(?:motos?|mototaxis?|pessoas?|passageiros?|lugares|min|minutos?|h|hs|hrs?|horas?|reais|real|contos?))\\b",
)

/** "Tô em casa" é onde a pessoa está; "na minha casa" já é um endereço dito. */
private val AT_HOME = Regex("\\b(?:(?:aqui|to|tou|estou|daqui) (?:em|de|na) casa|aqui de casa)\\b(?! (?:da|do|de|das|dos|\\d))")
/** Quando a busca veio do cadastro, "minha casa" e "em casa" são ela. */
private val MY_HOME = Regex("\\b(?:aqui |la )?(?:em|na|da|de|pra|para)? ?(?:minha )?casa\\b(?! (?:da|do|de|das|dos|\\d))")
/** "Me busca em casa", "passa na minha casa": com a busca já dada, é ela que a pessoa está chamando de casa. */
private val COME_HOME = Regex("\\b(?:passa|passar|passe|vem|vir|me busca|me buscar|me pega|me pegar|saindo) (?:me (?:pegar|buscar) )?(?:aqui )?(?:em|na|de) (?:minha )?casa\\b(?! (?:da|do|de|das|dos|\\d))")
/** "To de blusa azul": é para o motoqueiro achar a pessoa, e não um lugar. */
private val WEARING = Regex("\\b(?:to|tou|estou) de (?:blusa|camisa|camiseta|roupa|jaqueta|vestido|bone|moletom)(?: (?:azul|preta|preto|branca|branco|vermelha|vermelho|verde|amarela|amarelo|rosa|cinza|roxa|laranja|marrom))?\\b")
/** O mesmo dito de outro jeito: "tô de mochila", "tô de cadeira de rodas", "sou a de vestido verde", "moça de boné". */
private val LOOKS_LIKE = Regex(
    "\\b(?:(?:to|tou|estou)(?: (?:aqui|esperando|indo|ja))*(?: (?:na|no) (?:porta|frente|calcada|portaria|portao|esquina))?|(?:eu )?sou [oa]|moca|moco|mulher|homem|rapaz) (?:de|com) ([a-z]+(?: [a-z]+){0,3}?)" +
        "(?: (?:aqui|esperando|na porta|na frente|na calcada|na portaria|no portao|na esquina))*$",
)

private fun withoutLooks(said: String, ctx: TalkContext): String = LOOKS_LIKE.replace(said) { found ->
    val looks = found.groupValues[1]
    val namesPlace = splitWords(looks).any { it in WAYS || it in NAMED_AFTER || it in AS_REFERENCE || it in PLACE_LIKE } || AT_SOMEWHERE.containsMatchIn(looks) ||
        ctx.places.any { isInside(it.name, looks) } || isSurelyOutside(looks, ctx.places, ctx.settings.city) ||
        doubtfulArea(looks, ctx.places, ctx.settings.city)?.maybeCity == true
    if (namesPlace) found.value else " "
}

/** "Com minha mãe na UPA" diz um lugar; "bebê no colo" e "gesso no pé", não. */
private val AT_SOMEWHERE = Regex("\\b(?:na|no|nas|nos|em|ao) (?!(?:mao|maos|colo|pe|pes|braco|bracos|perna|cabeca|costas|ombro|caixinha|caixa|sacola|porta|portao|portaria|frente|calcada|esquina)\\b)")
private val PLACE_LIKE = setOf("casa", "apartamento", "apto", "predio", "vila", "jardim", "parque", "bairro", "fazenda", "sitio", "chacara", "roca", "rodoviaria", "aeroporto")

/** A mensagem inteira só diz como a pessoa está ou quem vai: fica na observação, e não muda endereço. */
internal fun isRemark(text: String, ctx: TalkContext): Boolean {
    val said = splitWords(text).joinToString(" ")
    return isForWhom(text) || isSmallRemark(text, ctx) || WEARING.replace(withoutLooks(said, ctx), " ").let { it != said && saysNoPlace(it) }
}

internal fun isForWhom(text: String): Boolean = FOR_WHOM.matches(splitWords(text).joinToString(" "))

/** "Pago no pix", "somos 2", "CEP 38500": resposta que não diz o bairro. Com a palavra "bairro" na frente, é o nome dele. */
internal fun isNotAnArea(text: String): Boolean {
    val words = splitWords(text)
    if ("bairro" in words) return false
    return "cep" in words || Regex("\\d{5}-?\\d{3}").containsMatchIn(text) || saysNoPlace(COUNTED.replace(words.joinToString(" "), " "))
}

/** "Tô na rua esperando": é só avisar que já está do lado de fora. */
private val OUTSIDE_WAITING = Regex("\\b(?:to|tou|estou) na rua(?= (?:aqui|esperando|ja|te|viu|ok)\\b|$)")

/** "Meu nome é Mariana", "sou a Aparecida": é quem está falando. "Casa da Mariana" continua sendo lugar. */
private val MY_NAME = Regex("\\b(?:(?:meu nome (?:e|eh)|me chamo) [a-z]+|(?:sou|aqui (?:e|eh)) (?:a |o )?([a-z]+))\\b")

private fun withoutName(said: String): String =
    MY_NAME.replace(said) { if (it.groupValues[1].isEmpty() || it.groupValues[1] in PERSON_NAMES) " " else it.value }

private val CLAUSE_BREAK = Regex("[,.;!?\\n]+")

/** Só pedido e conversa ("quero uma moto", "preciso ir"): nenhum lugar dito. */
internal fun saysNoPlace(text: String): Boolean = splitWords(text).all { it in NOT_PLACE || it in CONNECTORS }

/** Os trechos de [message] que falam de lugar: cada um tem que aparecer inteiro, na ordem, em algum endereço. */
private fun placeRuns(message: String, draft: RideDraft, ctx: TalkContext): List<List<String>> {
    val rest = RideUnderstanding.placeTalk(guardStreetPara(message, ctx.places), ctx.now, ctx.settings.zoneId)
    return CLAUSE_BREAK.split(rest).flatMap { clause ->
        var said = withoutName(splitWords(clause).joinToString(" "))
        said = withoutLooks(said, ctx)
        said = WEARING.replace(OUTSIDE_WAITING.replace(AT_HOME.replace(GREETING.replace(said, " "), " "), " "), " ")
        if (draft.pickup.isNotBlank()) said = COME_HOME.replace(said, " ")
        if (draft.pickupFromLast) said = MY_HOME.replace(said, " ")
        said = COUNTED.replace(WHO_RIDES.replace(FOR_WHOM.replace(VO_IS_VOU.replace(said, " "), " "), " "), " ")
        runs(said.split(' ').filter { it.isNotEmpty() })
    }
}

private fun runs(words: List<String>): List<List<String>> {
    val found = mutableListOf<List<String>>()
    var run = mutableListOf<String>()
    fun close() {
        val content = withoutConnectors(run)
        if (content.isNotEmpty()) found += content
        run = mutableListOf()
    }
    words.forEachIndexed { i, word ->
        val namesTheWay = i > 0 && words[i - 1] in WAYS && word !in NOT_A_NAME
        if (word !in NOT_PLACE || namesTheWay) run += word else close()
    }
    close()
    return found
}

/** "Rua A" e "Rua O": depois do tipo de via, a letra é o nome dela, e não um artigo. */
private fun withoutConnectors(words: List<String>): List<String> =
    words.filterIndexed { i, word -> word !in CONNECTORS || (i > 0 && words[i - 1] in WAYS && word.length == 1) }

private fun comparable(text: String): List<String> = withoutConnectors(splitWords(text))

private fun sameWord(said: String, written: String): Boolean {
    val a = SHORT_FORMS[said] ?: said
    val b = SHORT_FORMS[written] ?: written
    return a == b || (a.length >= 5 && b.length >= 5 && editDistance(a, b, 1) <= 1)
}

private fun isIn(run: List<String>, address: List<String>): Boolean =
    (0..address.size - run.size).any { start -> run.indices.all { sameWord(run[it], address[start + it]) } } ||
        // "santarita" por "Santa Rita".
        (run.size == 1 && address.zipWithNext().any { (a, b) -> sameWord(run[0], a + b) })

/** O que a pessoa trocou ou recusou, cada linha com a quantidade de mensagens que existiam antes da troca. */
private fun releasedAfter(released: String, message: Int): List<String> = released.lineSequence().mapNotNull { line ->
    val upTo = line.substringBefore('|').toIntOrNull() ?: return@mapNotNull null
    line.substringAfter('|').takeIf { upTo > message }
}.toList()

/** "0|#recado:<nº da mensagem>": conversa dita com o resumo na tela, sem lugar nenhum e sem mexer nos endereços. */
private const val SMALL_REMARK = "0|#recado:"

/** As palavras de lugar que a pessoa disse e que não estão em endereço nenhum do pedido. Vazio = nada sumiu. */
internal fun unheard(draft: RideDraft, ctx: TalkContext): List<String> {
    if (draft.said.isBlank()) return emptyList()
    val kept = listOf(draft.pickup, draft.dropoff, draft.parcelWhat, draft.parcelReceiver, ctx.passenger.name).map(::comparable)
    return draft.said.lines().flatMapIndexed { i, message ->
        if (SMALL_REMARK + i in draft.released.lines()) return@flatMapIndexed emptyList()
        val known = kept + releasedAfter(draft.released, i).map { comparable(guardStreetPara(it)) }
        placeRuns(message, draft, ctx).filter { run -> known.none { isIn(run, it) } }.map { it.joinToString(" ") }
    }
}

private val STARTS_ANOTHER_PLACE = Regex(
    "\\b(?:to|tou|estou|ta|esta|tao|estao) (?:(?:aqui|la|ali|esperando) )*(?!(?:na|no) (?:porta|portao|portaria|calcada|recepcao)\\b(?! d))(?:na|no|nas|nos|em|num|numa|perto|saindo)\\b" +
        "|\\b(?:vou(?! (?:com|pagar|esperar|estar|ficar)\\b)|vamos|leva|levar|leve|levando|deixa|deixar|deixe|busca|buscar|busque|pega|pegar|pegue|destino|saindo|quero ir|preciso ir)\\b" +
        "|\\b(?:preciso|quero|queria|manda|mandar|chama|chamar)(?: de)?(?: uma?| \\d)? (?:moto|mototaxi|corrida)\\b" +
        "|\\b(?:vai|quer ir|precisa ir) (?:pra|para|pro|na|no|em|ao)\\b",
)

/** O endereço traz dentro dele o começo de outro lugar ("tá na", "vou", "leva", "busca") ou o próprio pedido. */
internal fun mixesPlaces(address: String): Boolean =
    STARTS_ANOTHER_PLACE.containsMatchIn(splitWords(address).joinToString(" ").replace("bar vai quem quer", " "))

/** "Me pega no centro", "busca minha mãe na rodoviária": na busca, o pedido do começo é dela mesma, e não de outro lugar. */
private val FETCH_LEAD = Regex("^(?:(?:e|eh|pode|manda|mandar|vem|vir) )*(?:(?:me )?(?:busca|buscar|busque|pega|pegar|pegue)|(?:ele|ela|eles|elas|(?:o |a )?(?:minha|meu) $KIN) (?:ta|esta|tao|estao)) ")
/** "Leva ela no centro": o mesmo, no destino. */
private val TAKE_LEAD = Regex("^(?:(?:e|eh|pode|ai|eu) )*(?:(?:me )?(?:leva|levar|leve|deixa|deixar|deixe)|vou(?: (?:la|ali|descer|visitar|trabalhar|passear|almocar|ficar))?) ")

private fun mixesPlaces(address: String, lead: Regex): Boolean = mixesPlaces(lead.replace(splitWords(address).joinToString(" "), ""))

private val AS_REFERENCE = setOf("perto", "pertinho", "proximo", "proxima", "frente", "lado", "atras", "esquina", "junto", "colado", "vizinho", "depois", "antes", "entre", "sentido", "referencia", "ref", "encostado", "saida", "entrada", "estrada", "subindo", "descendo", "subida", "descida", "virado", "caminho")

/** "Depois da Boa Vista" é referência; "depois na Boa Vista" e "depois Boa Vista" são outro destino. */
private val AFTER_IT = setOf("depois", "antes")

private fun isReference(before: List<String>): Boolean {
    val near = before.takeLast(3)
    return near.withIndex().any { (i, word) -> word in AS_REFERENCE && (word !in AFTER_IT || near.getOrNull(i + 1) in setOf("de", "da", "do")) }
}

/** Antes do nome de um lugar da lista, faz dele parte de outro nome ("Rua Santa Rita", "Mercado Boa Vista"). */
private val NAMED_AFTER = setOf(
    "rua", "r", "av", "avenida", "travessa", "alameda", "praca", "mercado", "supermercado", "mercadinho", "mercearia", "padaria", "farmacia",
    "drogaria", "igreja", "escola", "creche", "hospital", "posto", "bar", "restaurante", "lanchonete", "academia", "banco", "hotel", "oficina", "salao", "barbearia", "loja",
)

/* O verbo tem que estar colado na ligação: "vou pagar no pix" e "deixar na portaria" são recado, e não outro endereço. */
private val UNDIVIDED = Regex(
    "\\b(?:vou|vamos|leva|levar|leve|levando|deixa|deixar|deixe|quero ir|preciso ir)(?: (?:ela|ele|eles|elas|me|ir))? " +
        "(?!(?:na|no) (?:portaria|porta|portao|recepcao|balcao)\\b)(?:pra|para|pro|ate|na|no|em|ao)\\b",
)

/** Sobrou dentro do endereço um "vou pra" ou "leva no": a frase trazia os dois e não deu para dividir. */
internal fun leftUndivided(address: String): Boolean {
    if (!mixesPlaces(address)) return false
    val words = splitWords(address).joinToString(" ").replace("bar vai quem quer", " ")
    val link = UNDIVIDED.find(words) ?: return false
    // "Levar um documento na rua bahia": antes da ligação não há lugar, então não são dois endereços.
    return !saysNoPlace(words.substring(0, link.range.first))
}

/** Os preços dos lugares da lista ditos no endereço, sem contar os que são só referência ou nome de outra coisa. */
private fun pricesIn(address: String, places: List<Place>): Set<Long> {
    val words = splitWords(address)
    val found = places.filterNot { it.archived }.flatMap { place ->
        val name = splitWords(place.name)
        if (name.isEmpty()) emptyList() else (0..words.size - name.size).filter { words.subList(it, it + name.size) == name }.map { Triple(it, it + name.size, place.priceCents) }
    }
    val whole = found.filter { one -> found.none { it !== one && it.first <= one.first && it.second >= one.second && it.second - it.first > one.second - one.first } }
    val claimed = whole.filter { (start, _, _) ->
        val before = words.subList(0, start)
        !isReference(before) && before.lastOrNull { it !in CONNECTORS } !in NAMED_AFTER
    }
    return claimed.map { it.third }.toSet()
}

/** Dois lugares da lista com preços diferentes no mesmo endereço, sem nenhum ser referência do outro: não dá para saber qual vale. */
internal fun twoPrices(address: String, places: List<Place>): Boolean = pricesIn(address, places).size > 1

/** "Boa Vista, somos 2" com o preço de um bairro "Somos": o endereço diz um lugar da lista, e o valor usado é de outro. */
private fun otherPrice(address: String, placeId: String, ctx: TalkContext): Boolean {
    val said = pricesIn(address, ctx.places).singleOrNull() ?: return false
    val used = pricedPlace(address, placeId, activePlaces(ctx.places), ctx.settings) ?: return false
    return used.priceCents != said
}

/** "Centro, não, mercado do Zé", "rua D 5, mas primeiro no Centro": não dá para saber qual dos dois lugares vale. */
private val TAKEN_BACK = Regex("\\b(?:nao|nem|quer dizer|ou melhor|alias|mas (?:antes|primeiro)|primeiro (?:na|no|em|pra|pro|para)|depois (?:na|no|em|pra|pro|para|vou)|passando (?:na|no|em|pela|pelo))\\b")
/** "Mercado Bom Dia, moro no Hospital": o segundo lugar é onde a pessoa mora, e não o preço do primeiro. */
private val LIVES = Regex("\\b(?:moro|mora|moram|trabalho|trabalha) (?:no|na|nos|nas|em|perto)\\b")
private val OWN_PLACE = Regex("\\b(?:casa|servico|trabalho)\\b.*|\\b(?:minha|meu) $KIN\\b")
private fun livesElsewhere(said: String): Boolean =
    LIVES.find(said)?.let { !saysNoPlace(OWN_PLACE.replace(said.substring(0, it.range.first), " ").trim()) } == true
private fun takesBack(address: String): Boolean =
    splitWords(address).joinToString(" ").let { TAKEN_BACK.containsMatchIn(it) || livesElsewhere(it) }

/** "Pro Centro" com o Centro só na busca: o destino que a pessoa disse não entrou. "Vem pro Centro" é a busca mesmo. */
private fun destinationUnheard(draft: RideDraft, ctx: TalkContext): Boolean {
    val going = comparable(draft.dropoff)
    return draft.said.lines().withIndex().any { (i, message) ->
        val words = splitWords(message)
        val released = releasedAfter(draft.released, i).map(::comparable)
        activePlaces(ctx.places).any { place ->
            val name = splitWords(place.name)
            val said = name.isNotEmpty() && (1..words.size - name.size).any { at ->
                words[at - 1] in setOf("pra", "pro", "para", "ate") && words.subList(at, at + name.size) == name &&
                    words.take(at - 1).lastOrNull() !in setOf("vem", "vir")
            }
            val run = comparable(place.name)
            said && run.isNotEmpty() && !isIn(run, going) && released.none { isIn(run, it) }
        }
    }
}

/** Pode mostrar o valor: nada sumiu, nada se misturou e cada endereço fala de um preço só. */
internal fun conferencePasses(draft: RideDraft, ctx: TalkContext): Boolean =
    draft.said.length <= MOST_SAID && messagesInDoubt(draft).isEmpty() && unheard(draft, ctx).isEmpty() && !destinationUnheard(draft, ctx) &&
        !mixesPlaces(draft.pickup, FETCH_LEAD) && !mixesPlaces(draft.dropoff, TAKE_LEAD) &&
        listOf(draft.pickup to draft.pickupPlaceId, draft.dropoff to draft.dropoffPlaceId).none { (address, placeId) ->
            twoPrices(address, ctx.places) || otherPrice(address, placeId, ctx) || takesBack(address)
        }

/** A mensagem a guardar no pedido. Número, "sim", opção da tela, comando, cumprimento e pergunta não falam de lugar. */
private fun heardNow(before: TalkState, text: String, turn: TalkTurn, ctx: TalkContext): String {
    val said = collapseSpaces(text)
    if (said.none(Char::isLetter) || before.step in NOT_ABOUT_PLACE) return ""
    if (isClearYes(said) || detectGlobalCommand(said) != null || isLaughOnly(said)) return ""
    val active = activePlaces(ctx.places)
    if (smallTalkOnly(said, active.map { it.name }, yesCounts = true) != null) return ""
    val picked = when (before.step) {
        TalkStep.REVIEW -> matchOption(said, reviewOptions(before.draft, before.shownPriceCents), FirstOption.CLEAR_YES) != null
        TalkStep.EDIT_MENU -> matchOption(said, editMenuOptions(before.draft)) != null
        TalkStep.ROUND_TRIP -> matchOption(said, roundTripOptions(before.draft.dropoff)) != null
        TalkStep.ASK_PICKUP -> ctx.passenger.lastPickup.isNotBlank() && matchOption(said, pickupSavedOptions(ctx.passenger.lastPickup)) != null
        else -> false
    }
    if (picked) return ""
    // "Não entendi" numa pergunta: ela volta, e a resposta seguinte é a que vale. Com o valor na tela, a frase conta.
    // A frase com dois endereços que não deu para dividir também conta: o que ela dizia não pode sumir na resposta seguinte.
    val twoAtOnce = turn.reply == ONLY_PICKUP || turn.reply == ONLY_DROPOFF
    // E a que fala de um lugar da lista também: "pera, escrevi errado, tô no centro" não pode ser esquecida.
    if (!turn.understood && before.step != TalkStep.REVIEW && !twoAtOnce && active.none { isInside(it.name, said) }) return ""
    val intent = RideUnderstanding.read(said, active, ctx.now, ctx.settings.zoneId, ctx.day).intent
    // Só perguntou o preço. Se a mesma frase também mudou um endereço, o que ela diz conta.
    val sameAddresses = before.draft.pickup == turn.state.draft.pickup && before.draft.dropoff == turn.state.draft.dropoff
    // Com o pedido começado, "tô na Boa Vista, quanto fica?" pode ser outro endereço: também conta (a pergunta pura já saiu antes).
    if ((intent == Understanding.Intent.PRICE && sameAddresses && !inOrder(before)) || intent == Understanding.Intent.WHERE_IS_IT) return ""
    // "Com certeza", "é sim" à pergunta de sim ou não: responde à pergunta, e não diz lugar.
    if ((before.step == TalkStep.ASK_PICKUP_AREA || before.step == TalkStep.ASK_DROPOFF_AREA) && isYesOrNo(said)) return ""
    // "Tô na porta": já é o endereço dado.
    if (before.draft.pickup.isNotBlank() && pickupDetail(said, ctx)?.let { it.detail.isEmpty() && it.rest.isEmpty() } == true) return ""
    return if (placeRuns(said, turn.state.draft, ctx).isEmpty() && !isRemark(said, ctx)) "" else said
}

/** O que se respondeu sobre o bairro fica guardado sempre, mesmo sem falar de lugar: é o que explica à atendente um bairro estranho. */
private fun heard(before: TalkState, message: String, turn: TalkTurn, ctx: TalkContext): String {
    sidePrice(before, message, ctx).note?.let { return it }
    // Na confirmação do bairro só some a mensagem que é inteira um sim: nela não há recado para guardar.
    if (before.step == TalkStep.CONFIRM_AREA && confirmedNow(before.draft, turn.state.draft) && saysYesToArea(before.draft, message, ctx)) return ""
    val text = if (before.step == TalkStep.CONFIRM_AREA && !gaveUpNow(before.draft, turn.state.draft)) withoutNo(message) else message
    return heardNow(before, text, turn, ctx).ifEmpty {
        val asked = before.step == TalkStep.ASK_PICKUP_AREA || before.step == TalkStep.ASK_DROPOFF_AREA
        val wrote = before.draft.pickup != turn.state.draft.pickup || before.draft.dropoff != turn.state.draft.dropoff
        val aboutArea = (asked && wrote && !isYesOrNo(text)) || before.step == TalkStep.CONFIRM_AREA
        if (aboutArea && detectGlobalCommand(text) == null && isSavedAnswer(text)) collapseSpaces(text) else ""
    }
}

/** O pedido com o que esta mensagem acrescentou ao que já foi dito, e com o que a pessoa trocou ou recusou. */
private fun remember(before: TalkState, turn: TalkTurn, said: String): RideDraft {
    val draft = turn.state.draft
    val old = before.draft
    val earlier = if (old.said.isBlank()) 0 else old.said.lines().size
    // A troca feita por uma mensagem só solta o que veio antes dela; a escolhida por número vem depois da pergunta, que já foi guardada.
    val upTo = if (said.isEmpty() && before.which != null) (earlier - 1).coerceAtLeast(0) else earlier
    val given = buildList {
        if (old.pickup.isNotBlank() && old.pickup != draft.pickup) add("$upTo|${showStreetPara(old.pickup)}")
        // "Pera, escrevi errado, tô no centro" guardado como destino falava da busca: trocar o destino não responde a isso.
        if (old.dropoff.isNotBlank() && old.dropoff != draft.dropoff && !mixesPlaces(old.dropoff, TAKE_LEAD)) add("$upTo|${showStreetPara(old.dropoff)}")
        val doubt = before.which
        // Só a opção escolhida na pergunta resolve a dúvida: outra frase no lugar dela deixa o que foi dito valendo.
        if (said.isEmpty() && doubt != null && doubt.kind != WhichKind.PARCEL && turn.state.which == null && draft.pickup == old.pickup) add("$earlier|${showStreetPara(collapseSpaces(doubt.said))}")
    }
    return draft.copy(
        said = listOf(old.said, said).filter { it.isNotEmpty() }.joinToString("\n"),
        released = (listOf(lastingMarks(old)) + given + newMarks(old, turn.state.draft)).filter { it.isNotEmpty() }.joinToString("\n"),
    )
}

/** A "Rua Pará" viaja como "Parah" dentro da conversa: guarda-se como a pessoa escreveu. */
private fun asTyped(said: String, typed: String): String =
    showStreetPara(said).let { shown -> if ("Par" in typed) shown else shown.replace("Pará", "pará") }

/** Passa por aqui toda resposta do robô: guarda o que a pessoa disse do lugar e tira o valor do resumo que não confere. */
internal fun conferred(before: TalkState, input: TalkInput, typed: String, answered: TalkTurn, ctx: TalkContext): TalkTurn =
    // Por último: a dúvida de quantas motos são e a do dia e da hora só tiram o valor do resumo pronto, e não muda pergunta nenhuma.
    notedCompany(before, input, askToConfirmArea(before, withWhenChecked(before, input, typed, conferredDraft(before, input, typed, answered, ctx), ctx), ctx).let {
        if (it.state.step == TalkStep.REVIEW && (hasOpenCompany(it.state.draft) || openWhen(it.state.draft) != null)) withoutPrice(it, ctx) else it
    }).let { withWhenShown(before, input, it, ctx) }

/** "Minha mãe vai comigo" e "uma moto só", com o resumo na tela, foram entendidos: o robô diz que anotou, e a tela é a mesma. */
private fun notedCompany(before: TalkState, input: TalkInput, turn: TalkTurn): TalkTurn {
    if (turn.understood || turn.state.step != TalkStep.REVIEW || input.kind != InputKind.TEXT) return turn
    val noted = when {
        hasOpenCompany(before.draft) && !hasOpenCompany(turn.state.draft) -> "📝 *Anotei: uma moto só.*"
        notesCompany(before, input.text) && hasOpenCompany(turn.state.draft) -> "📝 *Anotei: vai mais alguém.*"
        else -> return turn
    }
    return turn.copy(state = turn.state.copy(misses = 0), reply = turn.reply?.replaceFirst(NOT_UNDERSTOOD, noted), understood = true)
}

private fun conferredDraft(before: TalkState, input: TalkInput, typed: String, answered: TalkTurn, ctx: TalkContext): TalkTurn {
    if (answered.state.step !in DRAFT_STEPS || isPriceOnly(answered.state.draft)) return answered
    // Primeira mensagem do pedido (ou conversa que passou do tempo): o que havia no estado antes não é dele.
    val previous = if (before.step in DRAFT_STEPS && !ctx.timedOut && !isPriceOnly(before.draft)) before else TalkState()
    val turn = if (input.kind == InputKind.TEXT) lockAddresses(previous, input.text, answered, ctx) else answered
    // A frase que a trava segurou vai sempre junto: é ela que explica à atendente o que a pessoa quis dizer.
    val said = if (turn !== answered) collapseSpaces(input.text) else if (input.kind == InputKind.TEXT) heard(previous, input.text, turn, ctx) else ""
    // "Minha sogra vem junto" que ninguém guardaria: vai na observação, e não conta como dúvida de endereço.
    val company = said.isEmpty() && input.kind == InputKind.TEXT && answered.state.draft.kind == RideKind.PASSENGER && notesCompany(previous, input.text)
    val remembered = remember(previous, turn, asTyped(if (company) collapseSpaces(input.text) else said, typed)).let { if (input.kind == InputKind.TEXT) withCompany(previous, input.text, it) else it }
    val sameAddresses = previous.draft.pickup == remembered.pickup && previous.draft.dropoff == remembered.dropoff
    val smallRemark = said.isNotEmpty() && previous.step == TalkStep.REVIEW && sameAddresses && turn === answered && isSmallRemark(said, ctx)
    val marks = heldMarks(answered.state.draft, turn.state.draft, remembered.said.lines().lastIndex) +
        listOfNotNull((SMALL_REMARK + remembered.said.lines().lastIndex).takeIf { smallRemark || company })
    val state = turn.state.copy(draft = remembered.copy(released = (listOf(remembered.released) + marks).filter { it.isNotEmpty() }.joinToString("\n")))
    val changed = listOfNotNull(
        newAddress("📍 *Busca", previous, previous.draft.pickup, state.draft.pickup),
        newAddress("🏁 *Destino", previous, previous.draft.dropoff, state.draft.dropoff),
    ).joinToString("\n").ifEmpty { null }
    // Disse quantas motos são: o valor que esperava por isso volta, se nada mais o segura.
    val told = state.step == TalkStep.REVIEW && hasOpenCompany(previous.draft) && !hasOpenCompany(state.draft) && state.shownPriceCents == null
    val shown = if (told) withPrice(turn.copy(state = state), enterReview(state, ctx).state.shownPriceCents, ctx) else turn.copy(state = state)
    if (shown.state.step != TalkStep.REVIEW || shown.state.shownPriceCents == null || conferencePasses(shown.state.draft, ctx)) {
        return shown.copy(reply = warned(changed, shown.reply))
    }

    val unpriced = withoutPrice(shown, ctx)
    return unpriced.copy(reply = warned(changed, unpriced.reply))
}

/** Do "Valor" para baixo é o que muda sem preço; o começo (aviso, endereços) fica como estava. */
internal fun withoutPrice(turn: TalkTurn, ctx: TalkContext): TalkTurn = withPrice(turn, null, ctx)

internal fun withPrice(turn: TalkTurn, price: Long?, ctx: TalkContext): TalkTurn {
    val summary = reviewPrompt(turn.state.draft, price, ctx)
    val reply = turn.reply?.let { it.substringBefore(PRICE_LINE) + summary.substring(summary.indexOf(PRICE_LINE)) }
    return turn.copy(state = turn.state.copy(shownPriceCents = price), reply = reply)
}

/** Endereço já respondido que passou a ser outro (completar com o bairro não é trocar). */
private fun newAddress(label: String, before: TalkState, old: String, new: String): String? {
    // O "não" a "Bairro X, certo?" tira só o bairro: a rua continua a mesma, e não é troca de endereço.
    if (before.step == TalkStep.CONFIRM_AREA && old.substringBefore(',') == new.substringBefore(',')) return null
    if (old.isBlank() || new.isBlank() || splitWords(new).containsAll(splitWords(old))) return null
    return "$label agora: $new. Antes era: $old.*"
}

private fun warned(warning: String?, reply: String?): String? = if (warning == null || reply == null) reply else "$warning\n$reply"
