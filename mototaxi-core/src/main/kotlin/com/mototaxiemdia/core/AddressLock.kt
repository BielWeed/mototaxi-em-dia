package com.mototaxiemdia.core

/*
 * A trava do endereço. Com a busca ou o destino já entendidos, nenhuma mensagem os troca sem um pedido claro, e a troca aparece escrita
 * ("Busca agora: X. Antes era: Y.") antes de a pessoa confirmar. Na dúvida o endereço fica, o texto vai na observação e o valor sai da tela.
 * Ela confere o resultado de qualquer passo, e por isso não depende de reconhecer cada recado.
 */

private const val BOTH_KEPT = "📝 *Anotei o recado. O endereço continua o mesmo.*"
private const val PICKUP_KEPT = "📝 *Anotei o recado. A busca continua a mesma.*"
private const val DROPOFF_KEPT = "📝 *Anotei o recado. O destino continua o mesmo.*"

internal const val HELD_PICKUP = "0|#busca:"
internal const val HELD_DROPOFF = "0|#destino:"

/**
 * A dúvida fica guardada no pedido, presa ao endereço que a trava manteve: "0|#busca:<nº da mensagem>:<endereço>", junto do que a pessoa trocou.
 * O "0" não solta mensagem nenhuma. Ela acaba sozinha quando esse endereço é trocado com clareza.
 */
internal fun heldMarks(answered: RideDraft, locked: RideDraft, message: Int): List<String> = listOfNotNull(
    "$HELD_PICKUP$message:${showStreetPara(locked.pickup)}".takeIf { answered.pickup != locked.pickup },
    "$HELD_DROPOFF$message:${showStreetPara(locked.dropoff)}".takeIf { answered.dropoff != locked.dropoff },
)

internal fun heldMark(isPickup: Boolean, message: Int, address: String): String =
    "${if (isPickup) HELD_PICKUP else HELD_DROPOFF}$message:${showStreetPara(address)}"

/** As mensagens que puseram em dúvida um endereço que ainda está no pedido; vazio = nenhuma. */
internal fun messagesInDoubt(draft: RideDraft): Set<Int> = draft.released.lines().mapNotNull { line ->
    val mark = listOf(HELD_PICKUP to draft.pickup, HELD_DROPOFF to draft.dropoff).firstOrNull { line.startsWith(it.first) } ?: return@mapNotNull null
    val rest = line.removePrefix(mark.first)
    rest.substringBefore(':').toIntOrNull()?.takeIf { splitWords(showStreetPara(mark.second)).containsAll(splitWords(rest.substringAfter(':'))) }
}.toSet()

/** "Mudei", "na verdade", "errei": a pessoa diz com todas as letras que está corrigindo. */
private val ASKS_TO_CHANGE = Regex(
    "\\b(?:mudei|mudou|muda|mudar|mude|mudanca|troca|trocar|troque|troquei|na verdade|alias|errei|errado|errada|corrige|corrigir|correcao|corrigindo|" +
        "em vez|quer dizer|ou melhor|melhor)\\b",
)
private const val MOVING = "(?:busca|buscar|busque|pega|pegar|pegue|saindo|sair|saio|partindo|vem|vir|manda|mandar)"
private const val GOING = "(?:vou|vamos|vai|ir|leva|levar|leve|deixa|deixar|deixe|destino|indo|entrega|entregar)"
/** Entre o verbo e o lugar cabe quem vai: "busca minha mãe na", "leva ela no". */
private const val WHO = "(?: (?:me|ela|ele|eu|a gente|aqui|la|agora|so|(?:a |o )?(?:minha|meu) [a-z]+|uma? (?:moto|mototaxi)))*"
private val FETCH_FROM = Regex("\\b$MOVING$WHO (?:no|na|nos|nas|em|do|da|de|pelo|pela) $")
private val GO_TO = Regex("\\b$GOING$WHO (?:pra|pro|para|ate|no|na|nos|nas|em|ao|a)(?: (?:o|a|os|as))? $")

/** Parte da casa, jeito de estar ou gente: depois de "busca na" ou "vai pra" continua não sendo outro endereço. */
private val NOT_AN_ADDRESS = setOf(
    "porta", "portao", "portaria", "frente", "calcada", "esquina", "recepcao", "lado", "fora", "dentro", "garagem", "fundos", "rua", "casa", "pe", "mim", "gente",
    "amigo", "amiga", "irma", "irmao", "mae", "pai", "filha", "filho", "colo", "garupa", "mao", "banheiro", "pessoa", "pessoas", "alguem", "consulta", "minha", "meu", "ela", "ele", "pressa",
)

private fun plain(text: String) = splitWords(text).joinToString(" ")

private fun sameOrFuller(old: String, new: String): Boolean = splitWords(new).containsAll(splitWords(old)) || (hasStop(old) && splitWords(old).containsAll(splitWords(new)))

/** O endereço novo é um lugar que se reconhece e a frase não o mistura com jeito de estar ("porta de blusa azul"). */
private fun isPlainPlace(address: String, placeId: String, ctx: TalkContext): Boolean {
    val words = splitWords(address)
    val listed = ctx.places.firstOrNull { it.id == placeId && placeId.isNotBlank() }?.let { splitWords(it.name) == words } == true
    return listed || (RideUnderstanding.isClearPlace(FoundPlace(address, null)) && words.size >= 2 && !isRemark(address, ctx) && !mixesPlaces(address))
}

/** "Muda a busca pra rua B": o "pra" aqui não é destino. */
private val ABOUT_PICKUP = Regex("\\b(?:a busca|o endereco|endereco|a origem|a saida|o local|lugar da busca)\\b.* (?:pra|pro|para) (?:(?:o|a) )?$")

/** O que vem antes do lugar novo na mensagem; `null` quando ele não está escrito nela. */
private fun textBefore(address: String, said: String): String? {
    val name = splitWords(address)
    val words = splitWords(said)
    val size = (name.size downTo 1).firstOrNull { n -> (0..words.size - n).any { words.subList(it, it + n) == name.take(n) } } ?: return null
    val at = (0..words.size - size).first { words.subList(it, it + size) == name.take(size) }
    return words.take(at).joinToString(" ") + " "
}

/** "Tô de blusa azul no Centro": o que vem depois é como a pessoa está, mesmo com um lugar da lista no fim. */
private val I_AM_WITH = Regex("\\b(?:to|tou|estou)(?: (?:aqui|esperando|indo|ja))* (?:de|com) $")

private fun isClearSwap(new: String, placeId: String, said: String, verb: Regex, ctx: TalkContext): Boolean {
    if (textBefore(new, said)?.let { I_AM_WITH.containsMatchIn(it) } == true) return false
    if (isPlainPlace(new, placeId, ctx)) return true
    if (isRemark(said, ctx) || splitWords(new).all { it in NOT_AN_ADDRESS }) return false
    if (ASKS_TO_CHANGE.containsMatchIn(plain(said))) return true
    val before = textBefore(new, said) ?: return false
    // "Portaria do Centro" é lugar: tem um da lista dentro.
    return verb.containsMatchIn(before) && (splitWords(new).first() !in NOT_AN_ADDRESS || activePlaces(ctx.places).any { isInside(it.name, new) })
}

/** "Vou pra", "me busca na", "tô no": a frase diz com um verbo de onde ou para onde. */
internal fun saysWhereTo(said: String): Boolean = plain(said).let { text -> text.indices.any { it > 0 && text[it - 1] == ' ' && text.substring(0, it).let { start -> SAYS_WHERE.containsMatchIn(start) } } }
private val SAYS_WHERE = Regex("(?:${FETCH_FROM.pattern})|(?:${GO_TO.pattern})|(?:^(?:eu )?(?:to|tou|estou)(?: (?:aqui|agora|ja))* (?:no|na|em) $)|(?:\\b(?:muda|mudar|mude|troca|trocar|troque) .*(?:pra|pro|para) $)")

private fun aboutPickup(new: String, said: String): Boolean = textBefore(new, said)?.let { ABOUT_PICKUP.containsMatchIn(it) } == true

/** Devolve o turno como veio, ou com o endereço antigo de volta quando a mensagem o trocou sem pedir. */
internal fun lockAddresses(before: TalkState, said: String, turn: TalkTurn, ctx: TalkContext): TalkTurn {
    val old = before.draft
    val new = turn.state.draft
    // A opção escolhida numa pergunta e a resposta a "Onde a moto te busca?" são o próprio pedido, e o "não" a "Bairro X, certo?" tira só o bairro.
    val chosen = before.which != null || before.step == TalkStep.CONFIRM_AREA
    val keepPickup = !chosen && before.step != TalkStep.ASK_PICKUP && old.pickup.isNotBlank() && new.pickup.isNotBlank() &&
        !sameOrFuller(old.pickup, new.pickup) && !isClearSwap(new.pickup, new.pickupPlaceId, said, FETCH_FROM, ctx)
    val keepDropoff = !chosen && before.step != TalkStep.ASK_DROPOFF && old.dropoff.isNotBlank() && new.dropoff.isNotBlank() &&
        !sameOrFuller(old.dropoff, new.dropoff) && (aboutPickup(new.dropoff, said) || !isClearSwap(new.dropoff, new.dropoffPlaceId, said, GO_TO, ctx))
    if (!keepPickup && !keepDropoff) return turn

    val pickupKept = if (keepPickup) new.copy(pickup = old.pickup, pickupPlaceId = old.pickupPlaceId, pickupFromLast = old.pickupFromLast) else new
    val draft = if (keepDropoff) pickupKept.copy(dropoff = old.dropoff, dropoffPlaceId = old.dropoffPlaceId) else pickupKept
    val moved = draft.pickup != old.pickup || draft.dropoff != old.dropoff
    val kept = if (!moved) BOTH_KEPT else if (keepPickup) PICKUP_KEPT else DROPOFF_KEPT
    if (!moved && before.step != TalkStep.REVIEW) {
        val same = before.copy(draft = draft, misses = 0)
        val (reply, effects) = screenPromptFor(same, ctx, prefix = kept)
        return TalkTurn(state = same, reply = reply, effects = effects)
    }
    val next = advanceOrder(
        before.copy(draft = draft, shownPriceCents = null, misses = 0), ctx, prefix = kept,
        checkPickupArea = draft.pickup != old.pickup, checkDropoffArea = draft.dropoff != old.dropoff,
    )
    return if (next.state.step == TalkStep.REVIEW) withoutPrice(next, ctx) else next
}
