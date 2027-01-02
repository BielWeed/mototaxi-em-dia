package com.mototaxiemdia.core

/*
 * "Minha mãe vai comigo": vai mais alguém, e a pessoa não disse quantas motos. Isto aqui nunca responde nem muda o caminho da conversa:
 * só marca o pedido. A frase vai sempre na observação, e o valor fica com a atendente até a pessoa dizer quantas motos são.
 */

private const val OPEN_COMPANY = "0|#gente"

private const val KIN_OR_FRIEND = "(?:mae|pai|vo|avo|filha|filho|irma|irmao|esposa|esposo|mulher|marido|nega|nora|genro|noiva|noivo|madrinha|padrinho|afilhada|afilhado|comadre|compadre|vizinha|vizinho|patroa|patrao|" +
    "tia|tio|sobrinha|sobrinho|prima|primo|sogra|sogro|cunhada|cunhado|neta|neto|namorada|namorado|amiga|amigo|colega|parceiro|parceira|menina|menino|muleque|moleque|crianca|criancas|nenem|bebe|familia|pessoal|turma)"
private const val MY = "(?:(?:a|o|as|os) )?(?:minha|meu|minhas|meus|uma?|outra|outro)"
private const val HOW_MANY_PEOPLE = "(?:dois|duas|tres|quatro|2|3|4|trio|dupla)"
private val SOMEONE_COMES = Regex(
    "\\b(?:vai|vao|vem|vou|vamos|vamo|ir|indo|vindo|ta|levar|levando|leva|tem|to|com|de)\\b.*\\b(?:comigo|cmg|junto|juntos|juntas|acompanhante|companhia|acompanhad[ao])\\b" +
        "|\\b(?:comigo|cmg|junto|juntos|juntas)\\b.*\\b(?:vai|vao|vem|vamos|vamo|ir|indo|vindo)\\b|\\b(?:acompanhad[ao]|acompanhando|acompanhante|acompanhar|casal)\\b|\\bnao (?:e|eh|sou|vou) so eu\\b|\\b(?:indo|vou|vamos|ir) com el[ae]s?\\b" +
        "|\\b(?:somos|tamo|tamos|estamos|vamos|vamo) (?:em )?(?:as |os )?$HOW_MANY_PEOPLE\\b|\\bno(?:s|is) $HOW_MANY_PEOPLE\\b" +
        "|\\beu (?:(?:e|mais) )?$MY (?:$KIN_OR_FRIEND\\b)|\\beu (?:e|mais) $MY\\b|\\beu mais $HOW_MANY_PEOPLE\\b|\\bnao (?:vou |to |estou )?sozinh[ao]\\b|\\b$MY $KIN_OR_FRIEND (?:e|mais) eu\\b|\\bvai (?:ir )?eu (?:e|mais|minha|meu)\\b|\\beu e (?:mais|o|a|os|as)\\b" +
        "|\\b(?:mais|juntou|extra) (?:uma?|1|2|3|dois|duas|tres|gente|alguem) ?(?:pessoa|pesoa|pessoas|passageiro|passagero|passageiros|gente|adultos?|criancas?)?\\b|\\bmais (?:gente|alguem)\\b" +
        "|\\b(?:levando|levar) $MY (?:[a-z]+ )?$KIN_OR_FRIEND\\b|\\b(?:vou|ir|indo|subindo|descendo)\\b.* com $MY $KIN_OR_FRIEND\\b" +
        "|\\b$MY $KIN_OR_FRIEND (?:(?:tambem|tbm|tb|tmb) (?:vai|vem)|(?:vai|vem) (?:tambem|tbm|tb|tmb))\\b|\\b(?:pra|para) mim e (?:(?:pra|pro|para) )?(?:o |a )?(?:$MY )?$KIN_OR_FRIEND\\b" +
        "|\\b$HOW_MANY_PEOPLE pess?oas?\\b",
)
/** A pessoa de quem se fala paga, espera ou ficou: não vai na garupa. */
private val NOT_ON_BOARD = Regex(
    "\\b(?:pagar|paga|pagou|dinheiro|encontrar|me (?:esperando|aguardando|esperar|espera)|receber|buscar|combinei|furou|desistiu|ficou|falou|falar|colo|(?<!nao e )(?<!nao eh )(?<!nao sou )(?<!nao vou )so eu|vou so(?! eu)|nao vai|onibus)\\b|(?<!nao )(?<!nao vou )(?<!nao to )(?<!nao estou )\\bsozinh[ao]\\b",
)
/** "Quero uma moto só, minha mãe vai comigo": o número já foi dito na própria frase. */
private val ONE_BIKE_INSIDE = Regex("\\b(?:(?:so|apenas|somente) (?:1|uma) moto|(?:1|uma) moto (?:so|apenas|basta))\\b")
private val ONE_BIKE = Regex("(?:e |eh )?(?:(?:so|apenas|somente) (?:1|uma)(?: moto)?(?: mesmo| msm)?|(?:1|uma) (?:moto )?(?:so|mesmo|msm|basta))")

internal const val ASK_HOW_MANY = "🏍️ Vai mais alguém? Escreva *2 motos* ou *uma moto só*."

internal fun saysOneBike(text: String): Boolean = splitWords(text).joinToString(" ").let { ONE_BIKE.matches(it) || ONE_BIKE_INSIDE.containsMatchIn(it) }

internal fun mentionsCompany(text: String): Boolean {
    val said = splitWords(text).joinToString(" ")
    return SOMEONE_COMES.containsMatchIn(said) && !NOT_ON_BOARD.containsMatchIn(said)
}

private val PLACE_STEPS = setOf(
    TalkStep.ASK_PICKUP, TalkStep.ASK_PICKUP_AREA, TalkStep.ASK_DROPOFF, TalkStep.ASK_DROPOFF_AREA, TalkStep.REVIEW, TalkStep.EDIT_MENU, TalkStep.ROUND_TRIP, TalkStep.CONFIRM_AREA,
)

/** A mensagem que abre o pedido chega com o estado vazio (ver conferredDraft). */
private fun concerns(state: TalkState): Boolean = (state.step in PLACE_STEPS || state.step == TalkStep.START || state.step == TalkStep.ASK_WHEN) && !isPriceOnly(state.draft) && state.draft.kind == RideKind.PASSENGER

/** O aviso de que vai mais alguém nunca some: vai inteiro na observação. */
internal fun notesCompany(before: TalkState, text: String): Boolean = concerns(before) && mentionsCompany(text)

/** Vai mais alguém e falta dizer quantas motos: o valor de uma só estaria errado. */
internal fun hasOpenCompany(draft: RideDraft): Boolean = OPEN_COMPANY in draft.released.lines()

/** Liga a dúvida quando a frase fala de mais alguém sem o número, e desliga quando a pessoa diz quantas motos são. */
internal fun withCompany(before: TalkState, text: String, draft: RideDraft): RideDraft {
    val counted = RideUnderstanding.bikes(text)
    val solved = draft.bikes > 1 || counted == 1 || saysOneBike(text)
    val open = !solved && draft.kind == RideKind.PASSENGER && (hasOpenCompany(draft) || notesCompany(before, text))
    val others = draft.released.lines().filter { it.isNotEmpty() && it != OPEN_COMPANY }
    return draft.copy(released = (others + listOfNotNull(OPEN_COMPANY.takeIf { open })).joinToString("\n"))
}
