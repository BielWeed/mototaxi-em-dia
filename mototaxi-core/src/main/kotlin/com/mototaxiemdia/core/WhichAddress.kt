package com.mototaxiemdia.core

/*
 * Depois de dada a busca, uma frase pode trazer outro endereço ("tô no mercado da Vila Nova", "busca minha mãe na fazenda e leva pra Boa Vista")
 * ou virar encomenda. O robô não escolhe sozinho: mostra os dois e pergunta, porque a escolha muda o preço e onde o motoqueiro vai.
 */
enum class WhichKind {
    /** A busca é a que já foi dada, ou o lugar dito agora? */
    PICKUP,

    /** "Casa 2" na pergunta do destino: completa a busca, ou é para lá que a pessoa vai? */
    DETAIL,

    /** "Quero mandar uma encomenda" no meio da corrida: vai só ela, ou a pessoa vai junto? */
    PARCEL,
}

/**
 * [said] = o que foi dito agora, como a pessoa escreveu; [rest] = o que ainda falta ler da frase depois da resposta (vazio = nada).
 * [askWhen] = a frase tinha um dia ou hora que o robô não entendeu: depois da resposta ele pergunta, e não manda a moto para já.
 */
data class WhichDoubt(val kind: WhichKind, val said: String, val rest: String = "", val askWhen: Boolean = false)

internal enum class WhichAction { KEEP, CHANGE, GO_THERE }

private const val LONGEST_SAID = 80
private const val LONGEST_TEXT = 300

private const val HERE_I_AM = "(?:(?:eu|ja|oi|ah|e|moco|moca|mas|agora|na verdade) )*(?:to|tou|estou|estarei|vou estar|fico(?= (?:te )?esperando)|espero)(?: (?:te|esperando|aqui|ja|agora|bem))*"
private const val INTO = "(?:em|na|no|nas|nos|num|numa|la na|la no|aqui na|aqui no|dentro da|dentro do)"
private val I_AM_AT = Regex("^$HERE_I_AM $INTO (.+)$")

/** "Tô saindo da fazenda do João". */
private val I_AM_LEAVING = Regex("^(?:(?:eu|ja|oi|ah|e|mas|agora) )*(?:(?:to|tou|estou) )?(?:saindo|saio|partindo) (?:agora )?(?:de|da|do|das|dos) (.+)$")

/** "Ela tá lá no Mercado Central", "minha mãe está na praça": quem vai é outra pessoa. "Ela tá me esperando no Centro" é o destino. */
private val THEY_ARE_AT = Regex(
    "^(?:(?:e|eh|que|q|mas|oi|ah) )*(?:ela|ele|elas|eles|(?:minha|meu|a|o) [a-z]+(?: [a-z]+)?)(?: ja)? (?:ta|esta|tao|estao)" +
        "(?: (?:la|ali|ai|agora|sentad[oa]|parad[oa]|(?:te )?esperando))* $INTO (.+)$",
)

private const val SOMEONE_ELSE = "(?:(?:a|o|as|os|um|uma|meu|minha|meus|minhas|seu|dona|dois|duas|outra|outro) ){0,3}(?!(?:vou|quero|to|estou|que|e|pra|para)\\b)[a-z]+(?: (?:aqui|la|ali))?"
private const val FETCH = "(?:busca|busque|buscar|buscasse|pega|pegue|pegar|pegasse|apanha|apanhe|apanhar)(?! (?:o |um |uma )?(?:onibus|carona|taxi|uber|van)\\b)"
private const val GO = "(?:ir|vou|indo|sair|saindo|saio|partindo|me leva|me leve|me levar|leva|levar|leve|corrida|moto|viagem)"

/** Verbos que dizem para onde se vai. Uma lista só, usada para achar o destino e para deixar trocar um destino já respondido. */
private const val MOVES = "(?:leva|leve|levar|levasse|levando|traz|traga|trazer|deixa|deixe|deixar|deixando|entrega|entregue|entregar|ir|vai|vou|vamos|indo|ficar|desce|desco|descer|chego|chegar)"
// "Ele vou" e "quer vou" não existem: a palavra é do nome do lugar ("Bar Vai Quem Quer vou pro Centro").
private const val WHO_MOVES = "(?:(?!(?:que|ela|ele|elas|eles|quer|precisa|vai) vou )(?:que|ai|dai|depois|ela|ele|elas|eles|eu|a gente|quer|quero|precisa|preciso|vai|vou) )*"

/** Só é destino com verbo de ir ou levar, ou com "pra": "busca minha mãe no hospital, ela tá na portaria" não diz para onde. */
private const val THEN_TO = "(?<! (?:da|do|de|das|dos|na|no|ao))(?: (?:e e pra|e pra|e para|pra|para|e))?(?: $WHO_MOVES$MOVES(?: (?:ela|ele|eles|elas|ate|la|a gente))* " +
    "(?:pra|para|pro|ate|na|no|em|ao|la na|la no|aqui|ca)| (?:pra|para|pro|ate))"

/** "quero ir da fazenda do João pra Boa Vista", "me leva de Araguari até o Centro". */
private val FROM_TO = Regex("^(.*?)\\b$GO (?:de|da|do|das|dos) (.+?) ((?:pra|para|pro|ate) .+)$")

/** "busca minha mãe na fazenda e leva pra Boa Vista". */
private val FETCH_AND_TAKE = Regex("^(.*?)\\b$FETCH (?:$SOMEONE_ELSE )?(?:la )?(?:em|na|no|nas|nos) (.+?)$THEN_TO(?: (.+))?$")

private val PLACE_AND_TAKE = Regex("^(.+?)$THEN_TO(?: (.+))?$")

/** "busca minha mãe na fazenda do João", sem dizer para onde. */
private val FETCH_ONLY = Regex("^(.*?)\\b$FETCH (?:$SOMEONE_ELSE )?(?:la )?(?:em|na|no|nas|nos) (.+)$")

/** "quero ir pra Boa Vista saindo da casa da Maria". */
private val TO_FROM = Regex("^(.*?\\b(?:pra|para|pro|ate) .+?) (?:saindo|partindo|saio|sair) (?:de|da|do|das|dos) (.+)$")

private const val THINGS = "(?:encomenda|encomendas|entrega|documento|documentos|pacote|pacotes|caixa|caixas|sacola|envelope|remedio|remedios|marmita|chave|chaves|mercadoria|compra|compras|mala)"

/** "Tem uma encomenda na fazenda do João": é lá que se busca. */
private val THING_IS_AT = Regex("^.*?\\b(?:tem|ta|esta|deixei|ficou) (?:(?:um|uma|uns|umas|o|a|os|as|meu|minha) )?$THINGS (?:la )?$INTO (.+)$")

/** "…na Boa Vista, entrega no Centro", "…na Boa Vista pra levar pro Centro": daqui em diante é o destino. */
private val THEN_DELIVER = Regex(
    "[\\s,;.]+(?:(?:(?:e|é|eh|pra|para|tem que|quero|preciso)\\s+)*(?:levar?|leve|entregar?|entregue|deixar?|deixe|mandar?|mande|trazer|traz|traga)(?:\\s+(?:ela|ele|isso|lá|la))*\\s+(?:pra|para|pro|ate|até|na|no|nas|nos|em|ao|à)|(?:pra|para|pro|ate|até))\\s+(?:(?:o|a)\\s+)?",
    RegexOption.IGNORE_CASE,
)

/** "O remédio da minha mãe": de quem é, e não de onde sai. */
private val SOMEONES = Regex("^(?:minha|meu|mae|pai|dona|seu|vo|tia|tio|filho|filha|esposa|marido)\\b")

/** "Leva um documento da rua B 10 pra Boa Vista". */
private val THING_FROM_TO = Regex("^(.*?\\b$THINGS) (?:da|do|das|dos) (.+?) ((?:pra|para|pro|ate) .+)$")

private val ASKS_TO_FETCH = Regex("\\b$FETCH\\b")

/** "Vou pegar minha filha no colégio" é aonde a própria pessoa vai, e não onde a moto busca. */
private val GOES_HERSELF = Regex("\\b(?:vou|vo|ir|indo|preciso|tenho (?:que|q))\\b")
/** "É só pra (buscar…)": o que sobra antes da busca e não é pedido. */
private val LOOSE_END = Regex("(?:(?:^|[\\s,.;]+)(?:é|eh|e|pra|para|que|q|mas|só|so))+[\\s,.;]*$", RegexOption.IGNORE_CASE)

/** "Leva um documento", "busca uma marmita": com o verbo mandando, a leitura de sempre não vê a encomenda. */
private val ORDERS_PARCEL = Regex(
    "(?<!me )\\b(?:leva|leve|busca|busque|pega|pegue|manda|mande|traz|traga|entrega|entregue|retira|retire)\\s+(?:pra mim\\s+)?(?:(?:um|uma|uns|umas|o|a|os|as|meu|minha|meus|minhas)\\s+)?([a-z]+)\\b",
)

/** "Vou pegar um documento no Centro": a pessoa vai, e a encomenda é assunto dela. */
private val GETS_IT_HERSELF = Regex("\\b(?:vou|vo|ir|indo) (?:la )?(?:buscar|busca|pegar|pega|retirar)\\b")

private fun orderedParcel(text: String): String? {
    val plain = splitWords(text).joinToString(" ")
    val found = ORDERS_PARCEL.findAll(plain).firstOrNull { it.groupValues[1] in PARCEL_OBJECTS } ?: return null
    return found.groupValues[1].takeIf { splitWords(plain.substring(0, found.range.first)).takeLast(3).none { w -> w == "nao" || w == "n" } }
}

/** O que vem depois de "tô no" ou "ir de" e não é lugar: "tô no aguardo", "quero ir de moto". */
private val NOT_A_PLACE = setOf(
    "aguardo", "espera", "pressa", "correria", "chuva", "sol", "duvida", "momento", "celular", "telefone", "zap", "whatsapp", "atraso", "horario", "caminho",
    "moto", "motos", "mototaxi", "carro", "carona", "onibus", "pe", "volta", "ida", "manha", "tarde", "noite", "madrugada", "hoje", "amanha", "novo", "graca", "vez",
    "aqui", "ai", "la", "ca", "mim", "casa", "endereco", "lugar", "local", "mesmo", "mesma", "rua", "portao", "porta", "portaria", "frente", "calcada", "esquina", "garagem",
    "uma", "um", "duas", "dois", "quarto", "sala", "andar", "bloco", "apartamento", "apto", "recepcao", "primeiro", "segundo", "terceiro",
)
private val STARTS_A_PLACE = setOf("casa", "rua", "portao", "porta", "portaria", "frente", "esquina", "lugar", "local")
private val ARTICLES = setOf("o", "a", "os", "as", "minha", "meu")
private val HERE_AGAIN = setOf("aqui", "ca", "mim", "casa", "minha", "nossa", "em", "pra", "para", "pro", "ate", "a", "na", "no", "gente")

/** O pedaço de [text] que corresponde a um grupo achado na frase sem acento. */
private class Spoken(private val text: String) {
    private val spans = wordSpans(text)
    val plain: String = spans.joinToString(" ") { it.plain }

    fun raw(range: IntRange): String {
        if (range.isEmpty()) return ""
        val first = plain.substring(0, range.first).count { it == ' ' }
        val last = first + plain.substring(range).trim().count { it == ' ' }
        return text.substring(spans[first].start, spans[last].end)
    }
}

/** A dúvida que a frase abre, com a busca já dada. `null` = nada a perguntar, a leitura de sempre resolve. */
internal fun whichDoubt(state: TalkState, text: String, ctx: TalkContext, askDetail: Boolean): WhichDoubt? {
    val draft = state.draft
    if (draft.pickup.isBlank() || text.length > LONGEST_TEXT) return null
    val u = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day)
    if (u.intent != null && u.intent != Understanding.Intent.RIDE && u.intent != Understanding.Intent.PARCEL) return null
    if (draft.kind == RideKind.PASSENGER && !GETS_IT_HERSELF.containsMatchIn(splitWords(text).joinToString(" "))) {
        val what = if (u.intent == Understanding.Intent.PARCEL) u.parcelWhat else orderedParcel(text)
        if (what != null) return WhichDoubt(WhichKind.PARCEL, parcelWithContent(what, text), text)
    }
    return pickupDoubt(state, text, ctx, askDetail)
}

private val HOW_MANY_BIKES = Regex("[\\s,]+(?:com |quero )?(?:\\d+|uma|duas|dois|tres|três) motos?\\b", RegexOption.IGNORE_CASE)
private val HOW_TO_PAY = Regex("[\\s,]+(?:(?:eu )?(?:vou )?(?:pagar|pago) )?(?:no|na|em|com) (?:pix|cart[aã]o|dinheiro|d[eé]bito|cr[eé]dito)\\b", RegexOption.IGNORE_CASE)

/**
 * A dúvida só de endereço: onde o motoqueiro busca. Troco, motos, volta e pagamento são lidos à parte por quem abre a pergunta;
 * aqui eles saem da frase, para não esconderem o lugar ("minha mãe tá na fazenda, troco pra 50").
 */
private fun pickupDoubt(state: TalkState, text: String, ctx: TalkContext, askDetail: Boolean): WhichDoubt? {
    placeDoubt(state, text, ctx, askDetail)?.let { return it }
    val bare = HOW_TO_PAY.replace(HOW_MANY_BIKES.replace(stripRoundTripClause(stripChangeClause(WITH_ME.replace(REMARK_BEFORE_GOING.replace(text, ""), ""))), ""), "").trim(' ', ',')
    if (bare != text.trim(' ', ',')) placeDoubt(state, bare, ctx, askDetail = false)?.let { return it }
    // "Quero mandar um documento, tô na casa da Maria". Se o começo já é um lugar ("hospital, minha mãe tá no quarto 5"), a frase é um endereço só.
    var from = bare.indexOfAny(charArrayOf(',', ';', '.'))
    while (from >= 0) {
        val before = bare.substring(0, from)
        val end = bare.indexOfAny(charArrayOf(',', ';', '.'), from + 1)
        val piece = bare.substring(from + 1, if (end < 0) bare.length else end).trim()
        val goes = saysDropoff(before, ctx)
        if (goes || state.draft.dropoff.isNotBlank() || asksWithoutPlace(before, ctx)) {
            placeDoubt(state, piece, ctx, askDetail = false)?.let { return if (goes && it.rest.isBlank()) it.copy(rest = before) else it }
        }
        from = end
    }
    return null
}

private const val GOES_ON = "(?:vou|vamos|vai|leva|leve|levar|deixa|(?:quero|quer|queremos|preciso|precisa|precisamos)\\s+ir)\\b"

/** "Troco pra 50" e "ida e volta" no meio da frase: o recado acaba na vírgula ou no "vou", e o destino que vem depois fica. */
private val REMARK_BEFORE_GOING = Regex(
    "(?:[.,;!?\\s]*\\b(?:(?:e|n[aã]o|vou|precisar|precisa|preciso|de|tem|leva|levar|leve|traz|trazer|sem|com|quero|manda|voc[eê]|vc)\\s+)*troco\\b" +
        "|[.,;!?\\s]*\\b(?:com\\s+)?(?:(?:e\\s+)?(?:vai|ida)\\s+e\\s+volta|e\\s+volta|espera)\\b)" +
        "(?:(?![.;!?]|,(?!\\d)).)*?" +
        "(?=(?:[.;!?]|,(?!\\d)).*\\b$GOES_ON|\\s+(?:e\\s+)?(?:eu\\s+|a\\s+gente\\s+|ela\\s+|ele\\s+|(?:a\\s+|o\\s+)?(?:minha|meu)\\s+\\p{L}+\\s+)?(?:me\\s+)?$GOES_ON)",
    RegexOption.IGNORE_CASE,
)

/** "Eu e minha mãe vamos pro Centro": quem vai junto não é parte do lugar. */
private val WITH_ME = Regex(
    "(?<=[\\s,.;])(?:e\\s+)?eu\\s+e\\s+(?:[ao]s?\\s+)?(?:minhas?|meus?|mais)\\s+\\p{L}+\\s+(?:\\p{L}+\\s+)?(?=(?:vamos|queremos|precisamos)\\b)",
    RegexOption.IGNORE_CASE,
)

private val PLACE_MARK = Regex("\\b(?:na|no|nas|nos|em|rua|av|avenida|travessa|bairro|vila|ao)\\b|\\d")

/** "Uma moto" é só pedido; "uma moto rua D 5" já traz o lugar. */
private fun asksWithoutPlace(before: String, ctx: TalkContext): Boolean {
    val plain = splitWords(before).joinToString(" ")
    return NO_PLACE_YET.containsMatchIn(plain) && !PLACE_MARK.containsMatchIn(plain) && findUniquePlace(before, activePlaces(ctx.places)) == null
}

/** O começo da frase é um pedido, e não um lugar. */
private val NO_PLACE_YET = Regex("^(?:(?:oi|moco|moca|eu|preciso|quero|queria|tem como|pode|e|ah) )*(?:mandar|manda|levar|leva|leve|enviar|pegar|pega|pegue|buscar|busca|busque|uma moto|moto|encomenda|entrega|uma entrega|uma encomenda|com pressa)\\b")

private fun placeDoubt(state: TalkState, text: String, ctx: TalkContext, askDetail: Boolean): WhichDoubt? {
    val draft = state.draft
    // "Tem como buscar minha mãe na praça?" é pedido; "tô no mercado?" e "da Boa Vista pro Centro?" são só pergunta.
    if ('?' in text && !ASKS_TO_FETCH.containsMatchIn(splitWords(text).joinToString(" "))) return null
    if (askDetail) houseOnly(text)?.let { return WhichDoubt(WhichKind.DETAIL, it) }
    val (found, rest) = pickupAndRest(otherPickup(text) ?: return null, draft, ctx)
    // "Na fazenda do João amanhã cedo": a hora já fica anotada à parte, e não faz parte do lugar.
    val said = withoutLooseEnd(RideUnderstanding.withoutWhen(found, ctx.now, ctx.settings.zoneId))
    val first = splitWords(said).firstOrNull { it !in ARTICLES } ?: return null
    if (splitWords(said) == listOf("boa")) return null
    if (first in NOT_A_PLACE && !hasPlaceAfter(said, ctx)) return null
    if (said.length > LONGEST_SAID || isInside(said, draft.pickup)) return null
    // "Tô na casa 2, 2 motos", "tô no mercado às 18h": motos, hora e troco não são parte do lugar.
    val place = RideUnderstanding.read(said, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day)
    val hasExtras = place.bikes != null || RideUnderstanding.bikes(said) != null || place.scheduledAt != null || place.whenUnclear || place.changeForCents != null || place.roundTrip
    if (hasExtras || "troco" in splitWords(said)) return null
    return WhichDoubt(WhichKind.PICKUP, listedName(said, ctx) ?: said, rest)
}

private fun saysDropoff(text: String, ctx: TalkContext): Boolean =
    text.isNotBlank() && RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day).dropoff?.text?.let { !HOW_MANY.containsMatchIn(it) } == true

/** "Para 2 pessoas" não é lugar. */
private val HOW_MANY = Regex("^(?:\\d+|duas|dois|tres) (?:pessoas?|passageiros?|lugares|motos?)\\b", RegexOption.IGNORE_CASE)

/** Um destino já respondido só muda se a frase manda levar, diz "pra" ou diz que a própria pessoa vai. "Ela vai ficar na portaria" não muda nada. */
private val SAYS_MOVE = Regex("\\b(?:levar?|leve|levando|traz|traga|trazer|deixa|deixe|deixar|deixando|entregar?|entregue|pra|para|pro|ate|vou|vamos|indo|(?:quer|quero|precisa|preciso) ir)\\b")

private val NAMES_PLACE = Regex("\\b(?:na|no|nas|nos|em|rua|av|avenida|bairro)\\b")
private const val PREP = "(?:na|no|nas|nos|em|ao|pra|para|pro|ate)"

/** Onde alguém espera, e não aonde vai: "vou ficar na rua B", "ela desce no portão", "quando chegar na portaria". */
private val WAITS_THERE = Regex(
    "^(?:e )?(?:eu )?(?:vou|vo) (?:estar|ficar|esperar|ta|aguardar)\\b" +
        "|^(?:(?!$PREP\\b)[a-z0-9]+ )*$PREP (?:(?:$PREP|a|o|la) )*(?:portaria|portao|porta|entrada|saida|recepcao|frente|calcada|garagem|esquina)\\b(?! (?:da|do) (?:rua|av|avenida|casa)\\b)",
)

/** "Leva um documento pra recepção do hospital": com ordem de levar e o nome do lugar, é destino mesmo. */
private val TAKES_THERE = Regex(
    "\\b(?:levar?|leve|levando|traz|traga|trazer|deixa|deixe|deixar|deixando|entregar?|entregue)\\b.*" +
        "\\b(?:portaria|portao|porta|entrada|saida|recepcao|frente|calcada|garagem|esquina) (?:da|do|das|dos|de) [a-z0-9]+",
)

private val UNFINISHED = setOf("da", "do", "de", "das", "dos", "na", "no", "em", "ao")

/** "Hospital, minha mãe" antes de "vai pro Centro": quem vai não é parte do lugar. Só com vírgula ou "e", para "em frente a minha escola" ficar inteiro. */
private val WHO_GOES = Regex("(?:\\s*[,.;]\\s*|\\s+)(?:e\\s+)?(?:(?:a|o)\\s+)?(?:minha|meu)\\s+\\p{L}+\\s*$", RegexOption.IGNORE_CASE)
private val SOMEONE_GOES = Regex("^\\s*(?:vai|quer|precisa)\\b", RegexOption.IGNORE_CASE)

private fun withoutWhoGoes(place: String, link: String): String {
    val who = WHO_GOES.find(place)?.takeIf { SOMEONE_GOES.containsMatchIn(link) } ?: return place
    return if (who.value.any { it in ",.;" } || splitWords(who.value).first() == "e") place.substring(0, who.range.first) else place
}

/** O fim de [to] que não deixa ler o destino, a partir da vírgula. Vazio quando o destino já se lê inteiro ou quando não há destino. */
private fun remarkAfter(to: String, ctx: TalkContext): String {
    if (saysDropoff(to, ctx)) return ""
    var end = to.lastIndexOfAny(charArrayOf(',', ';', '.'))
    while (end > 0) {
        if (saysDropoff(to.substring(0, end), ctx)) return to.substring(end)
        end = to.lastIndexOfAny(charArrayOf(',', ';', '.'), end - 1)
    }
    return ""
}

/** Separa a busca do destino. O trecho que não é destino volta inteiro para a busca: nada do que a pessoa disse é descartado. */
private fun pickupAndRest(found: OtherPickup, draft: RideDraft, ctx: TalkContext): Pair<String, String> {
    fun counts(rest: String, link: String): Boolean {
        val plain = splitWords(link).joinToString(" ")
        return saysDropoff(rest, ctx) && (!WAITS_THERE.containsMatchIn(plain) || TAKES_THERE.containsMatchIn(plain)) && (draft.dropoff.isBlank() || SAYS_MOVE.containsMatchIn(plain))
    }
    val spoken = found.untilTheComma()
    val before = spoken.before.takeIf { counts(it, it) }.orEmpty()
    if (spoken.to.isBlank()) return spoken.place to before
    // "Pro Centro, tô de blusa azul": o recado depois do destino vai para junto da busca, onde o motoqueiro procura a pessoa.
    val remark = remarkAfter(spoken.to, ctx)
    val link = spoken.link.removeSuffix(remark)
    val rest = joinRest(LOOSE_END.replace(spoken.before, ""), spoken.to.removeSuffix(remark))
    // "Casa da" não é lugar: separou no meio do nome, então a frase fica inteira.
    if (splitWords(spoken.place).lastOrNull() in UNFINISHED) return spoken.whole to before
    if (counts(rest, link)) return withoutWhoGoes(spoken.place, link) + remark to rest
    // "Quero uma moto" e "para 2 pessoas" não falam de lugar, e já são lidos à parte.
    val namesPlace = saysDropoff(rest, ctx) || NAMES_PLACE.containsMatchIn(splitWords(spoken.link).joinToString(" "))
    return (if (namesPlace) spoken.whole else spoken.place) to before
}

private val LOOSE_WORDS = setOf("traz", "leva", "entrega", "agora", "ja", "vou", "quero", "e", "voltar", "volto", "ir", "hoje", "amanha", "cedo", "logo", "pra", "para", "por", "favor", "pf", "moca", "moco", "antes", "viu", "ok", "aqui", "com")

/** "Hospital agora, vou" e "escola e voltar": o fim é da conversa, e não do lugar. */
private fun withoutLooseEnd(said: String): String {
    val spans = wordSpans(said)
    var last = spans.lastIndex
    // "Ponto de entrega": depois de "de" a palavra é do nome.
    while (last >= 0 && spans[last].plain in LOOSE_WORDS && spans.getOrNull(last - 1)?.plain !in UNFINISHED) last--
    return if (last < 0) "" else said.substring(0, spans[last].end)
}

/** "No mercado", com um só "Mercado Central" na lista: a pergunta mostra o nome inteiro, para a pessoa saber qual é. */
private fun listedName(said: String, ctx: TalkContext): String? {
    val words = splitWords(said).filterNot { it in ARTICLES }
    return activePlaces(ctx.places).filter { splitWords(it.name).containsAll(words) && splitWords(it.name).first() == words.firstOrNull() }.singleOrNull()?.name
}

/** "casa da minha mãe", "rua B 10": começa com palavra solta, mas diz onde. */
private fun hasPlaceAfter(said: String, ctx: TalkContext): Boolean {
    val words = splitWords(said)
    val active = activePlaces(ctx.places)
    return words.size >= 2 &&
        (words.first() in STARTS_A_PLACE || findUniquePlace(said, active) != null || cityHint(said, active, ctx.settings.city) != CityHint.None)
}

/** [place] = o lugar de busca; [to] = o que vem depois e parece destino, como foi dito em [link]; [whole] = o lugar com tudo o que vem depois; [before] = o começo da frase. */
private class OtherPickup(val place: String, val to: String = "", val link: String = to, val whole: String = place, val before: String = "")

/** "Hospital e leva pro Centro", "Hospital, ela quer ir no Centro": a mesma separação para qualquer começo de frase. */
private fun placeAndTake(whole: String): OtherPickup? {
    val spoken = Spoken(whole)
    val m = PLACE_AND_TAKE.find(spoken.plain) ?: return null
    val place = spoken.raw(m.groups[1]!!.range)
    val to = m.groups[2]?.let { spoken.raw(it.range) }.orEmpty()
    return if (splitWords(to).all { it in HERE_AGAIN }) OtherPickup(place) else OtherPickup(place, to = "pra $to", link = whole.substring(place.length), whole = whole)
}

/** "Bar Vai Quem Quer, vou pro Centro": com vírgula antes do destino, tudo o que vem antes dela é do lugar. */
private fun OtherPickup.untilTheComma(): OtherPickup {
    val destination = to.removePrefix("pra ")
    if (to.isBlank() || whole != place + link || !link.endsWith(destination)) return this
    val cut = link.removeSuffix(destination).indexOfLast { it in ",.;" }
    if (cut <= 0 || splitWords(link.substring(0, cut)).isEmpty()) return this
    return OtherPickup(place + link.substring(0, cut), to, link.substring(cut), whole, before)
}

/** O outro lugar de busca dito na frase, e o que sobra dela para ler depois. */
private fun otherPickup(text: String): OtherPickup? {
    val spoken = Spoken(text)
    val plain = spoken.plain
    fun MatchResult.raw(group: Int): String = groups[group]?.let { spoken.raw(it.range) }.orEmpty()
    fun MatchResult.from(group: Int): String = groups[group]?.let { spoken.raw(it.range.first..plain.lastIndex) }.orEmpty()

    (I_AM_AT.find(plain) ?: THEY_ARE_AT.find(plain) ?: I_AM_LEAVING.find(plain))?.let { m ->
        val whole = m.raw(1)
        placeAndTake(whole)?.let { return it }
        val cut = THEN_GO.find(whole) ?: return OtherPickup(whole)
        return OtherPickup(whole.substring(0, cut.range.first), to = whole.substring(cut.range.last + 1), whole = whole)
    }
    FETCH_AND_TAKE.find(plain)?.takeIf { !GOES_HERSELF.containsMatchIn(it.groupValues[1]) }?.let { m ->
        val to = m.raw(3)
        if (splitWords(to).all { it in HERE_AGAIN }) return OtherPickup(m.raw(2))
        val whole = m.from(2)
        return OtherPickup(m.raw(2), to = "pra $to", link = whole.substring(m.raw(2).length), whole = whole, before = m.raw(1))
    }
    FETCH_ONLY.find(plain)?.takeIf { !GOES_HERSELF.containsMatchIn(it.groupValues[1]) }?.let { m -> return OtherPickup(m.raw(2), before = m.raw(1)) }
    FROM_TO.find(plain)?.let { m -> return OtherPickup(m.raw(2), to = m.raw(3), link = "leva ${m.raw(3)}", whole = m.from(2), before = m.raw(1)) }
    TO_FROM.find(plain)?.let { m -> return OtherPickup(m.raw(2), before = m.raw(1)) }
    THING_IS_AT.find(plain)?.let { m ->
        val whole = m.raw(1)
        placeAndTake(whole)?.let { return it }
        val cut = THEN_DELIVER.find(whole) ?: return OtherPickup(whole)
        val to = whole.substring(cut.range.last + 1).trim()
        val place = whole.substring(0, cut.range.first)
        return if (splitWords(to).all { it in HERE_AGAIN }) OtherPickup(place) else OtherPickup(place, to = "pra $to", link = whole.substring(cut.range.first), whole = whole)
    }
    THING_FROM_TO.find(plain)?.takeIf { SOMEONES.find(it.groupValues[2]) == null }?.let { m -> return OtherPickup(m.raw(2), to = m.raw(3), link = "leva ${m.raw(3)}", whole = m.from(2)) }
    return null
}

private fun joinRest(before: String, to: String) = if (before.isBlank()) to else "$before $to"

/** A pergunta aberta. Os endereços ficam como estavam até a pessoa escolher; hora, motos, troco e volta da frase já ficam anotados. */
internal fun askWhich(state: TalkState, doubt: WhichDoubt, text: String, ctx: TalkContext): TalkTurn {
    val (draft, u) = withExtrasOf(state.draft, text, ctx)
    val unclear = whenStillOpen(state, draft, u, ctx) != null
    val next = state.copy(step = TalkStep.ASK_WHICH, draft = draft, which = doubt.copy(askWhen = unclear), shownPriceCents = null, misses = 0)
    return TalkTurn(state = next, reply = whichPrompt(next))
}

/** Hora, motos, troco e volta ditos em [text], sem mexer nos endereços. */
internal fun withExtrasOf(draft: RideDraft, text: String, ctx: TalkContext): Pair<RideDraft, Understanding> {
    val u = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day)
    val bikes = (u.bikes ?: RideUnderstanding.bikes(text))?.takeIf { it in 1..MAX_BIKES }
    val at = validateScheduled(u.scheduledAt, ctx).validAt
    return applyExtras(draft, u.changeForCents ?: extractChangeFallback(text), bikes, null, u.roundTrip || looksLikeRoundTrip(text), at) to u
}

private fun shown(said: String) = said.trim(' ', ',', '.', ';', '!').replaceFirstChar { it.uppercase() }

private val GOING_THERE = listOf("para onde vou", "pra onde vou", "pra onde eu vou", "para onde eu vou", "destino", "vou pra la")

internal fun whichOptions(state: TalkState): List<TalkOption<WhichAction>> {
    val doubt = state.which ?: return emptyList()
    val pickup = state.draft.pickup
    return when (doubt.kind) {
        WhichKind.PICKUP -> buildList {
            add(TalkOption(WhichAction.KEEP, "📍", pickup, listOf("o primeiro", "a primeira", "no primeiro", "na primeira")))
            add(TalkOption(WhichAction.CHANGE, "📍", shown(doubt.said), listOf("o segundo", "a segunda", "no segundo", "na segunda")))
            // "Buscar minha mãe no hospital", na pergunta do destino, também pode ser aonde a pessoa vai.
            if (state.draft.dropoff.isBlank() && doubt.rest.isBlank()) add(TalkOption(WhichAction.GO_THERE, "🏁", "${shown(doubt.said)} é para onde eu vou", GOING_THERE))
        }
        WhichKind.DETAIL -> listOf(
            TalkOption(WhichAction.KEEP, "📍", "É onde me busca: $pickup, ${doubt.said}", listOf("onde me busca", "da busca", "busca", "onde eu estou", "onde estou")),
            TalkOption(WhichAction.CHANGE, "🏁", "É para onde eu vou", GOING_THERE),
        )
        WhichKind.PARCEL -> listOf(
            TalkOption(WhichAction.KEEP, "📦", "Vai só a encomenda", listOf("so a encomenda", "so encomenda", "so entregar", "so a entrega")),
            TalkOption(WhichAction.CHANGE, "🏍️", "Eu vou junto", listOf("vou junto", "vou com ela", "junto")),
        )
    }
}

internal fun whichPrompt(state: TalkState, prefix: String? = null): String {
    val question = when (state.which?.kind) {
        WhichKind.DETAIL -> "📍 *Este endereço é de onde?*"
        WhichKind.PARCEL -> "📦 *Vai só a encomenda ou você vai junto?*"
        else -> "📍 *Onde o motoqueiro busca?*"
    }
    val body = "$question\n${formatOptions(whichOptions(state))}"
    return if (prefix.isNullOrBlank()) body else "$prefix\n$body"
}

internal fun handleWhich(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    val doubt = state.which ?: return advanceOrder(state, ctx)
    val action = looseChoice(state, doubt, text) ?: saidDropoff(state, doubt, text, ctx) ?: listedChoice(state, doubt, text) ?: run {
        handleGlobalCommand(state, text, ctx)?.let { return it }
        handleMidFlowSmallTalk(state, text, ctx, yesCounts = true)?.let { return it }
        val intent = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day).intent
        if (intent == Understanding.Intent.ATTENDANT) return callAttendant(state, ctx)
        if (intent == Understanding.Intent.CANCEL) return handleCancelCommand(state, ctx)
        sameAddress(state, doubt, text) ?: return notUnderstood(state, ctx)
    }
    return whenIfUnclear(resolve(state, doubt, action, ctx), doubt)
}

/** A hora que não deu para entender é perguntada agora, com tudo o que já se sabe no rascunho. */
private fun whenIfUnclear(turn: TalkTurn, doubt: WhichDoubt): TalkTurn {
    val state = turn.state
    if (!doubt.askWhen || state.draft.scheduledAt != null || state.step in setOf(TalkStep.ASK_WHEN, TalkStep.HANDOFF, TalkStep.START, TalkStep.MENU)) return turn
    if (state.which != null) return turn.copy(state = state.copy(which = state.which.copy(askWhen = true)))
    return TalkTurn(state = state.copy(step = TalkStep.ASK_WHEN, shownPriceCents = null), reply = askWhenPrompt("🤔 *Não ficou claro o dia e a hora.*"))
}

private fun resolve(state: TalkState, doubt: WhichDoubt, action: WhichAction, ctx: TalkContext): TalkTurn {
    val keep = action == WhichAction.KEEP
    val draft = state.draft
    val open = state.copy(which = null, misses = 0)
    return when (doubt.kind) {
        WhichKind.PICKUP -> when (action) {
            WhichAction.KEEP -> readRest(open, doubt.rest, ctx)
            WhichAction.CHANGE -> changePickup(open, doubt, ctx)
            WhichAction.GO_THERE -> readRest(open, doubt.said, ctx)
        }
        WhichKind.DETAIL -> if (keep) advanceOrder(open.copy(draft = draft.withPickupDetail(doubt.said)), ctx) else readRest(open, doubt.said, ctx)
        WhichKind.PARCEL -> when {
            !keep -> afterParcel(open, doubt.rest, ctx)
            !ctx.settings.acceptsParcels -> parcelsDisabledReply(ctx)
            isForbiddenParcel(doubt.said) -> forbiddenParcelReply(ctx)
            else -> {
                val parcel = open.copy(draft = draft.copy(kind = RideKind.PARCEL, parcelWhat = cleanParcelWhat(doubt.said), bikes = RideUnderstanding.bikes(doubt.rest)?.takeIf { it in 1..MAX_BIKES } ?: 1))
                afterParcel(parcel, doubt.rest, ctx)
            }
        }
    }
}

/** "Pega um remédio na farmácia e leva pra Boa Vista": decidido quem vai, a busca também pode ter mudado, e é perguntada agora. */
private fun afterParcel(state: TalkState, text: String, ctx: TalkContext): TalkTurn {
    pickupDoubt(state, text, ctx, askDetail = false)?.let { return askWhich(state, it, text, ctx) }
    return readRest(state, if (saysDropoff(text, ctx)) text else "", ctx)
}

/** O que faltava ler da frase, agora sem a dúvida. */
private fun readRest(state: TalkState, rest: String, ctx: TalkContext): TalkTurn =
    if (rest.isBlank()) advanceOrder(state, ctx, checkDropoffArea = state.draft.dropoff.isNotBlank()) else handleAskDropoff(state.copy(step = TalkStep.ASK_DROPOFF), rest, ctx, askWhich = false)

private fun changePickup(state: TalkState, doubt: WhichDoubt, ctx: TalkContext): TalkTurn {
    val active = activePlaces(ctx.places)
    val found = RideUnderstanding.address(doubt.said, active)
    val moved = state.copy(draft = state.draft.copy(pickup = found.text, pickupPlaceId = found.place?.id.orEmpty(), pickupFromLast = false))
    if (!needsArea(moved.draft.pickup, moved.draft.pickupPlaceId, ctx)) return readRest(moved, doubt.rest, ctx)
    // O bairro da busca nova é perguntado antes; o destino dito na mesma frase já fica anotado.
    val draft = if (doubt.rest.isBlank()) moved.draft else handleAskDropoff(moved.copy(step = TalkStep.ASK_DROPOFF), doubt.rest, ctx, askWhich = false).state.draft
    if (draft.pickup.isBlank()) return readRest(moved, doubt.rest, ctx)
    return advanceOrder(moved.copy(draft = draft), ctx, checkPickupArea = true, checkDropoffArea = true)
}

private val ANSWER_FILL = setOf("no", "na", "em", "to", "e", "eh", "o", "a", "aqui", "mesmo", "me", "busca", "pega", "sim")

private val CHOSEN_NUMBER = Regex("^(?:(?:e|eh|quero|escolho|o|a|n|numero|opcao) )*([1-3])(?: (?:por favor|pfv|pf))?$")
private val CHOSEN_TOP = Regex("^(?:(?:o|a|e|eh|no|na) )*(?:de|do|da) cima$")
private val CHOSEN_BOTTOM = Regex("^(?:(?:o|a|e|eh|no|na) )*(?:de|do|da) baixo$")
private val STAYS = Regex("\\b(?:nao|n|nn) vou\\b(?! mais)|^vou nao$")
private val GOES_ALONG = Regex("\\b(?:eu vou|vou junto|vou sim|vou tambem|vou tbm|eu tambem|eu tbm|vou com|comigo)\\b")
private val PARCEL_ALONE = Regex("^(?:(?:nao|n|e|eh|vai|sim) )*so (?:a |o |vai )?(?:ela|ele|encomenda|entrega|pacote|documento|remedio|isso)$")
private val GOING = setOf("vou", "ir", "indo", "pra", "para", "pro", "ate", "destino")
private val GOING_START = Regex("^(?:(?:e|eh|nao|n|sim|eu) )*(?:vou|quero ir|preciso ir|e pra|eh pra|e para|pra|para|pro)\\b")

/** "O 2", "a de baixo", "não vou": escolhas ditas do jeito de falar. */
private fun looseChoice(state: TalkState, doubt: WhichDoubt, text: String): WhichAction? {
    val plain = splitWords(text).joinToString(" ")
    if ('?' !in text) CHOSEN_NUMBER.find(plain)?.let { return whichOptions(state).getOrNull(it.groupValues[1].toInt() - 1)?.action }
    return when {
        doubt.kind == WhichKind.PARCEL -> when {
            STAYS.containsMatchIn(plain) -> WhichAction.KEEP
            GOES_ALONG.containsMatchIn(plain) -> WhichAction.CHANGE
            PARCEL_ALONE.matches(plain) -> WhichAction.KEEP
            else -> null
        }
        doubt.kind == WhichKind.PICKUP && saysGoingThere(plain, doubt) -> WhichAction.GO_THERE.takeIf { go -> whichOptions(state).any { it.action == go } }
        CHOSEN_TOP.matches(plain) -> WhichAction.KEEP
        CHOSEN_BOTTOM.matches(plain) && whichOptions(state).size == 2 -> WhichAction.CHANGE
        else -> null
    }
}

private val NOT_THERE = Regex("^(?:nao|n) (?:vou|e|eh|quero)\\b")

/** "Me leva no hospital", "vou ao hospital": a leitura de sempre vê o lugar como destino. */
private fun saidDropoff(state: TalkState, doubt: WhichDoubt, text: String, ctx: TalkContext): WhichAction? {
    val plain = splitWords(text).joinToString(" ")
    if (doubt.kind != WhichKind.PICKUP || ASKS_TO_FETCH.containsMatchIn(plain) || NOT_THERE.containsMatchIn(plain)) return null
    if (whichOptions(state).none { it.action == WhichAction.GO_THERE }) return null
    val to = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day).dropoff ?: return null
    return WhichAction.GO_THERE.takeIf { splitWords(doubt.said).containsAll(splitWords(to.text)) }
}

private val POLITE = setOf("por", "favor", "pf", "pfv", "obrigado", "obrigada", "oi", "ola", "bom", "boa", "dia", "tarde", "noite", "opcao", "numero", "ta", "esta", "estou", "ela", "ele", "ali", "quero", "moco", "moca", "pode", "ser", "la")

/**
 * Número ou texto de uma das opções. Na busca, só quando toda palavra da resposta é das opções:
 * uma palavra a mais ("vou ver ela no hospital", "não é no hospital") pode mudar o sentido, e aí a pergunta se repete.
 */
private fun listedChoice(state: TalkState, doubt: WhichDoubt, text: String): WhichAction? {
    val options = whichOptions(state)
    if ('?' in text) return null
    if (doubt.kind == WhichKind.PICKUP) {
        val known = options.flatMap { o -> splitWords(o.label) + o.keywords.flatMap(::splitWords) }.toSet()
        if (splitWords(text).any { it !in known && it !in ANSWER_FILL && it !in POLITE && it.toIntOrNull() == null }) return null
    }
    return matchOption(text, options)
}

/** "Vou no hospital", "é pra lá que eu vou": é o destino, e não a busca. */
private fun saysGoingThere(plain: String, doubt: WhichDoubt): Boolean {
    if (!GOING_START.containsMatchIn(plain) || ASKS_TO_FETCH.containsMatchIn(plain) || NOT_THERE.containsMatchIn(plain)) return false
    val words = plain.split(' ')
    val place = splitWords(doubt.said)
    return "la" in words || words.filterNot { it in GOING || it in ANSWER_FILL || it == "quero" || it == "preciso" || it == "eu" }.let { it.isNotEmpty() && place.containsAll(it) }
}

/** Repetiu um dos dois por escrito, em vez do número. */
private fun sameAddress(state: TalkState, doubt: WhichDoubt, text: String): WhichAction? {
    if (doubt.kind != WhichKind.PICKUP || splitWords(text).any { it in GOING }) return null
    val words = splitWords(text).filterNot { it in ANSWER_FILL }
    if (words.isEmpty()) return null
    val first = splitWords(state.draft.pickup).containsAll(words)
    val second = splitWords(doubt.said).containsAll(words)
    return if (first == second) null else if (first) WhichAction.KEEP else WhichAction.CHANGE
}

private const val STOP_VERB = "(?:passando|parando|(?<!que )(?<!onde )passa|passar|passe|passo|parar|pare|paro|parada|paradinha)"
private const val STOP_FILL = "(?:antes|rapidinho|rapido|ali|la|aqui|primeiro|so|um|pouco|pouquinho|depois)"

/** "Passa no cartão", "passa em 10 minutos", "passa na minha casa": pagamento, hora e a própria busca não são parada. */
private const val NO_STOP = "(?!(?:(?:a|o|minha|nossa|sua|aqui) )*(?:casa|cartao|pix|debito|credito|maquin\\w*|dinheiro|endereco|portao|porta)\\b|\\d|(?:um|uma|uns|umas|meia|poucos|alguns|dois|cinco|dez|quinze|vinte|trinta) (?:hora|min|segundo|instante|meia)|meia\\b|instantes|breve|frente|ponto\\b)"

/** Parada pedida: "passando na usina", "passa no mercado antes", "na volta para no Centro", "vou no Centro e depois Boa Vista". "Depois do mercado" é só referência. */
private val STOP_ASKED = Regex(
    "\\b$STOP_VERB(?: $STOP_FILL)* (?:em|na|no|nas|nos|pela|pelo) $NO_STOP[a-z0-9]|\\b(?:mas|e|que|volta|antes|gente|moto|ele) para(?: $STOP_FILL)* (?:na|no|em) $NO_STOP[a-z0-9]" +
        "|\\bparada pedida\\b" +
        "|\\b(?:mas|antes|primeiro)(?: [a-z]+)? encosta(?: $STOP_FILL)* (?:na|no|em) [a-z0-9]" +
        "|\\b[a-z0-9]+ e (?:depois|dai|volto|voltar) (?:vou |ir |ate )?(?!(?:de|do|da|a|o)\\b)[a-z0-9]",
)
private val STOP_START = Regex("^(?:(?:ah|e|mas|moco|moca|quero|preciso|vou|tem que|so|antes|pode|da|faz|dar|fazer|uma|na volta|na ida|depois) )*(?:$STOP_VERB|encosta|para(?= (?:na|no|em)\\b))(?: $STOP_FILL)* (?:em|na|no|nas|nos|pela|pelo) $NO_STOP[a-z0-9]")
/** "Vou passar no hospital" é o destino; "passa no hospital e me leva na Boa Vista" é parada. */
private val STOP_THEN_MORE = Regex("\\b(?:e|depois|antes|pra|pro|ate|me leva)\\b")
private val STOP_LEAD = Regex("^\\s*(?:(?:eu|quero|preciso|vou|só|so)\\s+)*(?:passar|passa|parar|para|parada|passando|parando)\\s+(?:(?:rapidinho|so|só|ali|la|lá)\\s+)*(?:na|no|em|nas|nos|pela|pelo)\\s+", RegexOption.IGNORE_CASE)

/** O destino tem parada no caminho: o preço da lista não serve, e a atendente combina. */
internal fun hasStop(dropoff: String): Boolean = STOP_ASKED.containsMatchIn(splitWords(dropoff).joinToString(" "))

/** A frase é só a parada ("passa na padaria antes"), sem destino novo. */
internal fun isStopOnly(text: String): Boolean {
    val words = splitWords(text).joinToString(" ")
    return '?' !in text && STOP_START.containsMatchIn(words)
}

/** "Vou passar no hospital", sem outro lugar na frase: o hospital é o destino. Devolve só ele. */
internal fun stopIsDropoff(text: String): String? {
    val lead = STOP_LEAD.find(text) ?: return null
    if (!isStopOnly(text) || STOP_THEN_MORE.containsMatchIn(splitWords(text.substring(lead.value.length)).joinToString(" "))) return null
    return text.substring(lead.value.length)
}

private val LOOSE_PARA = Regex("\\bpara(?=\\s+(?:na|no|em)\\b)", RegexOption.IGNORE_CASE)

/** Junta a parada ao destino de um jeito que [hasStop] sempre reconhece: o aviso e o valor nunca se contradizem. */
internal fun withStop(dropoff: String, stop: String): String {
    val together = "$dropoff, ${stop.replaceFirst(LOOSE_PARA, "parar")}"
    return if (hasStop(together)) together else "$dropoff, parada pedida: $stop"
}

private val GO_STRAIGHT = Regex("^(?:(?:moco|moca|entao|ah|nao|n|pode) )*(?:sem parada|sem parar|(?:ir |vai |vamos )?direto|(?:nao )?(?:precisa|quero) (?:mais )?(?:parar|passar|parada|de parada)(?: [a-z ]+)?)$")

/** "Não precisa mais passar": tira a parada que foi juntada ao destino. `null` = não foi isso que a pessoa disse, ou não há parada a tirar. */
internal fun withoutStop(dropoff: String, text: String): String? {
    val words = splitWords(text)
    if (!hasStop(dropoff) || !GO_STRAIGHT.matches(words.joinToString(" ")) || (words.none { it in setOf("nao", "n", "sem", "direto") })) return null
    return dropoff.indices.filter { dropoff[it] == ',' }.map { dropoff.substring(0, it) }.lastOrNull { !hasStop(it) }
}

internal const val STOP_NOTED = "🛵 *Com parada no caminho, a atendente combina o valor.*"
