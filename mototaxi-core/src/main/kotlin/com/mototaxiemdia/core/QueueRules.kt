package com.mototaxiemdia.core

object QueueRules {
    /** Ordem da espera. A corrida marcada espera desde a hora marcada, não desde o dia em que foi pedida: não passa na frente de quem já esperava. */
    val WAITING_ORDER: Comparator<Ride> = compareBy({ it.scheduledAt ?: it.createdAt }, { it.number })

    private const val UNDO_CONFLICT = "Já mudou outra coisa depois. Arrume pela fila."

    /** Primeiro da fila que não está segurado por OUTRA corrida. */
    fun turnDriver(s: BaseSnapshot, rideId: String): Driver? =
        s.atBaseOrdered().firstOrNull { driver -> s.holdingRide(driver.id, excludingRideId = rideId) == null }

    /**
     * Quem vai em cada corrida que espera sem motoqueiro separado, pela ordem da espera: a 1ª fica com o primeiro da fila, a 2ª com
     * o segundo. Nunca o mesmo motoqueiro em duas; null = não sobrou motoqueiro livre.
     */
    fun turns(s: BaseSnapshot): Map<String, Driver?> {
        val free = s.atBaseOrdered().filter { s.holdingRide(it.id, excludingRideId = "") == null }
        return s.rides
            .filter { it.status == RideStatus.WAITING && it.heldDriverId == null && it.cancelAskedAt == null }
            .sortedWith(WAITING_ORDER)
            .mapIndexed { i, ride -> ride.id to free.getOrNull(i) }
            .toMap()
    }

    /** Abriu o WhatsApp do motoqueiro: segura para a corrida (heldDriverId, askedAt). Ele continua no lugar dele. undo = null. */
    fun askDriver(s: BaseSnapshot, rideId: String, driverId: String, now: Long): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (driver.archived) return QueueResult.Refused("${driver.name} está arquivado.")
        notWaitingReason(ride)?.let { return QueueResult.Refused(it) }
        if (driver.state != DriverState.AT_BASE) {
            val reason = if (driver.state == DriverState.ON_ROAD) "${driver.name} está na rua." else "${driver.name} não está no ponto."
            return QueueResult.Refused(reason)
        }
        if (s.onRoadRidesOf(driverId).isNotEmpty()) return QueueResult.Refused("${driver.name} já está em outra corrida.")
        if (ride.heldDriverId == driverId && ride.askedAt != null) return QueueResult.AlreadyDone
        val other = s.holdingRide(driverId, excludingRideId = rideId)
        if (other != null) return QueueResult.Refused("${driver.name} está separado para a corrida ${other.number}.")

        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) it.copy(heldDriverId = driverId, askedAt = now) else it },
            drivers = applyQueueOrder(s.drivers, s.atBaseOrdered()),
        )
        return QueueResult.Ok(updated, undo = null)
    }

    /** "Ainda não", ou desistiu do reservado: solta. */
    fun release(s: BaseSnapshot, rideId: String): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        if (ride.heldDriverId == null && ride.askedAt == null) return QueueResult.AlreadyDone
        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) it.copy(heldDriverId = null, askedAt = null) else it },
            drivers = applyQueueOrder(s.drivers, s.atBaseOrdered()),
        )
        return QueueResult.Ok(updated, undo = null)
    }

    /** Motoqueiro que ainda está na rua, escolhido para depois: heldDriverId sem askedAt; a corrida continua WAITING. */
    fun reserve(s: BaseSnapshot, rideId: String, driverId: String): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (driver.archived) return QueueResult.Refused("${driver.name} está arquivado.")
        notWaitingReason(ride)?.let { return QueueResult.Refused(it) }
        if (ride.heldDriverId == driverId && ride.askedAt == null) return QueueResult.AlreadyDone
        if (driver.state != DriverState.ON_ROAD) {
            val reason = if (driver.state == DriverState.AT_BASE) {
                "${driver.name} já está livre no ponto."
            } else {
                "${driver.name} não está no ponto."
            }
            return QueueResult.Refused(reason)
        }
        val other = s.holdingRide(driverId, excludingRideId = rideId)
        if (other != null) return QueueResult.Refused("${driver.name} está separado para a corrida ${other.number}.")

        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) it.copy(heldDriverId = driverId, askedAt = null) else it },
            drivers = applyQueueOrder(s.drivers, s.atBaseOrdered()),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "${driver.name} reservado para a corrida ${ride.number}"))
    }

    /** Ação clara da secretária: "João foi chamado" ou "Já falei com ele". */
    fun called(s: BaseSnapshot, rideId: String, driverId: String, now: Long): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        // Segundo toque rápido chega quando a corrida e o motoqueiro já estão ON_ROAD.
        if (ride.status == RideStatus.ON_ROAD && ride.driverId == driverId) return QueueResult.AlreadyDone
        notWaitingReason(ride)?.let { return QueueResult.Refused(it) }
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (driver.archived) return QueueResult.Refused("${driver.name} está arquivado.")
        if (driver.state != DriverState.AT_BASE) {
            val reason = if (driver.state == DriverState.ON_ROAD) {
                "${driver.name} já está em outra corrida."
            } else {
                "${driver.name} não está no ponto."
            }
            return QueueResult.Refused(reason)
        }
        if (s.onRoadRidesOf(driverId).isNotEmpty()) return QueueResult.Refused("${driver.name} já está em outra corrida.")
        val other = s.holdingRide(driverId, excludingRideId = rideId)
        if (other != null) return QueueResult.Refused("${driver.name} está separado para a corrida ${other.number}.")

        val ordered = s.atBaseOrdered()
        val placeBefore = ordered.indexOfFirst { it.id == driverId } + 1
        // Mandar a 2ª corrida com o 2º da fila, enquanto o 1º é da 1ª corrida, não é fora da vez.
        val outOfTurn = turnDriver(s, rideId)?.id != driverId && turns(s)[rideId]?.id != driverId
        val remaining = ordered.filter { it.id != driverId }
        val updatedDriver = driver.copy(state = DriverState.ON_ROAD, place = null, since = now)
        val updatedRide = ride.copy(
            status = RideStatus.ON_ROAD,
            driverId = driverId,
            heldDriverId = null,
            askedAt = null,
            calledAt = now,
            driverPlaceBefore = placeBefore,
            outOfTurn = outOfTurn,
            passengerNoticePending = ride.hasPassengerContact(),
            correctionPending = ride.needsCorrection(driver.name),
        )
        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) updatedRide else it },
            drivers = applyQueueOrder(s.drivers, remaining, mapOf(driverId to updatedDriver)),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "${driver.name} foi chamado"))
    }

    fun back(s: BaseSnapshot, driverId: String, now: Long): QueueResult {
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (driver.archived) return QueueResult.Refused("${driver.name} está arquivado.")
        if (driver.state == DriverState.AT_BASE && s.onRoadRidesOf(driverId).isEmpty()) return QueueResult.AlreadyDone
        if (driver.state == DriverState.AWAY && s.onRoadRidesOf(driverId).isEmpty()) {
            return QueueResult.Refused("${driver.name} não está em corrida.")
        }

        val updatedRides = s.rides.map { ride ->
            if (ride.status == RideStatus.ON_ROAD && ride.driverId == driverId) {
                ride.copy(
                    status = RideStatus.DONE,
                    heldDriverId = null,
                    askedAt = null,
                    passengerNoticePending = false,
                    correctionPending = false,
                    finishedAt = now,
                )
            } else {
                // Corrida reservada para este motoqueiro (WAITING com heldDriverId) permanece intacta.
                ride
            }
        }
        val orderedWithoutDriver = s.atBaseOrdered().filter { it.id != driverId }
        val returning = driver.copy(state = DriverState.AT_BASE, since = now)
        val updated = BaseSnapshot(
            rides = updatedRides,
            drivers = applyQueueOrder(s.drivers, orderedWithoutDriver + returning),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "${driver.name} voltou: fim da fila"))
    }

    fun arrived(s: BaseSnapshot, driverId: String, now: Long): QueueResult {
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (driver.archived) return QueueResult.Refused("${driver.name} está arquivado.")
        if (driver.state == DriverState.AT_BASE) return QueueResult.AlreadyDone
        if (driver.state == DriverState.ON_ROAD || s.onRoadRidesOf(driverId).isNotEmpty()) {
            return QueueResult.Refused("${driver.name} está em corrida.")
        }

        val ordered = s.atBaseOrdered().filter { it.id != driverId }
        val arriving = driver.copy(state = DriverState.AT_BASE, since = now)
        val updated = BaseSnapshot(
            rides = s.rides,
            drivers = applyQueueOrder(s.drivers, ordered + arriving),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "${driver.name} chegou: fim da fila"))
    }

    fun left(s: BaseSnapshot, driverId: String, now: Long): QueueResult {
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (driver.state == DriverState.ON_ROAD || s.onRoadRidesOf(driverId).isNotEmpty()) {
            return QueueResult.Refused("${driver.name} está em corrida. Encerre ou troque antes.")
        }
        if (driver.state == DriverState.AWAY && s.holdingRide(driverId) == null) return QueueResult.AlreadyDone

        val remaining = s.atBaseOrdered().filter { it.id != driverId }
        val leaving = driver.copy(state = DriverState.AWAY, place = null, since = now)
        val updatedRides = s.rides.map { ride ->
            if (!ride.isFinal() && ride.heldDriverId == driverId) {
                ride.copy(heldDriverId = null, askedAt = null)
            } else {
                ride
            }
        }
        val updated = BaseSnapshot(
            rides = updatedRides,
            drivers = applyQueueOrder(s.drivers, remaining, mapOf(driverId to leaving)),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "${driver.name} saiu do ponto"))
    }

    fun passTurn(s: BaseSnapshot, driverId: String): QueueResult {
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (driver.archived) return QueueResult.Refused("${driver.name} está arquivado.")
        if (driver.state != DriverState.AT_BASE) return QueueResult.Refused("${driver.name} não está na fila.")
        val ordered = s.atBaseOrdered()
        if (ordered.size <= 1 || ordered.last().id == driverId) return QueueResult.AlreadyDone

        val newOrder = ordered.filter { it.id != driverId } + driver
        val updated = BaseSnapshot(
            rides = s.rides,
            drivers = applyQueueOrder(s.drivers, newOrder),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "${driver.name} passou a vez: fim da fila"))
    }

    fun moveTo(s: BaseSnapshot, driverId: String, place: Int): QueueResult {
        if (place < 1) return QueueResult.Refused("Posição inválida na fila.")
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (driver.archived) return QueueResult.Refused("${driver.name} está arquivado.")
        if (driver.state != DriverState.AT_BASE) return QueueResult.Refused("${driver.name} não está na fila.")
        val ordered = s.atBaseOrdered()
        val currentIndex = ordered.indexOfFirst { it.id == driverId }
        val target = minOf(place, ordered.size)
        if (currentIndex + 1 == target) return QueueResult.AlreadyDone

        val newOrder = ordered.filter { it.id != driverId }.toMutableList()
        newOrder.add(target - 1, driver)
        val updated = BaseSnapshot(
            rides = s.rides,
            drivers = applyQueueOrder(s.drivers, newOrder),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "${driver.name} foi para o ${target}º lugar"))
    }

    fun cancel(s: BaseSnapshot, rideId: String, now: Long, byPassenger: Boolean = false): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        if (ride.isFinal()) return QueueResult.AlreadyDone

        // Quem desistiu não precisa ser avisado de que ninguém vai.
        val needsCorrection = ride.toldDriverName != null && ride.cancelAskedAt == null && !byPassenger
        val updatedRide = ride.copy(
            status = RideStatus.CANCELLED,
            heldDriverId = null,
            askedAt = null,
            passengerNoticePending = false,
            correctionPending = needsCorrection,
            finishedAt = now,
        )

        var returnedDriver: Driver? = null
        var returnedPlace: Int? = null
        val newDrivers = if (ride.status == RideStatus.ON_ROAD && ride.driverId != null) {
            val driver = s.drivers.firstOrNull { it.id == ride.driverId }
            val hasOtherOnRoad = s.rides.any { it.id != rideId && it.status == RideStatus.ON_ROAD && it.driverId == ride.driverId }
            if (driver != null && !hasOtherOnRoad) {
                if (driver.archived) {
                    val away = driver.copy(state = DriverState.AWAY, place = null, since = now)
                    applyQueueOrder(s.drivers, s.atBaseOrdered(), mapOf(driver.id to away))
                } else if (driver.state == DriverState.ON_ROAD) {
                    val others = s.atBaseOrdered().filter { it.id != driver.id }.toMutableList()
                    val target = minOf(ride.driverPlaceBefore ?: (others.size + 1), others.size + 1).coerceAtLeast(1)
                    others.add(target - 1, driver.copy(state = DriverState.AT_BASE, since = now))
                    returnedDriver = driver
                    returnedPlace = target
                    applyQueueOrder(s.drivers, others)
                } else {
                    applyQueueOrder(s.drivers, s.atBaseOrdered())
                }
            } else {
                applyQueueOrder(s.drivers, s.atBaseOrdered())
            }
        } else {
            applyQueueOrder(s.drivers, s.atBaseOrdered())
        }

        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) updatedRide else it },
            drivers = newDrivers,
        )
        val driverBack = returnedDriver
        val placeBack = returnedPlace
        val message = if (driverBack != null && placeBack != null) {
            "Corrida ${ride.number} cancelada: ${driverBack.name} no ${placeBack}º lugar"
        } else {
            "Corrida ${ride.number} cancelada"
        }
        return QueueResult.Ok(updated, diffUndo(s, updated, message))
    }

    /** Troca numa corrida já ON_ROAD: o antigo volta ao lugar que tinha; o novo é chamado. */
    fun swap(s: BaseSnapshot, rideId: String, newDriverId: String, now: Long): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        if (ride.status != RideStatus.ON_ROAD) {
            return QueueResult.Refused("Só dá para trocar o motoqueiro de uma corrida em andamento.")
        }
        if (ride.driverId == newDriverId) return QueueResult.AlreadyDone
        val newDriver = s.drivers.firstOrNull { it.id == newDriverId } ?: return QueueResult.Refused("Motoqueiro não encontrado.")
        if (newDriver.archived) return QueueResult.Refused("${newDriver.name} está arquivado.")
        if (newDriver.state != DriverState.AT_BASE) {
            val reason = if (newDriver.state == DriverState.ON_ROAD) {
                "${newDriver.name} já está em outra corrida."
            } else {
                "${newDriver.name} não está no ponto."
            }
            return QueueResult.Refused(reason)
        }
        if (s.onRoadRidesOf(newDriverId).isNotEmpty()) return QueueResult.Refused("${newDriver.name} já está em outra corrida.")
        val other = s.holdingRide(newDriverId, excludingRideId = rideId)
        if (other != null) return QueueResult.Refused("${newDriver.name} está separado para a corrida ${other.number}.")

        // Medimos a posição e a vez do novo motoqueiro antes de devolver o antigo à fila.
        val orderedBefore = s.atBaseOrdered()
        val newPlaceBefore = orderedBefore.indexOfFirst { it.id == newDriverId } + 1
        val outOfTurn = turnDriver(s, rideId)?.id != newDriverId
        val remaining = orderedBefore.filter { it.id != newDriverId }.toMutableList()
        val updatedMap = mutableMapOf(
            newDriverId to newDriver.copy(state = DriverState.ON_ROAD, place = null, since = now),
        )

        val oldDriverId = ride.driverId
        val oldDriver = oldDriverId?.let { id -> s.drivers.firstOrNull { it.id == id } }
        val oldHasOtherOnRoad = oldDriverId != null && s.rides.any {
            it.id != rideId && it.status == RideStatus.ON_ROAD && it.driverId == oldDriverId
        }
        if (oldDriver != null && !oldHasOtherOnRoad) {
            remaining.removeAll { it.id == oldDriver.id }
            if (oldDriver.archived) {
                updatedMap[oldDriver.id] = oldDriver.copy(state = DriverState.AWAY, place = null, since = now)
            } else {
                val target = minOf(ride.driverPlaceBefore ?: (remaining.size + 1), remaining.size + 1).coerceAtLeast(1)
                remaining.add(target - 1, oldDriver.copy(state = DriverState.AT_BASE, since = now))
            }
        }

        val updatedRide = ride.copy(
            driverId = newDriverId,
            heldDriverId = null,
            askedAt = null,
            calledAt = now,
            driverPlaceBefore = newPlaceBefore,
            outOfTurn = outOfTurn,
            passengerNoticePending = ride.hasPassengerContact(),
            correctionPending = ride.needsCorrection(newDriver.name),
        )
        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) updatedRide else it },
            drivers = applyQueueOrder(s.drivers, remaining, updatedMap),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "Corrida ${ride.number}: trocou para ${newDriver.name}"))
    }

    /** Com hora marcada, a corrida só entra na fila do ponto quando falta pouco. */
    fun statusFor(priceCents: Long?, scheduledAt: Long?, now: Long, settings: BaseSettings): RideStatus = when {
        priceCents == null -> RideStatus.QUOTE
        scheduledAt != null && scheduledAt - now > settings.scheduledAlertMinutes * 60_000L -> RideStatus.SCHEDULED
        else -> RideStatus.WAITING
    }

    /** [agreed] só é lido, e é obrigatório, quando falta combinar o dia e a hora (ver [needsWhen]). */
    fun setPrice(
        s: BaseSnapshot,
        rideId: String,
        priceCents: Long,
        now: Long,
        settings: BaseSettings,
        agreed: AgreedWhen? = null,
    ): QueueResult {
        if (priceCents <= 0L) return QueueResult.Refused("Informe um valor maior que zero.")
        val found = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        if (found.isFinal()) return QueueResult.Refused("Essa corrida já foi encerrada.")
        val ride = if (found.needsWhen) {
            agreed ?: return QueueResult.Refused("Antes do valor, combine o dia e a hora.")
            if (agreed.at != null && agreed.at <= now) return QueueResult.Refused("Essa hora já passou. Confira o dia e a hora.")
            found.agreed(agreed)
        } else {
            found
        }
        val nextStatus = if (ride.status == RideStatus.QUOTE) statusFor(priceCents, ride.scheduledAt, now, settings) else ride.status
        if (ride.status == nextStatus && ride.priceCents == priceCents) return QueueResult.AlreadyDone

        val updatedRide = ride.copy(status = nextStatus, priceCents = priceCents)
        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) updatedRide else it },
            drivers = applyQueueOrder(s.drivers, s.atBaseOrdered()),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "Valor da corrida ${ride.number} anotado"))
    }

    fun due(s: BaseSnapshot, rideId: String): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        if (ride.status == RideStatus.WAITING) return QueueResult.AlreadyDone
        if (ride.status != RideStatus.SCHEDULED) return QueueResult.Refused("Essa corrida não está marcada para outra hora.")

        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) it.copy(status = RideStatus.WAITING) else it },
            drivers = applyQueueOrder(s.drivers, s.atBaseOrdered()),
        )
        return QueueResult.Ok(updated, undo = null)
    }

    fun undo(s: BaseSnapshot, step: UndoStep): QueueResult {
        if (step.ridesBefore.size != step.ridesAfter.size || step.driversBefore.size != step.driversAfter.size) {
            return QueueResult.Refused(UNDO_CONFLICT)
        }
        if (step.ridesBefore.isEmpty() && step.driversBefore.isEmpty()) return QueueResult.AlreadyDone

        val currentRidesById = s.rides.associateBy { it.id }
        val currentDriversById = s.drivers.associateBy { it.id }

        val restoredRidesById = HashMap<String, Ride>(step.ridesBefore.size)
        for (i in step.ridesAfter.indices) {
            val before = step.ridesBefore[i]
            val expectedAfter = step.ridesAfter[i]
            if (before.id != expectedAfter.id) return QueueResult.Refused(UNDO_CONFLICT)
            val current = currentRidesById[expectedAfter.id] ?: return QueueResult.Refused(UNDO_CONFLICT)
            if (current.withoutVolatileFlags() != expectedAfter.withoutVolatileFlags()) {
                return QueueResult.Refused(UNDO_CONFLICT)
            }
            val driverBefore = if (before.status == RideStatus.ON_ROAD) currentDriversById[before.driverId]?.name else null
            val correction = !before.isFinal() && current.needsCorrection(driverBefore)
            val notice = before.status == RideStatus.ON_ROAD &&
                (if (current.isFinal()) before.passengerNoticePending else current.passengerNoticePending)
            restoredRidesById[before.id] = before.copy(
                toldDriverName = current.toldDriverName,
                correctionPending = correction,
                passengerNoticePending = notice,
                cancelAskedAt = current.cancelAskedAt,
            )
        }

        val restoredDriversById = HashMap<String, Driver>(step.driversBefore.size)
        for (i in step.driversAfter.indices) {
            val before = step.driversBefore[i]
            val expectedAfter = step.driversAfter[i]
            if (before.id != expectedAfter.id) return QueueResult.Refused(UNDO_CONFLICT)
            val current = currentDriversById[expectedAfter.id] ?: return QueueResult.Refused(UNDO_CONFLICT)
            if (current != expectedAfter) return QueueResult.Refused(UNDO_CONFLICT)
            restoredDriversById[before.id] = before
        }

        val drivers = s.drivers.map { restoredDriversById[it.id] ?: it }
        val rides = s.rides.map { restoredRidesById[it.id] ?: it }
        // Quem chegou depois continua na fila: os lugares são refeitos com ele.
        val restored = BaseSnapshot(rides, applyQueueOrder(drivers, BaseSnapshot(rides, drivers).atBaseOrdered()))
        // Motoqueiro que outra corrida passou a segurar não volta para a rua.
        if (!isValidSnapshot(restored)) return QueueResult.Refused(UNDO_CONFLICT)
        return QueueResult.Ok(restored, undo = null)
    }

    /** Toque errado em "Voltou": a corrida feita volta para a rua com o mesmo motoqueiro. */
    fun reopen(s: BaseSnapshot, rideId: String, now: Long): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.Refused("Corrida não encontrada.")
        if (ride.status == RideStatus.ON_ROAD) return QueueResult.AlreadyDone
        if (ride.status != RideStatus.DONE) return QueueResult.Refused("Só dá para reabrir uma corrida feita.")
        val driver = s.drivers.firstOrNull { it.id == ride.driverId } ?: return QueueResult.Refused("O motoqueiro não está mais na lista.")
        if (driver.state == DriverState.ON_ROAD) return QueueResult.Refused("${driver.name} já está em outra corrida.")
        if (s.rides.any { it.isHolding(driver.id) && it.askedAt != null }) return QueueResult.Refused("${driver.name} está sendo chamado para outra corrida.")

        val onRoad = driver.copy(state = DriverState.ON_ROAD, place = null, since = now)
        val updated = BaseSnapshot(
            rides = s.rides.map { if (it.id == rideId) it.copy(status = RideStatus.ON_ROAD, finishedAt = null) else it },
            drivers = applyQueueOrder(s.drivers, s.atBaseOrdered().filter { it.id != driver.id }, mapOf(driver.id to onRoad)),
        )
        return QueueResult.Ok(updated, diffUndo(s, updated, "${driver.name} continua na rua"))
    }

    /** Sai da lista de motoqueiros. As corridas feitas continuam na conta. */
    fun archive(s: BaseSnapshot, driverId: String, now: Long): QueueResult {
        val driver = s.drivers.firstOrNull { it.id == driverId } ?: return QueueResult.AlreadyDone
        if (driver.archived) return QueueResult.AlreadyDone
        val gone = when (val result = left(s, driverId, now)) {
            is QueueResult.Ok -> result.snapshot
            is QueueResult.Refused -> return result
            QueueResult.AlreadyDone -> s
        }
        return QueueResult.Ok(gone.copy(drivers = gone.drivers.map { if (it.id == driverId) it.copy(archived = true) else it }), undo = null)
    }

    /** A pessoa já sabe quem vai (ou que ninguém vai mais): foi a secretária que contou. */
    fun passengerTold(s: BaseSnapshot, rideId: String): QueueResult = changeNotice(s, rideId) { ride ->
        val current = s.drivers.firstOrNull { it.id == ride.driverId && ride.status == RideStatus.ON_ROAD }
        ride.copy(toldDriverName = current?.name, passengerNoticePending = false, correctionPending = false)
    }

    /** "Não precisa avisar". */
    fun noticeSkipped(s: BaseSnapshot, rideId: String): QueueResult = changeNotice(s, rideId) { it.copy(passengerNoticePending = false) }

    /** A pessoa pediu para cancelar, mas combinou de ir assim mesmo. */
    fun keep(s: BaseSnapshot, rideId: String): QueueResult = changeNotice(s, rideId) { it.copy(cancelAskedAt = null) }

    private fun changeNotice(s: BaseSnapshot, rideId: String, change: (Ride) -> Ride): QueueResult {
        val ride = s.rides.firstOrNull { it.id == rideId } ?: return QueueResult.AlreadyDone
        val changed = change(ride)
        if (changed == ride) return QueueResult.AlreadyDone
        return QueueResult.Ok(s.copy(rides = s.rides.map { if (it.id == rideId) changed else it }), undo = null)
    }

    private fun Ride.needsCorrection(driverName: String?): Boolean = toldDriverName != null && toldDriverName != driverName

    private fun Ride.isFinal(): Boolean = status == RideStatus.DONE || status == RideStatus.CANCELLED

    private fun Ride.isHolding(driverId: String): Boolean = !isFinal() && heldDriverId == driverId

    private fun Ride.hasPassengerContact(): Boolean =
        passengerPhone.isNotBlank() || !conversationId.isNullOrBlank()

    private fun Ride.withoutVolatileFlags(): Ride = copy(
        toldDriverName = null,
        correctionPending = false,
        passengerNoticePending = false,
        cancelAskedAt = null,
    )

    private fun BaseSnapshot.holdingRide(driverId: String, excludingRideId: String? = null): Ride? =
        rides.firstOrNull { it.id != excludingRideId && it.isHolding(driverId) }

    private fun BaseSnapshot.onRoadRidesOf(driverId: String): List<Ride> =
        rides.filter { it.status == RideStatus.ON_ROAD && it.driverId == driverId }

    private fun BaseSnapshot.atBaseOrdered(): List<Driver> =
        drivers
            .filter { it.state == DriverState.AT_BASE && !it.archived }
            .sortedWith(compareBy({ it.place ?: Int.MAX_VALUE }, { it.since }, { it.id }))

    private fun notWaitingReason(ride: Ride): String? = when (ride.status) {
        RideStatus.WAITING -> if (ride.cancelAskedAt == null) null else "O passageiro desistiu. Cancele ou mantenha a corrida."
        RideStatus.ON_ROAD -> "Essa corrida já tem motoqueiro."
        RideStatus.QUOTE -> "Essa corrida ainda precisa combinar o valor."
        RideStatus.SCHEDULED -> "Essa corrida está marcada para outra hora."
        RideStatus.DONE -> "Essa corrida já terminou."
        RideStatus.CANCELLED -> "Essa corrida foi cancelada."
    }

    private fun applyQueueOrder(
        drivers: List<Driver>,
        orderedAtBase: List<Driver>,
        updatedById: Map<String, Driver> = emptyMap(),
    ): List<Driver> {
        val placedById = HashMap<String, Driver>(orderedAtBase.size)
        orderedAtBase.forEachIndexed { index, driver ->
            placedById[driver.id] = driver.copy(state = DriverState.AT_BASE, place = index + 1)
        }
        return drivers.map { original ->
            val placed = placedById[original.id]
            if (placed != null) {
                placed
            } else {
                val updated = updatedById[original.id] ?: original
                when {
                    updated.archived && updated.state == DriverState.AT_BASE ->
                        updated.copy(state = DriverState.AWAY, place = null)
                    updated.state != DriverState.AT_BASE && updated.place != null ->
                        updated.copy(place = null)
                    else -> updated
                }
            }
        }
    }

    private fun diffUndo(before: BaseSnapshot, after: BaseSnapshot, message: String): UndoStep {
        val beforeRides = before.rides.associateBy { it.id }
        val beforeDrivers = before.drivers.associateBy { it.id }
        val ridesBefore = mutableListOf<Ride>()
        val ridesAfter = mutableListOf<Ride>()
        for (afterRide in after.rides) {
            val beforeRide = beforeRides[afterRide.id] ?: continue
            if (beforeRide != afterRide) {
                ridesBefore.add(beforeRide)
                ridesAfter.add(afterRide)
            }
        }
        val driversBefore = mutableListOf<Driver>()
        val driversAfter = mutableListOf<Driver>()
        for (afterDriver in after.drivers) {
            val beforeDriver = beforeDrivers[afterDriver.id] ?: continue
            if (beforeDriver != afterDriver) {
                driversBefore.add(beforeDriver)
                driversAfter.add(afterDriver)
            }
        }
        return UndoStep(
            message = message,
            ridesBefore = ridesBefore,
            driversBefore = driversBefore,
            ridesAfter = ridesAfter,
            driversAfter = driversAfter,
        )
    }

    private fun isValidSnapshot(s: BaseSnapshot): Boolean {
        val atBasePlaces = HashSet<Int>()
        var atBaseCount = 0
        val driversById = HashMap<String, Driver>(s.drivers.size)
        for (d in s.drivers) {
            driversById[d.id] = d
            if (d.state == DriverState.AT_BASE) {
                if (d.archived || d.place == null) return false
                if (!atBasePlaces.add(d.place)) return false
                atBaseCount++
            } else if (d.place != null) {
                return false
            }
        }
        for (place in 1..atBaseCount) {
            if (place !in atBasePlaces) return false
        }
        val onRoadDrivers = HashSet<String>()
        val heldDrivers = HashSet<String>()
        for (r in s.rides) {
            if (r.isFinal()) {
                if (r.heldDriverId != null) return false
                continue
            }
            if (r.status == RideStatus.ON_ROAD) {
                val id = r.driverId ?: return false
                if (r.heldDriverId != null || r.askedAt != null) return false
                if (!onRoadDrivers.add(id)) return false
                val driver = driversById[id]
                if (driver != null && driver.state != DriverState.ON_ROAD) return false
            }
            val held = r.heldDriverId
            if (held != null) {
                if (!heldDrivers.add(held)) return false
                val driver = driversById[held]
                if (driver != null && (driver.archived || driver.state == DriverState.AWAY)) return false
                if (r.askedAt != null && driver != null && driver.state != DriverState.AT_BASE) return false
            } else if (r.askedAt != null) {
                return false
            }
        }
        return true
    }
}
