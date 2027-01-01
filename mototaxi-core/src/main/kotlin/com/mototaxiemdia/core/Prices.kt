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

    /** Preço entre dois endereços escritos; null = a atendente combina (ver [pricedPlace]). */
    fun quoteAddresses(
        pickup: String,
        pickupPlaceId: String,
        dropoff: String,
        dropoffPlaceId: String,
        at: Long,
        places: List<Place>,
        settings: BaseSettings,
    ): Long? = if (hasStop(dropoff)) {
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
