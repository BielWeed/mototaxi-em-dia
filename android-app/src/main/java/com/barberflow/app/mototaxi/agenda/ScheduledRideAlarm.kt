package com.barberflow.app.mototaxi.agenda

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.messaging.RideNoticeKind
import com.barberflow.app.messaging.deliverRideNotice
import com.barberflow.app.mototaxi.data.RideStore
import com.mototaxiemdia.core.QueueResult
import com.mototaxiemdia.core.QueueRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Corrida com hora marcada: um alarme só, sempre o da próxima. Quando ele toca, a corrida entra em "Precisando de moto" e o celular
 * avisa. Perdeu a hora (celular desligado, relógio mudado)? A conta é refeita ao ligar, ao abrir o app e ao gravar corrida.
 */
internal object ScheduledRideAlarm {
    private const val TAG = "ScheduledRideAlarm"
    private const val REQUEST_CODE = 7107
    private const val RETRY_MS = 60_000L

    /** Com o app aberto: refaz a conta a cada corrida marcada, cancelada ou mudança do tempo de aviso. */
    suspend fun watch(context: Context, db: AppDatabase) {
        val app = context.applicationContext
        combine(db.rides().scheduledFlow(), RideStore(db).settings.map { it.scheduledAlertMinutes }) { rides, minutes ->
            rides.map { it.id to it.scheduledAt } to minutes
        }.distinctUntilChanged().collect { refresh(app, db) }
    }

    /**
     * Solta o que já está na hora e marca o alarme da próxima. Nunca lança.
     * A vez é a MESMA trava do robô e dos botões, e não uma própria: o robô chama isto segurando a dele, e duas travas em ordem
     * trocada congelariam os dois lados. Durante cópia ou restauração, tenta de novo daqui a pouco.
     */
    suspend fun refresh(context: Context, db: AppDatabase, now: Long = System.currentTimeMillis()) {
        try {
            DataMaintenanceLock.withProcessingIfIdleOrReentrant { refreshInTurn(context, db, now) } ?: arm(context, now + RETRY_MS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "não consegui refazer o alarme das corridas marcadas: ${error.javaClass.simpleName}")
        }
    }

    private suspend fun refreshInTurn(context: Context, db: AppDatabase, now: Long) {
        val store = RideStore(db)
        val lead = store.settingsNow().scheduledAlertMinutes * 60_000L
        var retry = false
        for (ride in db.rides().scheduled().filter { (it.scheduledAt ?: 0L) - lead <= now }) {
            when (store.act { QueueRules.due(it, ride.id) }) {
                is QueueResult.Ok -> deliverRideNotice(context, db, ride.groupKey, RideNoticeKind.DUE)
                is QueueResult.Refused -> retry = true
                QueueResult.AlreadyDone -> Unit
            }
        }
        val next = db.rides().scheduled().minOfOrNull { (it.scheduledAt ?: 0L) - lead }
        arm(context, if (retry) now + RETRY_MS else next)
    }

    private fun arm(context: Context, at: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            context, REQUEST_CODE, Intent(context, ScheduledRideReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) return alarms.cancel(pending)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }
}

/** Alarme próprio, celular que ligou, app atualizado e relógio mudado. Não exportado. */
class ScheduledRideReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ScheduledRideAlarm.refresh(context.applicationContext, AppDatabase.open(context.applicationContext))
            } finally {
                pending.finish()
            }
        }
    }
}
