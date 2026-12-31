package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TalkStateCodecTest {

    @Test
    fun `ida e volta preserva todos os passos do TalkStep`() {
        for (step in TalkStep.entries) {
            val original = TalkState(
                step = step,
                draft = RideDraft(
                    kind = RideKind.PARCEL,
                    bikes = 2,
                    pickup = "Rua Goiás, 120, Centro",
                    pickupPlaceId = "centro",
                    dropoff = "Rua Bahia, 45, Santa Rita",
                    dropoffPlaceId = "santa-rita",
                    pickupFromLast = true,
                    scheduledAt = 1_798_711_200_000L,
                    parcelWhat = "Documento",
                    parcelReceiver = "Paulo",
                    parcelPayer = ParcelPayer.RECEIVER,
                    changeForCents = 5000L,
                    roundTrip = true,
                ),
                editing = true,
                shownPriceCents = 1200L,
                orderKey = "ord-42",
                cancelGroupKey = "grp-9",
                misses = 2,
            )

            val map = TalkStateCodec.toMap(original)
            val decoded = TalkStateCodec.fromMap(map)

            assertNotNull("Passo $step deveria decodificar", decoded)
            assertEquals("Passo $step deveria voltar igual", original, decoded)
        }
    }

    @Test
    fun `ida e volta preserva estado padrao com opcionais nulos`() {
        val original = TalkState()
        val decoded = TalkStateCodec.fromMap(TalkStateCodec.toMap(original))

        assertEquals(original, decoded)
        assertNull(decoded?.shownPriceCents)
        assertNull(decoded?.draft?.scheduledAt)
        assertNull(decoded?.draft?.parcelPayer)
        assertNull(decoded?.draft?.changeForCents)
    }

    @Test
    fun `mapa vazio ou versao desconhecida retorna nulo`() {
        assertNull(TalkStateCodec.fromMap(emptyMap()))
        assertNull(TalkStateCodec.fromMap(mapOf("step" to "START")))
        assertNull(TalkStateCodec.fromMap(mapOf("v" to "2", "step" to "START")))
        assertNull(TalkStateCodec.fromMap(mapOf("v" to "abc", "step" to "START")))
    }

    @Test
    fun `passo enum ou chave desconhecida retorna nulo`() {
        val base = TalkStateCodec.toMap(TalkState(step = TalkStep.REVIEW))

        assertNull(TalkStateCodec.fromMap(base + ("step" to "DESCONHECIDO")))
        assertNull(TalkStateCodec.fromMap(base + ("kind" to "BARCO")))
        assertNull(TalkStateCodec.fromMap(base + ("parcelPayer" to "TERCEIRO")))
        assertNull(TalkStateCodec.fromMap(base + ("campoExtra" to "123")))
    }

    @Test
    fun `valores numericos ou booleanos corrompidos retornam nulo`() {
        val base = TalkStateCodec.toMap(TalkState(step = TalkStep.ASK_PICKUP))

        assertNull(TalkStateCodec.fromMap(base + ("bikes" to "0")))
        assertNull(TalkStateCodec.fromMap(base + ("bikes" to "duas")))
        assertNull(TalkStateCodec.fromMap(base + ("misses" to "-1")))
        assertNull(TalkStateCodec.fromMap(base + ("misses" to "um")))
        assertNull(TalkStateCodec.fromMap(base + ("editing" to "sim")))
        assertNull(TalkStateCodec.fromMap(base + ("pickupFromLast" to "1")))
        assertNull(TalkStateCodec.fromMap(base + ("roundTrip" to "talvez")))
        assertNull(TalkStateCodec.fromMap(base + ("shownPriceCents" to "dez")))
        assertNull(TalkStateCodec.fromMap(base + ("scheduledAt" to "amanha")))
        assertNull(TalkStateCodec.fromMap(base + ("changeForCents" to "50,00")))
    }

    @Test
    fun `mapa minimo valido com versao e passo usa padroes seguros`() {
        val decoded = TalkStateCodec.fromMap(mapOf("v" to "1", "step" to "MENU"))
        assertEquals(TalkState(step = TalkStep.MENU), decoded)
    }
}
