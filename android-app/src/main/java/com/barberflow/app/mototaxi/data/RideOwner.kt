package com.barberflow.app.mototaxi.data

import com.barberflow.app.clientes.normalizeSearchText
import com.barberflow.app.clientes.phonesMatchForComparison
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity

/*
 * De quem é a corrida anotada por telefone. Uma regra só, para anotar, cancelar, apagar e restaurar decidirem igual:
 * o número liga a corrida à pessoa, mas o mesmo número pode ser de uma família, então o nome também precisa combinar.
 */

private val TITLES = setOf("dona", "seu", "senhor", "senhora", "sr", "sra", "de", "da", "do", "dos", "das", "e")

private fun nameWords(name: String): List<String> =
    normalizeSearchText(name).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in TITLES }

/**
 * "Ana" e "Ana Paula" são a mesma pessoa no mesmo número. "Ana Silva" e "Maria Silva" são da mesma casa, e "Ana Silva" e
 * "Ana Souza" podem ser duas: o primeiro nome precisa ser igual e o resto não pode discordar.
 */
internal fun sameName(one: String, other: String): Boolean {
    val a = nameWords(one)
    val b = nameWords(other)
    if (a.isEmpty() || a.firstOrNull() != b.firstOrNull()) return false
    return a.containsAll(b) || b.containsAll(a)
}

/** Cadastros ativos e os números de cada um: o da ficha e o que o WhatsApp mostrou. */
internal class PhoneBook private constructor(private val people: List<Entry>) {
    private class Entry(val client: ClientEntity, val phones: List<String>, val talks: Boolean)

    private fun has(entry: Entry, phone: String) = phone.isNotBlank() && entry.phones.any { phonesMatchForComparison(it, phone) }
    private fun entry(client: ClientEntity) = people.firstOrNull { it.client.id == client.id }

    /**
     * Para quem é a corrida anotada com este telefone. `null` = ninguém, ou não dá para saber.
     * [asking]: é a própria pessoa perguntando. Enquanto ela não disse o nome, a ficha tem só o que o WhatsApp mostrou, e o número,
     * se for só dela, basta para achar a corrida. Para gravar a corrida em nome de alguém, não basta.
     */
    fun ownerOf(phone: String, name: String, asking: Boolean = false): ClientEntity? {
        val same = people.filter { has(it, phone) }
        val mine = if (name.isBlank()) same.takeIf { it.size == 1 }.orEmpty() else same.filter { sameName(it.client.name, name) }
        val unnamed = same.singleOrNull()?.takeIf { asking && it.talks && !it.client.nameConfirmed }
        // "Ana" e "Ana Souza" no mesmo número: a corrida da Ana Souza é da ficha com o nome igual.
        val exact = mine.filter { nameWords(it.client.name) == nameWords(name) }.ifEmpty { mine }
        return (exact.firstOrNull { it.talks } ?: exact.firstOrNull() ?: unnamed)?.client
    }

    /**
     * O segundo cadastro da mesma pessoa: mesmo número, mesmo nome e nenhuma conversa própria.
     * "Ana Silva" e "Ana Souza" no número de "Ana": não dá para saber qual é ela, então nenhuma é.
     */
    fun twinsOf(client: ClientEntity): List<ClientEntity> {
        val phones = entry(client)?.phones ?: return emptyList()
        val same = people.filter { other -> other.client.id != client.id && !other.talks && phones.any { has(other, it) } && sameName(other.client.name, client.name) }
            .map { it.client }
        return same.takeIf { found -> found.all { one -> found.all { sameName(one.name, it.name) } } }.orEmpty()
    }

    /** Este número é desta pessoa ([twins]: as outras fichas dela) e de mais ninguém. */
    fun ownsAlone(client: ClientEntity, phone: String, twins: List<ClientEntity>): Boolean {
        val self = entry(client) ?: return false
        if (!has(self, phone)) return false
        val hers = twins.mapTo(hashSetOf(client.id)) { it.id }
        return people.none { it.client.id !in hers && has(it, phone) }
    }

    companion object {
        suspend fun read(db: AppDatabase): PhoneBook {
            val talks: Map<String?, List<MessagingBindingEntity>> = db.clientesDao().allMessagingBindings().groupBy { it.clientId }
            return PhoneBook(
                db.clientesDao().allClients().filter { it.anonymizedAt == null }.map { client ->
                    val own = talks[client.id].orEmpty()
                    val seen = own.mapNotNull { row -> row.detectedPhone?.trim()?.trimStart('+')?.takeIf { it.isNotEmpty() }?.let { "+$it" } }
                    Entry(client, (listOf(client.phone) + seen).filter { it.isNotBlank() }, talks = own.isNotEmpty())
                },
            )
        }
    }
}

/** As corridas abertas da pessoa, também a que a secretária anotou só com o telefone. Não grava nada. */
internal suspend fun openRidesOf(db: AppDatabase, client: ClientEntity): List<RideEntity> {
    val rides = db.rides()
    val live = rides.live().filter { !it.toRide().isOver }
    val own = live.filter { it.passengerId == client.id }
    if (live.all { it.passengerId == client.id }) return own
    val book = PhoneBook.read(db)
    val twins = book.twinsOf(client).mapTo(HashSet()) { it.id }
    val others = live.filter { ride ->
        when (val owner = ride.passengerId) {
            null -> book.ownerOf(ride.passengerPhone, ride.passengerName, asking = true)?.id == client.id
            else -> owner in twins
        }
    }
    return if (others.isEmpty()) own else live.filter { it in own || it in others }
}
