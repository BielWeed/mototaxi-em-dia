package com.mototaxiemdia.core

/*
 * O pedido em que a pessoa falou de dia ou hora e o robô não fechou a data: a corrida é gravada SEM data, a observação começa
 * com este aviso, e o valor só entra (QueueRules.setPrice) junto com a resposta da atendente. Sem isso, a corrida de amanhã
 * ganharia um valor e sairia agora.
 */

private const val PENDING_WHEN = "FALTA COMBINAR O DIA E A HORA"
private const val SAID_WHEN = "O passageiro falou em"

internal fun pendingWhenNote(phrase: String): String = "$PENDING_WHEN: \"${phrase.trim()}\""

/** Falta a atendente dizer para quando é. */
val Ride.needsWhen: Boolean get() = status == RideStatus.QUOTE && note.startsWith(PENDING_WHEN)

/** O que a atendente combinou: [at] nulo = é para agora. */
data class AgreedWhen(val at: Long?)

internal fun Ride.agreed(whenAt: AgreedWhen): Ride = copy(scheduledAt = whenAt.at, note = note.replaceFirst(PENDING_WHEN, SAID_WHEN))
