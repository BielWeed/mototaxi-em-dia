package com.barberflow.app.messaging

import android.app.NotificationManager
import android.content.Context
import android.util.Log
import com.barberflow.app.mototaxi.data.baseZone
import com.barberflow.app.clientesconversas.horaCurta
import com.barberflow.app.conversas.safeConversationName
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.CancellationException

/**
 * O que o robô acabou de fazer e o dono precisa saber no celular. É recolhido DENTRO da transação do lote e só entregue
 * depois que ela gravou ([OperationalMessageProcessor]): lote desfeito não avisa, evento repetido não avisa.
 */
sealed interface OwnerNotice {
    /** O cliente desta conversa pediu uma pessoa (a conversa foi para o atendimento da loja). */
    data class StoreRequested(val conversationId: String, val at: Long = System.currentTimeMillis()) : OwnerNotice

    /** O robô parou nesta conversa por não entender o cliente (ninguém pediu a loja). [at] é a hora do lote. */
    data class RobotGaveUp(val conversationId: String, val at: Long = System.currentTimeMillis()) : OwnerNotice

    /**
     * A conversa deixou de esperar a loja (o cliente mandou "0", a pausa de 1 hora acabou sozinha, ou a loja respondeu depois
     * que o robô não entendeu): o aviso sai da bandeja só depois da gravação. Com [resetThrottle] (volta automática depois de
     * 1 hora, resposta da loja) age igual ao "Devolver ao robô" (`ownerReturned`), limpando também a janela de som de 30 min.
     */
    data class LeftWaiting(val conversationId: String, val resetThrottle: Boolean = false) : OwnerNotice

    /** O robô gravou uma corrida nova (só quando ela foi criada de verdade nesta rodada). */
    data class RideCreated(val groupKey: String) : OwnerNotice

    /** O passageiro cancelou antes de o motoqueiro ser chamado. */
    data class RideCancelled(val groupKey: String) : OwnerNotice
}

/** Lê o que falta no banco (já gravado) e entrega o aviso. Nunca lança, para nada daqui derrubar o robô. */
internal object OwnerNoticeDelivery {
    private const val TAG = "OwnerNoticeDelivery"

    suspend fun deliver(context: Context, db: AppDatabase, notice: OwnerNotice) {
        try {
            when (notice) {
                is OwnerNotice.StoreRequested -> deliverStoreRequest(context, db, notice.conversationId, notice.at)
                is OwnerNotice.RobotGaveUp -> deliverRobotGaveUp(context, db, notice.conversationId, notice.at)
                is OwnerNotice.LeftWaiting -> if (notice.resetThrottle) {
                    StoreRequestAlerts(context).ownerReturned(notice.conversationId)
                } else {
                    StoreRequestAlerts(context).cancel(notice.conversationId)
                }
                is OwnerNotice.RideCreated -> deliverRideNotice(context, db, notice.groupKey, RideNoticeKind.NEW)
                is OwnerNotice.RideCancelled -> deliverRideNotice(context, db, notice.groupKey, RideNoticeKind.CANCELLED)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "aviso ao dono não saiu: ${error.javaClass.simpleName}")
        }
    }

    private suspend fun deliverStoreRequest(context: Context, db: AppDatabase, conversationId: String, at: Long) {
        val dao = db.dao()
        val binding = dao.messagingBinding(conversationId) ?: return
        // Devolvida ou bloqueada entre a gravação e agora: o aviso nasceria velho.
        if (!isWaitingForStore(binding, dao.conversation(conversationId))) return
        post(context, db, binding, at, notUnderstoodReturnsAt = null, notUnderstoodReturnsAtEpochMs = null)
    }

    private suspend fun deliverRobotGaveUp(context: Context, db: AppDatabase, conversationId: String, at: Long) {
        val dao = db.dao()
        val binding = dao.messagingBinding(conversationId) ?: return
        // Devolvida, bloqueada ou já respondida pela loja entre a gravação e agora: o aviso nasceria velho.
        val returnsAt = notUnderstoodReturnsAt(binding, dao.conversation(conversationId)) ?: return
        post(
            context,
            db,
            binding,
            at,
            notUnderstoodReturnsAt = horaCurta(returnsAt, baseZone(db)),
            // Hora real da volta: o aviso sai da bandeja sozinho quando o robô volta (ver [StoreRequestAlerts.raise]).
            notUnderstoodReturnsAtEpochMs = returnsAt,
        )
    }

    private suspend fun post(
        context: Context,
        db: AppDatabase,
        binding: ConversationBinding,
        at: Long,
        notUnderstoodReturnsAt: String?,
        notUnderstoodReturnsAtEpochMs: Long?,
    ) {
        val conversationId = binding.conversationId
        val client = binding.clientId?.let { db.dao().client(it) }
        // A mesma regra de nome da tela Conversas: nome confirmado do cadastro, senão o rótulo do contato (nunca o nome provisório).
        // Cliente que alterna "atendente" e "0" não faz o celular do dono tocar sem parar: o aviso TOCA no máximo 1 vez por
        // conversa a cada 30 min. Dentro da janela ele continua aparecendo na bandeja, só que sem som nem vibração.
        val throttle = StoreRequestThrottle(context)
        val rings = throttle.allows(conversationId, at)
        StoreRequestAlerts(context).raise(
            conversationId,
            safeConversationName(binding, client),
            silent = !rings,
            notUnderstoodReturnsAt = notUnderstoodReturnsAt,
            onPosted = {
                if (rings) throttle.record(conversationId, at)
            },
            notUnderstoodReturnsAtEpochMs = notUnderstoodReturnsAtEpochMs,
            nowMs = at,
        )
    }

    /** Apagar os dados ou restaurar uma cópia: nenhum aviso de cliente ou pedido pode ficar na bandeja. Nunca lança. */
    fun cancelAll(context: Context) {
        try {
            StoreRequestThrottle(context).clear()
            BlindWindowNotice(context).clear()
            RobotWatchState(context).clearBlindWindow()
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            for (active in manager.activeNotifications) {
                if (active.id == StoreRequestAlerts.NOTIFICATION_ID ||
                    active.id == RideAlerts.NOTIFICATION_ID ||
                    active.id == BlindWindowNotice.NOTIFICATION_ID
                ) {
                    manager.cancel(active.tag, active.id)
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui limpar os avisos de passageiro: ${error.javaClass.simpleName}")
        }
    }
}

/**
 * Limite de 1 TOQUE do aviso "cliente quer falar com a loja" por conversa a cada 30 minutos (dentro da janela o aviso sai
 * silencioso, mas aparece).
 *
 * Fica em SharedPreferences (não em memória): sobrevive a reinício do serviço, e o app limpo/restaurado zera junto com os
 * dados (ver [OwnerNoticeDelivery.cancelAll]). A chave é o identificador da conversa, que já é um hash e não tem telefone.
 * Só guarda a hora; entradas com mais de 30 min são varridas a cada gravação, então o arquivo nunca cresce.
 */
internal class StoreRequestThrottle(context: Context) {
    private val preferences = (context.applicationContext ?: context).getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun allows(conversationId: String, at: Long): Boolean {
        val last = preferences.getLong(KEY_PREFIX + conversationId, Long.MIN_VALUE)
        // Relógio recuado: o aviso ao dono vale mais que o limite, deixa tocar.
        return last == Long.MIN_VALUE || at < last || at - last >= WINDOW_MS
    }

    fun record(conversationId: String, at: Long) {
        val editor = preferences.edit()
        for ((key, value) in preferences.all) {
            if (key.startsWith(KEY_PREFIX) && value is Long && at - value >= WINDOW_MS) editor.remove(key)
        }
        editor.putLong(KEY_PREFIX + conversationId, at).commit()
    }

    /** O dono devolveu a conversa: o próximo pedido dela volta a tocar. */
    fun forget(conversationId: String) {
        preferences.edit().remove(KEY_PREFIX + conversationId).apply()
    }

    fun clear() {
        preferences.edit().clear().apply()
    }

    companion object {
        const val WINDOW_MS = 30 * 60_000L
        private const val FILE = "store_request_throttle"
        private const val KEY_PREFIX = "last_"
    }
}
