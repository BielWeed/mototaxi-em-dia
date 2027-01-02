package com.mototaxiemdia.core

/*
 * A corrida que o robô cria leva, na observação, o que a pessoa escreveu quando isso diz mais do que os endereços entendidos:
 * o motoqueiro e a atendente leem o recado como ele veio. O passageiro não recebe essa observação.
 */

private const val LABEL = "Mensagem do passageiro: "
private const val LONGEST_NOTE = 300

/** Palavras de pedido e de ligação: uma mensagem que só tem elas além dos endereços não diz nada a mais. */
private val GLUE = setOf(
    "oi", "ola", "bom", "boa", "dia", "tarde", "noite", "e", "eh", "mas", "entao", "ah", "ai", "eu", "ja", "agora", "hoje",
    "na", "no", "nas", "nos", "em", "num", "numa", "de", "da", "do", "das", "dos", "a", "o", "as", "os", "ao", "pra", "para", "pro", "ate",
    "que", "por", "favor", "pf", "pfv", "pode", "quero", "queria", "preciso", "gostaria", "manda", "mandar", "chama", "chamar", "vir", "um",
    "uma", "moto", "mototaxi", "corrida", "me", "to", "tou", "ta", "estou", "esta", "aqui", "la", "busca", "buscar", "pega", "pegar",
    "vou", "vai", "vamos", "ir", "indo", "leva", "levar", "leve", "mim", "verdade", "obrigado", "obrigada", "obg", "moco", "moca", "bairro",
)

private val EMAIL = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")

/** Telefone, documento, cartão: sete algarismos ou mais, juntos ou separados. Número de casa e de lote não chega a isso. */
private val LONG_NUMBER = Regex("\\+?\\(?\\d(?:[ ().-]{0,2}\\d){6,}")
private val CEP = Regex("\\d{5}-\\d{3}")

private fun withoutPersonalData(message: String): String =
    LONG_NUMBER.replace(EMAIL.replace(message, "[e-mail]")) { if (CEP.matches(it.value)) it.value else "[número]" }

private fun saysMore(message: String, known: Set<String>): Boolean = splitWords(message).any { it !in GLUE && it !in known }

/** O texto da observação da corrida; vazio quando a pessoa não disse nada além dos endereços. Começa pelo dia em aberto, se houver. */
fun originalMessageNote(draft: RideDraft): String =
    listOf(openWhen(draft)?.let { pendingWhenNote(withoutPersonalData(it)) }.orEmpty(), whatWasSaid(draft)).filter { it.isNotEmpty() }.joinToString(". ")

private fun whatWasSaid(draft: RideDraft): String {
    if (draft.said.isBlank()) return ""
    val addresses = splitWords(listOf(draft.pickup, draft.dropoff, draft.parcelWhat, draft.parcelReceiver).joinToString(" ")).toSet()
    val inDoubt = messagesInDoubt(draft)
    val more = draft.said.lines().filterIndexed { i, message ->
        val swapped = draft.released.lineSequence().filter { (it.substringBefore('|').toIntOrNull() ?: 0) > i }.flatMap { splitWords(it.substringAfter('|')) }
        // Quem vai junto não se resolve trocando o endereço: a frase continua.
        i in inDoubt || saysMore(message, if (mentionsCompany(message)) addresses else addresses + swapped)
    }
    if (more.isEmpty()) return ""
    val note = LABEL + more.joinToString(" / ", transform = ::withoutPersonalData)
    return if (note.length <= LONGEST_NOTE) note else note.take(LONGEST_NOTE - 1) + "…"
}
