package com.mototaxiemdia.core

/*
 * "Quanto fica pra Boa Vista?" no meio do pedido. A pergunta é respondida à parte e a tela volta: nenhum endereço, hora ou valor do pedido muda.
 * Quando a frase diz mais do que a pergunta e cita um lugar, não dá para saber de qual viagem a pessoa fala: nada troca e ela vai na observação,
 * o que tira o valor se o lugar não é do pedido (ver Conference.kt).
 */

private val ORDER_STEPS = setOf(
    TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA, TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA, TalkStep.PARCEL_WHAT, TalkStep.PARCEL_RECEIVER,
    TalkStep.PARCEL_PAYER, TalkStep.ASK_WHEN, TalkStep.REVIEW, TalkStep.EDIT_MENU, TalkStep.ROUND_TRIP, TalkStep.ASK_WHICH, TalkStep.CONFIRM_AREA,
)
private val ADDRESS_STEPS = setOf(TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA, TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA)

/** Tudo que cabe em volta dos lugares numa pergunta só de preço. Sobrou outra palavra, a frase diz mais alguma coisa. */
private val QUESTION_WORDS = setOf(
    "quanto", "quantos", "qto", "qtos", "qt", "qts", "qnt", "qnto", "qanto", "qntos", "qual", "custa", "custaria", "custar", "cobra", "cobram", "cobrando", "cobrar", "fica", "ficaria", "ficando", "ficar",
    "sai", "sairia", "saindo", "seria", "seja", "dando", "valendo", "vale", "precisa", "valor", "vlr", "preco", "tarifa", "taxa", "frete", "tabela", "passagem", "cotacao", "reais", "conto", "contos", "dinheiro",
    "fechado", "corrida", "viagem", "viajem", "moto", "mototaxi", "pegar", "pegam", "levar", "buscando", "largando", "sair", "ir", "indo", "chegar", "chegando", "descer", "subir", "ta", "esta",
    "da", "do", "de", "d", "e", "eh", "o", "a", "em", "na", "no", "uma", "um", "pra", "pro", "para", "p", "ate", "la", "q", "que", "mas", "se", "for", "fosse", "caso", "supondo", "eu", "ja", "daqui", "msm", "mesmo",
    "vc", "vcs", "voce", "voces", "por", "favor", "me", "diz", "dizer", "fala", "falar", "informar", "passa", "passar", "pode", "poderia", "teria", "tem", "como", "sabe", "saber", "queria", "gostaria",
    "perguntar", "lembrei", "esqueci", "esquecer", "pergunta", "curiosidade", "nocao", "so", "nao", "ter", "aproveitando", "proposito", "mudando", "assunto", "coisa", "mais", "ou", "menos",
    "oi", "ola", "opa", "ei", "ai", "moco", "moca", "bom", "boa", "dia", "tarde", "noite",
)

private val MOVES = Regex("\\b(?:muda|mudar|mude|mudei|troca|trocar|troque|troquei|na verdade|alias|errei|corrige|corrigir|em vez)\\b")
/** "Quanto fica se eu mudar pra Boa Vista?" é só uma ideia. */
private val SUPPOSES = Regex("\\bse (?:(?:eu|a gente|for) )?(?:mudar|trocar|mudasse|trocasse)\\b|\\bquanto (?:que )?muda\\b")

/** Há um pedido começado: já tem endereço, hora, motos ou encomenda. */
internal fun inOrder(state: TalkState): Boolean =
    state.step in ORDER_STEPS && !isPriceOnly(state.draft) && state.draft.copy(said = "", released = "") != RideDraft()

/** Um lugar da lista dito na frase, com a palavra que vem antes dele ("do", "pra"). */
private class SaidPlace(val place: Place, val at: Int, val size: Int, val lead: String)

private fun listedIn(words: List<String>, ctx: TalkContext): List<SaidPlace> = activePlaces(ctx.places)
    .map { it to splitWords(it.name) }.filter { it.second.isNotEmpty() }.sortedByDescending { it.second.size }
    .fold(emptyList<SaidPlace>()) { found, (place, name) ->
        // "Vila Nova Sul" não é também a "Vila Nova": o nome maior já ocupou as palavras.
        found + (0..words.size - name.size)
            .filter { at -> words.subList(at, at + name.size) == name && found.none { at < it.at + it.size && it.at < at + name.size } }
            .map { SaidPlace(place, it, name.size, words.take(it).lastOrNull { word -> word != "o" && word != "a" }.orEmpty()) }
    }.sortedBy { it.at }

private val STATES = setOf("eh", "indo", "mesmo", "msm", "favor")
private val COMMA_ASKS = Regex("[,.;!]\\s*(?:(?:e|a|o|ai|da|d[áa])\\s+)?(?:quanto|qto|qt|qts|qnt|qnto|qual|valor|vlr|custa|cobra)", RegexOption.IGNORE_CASE)
/**
 * "É pra Boa Vista, quanto fica?", "Boa Vista mesmo, quanto fica?": o lugar vem afirmado antes da pergunta, e pode ser o destino novo.
 * "E pra Boa Vista, quanto fica?" só pergunta de outra viagem.
 */
private fun statesPlaceFirst(text: String, words: List<String>, said: SaidPlace): Boolean {
    val asked = words.indexOfFirst { it in HOW_MUCH || it == "qual" || it in PRICE_NAMES }
    if (asked <= said.at) return false
    val start = text.trim().lowercase()
    if (Regex("^(?:e|se|caso|supondo)\\s").containsMatchIn(start)) return false
    return start.startsWith("é ") || words.take(asked).any { it in STATES } || COMMA_ASKS.containsMatchIn(text)
}

/** A mensagem inteira é uma pergunta de preço de uma viagem entre lugares da lista: não há recado nenhum nela. */
private fun isOnlyPriceQuestion(text: String, ctx: TalkContext): Boolean {
    val words = splitWords(text)
    val said = listedIn(words, ctx)
    return said.size in 1..2 && !(said.size == 1 && statesPlaceFirst(text, words, said.single())) && words.indices.all { i -> words[i] in QUESTION_WORDS || said.any { i in it.at until it.at + it.size } }
}

/** "Vc cobra quanto pra Boa Vista", "se for no Centro quanto muda": pergunta preço sem nenhuma das formas mais comuns. */
private val HOW_MUCH = setOf("quanto", "quantos", "qntos", "qto", "qtos", "qt", "qts", "qnt", "qnto", "qanto", "custa", "cobra", "cobram", "vlr")
/** Estas também são nome de loja ("Mercado Preço Bom"): só valem quando a mensagem inteira é pergunta. */
private val PRICE_NAMES = setOf("valor", "taxa", "preco", "tarifa", "cotacao", "tabela", "passagem")
private val HOW_LONG = setOf("tempo", "minuto", "minutos", "min", "demora", "demorar", "falta", "troco", "motos", "pessoas")
private val TOWARDS = setOf("pra", "pro", "para", "p", "ate", "ir")

private fun asksPrice(text: String, ctx: TalkContext): Understanding? {
    if (detectGlobalCommand(text) != null) return null
    val u = RideUnderstanding.read(text, activePlaces(ctx.places), ctx.now, ctx.settings.zoneId, ctx.day)
    val words = splitWords(text)
    val howMuch = words.any { it in HOW_MUCH } && words.none { it in HOW_LONG } && (listedIn(words, ctx).isNotEmpty() || words.any { it in TOWARDS })
    val other = (u.intent == null || u.intent == Understanding.Intent.RIDE) && (howMuch || (words.any { it in PRICE_NAMES } && isOnlyPriceQuestion(text, ctx)))
    return u.takeIf { it.intent == Understanding.Intent.PRICE || other }
}

/** "Rua D 5, Santa Rita, quanto fica?": o endereço vem antes da pergunta, e depois dela não há outro lugar. */
private fun givesAddressFirst(words: List<String>, ctx: TalkContext): Boolean {
    val asked = words.indexOfFirst { it in HOW_MUCH || it == "qual" || it in PRICE_NAMES }.takeIf { it > 0 } ?: return false
    return hasAddressWord(words.take(asked).joinToString(" ")) && listedIn(words.drop(asked), ctx).isEmpty()
}

/**
 * O que fazer com a mensagem: [answer] já é a resposta; senão o passo segue com [text], sem a pergunta no meio do endereço.
 * [note] é o que vai na observação: nada para a pergunta pura, e a frase inteira sempre que o robô disse que anotou.
 */
internal class SidePrice(val answer: TalkTurn?, val text: String, val note: String? = null)

internal fun sidePrice(state: TalkState, text: String, ctx: TalkContext): SidePrice {
    val goesOn = SidePrice(null, text)
    if (!inOrder(state)) return goesOn
    val u = asksPrice(text, ctx) ?: return goesOn
    if (isOnlyPriceQuestion(text, ctx)) return SidePrice(sameScreen(state, sideAnswer(state.draft, text, ctx), ctx), text, note = "")
    if (state.step == TalkStep.REVIEW && splitWords(text).all { it in QUESTION_WORDS }) {
        val where = if (state.shownPriceCents != null) "💰 *O valor está aqui no resumo.*" else "💬 *O valor a atendente combina com você.*"
        return SidePrice(sameScreen(state, where, ctx), text, note = "")
    }

    val plain = splitWords(text).joinToString(" ")
    val asksToMove = MOVES.containsMatchIn(plain) && !SUPPOSES.containsMatchIn(plain)
    val givesAddress = state.step in ADDRESS_STEPS && givesAddressFirst(splitWords(text), ctx)
    if (asksToMove || givesAddress) return SidePrice(null, withoutQuestionText(text))
    val saysPlace = listedIn(splitWords(text), ctx).isNotEmpty() || u.pickup != null || u.dropoff != null || u.intent != Understanding.Intent.PRICE
    return if (saysPlace) SidePrice(sameScreen(state, "📝 *Anotei a sua pergunta. O pedido continua o mesmo.*", ctx), text, note = collapseSpaces(text)) else goesOn
}

private fun sameScreen(state: TalkState, prefix: String, ctx: TalkContext): TalkTurn {
    // "Pode ser" logo depois do preço pode ser para a viagem perguntada: o resumo volta uma vez, e só o número confirma (ver handleReview).
    val same = state.copy(misses = if (state.step == TalkStep.REVIEW) 1 else 0)
    val (reply, effects) = screenPromptFor(same, ctx, prefix = prefix)
    return TalkTurn(state = same, reply = reply, effects = effects)
}

/** O lado que a pergunta não diz é o do pedido. Só dá valor entre lugares da lista: bairro de fora precisa do sim antes. */
private fun sideAnswer(draft: RideDraft, text: String, ctx: TalkContext): String {
    fun ordered(address: String, placeId: String) =
        pricedPlace(address, placeId, activePlaces(ctx.places), ctx.settings)?.takeIf { it.id.isNotBlank() && !twoPrices(address, ctx.places) }
    val said = listedIn(splitWords(text), ctx)
    val leaves = said.firstOrNull { it.lead in LEAVING }
    val (from, to) = when {
        said.size == 2 -> (leaves ?: said.first()).let { start -> start.place to said.first { it !== start }.place }
        leaves != null -> leaves.place to ordered(draft.dropoff, draft.dropoffPlaceId)
        else -> ordered(draft.pickup, draft.pickupPlaceId) to said.single().place
    }
    if (from != null && to != null) return priceLines(from, to, ctx).joinToString("\n")
    return if (draft.pickup.isBlank() || draft.dropoff.isBlank()) "💰 *O valor aparece no resumo, antes de você confirmar.*" else "💬 *O valor dessa outra corrida a atendente combina com você.*"
}

private val LEAVING = setOf("do", "da", "de", "d")
