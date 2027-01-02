package com.barberflow.app.mototaxi.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.mototaxi.data.RIDE_GONE
import com.barberflow.app.mototaxi.data.baseZone
import com.barberflow.app.mototaxi.data.MAINTENANCE_MESSAGE
import com.barberflow.app.mototaxi.data.RideRequest
import com.barberflow.app.mototaxi.data.RideStore
import com.barberflow.app.mototaxi.data.toDriver
import com.barberflow.app.mototaxi.data.toRide
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import com.mototaxiemdia.core.AgreedWhen
import com.mototaxiemdia.core.BaseSnapshot
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.TalkTexts
import com.mototaxiemdia.core.UndoStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant

internal const val ACTION_FAILED_MESSAGE = "Não deu certo. Tente de novo."
private const val DRIVER_GONE = "Este motoqueiro não está mais na lista."

/**
 * Os toques da secretária. Cada um grava sozinho, sem travar a tela inteira: só o botão daquela corrida ou daquele motoqueiro espera.
 * [warn] mostra o que não deu certo.
 */
internal class MotoAcoes(
    private val db: AppDatabase,
    private val context: Context,
    private val scope: CoroutineScope,
    private val warn: (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val store = RideStore(db, now)

    /** Corridas e motoqueiros com gravação em curso. */
    var busy: Set<String> by mutableStateOf(emptySet())
        private set
    var undoStep: UndoStep? by mutableStateOf(null)
        private set

    fun run(vararg keys: String, block: suspend () -> Unit) {
        if (keys.any { it in busy }) return
        busy = busy + keys
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (notice: FeedbackNotice) {
                warn(notice.message ?: ACTION_FAILED_MESSAGE)
            } catch (_: Exception) {
                warn(ACTION_FAILED_MESSAGE)
            } finally {
                busy = busy - keys.toSet()
            }
        }
    }

    private suspend fun apply(vararg alsoRides: String, rule: (BaseSnapshot) -> QueueResult): QueueResult {
        return settle(finishDespiteRotation { store.act(*alsoRides, rule = rule) })
    }

    private fun settle(result: QueueResult): QueueResult {
        if (result is QueueResult.Refused) throw FeedbackNotice(result.message)
        if (result is QueueResult.Ok) undoStep = result.undo
        return result
    }

    private fun saved(ok: Boolean) {
        if (!ok) throw FeedbackNotice(MAINTENANCE_MESSAGE)
    }

    private suspend fun ride(id: String): Ride = db.rides().ride(id)?.toRide() ?: throw FeedbackNotice(RIDE_GONE)
    private suspend fun driver(id: String) = db.rides().driver(id)?.toDriver() ?: throw FeedbackNotice(DRIVER_GONE)

    fun undo() {
        val step = undoStep ?: return
        run("desfazer") {
            undoStep = null
            val result = finishDespiteRotation { store.undo(step) }
            if (result is QueueResult.Refused) throw FeedbackNotice(result.message)
        }
    }

    fun dismissUndo(step: UndoStep) {
        if (undoStep === step) undoStep = null
    }

    /** Segura o motoqueiro para esta corrida e abre o WhatsApp dele. Abrir não prova que a mensagem foi: ela ainda diz "foi chamado". */
    fun messageDriver(rideId: String, driverId: String) = run(rideId, driverId) {
        val asked = apply { QueueRules.askDriver(it, rideId, driverId, now()) }
        try {
            sendRideTo(rideId, driverId)
        } catch (failure: Exception) {
            if (asked is QueueResult.Ok) finishDespiteRotation { store.act { QueueRules.release(it, rideId) } }
            throw failure
        }
    }

    /** Só abre a conversa com a corrida escrita; quem muda a corrida é quem chamou. */
    fun openDriverChat(rideId: String, driverId: String, onOpened: () -> Unit) = run(rideId, driverId) {
        sendRideTo(rideId, driverId)
        onOpened()
    }

    private suspend fun sendRideTo(rideId: String, driverId: String) {
        val driver = driver(driverId)
        openChat(context, db, driver.phone, TalkTexts.driverMessage(ride(rideId), driver.name, store.settingsNow()))
    }

    fun called(rideId: String, driverId: String) = run(rideId, driverId) { apply { QueueRules.called(it, rideId, driverId, now()) } }
    fun notYet(rideId: String) = run(rideId) { apply { QueueRules.release(it, rideId) } }
    fun reserve(rideId: String, driverId: String) = run(rideId, driverId) { apply { QueueRules.reserve(it, rideId, driverId) } }
    fun swap(rideId: String, driverId: String) = run(rideId, driverId) { apply { QueueRules.swap(it, rideId, driverId, now()) } }
    fun back(driverId: String) = run(driverId) { apply { QueueRules.back(it, driverId, now()) } }
    fun reopen(rideId: String) = run(rideId) { apply(rideId) { QueueRules.reopen(it, rideId, now()) } }
    fun callNow(rideId: String) = run(rideId) { apply { QueueRules.due(it, rideId) } }
    fun cancel(rideId: String) = run(rideId) { apply { QueueRules.cancel(it, rideId, now()) } }

    /** Foi a pessoa que desistiu: ninguém precisa avisar que a moto não vai. */
    fun acceptCancel(rideId: String) = run(rideId) { apply { QueueRules.cancel(it, rideId, now(), byPassenger = true) } }
    fun keep(rideId: String) = run(rideId) { apply { QueueRules.keep(it, rideId) } }

    fun tellPassenger(rideId: String) = run(rideId) {
        val ride = ride(rideId)
        val driver = driver(ride.driverId ?: throw FeedbackNotice(RIDE_GONE))
        openChat(context, db, ride.passengerPhone, TalkTexts.passengerMessage(ride, driver.name, store.settingsNow()), ride.conversationId)
        apply { QueueRules.passengerTold(it, rideId) }
    }

    fun skipNotice(rideId: String) = run(rideId) { apply { QueueRules.noticeSkipped(it, rideId) } }

    fun correctPassenger(rideId: String) = run(rideId) {
        val ride = ride(rideId)
        val driver = ride.driverId?.takeIf { ride.status == RideStatus.ON_ROAD }?.let { driver(it) }
        val text = if (driver == null) {
            TalkTexts.correctionMessage(ride, store.settingsNow())
        } else {
            TalkTexts.passengerMessage(ride, driver.name, store.settingsNow())
        }
        openChat(context, db, ride.passengerPhone, text, ride.conversationId)
    }

    fun corrected(rideId: String) = run(rideId) { apply { QueueRules.passengerTold(it, rideId) } }

    fun arrived(driverId: String) = run(driverId) { apply { QueueRules.arrived(it, driverId, now()) } }
    fun left(driverId: String) = run(driverId) { apply { QueueRules.left(it, driverId, now()) } }
    fun passTurn(driverId: String) = run(driverId) { apply { QueueRules.passTurn(it, driverId) } }
    fun moveTo(driverId: String, place: Int) = run(driverId) { apply { QueueRules.moveTo(it, driverId, place) } }
    fun archive(driverId: String, onDone: () -> Unit) = run(driverId) {
        apply { QueueRules.archive(it, driverId, now()) }
        onDone()
    }

    fun saveDriver(id: String?, name: String, phone: String, arriving: Boolean = false) = run(id ?: "novo-motoqueiro") {
        finishDespiteRotation {
            val saved = store.saveDriver(id, name, phone) ?: throw FeedbackNotice(MAINTENANCE_MESSAGE)
            if (arriving) apply { QueueRules.arrived(it, saved, now()) }
        }
    }

    fun receiveFee(driverId: String, cents: Long) = run(driverId) { finishDespiteRotation { store.receiveFee(driverId, today(), cents) } }
    fun undoFee(driverId: String) = run(driverId) { finishDespiteRotation { store.undoFee(driverId, today()) } }
    private suspend fun today(): String = Instant.ofEpochMilli(now()).atZone(baseZone(db)).toLocalDate().toString()

    /** [onDone] recebe as corridas gravadas por esta chave, também no segundo toque. */
    fun create(request: RideRequest, onDone: (List<Ride>) -> Unit) = run(request.groupKey) {
        finishDespiteRotation { store.create(request) }
        onDone(db.rides().group(request.groupKey).map { it.toRide() })
    }

    fun editRide(rideId: String, pickup: String, dropoff: String, priceCents: Long?, agreed: AgreedWhen? = null) = run(rideId) {
        settle(finishDespiteRotation { store.editRide(rideId, pickup, dropoff, priceCents, agreed) })
    }

    fun write(key: String, onDone: () -> Unit = {}, block: suspend (RideStore) -> Boolean) = run(key) {
        saved(finishDespiteRotation { block(store) })
        onDone()
    }

    fun call(phone: String) = run("telefone") { dial(context, phone) }

    fun chat(phone: String, conversationId: String?) = run("conversa") { openChat(context, db, phone, "", conversationId) }
}
