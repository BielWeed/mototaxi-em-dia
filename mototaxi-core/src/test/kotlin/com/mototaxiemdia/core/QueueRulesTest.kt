package com.mototaxiemdia.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueRulesTest {
    private fun driver(
        id: String,
        name: String,
        state: DriverState = DriverState.AT_BASE,
        place: Int? = null,
        since: Long = 100L,
        archived: Boolean = false,
    ): Driver = Driver(
        id = id,
        name = name,
        phone = "(34) 90000-0001",
        state = state,
        place = place,
        since = since,
        archived = archived,
    )

    private fun ride(
        id: String,
        number: Int,
        status: RideStatus = RideStatus.WAITING,
        phone: String = "(34) 90000-0014",
        conversationId: String? = "conv-$id",
        driverId: String? = null,
        heldDriverId: String? = null,
        askedAt: Long? = null,
        calledAt: Long? = null,
        driverPlaceBefore: Int? = null,
        outOfTurn: Boolean = false,
        passengerNoticePending: Boolean = false,
        toldDriverName: String? = null,
        correctionPending: Boolean = false,
        cancelAskedAt: Long? = null,
        priceCents: Long? = 1000L,
    ): Ride = Ride(
        id = id,
        number = number,
        status = status,
        groupKey = "g-$id",
        passengerName = "Ana",
        passengerPhone = phone,
        conversationId = conversationId,
        pickup = "Rua Goiás, 120, Centro",
        dropoff = "Rodoviária",
        priceCents = priceCents,
        createdAt = 50L,
        driverId = driverId,
        heldDriverId = heldDriverId,
        askedAt = askedAt,
        calledAt = calledAt,
        driverPlaceBefore = driverPlaceBefore,
        outOfTurn = outOfTurn,
        passengerNoticePending = passengerNoticePending,
        toldDriverName = toldDriverName,
        correctionPending = correctionPending,
        cancelAskedAt = cancelAskedAt,
    )

    private fun requireOk(result: QueueResult): QueueResult.Ok {
        assertTrue("Esperava QueueResult.Ok, veio $result", result is QueueResult.Ok)
        return result as QueueResult.Ok
    }

    private fun requireRefused(result: QueueResult): QueueResult.Refused {
        assertTrue("Esperava QueueResult.Refused, veio $result", result is QueueResult.Refused)
        return result as QueueResult.Refused
    }

    private fun assertQueueInvariants(s: BaseSnapshot) {
        val driversById = s.drivers.associateBy { it.id }
        val atBase = s.drivers.filter { it.state == DriverState.AT_BASE }
        assertTrue("Motoqueiro arquivado nunca pode estar na fila", atBase.none { it.archived })
        val places = atBase.map { it.place }
        assertTrue("Motoqueiro na base precisa de lugar", places.none { it == null })
        assertEquals("Lugares da fila precisam ser exatamente 1..n", (1..atBase.size).toList(), places.filterNotNull().sorted())

        val notAtBase = s.drivers.filter { it.state != DriverState.AT_BASE }
        assertTrue("Quem não está na base não tem lugar", notAtBase.all { it.place == null })

        val onRoadRides = s.rides.filter { it.status == RideStatus.ON_ROAD }
        val onRoadDriverIds = onRoadRides.map { it.driverId }
        assertTrue("Corrida ON_ROAD precisa de driverId", onRoadDriverIds.none { it == null })
        assertEquals("Motoqueiro em no máximo uma corrida ON_ROAD", onRoadDriverIds.size, onRoadDriverIds.toSet().size)
        for (r in onRoadRides) {
            assertNotNull("Corrida ON_ROAD precisa de calledAt", r.calledAt)
            assertNull("Corrida ON_ROAD não segura motoqueiro", r.heldDriverId)
            assertNull("Corrida ON_ROAD não tem askedAt", r.askedAt)
            val d = driversById[r.driverId]
            assertNotNull("Motoqueiro da corrida ON_ROAD deve existir", d)
            assertEquals("Motoqueiro de corrida ON_ROAD deve estar ON_ROAD", DriverState.ON_ROAD, d?.state)
        }

        val finalRides = s.rides.filter { it.status == RideStatus.DONE || it.status == RideStatus.CANCELLED }
        for (r in finalRides) {
            assertNull("Corrida final nunca segura motoqueiro", r.heldDriverId)
            assertNull("Corrida final nunca tem askedAt", r.askedAt)
            assertFalse("Corrida final não tem aviso pendente", r.passengerNoticePending)
        }

        val liveRides = s.rides.filter { it.status != RideStatus.DONE && it.status != RideStatus.CANCELLED }
        val heldIds = liveRides.mapNotNull { it.heldDriverId }
        assertEquals("Motoqueiro segurado por no máximo uma corrida", heldIds.size, heldIds.toSet().size)
        for (r in liveRides) {
            val held = r.heldDriverId
            if (held != null) {
                val d = driversById[held]
                assertNotNull(d)
                assertFalse("Motoqueiro arquivado não pode ser segurado", d!!.archived)
                assertTrue("Motoqueiro AWAY não pode ser segurado", d.state != DriverState.AWAY)
                if (r.askedAt != null) {
                    assertEquals("askedAt só vale com motoqueiro na base", DriverState.AT_BASE, d.state)
                }
            } else {
                assertNull("askedAt sem heldDriverId", r.askedAt)
            }
            val turn = QueueRules.turnDriver(s, r.id)
            if (turn != null) {
                assertEquals(DriverState.AT_BASE, turn.state)
                assertFalse(turn.archived)
                assertTrue(liveRides.none { it.id != r.id && it.heldDriverId == turn.id })
            }
        }
    }

    private fun assertUndoContainsOnlyChanges(before: BaseSnapshot, after: BaseSnapshot, undo: UndoStep) {
        val beforeRides = before.rides.associateBy { it.id }
        val afterRides = after.rides.associateBy { it.id }
        val expectedChangedRides = afterRides.keys.filter { beforeRides[it] != afterRides[it] }.toSet()
        assertEquals(expectedChangedRides, undo.ridesBefore.map { it.id }.toSet())
        assertEquals(expectedChangedRides, undo.ridesAfter.map { it.id }.toSet())
        assertEquals(undo.ridesBefore.size, undo.ridesAfter.size)
        for (i in undo.ridesBefore.indices) {
            assertEquals(beforeRides[undo.ridesBefore[i].id], undo.ridesBefore[i])
            assertEquals(afterRides[undo.ridesAfter[i].id], undo.ridesAfter[i])
        }

        val beforeDrivers = before.drivers.associateBy { it.id }
        val afterDrivers = after.drivers.associateBy { it.id }
        val expectedChangedDrivers = afterDrivers.keys.filter { beforeDrivers[it] != afterDrivers[it] }.toSet()
        assertEquals(expectedChangedDrivers, undo.driversBefore.map { it.id }.toSet())
        assertEquals(expectedChangedDrivers, undo.driversAfter.map { it.id }.toSet())
        assertEquals(undo.driversBefore.size, undo.driversAfter.size)
        for (i in undo.driversBefore.indices) {
            assertEquals(beforeDrivers[undo.driversBefore[i].id], undo.driversBefore[i])
            assertEquals(afterDrivers[undo.driversAfter[i].id], undo.driversAfter[i])
        }
    }

    @Test
    fun `chamar tira da fila e recompacta`() {
        val s0 = BaseSnapshot(
            rides = listOf(
                ride("r1", 14, heldDriverId = "d1", askedAt = 900L),
                ride("r2", 15, phone = "", conversationId = null),
            ),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
                driver("d3", "Pedro", DriverState.AT_BASE, place = 3),
                driver("d4", "Marcos", DriverState.AWAY, place = null),
            ),
        )

        val ok = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L))
        assertQueueInvariants(ok.snapshot)

        val r1 = ok.snapshot.rides.first { it.id == "r1" }
        assertEquals(RideStatus.ON_ROAD, r1.status)
        assertEquals("d1", r1.driverId)
        assertEquals(1000L, r1.calledAt)
        assertEquals(1, r1.driverPlaceBefore)
        assertFalse(r1.outOfTurn)
        assertNull(r1.heldDriverId)
        assertNull(r1.askedAt)
        assertTrue(r1.passengerNoticePending)

        val drivers = ok.snapshot.drivers.associateBy { it.id }
        assertEquals(DriverState.ON_ROAD, drivers["d1"]!!.state)
        assertNull(drivers["d1"]!!.place)
        assertEquals(1000L, drivers["d1"]!!.since)
        assertEquals(1, drivers["d2"]!!.place)
        assertEquals(2, drivers["d3"]!!.place)

        // Undo só traz as linhas que mudaram (r1, d1, d2, d3); r2 e d4 ficam de fora.
        val undo = ok.undo!!
        assertUndoContainsOnlyChanges(s0, ok.snapshot, undo)
        assertEquals(setOf("r1"), undo.ridesBefore.map { it.id }.toSet())
        assertEquals(setOf("d1", "d2", "d3"), undo.driversBefore.map { it.id }.toSet())

        // Corrida sem telefone nem conversa não gera aviso pendente ao passageiro.
        val ok2 = requireOk(QueueRules.called(ok.snapshot, "r2", "d2", now = 1100L))
        assertQueueInvariants(ok2.snapshot)
        assertFalse(ok2.snapshot.rides.first { it.id == "r2" }.passengerNoticePending)
    }

    @Test
    fun `segundo toque nao muda nada`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14)),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
            ),
        )

        val asked = requireOk(QueueRules.askDriver(s0, "r1", "d1", now = 500L))
        assertNull(asked.undo)
        assertEquals(QueueResult.AlreadyDone, QueueRules.askDriver(asked.snapshot, "r1", "d1", now = 600L))

        val called = requireOk(QueueRules.called(asked.snapshot, "r1", "d1", now = 1000L))
        assertEquals(QueueResult.AlreadyDone, QueueRules.called(called.snapshot, "r1", "d1", now = 1050L))
    }

    @Test
    fun `mesmo motoqueiro em duas corridas e recusado`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14), ride("r2", 15)),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
            ),
        )

        val ok1 = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L))
        requireRefused(QueueRules.called(ok1.snapshot, "r2", "d1", now = 1050L))
        requireRefused(QueueRules.askDriver(ok1.snapshot, "r2", "d1", now = 1050L))
        assertQueueInvariants(ok1.snapshot)
    }

    @Test
    fun `segurado por uma corrida nao e a vez de outra`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14), ride("r2", 15)),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
            ),
        )

        val asked = requireOk(QueueRules.askDriver(s0, "r1", "d1", now = 1000L))
        assertNull(asked.undo)
        assertEquals("d1", QueueRules.turnDriver(asked.snapshot, "r1")?.id)
        assertEquals("d2", QueueRules.turnDriver(asked.snapshot, "r2")?.id)

        // r2 não pode segurar nem chamar d1 enquanto r1 o segura.
        requireRefused(QueueRules.askDriver(asked.snapshot, "r2", "d1", now = 1010L))
        requireRefused(QueueRules.called(asked.snapshot, "r2", "d1", now = 1010L))

        // Para r2, Carlos é a vez (não conta como fora da vez).
        val calledR2 = requireOk(QueueRules.called(asked.snapshot, "r2", "d2", now = 1020L))
        assertFalse(calledR2.snapshot.rides.first { it.id == "r2" }.outOfTurn)
        assertQueueInvariants(calledR2.snapshot)

        // Soltar ("Ainda não") devolve João como a vez de qualquer corrida.
        val released = requireOk(QueueRules.release(calledR2.snapshot, "r1"))
        assertNull(released.snapshot.rides.first { it.id == "r1" }.heldDriverId)
        assertNull(released.snapshot.rides.first { it.id == "r1" }.askedAt)
        assertEquals(QueueResult.AlreadyDone, QueueRules.release(released.snapshot, "r1"))
    }

    @Test
    fun `mandar outro mantem o primeiro e marca fora da vez`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14)),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
                driver("d3", "Pedro", DriverState.AT_BASE, place = 3),
            ),
        )

        val ok = requireOk(QueueRules.called(s0, "r1", "d2", now = 1000L))
        assertQueueInvariants(ok.snapshot)

        val r1 = ok.snapshot.rides.first { it.id == "r1" }
        assertTrue(r1.outOfTurn)
        assertEquals(2, r1.driverPlaceBefore)

        val drivers = ok.snapshot.drivers.associateBy { it.id }
        assertEquals(1, drivers["d1"]!!.place)
        assertEquals(DriverState.ON_ROAD, drivers["d2"]!!.state)
        assertEquals(2, drivers["d3"]!!.place)
        // João não mudou de lugar, então não entra no UndoStep.
        assertEquals(setOf("d2", "d3"), ok.undo!!.driversBefore.map { it.id }.toSet())
    }

    @Test
    fun `voltou fecha a corrida e vai ao fim`() {
        val s0 = BaseSnapshot(
            rides = listOf(
                ride(
                    "r1",
                    14,
                    status = RideStatus.ON_ROAD,
                    driverId = "d3",
                    calledAt = 500L,
                    driverPlaceBefore = 1,
                    passengerNoticePending = true,
                ),
            ),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
                driver("d3", "Pedro", DriverState.ON_ROAD, place = null, since = 500L),
            ),
        )

        val ok = requireOk(QueueRules.back(s0, "d3", now = 2000L))
        assertQueueInvariants(ok.snapshot)

        val r1 = ok.snapshot.rides.first { it.id == "r1" }
        assertEquals(RideStatus.DONE, r1.status)
        assertEquals(2000L, r1.finishedAt)
        assertFalse(r1.passengerNoticePending)

        val drivers = ok.snapshot.drivers.associateBy { it.id }
        assertEquals(1, drivers["d1"]!!.place)
        assertEquals(2, drivers["d2"]!!.place)
        assertEquals(DriverState.AT_BASE, drivers["d3"]!!.state)
        assertEquals(3, drivers["d3"]!!.place)
        assertEquals(2000L, drivers["d3"]!!.since)

        val undo = ok.undo!!
        assertEquals("Pedro voltou: fim da fila", undo.message)
        assertUndoContainsOnlyChanges(s0, ok.snapshot, undo)
    }

    @Test
    fun `voltou duas vezes`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14, status = RideStatus.ON_ROAD, driverId = "d1", calledAt = 500L, driverPlaceBefore = 1)),
            drivers = listOf(driver("d1", "Pedro", DriverState.ON_ROAD, place = null)),
        )

        val ok = requireOk(QueueRules.back(s0, "d1", now = 2000L))
        assertEquals(QueueResult.AlreadyDone, QueueRules.back(ok.snapshot, "d1", now = 2010L))
    }

    @Test
    fun `cancelar devolve ao lugar que tinha mesmo com fila menor`() {
        // Caso 1: devolve ao 1º lugar e desloca os outros.
        val s1 = BaseSnapshot(
            rides = listOf(
                ride(
                    "r1",
                    14,
                    status = RideStatus.ON_ROAD,
                    driverId = "d1",
                    calledAt = 500L,
                    driverPlaceBefore = 1,
                    passengerNoticePending = true,
                    toldDriverName = "João",
                ),
            ),
            drivers = listOf(
                driver("d1", "João", DriverState.ON_ROAD, place = null),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 1),
                driver("d3", "Pedro", DriverState.AT_BASE, place = 2),
            ),
        )

        val cancelled1 = requireOk(QueueRules.cancel(s1, "r1", now = 1000L))
        assertQueueInvariants(cancelled1.snapshot)
        val r1After = cancelled1.snapshot.rides.first { it.id == "r1" }
        assertEquals(RideStatus.CANCELLED, r1After.status)
        assertEquals(1000L, r1After.finishedAt)
        assertTrue(r1After.correctionPending)
        assertFalse(r1After.passengerNoticePending)
        val dMap1 = cancelled1.snapshot.drivers.associateBy { it.id }
        assertEquals(1, dMap1["d1"]!!.place)
        assertEquals(2, dMap1["d2"]!!.place)
        assertEquals(3, dMap1["d3"]!!.place)
        assertUndoContainsOnlyChanges(s1, cancelled1.snapshot, cancelled1.undo!!)
        assertEquals(QueueResult.AlreadyDone, QueueRules.cancel(cancelled1.snapshot, "r1", now = 1010L))

        // Caso 2: fila encolheu (só 1 livre), quem era 3º volta para min(3, 1 + 1) = 2º lugar.
        // Passageiro pediu cancelamento (cancelAskedAt != null) => não marca correctionPending.
        val s2 = BaseSnapshot(
            rides = listOf(
                ride(
                    "r2",
                    15,
                    status = RideStatus.ON_ROAD,
                    driverId = "d3",
                    calledAt = 500L,
                    driverPlaceBefore = 3,
                    toldDriverName = "Pedro",
                    cancelAskedAt = 950L,
                ),
            ),
            drivers = listOf(
                driver("d2", "Carlos", DriverState.AT_BASE, place = 1),
                driver("d3", "Pedro", DriverState.ON_ROAD, place = null),
            ),
        )

        val cancelled2 = requireOk(QueueRules.cancel(s2, "r2", now = 1000L))
        assertQueueInvariants(cancelled2.snapshot)
        assertFalse(cancelled2.snapshot.rides.first { it.id == "r2" }.correctionPending)
        val dMap2 = cancelled2.snapshot.drivers.associateBy { it.id }
        assertEquals(1, dMap2["d2"]!!.place)
        assertEquals(2, dMap2["d3"]!!.place)
    }

    @Test
    fun `trocar devolve o antigo e chama o novo`() {
        val s0 = BaseSnapshot(
            rides = listOf(
                ride(
                    "r1",
                    14,
                    status = RideStatus.ON_ROAD,
                    driverId = "d1",
                    calledAt = 500L,
                    driverPlaceBefore = 1,
                    toldDriverName = "João",
                ),
            ),
            drivers = listOf(
                driver("d1", "João", DriverState.ON_ROAD, place = null),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 1),
                driver("d3", "Pedro", DriverState.AT_BASE, place = 2),
            ),
        )

        assertEquals(QueueResult.AlreadyDone, QueueRules.swap(s0, "r1", "d1", now = 1000L))

        val ok = requireOk(QueueRules.swap(s0, "r1", "d2", now = 1000L))
        assertQueueInvariants(ok.snapshot)

        val r1 = ok.snapshot.rides.first { it.id == "r1" }
        assertEquals(RideStatus.ON_ROAD, r1.status)
        assertEquals("d2", r1.driverId)
        assertEquals(1000L, r1.calledAt)
        assertEquals(1, r1.driverPlaceBefore)
        assertFalse(r1.outOfTurn)
        assertTrue(r1.correctionPending)
        assertTrue(r1.passengerNoticePending)

        val drivers = ok.snapshot.drivers.associateBy { it.id }
        assertEquals(DriverState.AT_BASE, drivers["d1"]!!.state)
        assertEquals(1, drivers["d1"]!!.place)
        assertEquals(DriverState.ON_ROAD, drivers["d2"]!!.state)
        assertNull(drivers["d2"]!!.place)
        assertEquals(2, drivers["d3"]!!.place)
        assertUndoContainsOnlyChanges(s0, ok.snapshot, ok.undo!!)
    }

    @Test
    fun `desfazer chamada devolve fila e corrida`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14)),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
                driver("d3", "Pedro", DriverState.AT_BASE, place = 3),
            ),
        )

        val called = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L))
        val undone = requireOk(QueueRules.undo(called.snapshot, called.undo!!))
        assertNull(undone.undo)
        assertQueueInvariants(undone.snapshot)
        assertEquals(s0, undone.snapshot)
    }

    @Test
    fun `desfazer com o robo ja tendo dito marca correcao`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14)),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
            ),
        )

        val called = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L))
        // Simula o robô respondendo "cadê a moto?" e o passageiro pedindo cancelamento depois da chamada.
        val afterRobotSpoke = called.snapshot.copy(
            rides = called.snapshot.rides.map {
                it.copy(toldDriverName = "João", cancelAskedAt = 1200L)
            },
        )

        val undone = requireOk(QueueRules.undo(afterRobotSpoke, called.undo!!))
        assertQueueInvariants(undone.snapshot)

        val r1 = undone.snapshot.rides.first { it.id == "r1" }
        assertEquals(RideStatus.WAITING, r1.status)
        assertNull(r1.driverId)
        assertNull(r1.calledAt)
        assertEquals("João", r1.toldDriverName)
        assertEquals(1200L, r1.cancelAskedAt)
        assertTrue(r1.correctionPending)
        assertFalse(r1.passengerNoticePending)

        // Desfazer "Voltou" devolve o mesmo motoqueiro à corrida: não marca correção.
        val afterBack = requireOk(QueueRules.back(afterRobotSpoke, "d1", now = 1500L))
        val undoneBack = requireOk(QueueRules.undo(afterBack.snapshot, afterBack.undo!!))
        val r1Back = undoneBack.snapshot.rides.first { it.id == "r1" }
        assertEquals(RideStatus.ON_ROAD, r1Back.status)
        assertEquals("d1", r1Back.driverId)
        assertEquals("João", r1Back.toldDriverName)
        assertFalse(r1Back.correctionPending)
    }

    @Test
    fun `desfazer recusado quando a fila mudou`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14), ride("r2", 15)),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
                driver("d3", "Pedro", DriverState.AWAY, place = null),
            ),
        )

        // Cenário A: outro motoqueiro saiu da fila depois.
        val called1 = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L))
        val called2 = requireOk(QueueRules.called(called1.snapshot, "r2", "d2", now = 1050L))
        val refusedA = requireRefused(QueueRules.undo(called2.snapshot, called1.undo!!))
        assertEquals("Já mudou outra coisa depois. Arrume pela fila.", refusedA.message)

        // Cenário B: outra corrida passou a chamar quem voltaria para a rua.
        val back = requireOk(QueueRules.back(called1.snapshot, "d1", now = 1100L))
        val asked = requireOk(QueueRules.askDriver(back.snapshot, "r2", "d1", now = 1150L))
        val refusedB = requireRefused(QueueRules.undo(asked.snapshot, back.undo!!))
        assertEquals("Já mudou outra coisa depois. Arrume pela fila.", refusedB.message)
    }

    @Test
    fun `reservado na rua nao sai ate voltar`() {
        val s0 = BaseSnapshot(
            rides = listOf(
                ride("r1", 14, status = RideStatus.ON_ROAD, driverId = "d1", calledAt = 500L, driverPlaceBefore = 1),
                ride("r2", 15, status = RideStatus.WAITING),
                ride("r3", 16, status = RideStatus.WAITING),
            ),
            drivers = listOf(
                driver("d1", "Pedro", DriverState.ON_ROAD, place = null),
                driver("d2", "João", DriverState.AT_BASE, place = 1),
            ),
        )

        val reserved = requireOk(QueueRules.reserve(s0, "r2", "d1"))
        assertQueueInvariants(reserved.snapshot)
        val r2Reserved = reserved.snapshot.rides.first { it.id == "r2" }
        assertEquals(RideStatus.WAITING, r2Reserved.status)
        assertEquals("d1", r2Reserved.heldDriverId)
        assertNull(r2Reserved.askedAt)
        assertEquals(QueueResult.AlreadyDone, QueueRules.reserve(reserved.snapshot, "r2", "d1"))

        // Enquanto Pedro está na rua, não pode ser chamado para r2 nem reservado para r3.
        requireRefused(QueueRules.called(reserved.snapshot, "r2", "d1", now = 1000L))
        requireRefused(QueueRules.reserve(reserved.snapshot, "r3", "d1"))

        // Pedro volta: r1 vira DONE, Pedro vai ao fim da fila, mas r2 continua reservada para ele.
        val back = requireOk(QueueRules.back(reserved.snapshot, "d1", now = 1500L))
        assertQueueInvariants(back.snapshot)
        assertEquals(RideStatus.DONE, back.snapshot.rides.first { it.id == "r1" }.status)
        assertEquals(2, back.snapshot.drivers.first { it.id == "d1" }.place)
        assertEquals("d1", back.snapshot.rides.first { it.id == "r2" }.heldDriverId)
        assertNull(back.snapshot.rides.first { it.id == "r2" }.askedAt)

        // r3 não pode chamar Pedro porque r2 ainda o segura.
        requireRefused(QueueRules.called(back.snapshot, "r3", "d1", now = 1600L))

        // Agora sim r2 pode abrir WhatsApp e chamar Pedro.
        val asked = requireOk(QueueRules.askDriver(back.snapshot, "r2", "d1", now = 1650L))
        val called = requireOk(QueueRules.called(asked.snapshot, "r2", "d1", now = 1700L))
        assertQueueInvariants(called.snapshot)
        assertEquals(RideStatus.ON_ROAD, called.snapshot.rides.first { it.id == "r2" }.status)
        assertEquals("d1", called.snapshot.rides.first { it.id == "r2" }.driverId)
    }

    @Test
    fun `saiu do ponto solta a corrida`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14, heldDriverId = "d1", askedAt = 900L)),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
            ),
        )

        val left = requireOk(QueueRules.left(s0, "d1", now = 1000L))
        assertQueueInvariants(left.snapshot)

        val r1 = left.snapshot.rides.first { it.id == "r1" }
        assertNull(r1.heldDriverId)
        assertNull(r1.askedAt)

        val drivers = left.snapshot.drivers.associateBy { it.id }
        assertEquals(DriverState.AWAY, drivers["d1"]!!.state)
        assertNull(drivers["d1"]!!.place)
        assertEquals(1, drivers["d2"]!!.place)
        assertUndoContainsOnlyChanges(s0, left.snapshot, left.undo!!)
        assertEquals(QueueResult.AlreadyDone, QueueRules.left(left.snapshot, "d1", now = 1050L))

        // Motoqueiro em corrida não pode sair do ponto sem encerrar ou trocar antes.
        val onRoad = requireOk(QueueRules.called(left.snapshot, "r1", "d2", now = 1100L))
        requireRefused(QueueRules.left(onRoad.snapshot, "d2", now = 1150L))
    }

    @Test
    fun `corrida cancelada ou feita nunca segura motoqueiro`() {
        // Mesmo diante de um dado antigo sujo com heldDriverId em corrida final, a regra ignora.
        val dirty = BaseSnapshot(
            rides = listOf(
                ride("r-done", 10, status = RideStatus.DONE, heldDriverId = "d1", askedAt = 100L),
                ride("r-canc", 11, status = RideStatus.CANCELLED, heldDriverId = "d2", askedAt = 100L),
                ride("r-live", 12, status = RideStatus.WAITING),
            ),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
            ),
        )

        assertEquals("d1", QueueRules.turnDriver(dirty, "r-live")?.id)
        val ok = requireOk(QueueRules.called(dirty, "r-live", "d1", now = 1000L))
        assertEquals("d1", ok.snapshot.rides.first { it.id == "r-live" }.driverId)

        // Cancelar corrida WAITING que segurava um motoqueiro limpa heldDriverId e askedAt.
        val waitingHeld = BaseSnapshot(
            rides = listOf(ride("r1", 14, status = RideStatus.WAITING, heldDriverId = "d1", askedAt = 500L)),
            drivers = listOf(driver("d1", "João", DriverState.AT_BASE, place = 1)),
        )
        val cancelled = requireOk(QueueRules.cancel(waitingHeld, "r1", now = 900L))
        assertQueueInvariants(cancelled.snapshot)
        assertNull(cancelled.snapshot.rides.first { it.id == "r1" }.heldDriverId)
        assertNull(cancelled.snapshot.rides.first { it.id == "r1" }.askedAt)
    }

    @Test
    fun `motoqueiro arquivado nunca entra na fila`() {
        val s0 = BaseSnapshot(
            rides = listOf(
                ride("r1", 14, status = RideStatus.WAITING),
                ride("r2", 15, status = RideStatus.ON_ROAD, driverId = "d2", calledAt = 500L, driverPlaceBefore = 1),
            ),
            drivers = listOf(
                driver("d1", "Antigo", DriverState.AWAY, place = null, archived = true),
                driver("d2", "João", DriverState.ON_ROAD, place = null),
                driver("d3", "Carlos", DriverState.AT_BASE, place = 1),
            ),
        )

        requireRefused(QueueRules.arrived(s0, "d1", now = 1000L))
        requireRefused(QueueRules.back(s0, "d1", now = 1000L))
        requireRefused(QueueRules.called(s0, "r1", "d1", now = 1000L))
        requireRefused(QueueRules.askDriver(s0, "r1", "d1", now = 1000L))
        requireRefused(QueueRules.reserve(s0, "r1", "d1"))
        requireRefused(QueueRules.swap(s0, "r2", "d1", now = 1000L))
        requireRefused(QueueRules.passTurn(s0, "d1"))
        requireRefused(QueueRules.moveTo(s0, "d1", 1))

        // Mesmo se um motoqueiro foi arquivado enquanto tinha corrida ON_ROAD, cancelar não o coloca na fila.
        val archivedOnRoad = BaseSnapshot(
            rides = listOf(ride("r3", 16, status = RideStatus.ON_ROAD, driverId = "d1", calledAt = 500L, driverPlaceBefore = 1)),
            drivers = listOf(
                driver("d1", "Antigo", DriverState.ON_ROAD, place = null, archived = true),
                driver("d3", "Carlos", DriverState.AT_BASE, place = 1),
            ),
        )
        val cancelled = requireOk(QueueRules.cancel(archivedOnRoad, "r3", now = 1000L))
        assertQueueInvariants(cancelled.snapshot)
        assertEquals(DriverState.AWAY, cancelled.snapshot.drivers.first { it.id == "d1" }.state)
        assertNull(cancelled.snapshot.drivers.first { it.id == "d1" }.place)
    }

    @Test
    fun `passar a vez mudar lugar definir preco e disparar hora marcada`() {
        val s0 = BaseSnapshot(
            rides = listOf(
                ride("r-quote", 20, status = RideStatus.QUOTE, priceCents = null),
                ride("r-sched", 21, status = RideStatus.SCHEDULED),
            ),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
                driver("d3", "Pedro", DriverState.AT_BASE, place = 3),
                driver("d4", "Tiago", DriverState.AWAY, place = null),
            ),
        )

        // arrived põe no fim.
        val arrived = requireOk(QueueRules.arrived(s0, "d4", now = 1000L))
        assertEquals(4, arrived.snapshot.drivers.first { it.id == "d4" }.place)
        assertEquals(QueueResult.AlreadyDone, QueueRules.arrived(arrived.snapshot, "d4", now = 1010L))

        // passTurn manda o 1º para o fim; quem já está no fim retorna AlreadyDone.
        val passed = requireOk(QueueRules.passTurn(arrived.snapshot, "d1"))
        assertQueueInvariants(passed.snapshot)
        assertEquals(4, passed.snapshot.drivers.first { it.id == "d1" }.place)
        assertEquals(1, passed.snapshot.drivers.first { it.id == "d2" }.place)
        assertUndoContainsOnlyChanges(arrived.snapshot, passed.snapshot, passed.undo!!)
        assertEquals(QueueResult.AlreadyDone, QueueRules.passTurn(passed.snapshot, "d1"))

        // moveTo move d1 de 4º para 2º; posição < 1 é recusada; mesma posição é AlreadyDone.
        requireRefused(QueueRules.moveTo(passed.snapshot, "d1", 0))
        val moved = requireOk(QueueRules.moveTo(passed.snapshot, "d1", 2))
        assertQueueInvariants(moved.snapshot)
        val map = moved.snapshot.drivers.associateBy { it.id }
        assertEquals(1, map["d2"]!!.place)
        assertEquals(2, map["d1"]!!.place)
        assertEquals(3, map["d3"]!!.place)
        assertEquals(4, map["d4"]!!.place)
        assertEquals(QueueResult.AlreadyDone, QueueRules.moveTo(moved.snapshot, "d1", 2))

        // setPrice transforma QUOTE em WAITING; valor <= 0 é recusado; repetir igual dá AlreadyDone.
        requireRefused(QueueRules.setPrice(moved.snapshot, "r-quote", 0L, 0L, BaseSettings()))
        val priced = requireOk(QueueRules.setPrice(moved.snapshot, "r-quote", 1500L, 0L, BaseSettings()))
        val rQuote = priced.snapshot.rides.first { it.id == "r-quote" }
        assertEquals(RideStatus.WAITING, rQuote.status)
        assertEquals(1500L, rQuote.priceCents)
        assertEquals(QueueResult.AlreadyDone, QueueRules.setPrice(priced.snapshot, "r-quote", 1500L, 0L, BaseSettings()))

        // due transforma SCHEDULED em WAITING; segundo disparo dá AlreadyDone.
        val due = requireOk(QueueRules.due(priced.snapshot, "r-sched"))
        assertNull(due.undo)
        assertEquals(RideStatus.WAITING, due.snapshot.rides.first { it.id == "r-sched" }.status)
        assertEquals(QueueResult.AlreadyDone, QueueRules.due(due.snapshot, "r-sched"))
    }

    @Test
    fun `desfazer com alguem chegando depois refaz os lugares`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14)),
            drivers = listOf(driver("d1", "João", place = 1), driver("d2", "Carlos", place = 2), driver("d3", "Pedro", DriverState.AWAY)),
        )
        val called = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L))
        val arrived = requireOk(QueueRules.arrived(called.snapshot, "d3", now = 1100L))
        val undone = requireOk(QueueRules.undo(arrived.snapshot, called.undo!!)).snapshot
        assertQueueInvariants(undone)
        assertEquals(listOf("d1", "d2", "d3"), undone.drivers.sortedBy { it.place }.map { it.id })
    }

    @Test
    fun `toque errado em voltou reabre a corrida com o mesmo motoqueiro`() {
        val s0 = BaseSnapshot(rides = listOf(ride("r1", 14)), drivers = listOf(driver("d1", "João", place = 1), driver("d2", "Carlos", place = 2)))
        val called = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L))
        val back = requireOk(QueueRules.back(called.snapshot, "d1", now = 1100L))
        val reopened = requireOk(QueueRules.reopen(back.snapshot, "r1", now = 1200L)).snapshot
        assertQueueInvariants(reopened)
        val ride = reopened.rides.single()
        assertEquals(RideStatus.ON_ROAD, ride.status)
        assertEquals("d1", ride.driverId)
        assertNull(ride.finishedAt)
        assertEquals(QueueResult.AlreadyDone, QueueRules.reopen(reopened, "r1", now = 1300L))
    }

    @Test
    fun `reabrir e recusado se o motoqueiro ja saiu em outra`() {
        val s0 = BaseSnapshot(rides = listOf(ride("r1", 14), ride("r2", 15)), drivers = listOf(driver("d1", "João", place = 1)))
        val first = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L)).snapshot
        val second = requireOk(QueueRules.called(requireOk(QueueRules.back(first, "d1", now = 1100L)).snapshot, "r2", "d1", now = 1200L)).snapshot
        assertEquals("João já está em outra corrida.", requireRefused(QueueRules.reopen(second, "r1", now = 1300L)).message)
    }

    @Test
    fun `quem desistiu nao recebe motoqueiro ate a secretaria resolver`() {
        val s0 = BaseSnapshot(rides = listOf(ride("r1", 14, cancelAskedAt = 900L)), drivers = listOf(driver("d1", "João", place = 1)))
        assertEquals(
            "O passageiro desistiu. Cancele ou mantenha a corrida.",
            requireRefused(QueueRules.called(s0, "r1", "d1", now = 1000L)).message,
        )
        val kept = requireOk(QueueRules.keep(s0, "r1")).snapshot
        requireOk(QueueRules.called(kept, "r1", "d1", now = 1000L))
    }

    @Test
    fun `valor combinado de corrida marcada espera a hora`() {
        val hour = 60 * 60_000L
        val s0 = BaseSnapshot(rides = listOf(ride("r1", 14, status = RideStatus.QUOTE, priceCents = null).copy(scheduledAt = 10 * hour)), drivers = emptyList())
        val far = requireOk(QueueRules.setPrice(s0, "r1", 2500L, now = hour, settings = BaseSettings(scheduledAlertMinutes = 15))).snapshot
        assertEquals(RideStatus.SCHEDULED, far.rides.single().status)
        val near = requireOk(QueueRules.setPrice(s0, "r1", 2500L, now = 10 * hour - 10 * 60_000L, settings = BaseSettings(scheduledAlertMinutes = 15))).snapshot
        assertEquals(RideStatus.WAITING, near.rides.single().status)
    }

    @Test
    fun `passageiro avisado pela secretaria acende a correcao se o motoqueiro muda`() {
        val s0 = BaseSnapshot(rides = listOf(ride("r1", 14)), drivers = listOf(driver("d1", "João", place = 1), driver("d2", "Carlos", place = 2)))
        val called = requireOk(QueueRules.called(s0, "r1", "d1", now = 1000L)).snapshot
        val told = requireOk(QueueRules.passengerTold(called, "r1")).snapshot
        assertEquals("João", told.rides.single().toldDriverName)
        assertFalse(told.rides.single().passengerNoticePending)
        val swapped = requireOk(QueueRules.swap(told, "r1", "d2", now = 1100L))
        assertTrue(swapped.snapshot.rides.single().correctionPending)
        // Desfazer a troca devolve quem a pessoa já esperava: não há o que corrigir.
        val undone = requireOk(QueueRules.undo(swapped.snapshot, swapped.undo!!)).snapshot
        assertFalse(undone.rides.single().correctionPending)
        val corrected = requireOk(QueueRules.passengerTold(swapped.snapshot, "r1")).snapshot
        assertEquals("Carlos", corrected.rides.single().toldDriverName)
        assertFalse(corrected.rides.single().correctionPending)
    }

    @Test
    fun `cancelar avisa quem esperava menos quem desistiu`() {
        val onRoad = ride("r1", 14, status = RideStatus.ON_ROAD, driverId = "d1", calledAt = 900L, driverPlaceBefore = 1, toldDriverName = "João")
        val s0 = BaseSnapshot(rides = listOf(onRoad), drivers = listOf(driver("d1", "João", DriverState.ON_ROAD)))
        assertTrue(requireOk(QueueRules.cancel(s0, "r1", now = 1000L)).snapshot.rides.single().correctionPending)
        assertFalse(requireOk(QueueRules.cancel(s0, "r1", now = 1000L, byPassenger = true)).snapshot.rides.single().correctionPending)
    }

    @Test
    fun `tirar da lista recusa quem esta na rua e recompacta a fila`() {
        val s0 = BaseSnapshot(
            rides = listOf(ride("r1", 14, heldDriverId = "d1")),
            drivers = listOf(driver("d1", "João", place = 1), driver("d2", "Carlos", place = 2), driver("d3", "Pedro", DriverState.ON_ROAD)),
        )
        requireRefused(QueueRules.archive(s0, "d3", now = 1000L))
        val after = requireOk(QueueRules.archive(s0, "d1", now = 1000L)).snapshot
        assertQueueInvariants(after)
        assertNull(after.rides.single().heldDriverId)
        assertEquals(1, after.drivers.single { it.id == "d2" }.place)
    }

    @Test
    fun `dois mil passos aleatorios com semente fixa mantem invariantes`() {
        val rng = Random(20261230L)
        var snapshot = BaseSnapshot(
            rides = listOf(
                ride("r1", 1, status = RideStatus.WAITING),
                ride("r2", 2, status = RideStatus.WAITING),
                ride("r3", 3, status = RideStatus.QUOTE, priceCents = null),
                ride("r4", 4, status = RideStatus.SCHEDULED),
            ),
            drivers = listOf(
                driver("d1", "João", DriverState.AT_BASE, place = 1),
                driver("d2", "Carlos", DriverState.AT_BASE, place = 2),
                driver("d3", "Pedro", DriverState.AT_BASE, place = 3),
                driver("d4", "Bia", DriverState.AT_BASE, place = 4),
                driver("d5", "Marcos", DriverState.AWAY, place = null),
                driver("d6", "Rafael", DriverState.AWAY, place = null),
                driver("d7", "Tiago", DriverState.AWAY, place = null),
                driver("d8", "Antigo", DriverState.AWAY, place = null, archived = true),
            ),
        )
        assertQueueInvariants(snapshot)

        var nextRideNum = 5
        var now = 10_000L
        var lastUndo: UndoStep? = null
        var okCount = 0
        var undoOkCount = 0

        for (step in 1..2000) {
            now += 1000L

            // Repõe corridas novas ao longo do ensaio para a fila girar o tempo todo.
            val liveRides = snapshot.rides.filter { it.status != RideStatus.DONE && it.status != RideStatus.CANCELLED }
            if (liveRides.size < 4 && rng.nextInt(2) == 0) {
                val status = when (rng.nextInt(5)) {
                    0 -> RideStatus.QUOTE
                    1 -> RideStatus.SCHEDULED
                    else -> RideStatus.WAITING
                }
                val newRide = ride(
                    id = "r$nextRideNum",
                    number = nextRideNum,
                    status = status,
                    priceCents = if (status == RideStatus.QUOTE) null else 1000L,
                )
                nextRideNum++
                snapshot = snapshot.copy(rides = snapshot.rides + newRide)
            }

            // Simula o robô falando o nome do motoqueiro ou o passageiro pedindo cancelamento no meio.
            if (rng.nextInt(12) == 0) {
                val onRoad = snapshot.rides.filter { it.status == RideStatus.ON_ROAD }
                if (onRoad.isNotEmpty()) {
                    val chosen = onRoad[rng.nextInt(onRoad.size)]
                    val driverName = snapshot.drivers.firstOrNull { it.id == chosen.driverId }?.name
                    val mutated = when (rng.nextInt(3)) {
                        0 -> chosen.copy(toldDriverName = driverName)
                        1 -> chosen.copy(cancelAskedAt = now)
                        else -> chosen.copy(passengerNoticePending = false)
                    }
                    snapshot = snapshot.copy(rides = snapshot.rides.map { if (it.id == chosen.id) mutated else it })
                }
            }

            val allRides = snapshot.rides
            val currentLive = allRides.filter { it.status != RideStatus.DONE && it.status != RideStatus.CANCELLED }
            val ridePool = if (currentLive.isNotEmpty() && rng.nextInt(5) != 0) currentLive else allRides
            val rideId = ridePool[rng.nextInt(ridePool.size)].id
            val driverId = snapshot.drivers[rng.nextInt(snapshot.drivers.size)].id

            val op = rng.nextInt(20)
            val result = when (op) {
                0 -> QueueRules.askDriver(snapshot, rideId, driverId, now)
                1 -> QueueRules.release(snapshot, rideId)
                2 -> QueueRules.reserve(snapshot, rideId, driverId)
                3 -> QueueRules.called(snapshot, rideId, driverId, now)
                4 -> QueueRules.back(snapshot, driverId, now)
                5 -> QueueRules.arrived(snapshot, driverId, now)
                6 -> QueueRules.left(snapshot, driverId, now)
                7 -> QueueRules.passTurn(snapshot, driverId)
                8 -> QueueRules.moveTo(snapshot, driverId, rng.nextInt(0, 9))
                9 -> QueueRules.cancel(snapshot, rideId, now)
                10 -> QueueRules.swap(snapshot, rideId, driverId, now)
                11 -> QueueRules.setPrice(snapshot, rideId, if (rng.nextInt(8) == 0) 0L else 1000L + rng.nextInt(5) * 200L, now, BaseSettings())
                12 -> QueueRules.due(snapshot, rideId)
                13 -> QueueRules.reopen(snapshot, rideId, now)
                14 -> QueueRules.passengerTold(snapshot, rideId)
                15 -> QueueRules.keep(snapshot, rideId)
                16 -> if (rng.nextInt(20) == 0) QueueRules.archive(snapshot, driverId, now) else QueueResult.AlreadyDone
                else -> lastUndo?.let { QueueRules.undo(snapshot, it) } ?: QueueResult.AlreadyDone
            }

            if (result is QueueResult.Ok) {
                okCount++
                if (op >= 17) undoOkCount++
                val undoStep = result.undo
                if (undoStep != null) {
                    assertUndoContainsOnlyChanges(snapshot, result.snapshot, undoStep)
                    lastUndo = undoStep
                } else if (op >= 17 && rng.nextBoolean()) {
                    lastUndo = null
                }
                snapshot = result.snapshot
            }

            assertQueueInvariants(snapshot)
        }

        assertTrue("Poucas ações bem-sucedidas no ensaio: $okCount", okCount > 300)
        assertTrue("Poucos desfazimentos bem-sucedidos no ensaio: $undoOkCount", undoOkCount > 25)
    }

    @Test
    fun `corrida marcada espera desde a hora marcada e nao desde o pedido`() {
        val drivers = listOf(driver("d1", "João", place = 1), driver("d2", "Carlos", place = 2))
        val marked = ride("marcada", 1).copy(createdAt = 10L, scheduledAt = 500L)
        val early = ride("antes", 2).copy(createdAt = 480L)
        val late = ride("depois", 3).copy(createdAt = 510L)
        val turns = QueueRules.turns(BaseSnapshot(listOf(marked, early, late), drivers)).mapValues { it.value?.id }
        assertEquals(mapOf("antes" to "d1", "marcada" to "d2", "depois" to null), turns)
    }

    @Test
    fun `duas corridas esperando nunca recebem o mesmo motoqueiro`() {
        val drivers = listOf(driver("d1", "João", place = 1), driver("d2", "Carlos", place = 2), driver("d3", "Pedro", place = 3))
        // Fora de ordem de propósito: quem manda é a hora do pedido e, no empate, o número.
        val rides = listOf(ride("r3", 16), ride("r1", 14), ride("r2", 15), ride("r4", 17), ride("q", 13, status = RideStatus.QUOTE), ride("x", 12, cancelAskedAt = 9L))
        val s = BaseSnapshot(rides, drivers)
        assertEquals(mapOf("r1" to "d1", "r2" to "d2", "r3" to "d3", "r4" to null), QueueRules.turns(s).mapValues { it.value?.id })

        // João já separado para a 3ª: sai da conta, e a 3ª também.
        val held = requireOk(QueueRules.askDriver(s, "r3", "d1", now = 1000L)).snapshot
        assertEquals(mapOf("r1" to "d2", "r2" to "d3", "r4" to null), QueueRules.turns(held).mapValues { it.value?.id })

        // A 2ª com o 2º da fila está na vez; a 2ª com o 3º não está.
        assertFalse(requireOk(QueueRules.called(s, "r2", "d2", now = 1000L)).snapshot.rides.first { it.id == "r2" }.outOfTurn)
        assertTrue(requireOk(QueueRules.called(s, "r2", "d3", now = 1000L)).snapshot.rides.first { it.id == "r2" }.outOfTurn)
    }
}
