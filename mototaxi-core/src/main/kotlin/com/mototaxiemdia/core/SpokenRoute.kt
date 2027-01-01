package com.mototaxiemdia.core

/*
 * "Tô no centro vou pro hospital": a forma mais comum de dizer os dois lugares numa frase só. Divide apenas quando há UMA ligação
 * clara (verbo de ir, levar ou buscar colado na preposição) e cada lado fica inteiro. Duas ligações, ou o que vem antes sem ser
 * lugar: devolve nada, e a leitura de sempre, a pergunta e a conferência do valor cuidam do resto.
 */

private const val TO_PLACE = "(?:la\\s+)?(?:pra|para|pro|ate|na|no|nas|nos|em|ao)\\s+"
private const val WHO = "(?:(?:um|uma|o|a|os|as|ele|ela|eles|elas|meu|minha)\\s+)?(?:(?:meu|minha)\\s+)?(?:ele|ela|eles|elas|[a-z]+)"

/** O verbo tem que dizer para onde: "leva e traz", "casa da vó" e "deixa na portaria" não ligam dois lugares. */
private val GOES_TO = Regex(
    "(?:^|[\\s,.;]+)(?:(?:e|ai|dai|mas|entao|eu|que)\\s+)*" +
        "(?:vou|vo(?=\\s+(?:pra|pro|para|no|na)\\b)|vamos|(?:quero|queria|preciso|precisando)\\s+ir|(?:me\\s+)?(?:leva|leve|levar|deixa|deixe|deixar|entrega|entregar|traz|trazer)(?:\\s+(?:ele|ela|eles|elas|eu))?)\\s+" +
        TO_PLACE + "(?!(?:portaria|porta|portao|recepcao|balcao)\\b)",
)
private val NOT_A_VERB = setOf("minha", "meu", "da", "do", "sua", "seu", "a", "o", "leva", "de")

/** De onde a pessoa sai: "tô no", "me busca na", "busca minha mãe no", "saindo da". */
private val STARTS_AT = Regex(
    "(?:^|[\\s,.;]+)(?:(?:e|mas|eu|que|oi|ola|opa|bom\\s+dia|boa\\s+tarde|boa\\s+noite)[\\s,]+)*" +
        "(?:(?:(?:to|tou|estou)\\s+)?saindo\\s+(?:de|da|do)\\s+|" +
        "(?:(?:to|tou|estou)(?:\\s+(?:esperando|parado|parada))?|(?:me\\s+)?(?:busca|buscar|busque|pega|pegar|pegue)(?:\\s+(?!aqui\\b|aki\\b)$WHO)?)\\s+(?:(?:aqui|aki|la)\\s+)?(?:na|no|nas|nos|em)\\s+)" +
        "(?!(?:portaria|porta|portao|recepcao|balcao|momento|hora|dinheiro|pix|cartao|rua\\s+(?:esperando|aqui|ja))\\b)",
)

internal class SpokenRoute(val pickup: IntRange, val dropoff: IntRange, val lead: IntRange)

internal fun spokenRoute(plain: String): SpokenRoute? {
    // "Não tô no centro, vou pro hospital": o que foi negado não é endereço.
    if (splitWords(plain).any { it in setOf("nao", "nem", "n", "num") }) return null
    val goes = GOES_TO.findAll(plain).filter { m ->
        val verb = splitWords(m.value).first { it !in setOf("e", "ai", "dai", "mas", "entao", "eu", "que") }
        val before = splitWords(plain.substring(0, m.range.first)).lastOrNull()
        !(verb in setOf("vo", "traz", "leva", "deixa", "entrega") && before in NOT_A_VERB)
    }.toList()
    val at = STARTS_AT.findAll(plain).toList()
    val go = goes.singleOrNull() ?: return null
    val from = at.singleOrNull() ?: return null
    val route = if (from.range.first < go.range.first) {
        SpokenRoute(from.range.last + 1 until go.range.first, go.range.last + 1..plain.lastIndex, 0 until from.range.first)
    } else {
        SpokenRoute(from.range.last + 1..plain.lastIndex, go.range.last + 1 until from.range.first, 0 until go.range.first)
    }
    return route.takeIf { !it.pickup.isEmpty() && !it.dropoff.isEmpty() && saysNoPlace(plain.substring(it.lead)) }
}
