package com.mototaxiemdia.core

/**
 * Serializa e desserializa [TalkState] como mapa simples de texto para o banco local.
 * [fromMap] nunca lança exceção: mapa vazio, versão desconhecida ou dado inválido retorna `null`.
 */
object TalkStateCodec {
    private const val VERSION = "1"
    private const val KEY_VERSION = "v"
    private const val KEY_STEP = "step"
    private const val KEY_KIND = "kind"
    private const val KEY_BIKES = "bikes"
    private const val KEY_PICKUP = "pickup"
    private const val KEY_PICKUP_PLACE_ID = "pickupPlaceId"
    private const val KEY_DROPOFF = "dropoff"
    private const val KEY_DROPOFF_PLACE_ID = "dropoffPlaceId"
    private const val KEY_PICKUP_FROM_LAST = "pickupFromLast"
    private const val KEY_SCHEDULED_AT = "scheduledAt"
    private const val KEY_PARCEL_WHAT = "parcelWhat"
    private const val KEY_PARCEL_RECEIVER = "parcelReceiver"
    private const val KEY_PARCEL_PAYER = "parcelPayer"
    private const val KEY_CHANGE_FOR_CENTS = "changeForCents"
    private const val KEY_ROUND_TRIP = "roundTrip"
    private const val KEY_EDITING = "editing"
    private const val KEY_SHOWN_PRICE_CENTS = "shownPriceCents"
    private const val KEY_ORDER_KEY = "orderKey"
    private const val KEY_CANCEL_GROUP_KEY = "cancelGroupKey"
    private const val KEY_MISSES = "misses"
    private const val KEY_WHICH = "which"
    private const val KEY_WHICH_SAID = "whichSaid"
    private const val KEY_WHICH_REST = "whichRest"
    private const val KEY_WHICH_ASK_WHEN = "whichAskWhen"
    private const val KEY_SAID = "said"
    private const val KEY_RELEASED = "released"

    private val KNOWN_KEYS = setOf(
        KEY_VERSION, KEY_STEP, KEY_KIND, KEY_BIKES, KEY_PICKUP, KEY_PICKUP_PLACE_ID,
        KEY_DROPOFF, KEY_DROPOFF_PLACE_ID, KEY_PICKUP_FROM_LAST, KEY_SCHEDULED_AT,
        KEY_PARCEL_WHAT, KEY_PARCEL_RECEIVER, KEY_PARCEL_PAYER, KEY_CHANGE_FOR_CENTS,
        KEY_ROUND_TRIP, KEY_EDITING, KEY_SHOWN_PRICE_CENTS, KEY_ORDER_KEY,
        KEY_CANCEL_GROUP_KEY, KEY_MISSES, KEY_WHICH, KEY_WHICH_SAID, KEY_WHICH_REST, KEY_WHICH_ASK_WHEN, KEY_SAID, KEY_RELEASED,
    )

    fun toMap(state: TalkState): Map<String, String> = buildMap {
        val draft = state.draft
        put(KEY_VERSION, VERSION)
        put(KEY_STEP, state.step.name)
        put(KEY_KIND, draft.kind.name)
        put(KEY_BIKES, draft.bikes.toString())
        put(KEY_PICKUP, draft.pickup)
        put(KEY_PICKUP_PLACE_ID, draft.pickupPlaceId)
        put(KEY_DROPOFF, draft.dropoff)
        put(KEY_DROPOFF_PLACE_ID, draft.dropoffPlaceId)
        put(KEY_PICKUP_FROM_LAST, draft.pickupFromLast.toString())
        draft.scheduledAt?.let { put(KEY_SCHEDULED_AT, it.toString()) }
        put(KEY_PARCEL_WHAT, draft.parcelWhat)
        put(KEY_PARCEL_RECEIVER, draft.parcelReceiver)
        draft.parcelPayer?.let { put(KEY_PARCEL_PAYER, it.name) }
        draft.changeForCents?.let { put(KEY_CHANGE_FOR_CENTS, it.toString()) }
        put(KEY_ROUND_TRIP, draft.roundTrip.toString())
        // Só quando há o que guardar: conversa sem pedido fica igual à de antes.
        if (draft.said.isNotEmpty()) put(KEY_SAID, draft.said)
        if (draft.released.isNotEmpty()) put(KEY_RELEASED, draft.released)
        put(KEY_EDITING, state.editing.toString())
        state.shownPriceCents?.let { put(KEY_SHOWN_PRICE_CENTS, it.toString()) }
        put(KEY_ORDER_KEY, state.orderKey)
        put(KEY_CANCEL_GROUP_KEY, state.cancelGroupKey)
        put(KEY_MISSES, state.misses.toString())
        state.which?.let {
            put(KEY_WHICH, it.kind.name)
            put(KEY_WHICH_SAID, it.said)
            put(KEY_WHICH_REST, it.rest)
            put(KEY_WHICH_ASK_WHEN, it.askWhen.toString())
        }
    }

    fun fromMap(map: Map<String, String>): TalkState? {
        if (map[KEY_VERSION] != VERSION) return null
        if (map.keys.any { it !in KNOWN_KEYS }) return null

        val step = enumOrNull<TalkStep>(map[KEY_STEP]) ?: return null
        val kind = map[KEY_KIND]?.let { enumOrNull<RideKind>(it) ?: return null } ?: RideKind.PASSENGER
        val bikes = parseInt(map[KEY_BIKES], default = 1, min = 1) ?: return null
        val pickupFromLast = parseBool(map[KEY_PICKUP_FROM_LAST], default = false) ?: return null
        val scheduledAt = parseOptionalLong(map, KEY_SCHEDULED_AT) ?: return null
        val parcelPayer = if (KEY_PARCEL_PAYER in map) {
            val raw = map[KEY_PARCEL_PAYER]
            if (raw.isNullOrEmpty()) null else enumOrNull<ParcelPayer>(raw) ?: return null
        } else {
            null
        }
        val changeForCents = parseOptionalLong(map, KEY_CHANGE_FOR_CENTS) ?: return null
        val roundTrip = parseBool(map[KEY_ROUND_TRIP], default = false) ?: return null
        val editing = parseBool(map[KEY_EDITING], default = false) ?: return null
        val shownPriceCents = parseOptionalLong(map, KEY_SHOWN_PRICE_CENTS) ?: return null
        val misses = parseInt(map[KEY_MISSES], default = 0, min = 0) ?: return null

        val which = map[KEY_WHICH]?.let {
            WhichDoubt(
                kind = enumOrNull<WhichKind>(it) ?: return null,
                said = map[KEY_WHICH_SAID].orEmpty(),
                rest = map[KEY_WHICH_REST].orEmpty(),
                askWhen = parseBool(map[KEY_WHICH_ASK_WHEN], default = false) ?: return null,
            )
        }

        return TalkState(
            step = step,
            draft = RideDraft(
                kind = kind,
                bikes = bikes,
                pickup = map[KEY_PICKUP].orEmpty(),
                pickupPlaceId = map[KEY_PICKUP_PLACE_ID].orEmpty(),
                dropoff = map[KEY_DROPOFF].orEmpty(),
                dropoffPlaceId = map[KEY_DROPOFF_PLACE_ID].orEmpty(),
                pickupFromLast = pickupFromLast,
                scheduledAt = scheduledAt.value,
                parcelWhat = map[KEY_PARCEL_WHAT].orEmpty(),
                parcelReceiver = map[KEY_PARCEL_RECEIVER].orEmpty(),
                parcelPayer = parcelPayer,
                changeForCents = changeForCents.value,
                roundTrip = roundTrip,
                said = map[KEY_SAID].orEmpty(),
                released = map[KEY_RELEASED].orEmpty(),
            ),
            editing = editing,
            shownPriceCents = shownPriceCents.value,
            orderKey = map[KEY_ORDER_KEY].orEmpty(),
            cancelGroupKey = map[KEY_CANCEL_GROUP_KEY].orEmpty(),
            misses = misses,
            which = which,
        )
    }

    /** Diferencia chave ausente (ok, null) de valor malformado (inválido). */
    private class OptionalLong(val value: Long?)

    private fun parseOptionalLong(map: Map<String, String>, key: String): OptionalLong? {
        if (key !in map) return OptionalLong(null)
        val raw = map[key]
        if (raw.isNullOrEmpty()) return OptionalLong(null)
        val parsed = raw.toLongOrNull() ?: return null
        return OptionalLong(parsed)
    }

    private fun parseInt(raw: String?, default: Int, min: Int): Int? {
        if (raw == null) return default
        val parsed = raw.toIntOrNull() ?: return null
        return if (parsed >= min) parsed else null
    }

    private fun parseBool(raw: String?, default: Boolean): Boolean? = when (raw) {
        null -> default
        "true" -> true
        "false" -> false
        else -> null
    }

    private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? {
        if (name == null) return null
        return enumValues<T>().firstOrNull { it.name == name }
    }
}
