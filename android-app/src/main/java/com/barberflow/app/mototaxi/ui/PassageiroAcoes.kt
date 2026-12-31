package com.barberflow.app.mototaxi.ui

import android.content.Context
import androidx.room.withTransaction
import com.barberflow.app.clientes.clientPhoneErrorText
import com.barberflow.app.clientes.isValidClientPhone
import com.barberflow.app.clientesconversas.ClientesAcoes
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.BlindWindowNotice
import com.barberflow.app.messaging.CLIENT_LINKED_ELSEWHERE_MESSAGE
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.ReturnToRobotResult
import com.barberflow.app.messaging.RideAlerts
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.app.messaging.recordUnsentConfirmationWarning
import com.barberflow.app.mototaxi.data.EraseOutcome
import com.barberflow.app.mototaxi.data.MAINTENANCE_MESSAGE
import com.barberflow.app.mototaxi.data.erasePassenger
import com.barberflow.app.mototaxi.data.openRidesOf
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import kotlinx.coroutines.CancellationException

private const val PASSENGER_GONE = "Este passageiro não está mais na lista."
private const val PASSENGER_HAS_OPEN_RIDE = "Este passageiro tem corrida aberta. Termine ou cancele a corrida e apague depois."

/** O que a secretária muda num passageiro. Os avisos dele na bandeja do celular só saem depois de gravar. */
internal class PassageiroAcoes(private val db: AppDatabase, private val context: Context) {
    private val alerts = StoreRequestAlerts(context)
    private val onCancelled: suspend (String?, List<OutboxEntity>) -> Unit =
        { clientId, confirmations -> recordUnsentConfirmationWarning(db, MessagingSettings(context), clientId, confirmations) }

    /** Lê e grava na mesma transação: o robô pode ter aprendido o endereço enquanto a janela estava aberta. */
    private suspend fun edit(id: String, change: (ClientEntity) -> ClientEntity) {
        val saved = finishDespiteRotation {
            DataMaintenanceLock.withProcessingIfIdle {
                db.withTransaction {
                    val client = db.passengers().client(id)?.takeIf { it.anonymizedAt == null } ?: throw FeedbackNotice(PASSENGER_GONE)
                    db.dao().saveClient(change(client))
                }
            }
        }
        if (saved == null) throw FeedbackNotice(MAINTENANCE_MESSAGE)
    }

    suspend fun contact(id: String, name: String, phone: String) {
        if (phone.isNotBlank() && !isValidClientPhone(phone)) throw FeedbackNotice(clientPhoneErrorText(phone))
        edit(id) { it.copy(name = name.trim(), phone = phone.trim(), nameConfirmed = true) }
    }

    /** O preço usa o lugar guardado junto do endereço: endereço digitado à mão perde o lugar antigo. */
    suspend fun address(id: String, address: String) =
        edit(id) { it.copy(savedAddress = address.trim().ifBlank { null }, savedNeighborhoodId = null) }

    /** Desligado, só a secretária responde esta pessoa. Vale para todas as conversas dela. */
    suspend fun robotAnswers(id: String, answers: Boolean) {
        val conversations = db.clientesDao().bindingsOfClientAll(id).map { it.conversationId }
        val acoes = ClientesAcoes(db, onLeftWaiting = { alerts.ownerReturned(it) }, onCancelledConfirmations = onCancelled)
        if (answers) acoes.desbloquear(conversations, System.currentTimeMillis()) else acoes.bloquearComFotos(conversations)
    }

    /** "Já respondi": o robô volta a atender esta conversa. */
    suspend fun answered(conversationId: String) {
        val bindings = ConversationBindings(db, onLeftWaiting = { alerts.ownerReturned(it) }, onLabelBlockedConfirmations = onCancelled)
        when (finishDespiteRotation { bindings.returnToRobot(conversationId, requireWaitingForStore = true) }) {
            ReturnToRobotResult.RETURNED, ReturnToRobotResult.NOT_WAITING -> Unit
            ReturnToRobotResult.CLIENT_LINKED_ELSEWHERE -> throw FeedbackNotice(CLIENT_LINKED_ELSEWHERE_MESSAGE)
            ReturnToRobotResult.MAINTENANCE -> throw FeedbackNotice(MAINTENANCE_MESSAGE)
            ReturnToRobotResult.FAILED -> throw FeedbackNotice(ACTION_FAILED_MESSAGE)
        }
    }

    /** `null` = já estava apagado. */
    suspend fun erase(id: String): EraseOutcome? = finishDespiteRotation {
        // Ordem canônica: trava das mensagens, transação do banco, e só então os avisos da bandeja.
        DataMaintenanceLock.withProcessingLock {
            val client = db.passengers().client(id) ?: throw FeedbackNotice(PASSENGER_GONE)
            if (client.anonymizedAt != null) return@withProcessingLock null
            // A base ainda precisa do nome e do endereço, e o robô não pode negar uma corrida que está na rua.
            if (openRidesOf(db, client).isNotEmpty()) throw FeedbackNotice(PASSENGER_HAS_OPEN_RIDE)
            val outcome = erasePassenger(db, id, System.currentTimeMillis(), byOwner = true)
            // A espera acabou junto com a sessão, e o aviso na bandeja ainda traria o nome de quem foi apagado.
            outcome.boundConversationIds.forEach { alerts.ownerReturned(it) }
            RideAlerts.cancelForGroups(context, outcome.rideGroups)
            BlindWindowNotice(context).removeConversations(outcome.exclusiveConversationIds)
            try {
                MessagingSettings(context).clearErasedClientData(clientIds = listOf(id), conversationIds = outcome.exclusiveConversationIds)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // O banco já apagou: falha ao limpar preferências não pode parecer erro da ação.
            }
            outcome
        }
    }
}
