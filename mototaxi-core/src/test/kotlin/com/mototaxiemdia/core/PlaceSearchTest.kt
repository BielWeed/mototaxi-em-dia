package com.mototaxiemdia.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceSearchTest {

    private val centro = Place("p-centro", "Centro", 800L)
    private val santaRita = Place("p-santa-rita", "Santa Rita", 1_000L)
    private val rodoviaria = Place("p-rodoviaria", "Rodoviária", 1_000L)
    private val hospital = Place("p-hospital", "Hospital", 1_000L)
    private val boaVista = Place("p-boa-vista", "Boa Vista", 1_200L)
    private val places = listOf(centro, santaRita, rodoviaria, hospital, boaVista)

    @Test
    fun `encontra lugar exato com ou sem acento preposicao e abreviacao`() {
        assertEquals(PlaceSearch.Match.One(centro), PlaceSearch.find("centro", places))
        assertEquals(PlaceSearch.Match.One(centro), PlaceSearch.find("CENTRO", places))
        assertEquals(PlaceSearch.Match.One(centro), PlaceSearch.find("no centro", places))
        assertEquals(PlaceSearch.Match.One(centro), PlaceSearch.find("centrooo", places))
        assertEquals(PlaceSearch.Match.One(rodoviaria), PlaceSearch.find("rodoviaria", places))
        assertEquals(PlaceSearch.Match.One(rodoviaria), PlaceSearch.find("Rodoviária", places))
        assertEquals(PlaceSearch.Match.One(rodoviaria), PlaceSearch.find("na rodoviaria", places))
        assertEquals(PlaceSearch.Match.One(santaRita), PlaceSearch.find("santa rita", places))
        assertEquals(PlaceSearch.Match.One(santaRita), PlaceSearch.find("bairro santa rita", places))
        assertEquals(PlaceSearch.Match.One(santaRita), PlaceSearch.find("santarita", places))
        assertEquals(PlaceSearch.Match.One(santaRita), PlaceSearch.find("sta rita", places))
        assertEquals(PlaceSearch.Match.One(hospital), PlaceSearch.find("pro hospital", places))
        assertEquals(PlaceSearch.Match.One(boaVista), PlaceSearch.find("boa vista", places))
        assertEquals(PlaceSearch.Match.One(boaVista), PlaceSearch.find("boavista", places))
        assertEquals(PlaceSearch.Match.One(centro), PlaceSearch.find("centro, por favor", places))
    }

    @Test
    fun `aceita um deslize de letra somente em palavra de cinco ou mais letras`() {
        assertEquals(PlaceSearch.Match.One(centro), PlaceSearch.find("sentro", places))
        assertEquals(PlaceSearch.Match.One(centro), PlaceSearch.find("centr", places))
        assertEquals(PlaceSearch.Match.One(centro), PlaceSearch.find("centor", places))
        assertEquals(PlaceSearch.Match.One(rodoviaria), PlaceSearch.find("rodiviaria", places))
        assertEquals(PlaceSearch.Match.One(rodoviaria), PlaceSearch.find("rodovaria", places))
        assertEquals(PlaceSearch.Match.One(hospital), PlaceSearch.find("hospitl", places))
        assertEquals(PlaceSearch.Match.One(hospital), PlaceSearch.find("hopsital", places))
        assertEquals(PlaceSearch.Match.One(santaRita), PlaceSearch.find("santo rita", places))
        assertEquals(PlaceSearch.Match.One(boaVista), PlaceSearch.find("boa visat", places))

        // Palavra com menos de 5 letras não aceita deslize.
        assertEquals(PlaceSearch.Match.None, PlaceSearch.find("boa vsta", places))
        assertEquals(PlaceSearch.Match.None, PlaceSearch.find("santa rta", places))
        val shortPlace = listOf(Place("p-vila", "Vila", 800L))
        assertEquals(PlaceSearch.Match.One(shortPlace[0]), PlaceSearch.find("vila", shortPlace))
        assertEquals(PlaceSearch.Match.None, PlaceSearch.find("bila", shortPlace))
    }

    @Test
    fun `dois lugares possiveis viram duvida e nome completo vence parcial`() {
        val santaClara = Place("p-santa-clara", "Santa Clara", 1_000L)
        assertEquals(
            PlaceSearch.Match.Doubt(listOf(santaRita, santaClara)),
            PlaceSearch.find("santa", listOf(santaRita, santaClara)),
        )

        val centroNorte = Place("p-cn", "Centro Norte", 900L)
        val centroSul = Place("p-cs", "Centro Sul", 900L)
        assertEquals(
            PlaceSearch.Match.Doubt(listOf(centroNorte, centroSul)),
            PlaceSearch.find("centro", listOf(centroNorte, centroSul)),
        )
        // Havendo um lugar chamado exatamente "Centro", ele vence "Centro Sul".
        assertEquals(
            PlaceSearch.Match.One(centro),
            PlaceSearch.find("centro", listOf(centro, centroSul)),
        )

        val vilaClara = Place("p-vc", "Vila Clara", 1_000L)
        val vilaFlora = Place("p-vf", "Vila Flora", 1_000L)
        assertEquals(
            PlaceSearch.Match.Doubt(listOf(vilaClara, vilaFlora)),
            PlaceSearch.find("vila flara", listOf(vilaClara, vilaFlora)),
        )
    }

    @Test
    fun `lugar arquivado nunca aparece em acerto nem em duvida`() {
        val archivedCentro = centro.copy(archived = true)
        assertEquals(PlaceSearch.Match.None, PlaceSearch.find("centro", listOf(archivedCentro, hospital)))

        val archivedSanta = Place("p-santa-clara", "Santa Clara", 1_000L, archived = true)
        assertEquals(PlaceSearch.Match.None, PlaceSearch.find("santa clara", listOf(santaRita, archivedSanta)))

        val hospMun = Place("p-hm", "Hospital Municipal", 1_000L)
        val hospReg = Place("p-hr", "Hospital Regional", 1_000L, archived = true)
        assertEquals(PlaceSearch.Match.One(hospMun), PlaceSearch.find("hospital", listOf(hospMun, hospReg)))
    }

    @Test
    fun `palavra generica endereco inteiro ou bairro fora da lista nao viram lugar`() {
        val nonMatches = listOf(
            "", "   ", "rua rodoviaria 10", "rua goias 120 centro", "do centro pro hospital",
            "santa cruz", "boa esperanca", "fazenda do seu ze", "santa", "boa", "vista", "rita",
        )
        for (text in nonMatches) {
            assertEquals("'$text' não podia casar", PlaceSearch.Match.None, PlaceSearch.find(text, places))
        }
    }

    @Test
    fun `lugar chamado Bairro Novo continua sendo encontrado`() {
        val bairroNovo = Place("p-bn", "Bairro Novo", 900L)
        assertEquals(PlaceSearch.Match.One(bairroNovo), PlaceSearch.find("bairro novo", listOf(centro, bairroNovo)))
        assertEquals(PlaceSearch.Match.One(bairroNovo), PlaceSearch.find("no bairro novo", listOf(centro, bairroNovo)))
    }
}
