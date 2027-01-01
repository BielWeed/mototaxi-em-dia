package com.mototaxiemdia.core

import java.time.Instant

object Prices {
    fun isNight(at: Long, settings: BaseSettings): Boolean {
        val start = settings.nightStartMinute
        val end = settings.nightEndMinute
        if (start == end) return false
        val local = Instant.ofEpochMilli(at).atZone(zoneOrDefault(settings.zoneId)).toLocalTime()
        val minute = local.hour * 60 + local.minute
        return if (start < end) {
            minute in start until end
        } else {
            minute >= start || minute < end
        }
    }

    fun quote(from: Place?, to: Place?, at: Long, settings: BaseSettings): Long? {
        if (from == null || to == null || from.archived || to.archived) return null
        val base = when (settings.priceRule) {
            PriceRule.HIGHEST -> maxOf(from.priceCents, to.priceCents)
            PriceRule.DESTINATION -> to.priceCents
        }
        val extra = if (isNight(at, settings)) settings.nightExtraCents.coerceAtLeast(0L) else 0L
        return base + extra
    }

    /**
     * O endereço fala de dois lugares de preços diferentes, com conversa no meio ("Boa Vista, ela vai no Centro"): não dá para saber qual vale,
     * e cobrar pelo mais barato é prejuízo. "Hospital, Centro", "Hospital no Centro" e "Rua Boa Vista, 10, Centro" são um endereço só.
     */
    private fun hasTwoPlaces(address: String, places: List<Place>): Boolean {
        val words = splitWords(address)
        val found = places.filter { !it.archived }.flatMap { place ->
            val name = splitWords(place.name)
            if (name.isEmpty()) emptyList() else (0..words.size - name.size).filter { words.subList(it, it + name.size) == name }.map { Triple(it, it + name.size, place.priceCents) }
        }
        val spans = found.filter { one -> found.none { it !== one && it.first <= one.first && it.second >= one.second && it.second - it.first > one.second - one.first } }.sortedBy { it.first }
        return spans.zipWithNext().any { (one, next) ->
            one.third != next.third && one.second < next.first && words.subList(one.second, next.first).any { (it.length > 1 || it == "e") && it !in SAME_ADDRESS && it.none(Char::isDigit) }
        }
    }

    private val SAME_ADDRESS = setOf(
        "na", "no", "em", "da", "do", "de", "ao", "bairro", "vila", "rua", "av", "avenida", "travessa", "praca", "casa", "numero", "num",
        "perto", "lado", "frente", "depois", "antes", "atras", "esquina", "proximo", "junto", "colado", "encostado", "vizinho", "entre", "com", "pertinho", "referencia", "ponto", "quadra", "quadras", "fundos", "ap", "apto", "apartamento", "bloco", "sobrado",
        "portao", "portaria", "entrada", "quarto", "sala", "loja", "andar", "sn", "municipal", "principal", "guiche", "uma", "predio", "azul", "amarela", "amarelo", "branca", "branco", "verde",
    )

    /** Preço entre dois endereços escritos; null = a atendente combina (ver [pricedPlace]). */
    fun quoteAddresses(
        pickup: String,
        pickupPlaceId: String,
        dropoff: String,
        dropoffPlaceId: String,
        at: Long,
        places: List<Place>,
        settings: BaseSettings,
    ): Long? = if (hasStop(dropoff) || hasTwoPlaces(pickup, places) || hasTwoPlaces(dropoff, places)) {
        null
    } else {
        quote(
            pricedPlace(pickup, pickupPlaceId, places, settings),
            pricedPlace(dropoff, dropoffPlaceId, places, settings),
            at,
            settings,
        )
    }
}
