package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.mototaxi.agenda.ScheduledRideAlarm
import com.barberflow.app.mototaxi.data.BASE_ZONE
import com.barberflow.app.mototaxi.data.baseZone
import com.barberflow.app.mototaxi.data.toRide
import com.barberflow.app.ui.shell.MainTab
import com.mototaxiemdia.core.Ride
import com.mototaxiemdia.core.RideKind
import com.mototaxiemdia.core.RideStatus
import com.mototaxiemdia.core.TalkTexts
import com.mototaxiemdia.core.needsWhen
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class RideNoticeKind(val tag: String) { NEW("nova"), CANCELLED("cancelada"), DUE("hora") }

/** Tudo que o aviso de corrida precisa para ser escrito. Separado do banco para o texto ser testado sozinho. */
internal data class RideNotice(
    val kind: RideNoticeKind,
    val groupKey: String,
    val title: String,
    val text: String,
)

/**
 * Aviso no celular de corrida nova, cancelada pelo passageiro ou com a hora chegando. Uma notificação por grupo e por tipo: a mesma
 * repetida substitui a si mesma e não toca de novo. Na tela bloqueada não aparece nome nem endereço. Nunca lança.
 */
internal class RideAlerts(
    context: Context,
    private val notifier: ((String?, Int, Notification) -> Unit)? = null,
) {
    private val context: Context = context.applicationContext ?: context

    fun raise(notice: RideNotice): Boolean = try {
        if (!RobotAlerts.canPost(context)) {
            false
        } else {
            ensureChannel()
            // Canal desligado: o Android descarta o aviso sem erro, então não é "avisei".
            if (RobotAlerts.isChannelBlocked(context, CHANNEL_ID)) {
                false
            } else {
                val tag = tagFor(notice.kind, notice.groupKey)
                val notification = build(notice, tag)
                notifier?.invoke(tag, NOTIFICATION_ID, notification)
                    ?: checkNotNull(context.getSystemService(NotificationManager::class.java)).notify(tag, NOTIFICATION_ID, notification)
                true
            }
        }
    } catch (error: Exception) {
        Log.w(TAG, "aviso de corrida não saiu: ${error.javaClass.simpleName}")
        false
    }

    private fun build(notice: RideNotice, tag: String): Notification {
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID * 31 + tag.hashCode(),
            MainActivity.openTabIntent(context, MainTab.BASE, Uri.Builder().scheme("mototaxiemdia").authority("corrida").appendPath(tag).build()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val generic = NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(R.drawable.ic_stat_robo).setContentTitle(publicTitle(notice.kind)).build()
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_robo)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(generic)
            .setCategory(if (notice.kind == RideNoticeKind.CANCELLED) NotificationCompat.CATEGORY_EVENT else AvisosComSom.categoriaPedidoNovo(context))
            .noGrupoDosAvisos()
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
    }

    private fun ensureChannel() {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                description = "Avisa quando entra corrida, quando uma é cancelada e quando chega a hora marcada."
            },
        )
    }

    companion object {
        private const val TAG = "RideAlerts"
        const val CHANNEL_ID = "corridas"
        const val CHANNEL_NAME = "Corridas"
        const val NOTIFICATION_ID = 7106

        fun tagFor(kind: RideNoticeKind, groupKey: String): String = "${kind.tag}:$groupKey"

        fun publicTitle(kind: RideNoticeKind): String = when (kind) {
            RideNoticeKind.NEW -> "Corrida nova"
            RideNoticeKind.CANCELLED -> "Corrida cancelada"
            RideNoticeKind.DUE -> "Está chegando a hora de uma corrida"
        }

        /** Tira da bandeja tudo destas corridas. Nunca lança. */
        fun cancelForGroups(context: Context, groupKeys: Collection<String>) {
            try {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                for (key in groupKeys.toSet()) RideNoticeKind.entries.forEach { manager.cancel(tagFor(it, key), NOTIFICATION_ID) }
            } catch (error: Exception) {
                Log.w(TAG, "não consegui limpar os avisos de corrida: ${error.javaClass.simpleName}")
            }
        }

        internal fun notice(kind: RideNoticeKind, rides: List<Ride>, zone: ZoneId = BASE_ZONE): RideNotice {
            val ride = rides.first()
            val who = ride.passengerName.trim().ifBlank { "Passageiro" }
            val what = if (ride.kind == RideKind.PARCEL) "encomenda" else if (rides.size > 1) "${rides.size} motos" else "corrida"
            val at = ride.scheduledAt?.let { WHEN.format(Instant.ofEpochMilli(it).atZone(zone)) }
            val title = when (kind) {
                RideNoticeKind.NEW -> if (ride.needsWhen) "Combine o dia e o valor com $who" else if (ride.status == RideStatus.QUOTE) "Combine o valor com $who" else "Nova $what de $who".replace("Nova ${rides.size} motos", "${rides.size} motos")
                RideNoticeKind.CANCELLED -> if (ride.status == RideStatus.CANCELLED) "$who cancelou" else "$who desistiu, e o motoqueiro já foi chamado"
                RideNoticeKind.DUE -> "$who, às ${HOUR.format(Instant.ofEpochMilli(ride.scheduledAt ?: ride.createdAt).atZone(zone))}"
            }
            val price = ride.priceCents?.let { TalkTexts.money(it) } ?: "Valor a combinar"
            val text = listOfNotNull(at.takeIf { kind != RideNoticeKind.DUE }, "${ride.pickup} para ${ride.dropoff}", price).joinToString(". ")
            return RideNotice(kind, ride.groupKey, title, text)
        }

        private val HOUR = DateTimeFormatter.ofPattern("HH:mm")
        private val WHEN = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm")
    }
}

/** Lê o que está gravado AGORA e avisa só o que ainda é verdade. Passageiro apagado nunca vai para a bandeja. */
internal suspend fun deliverRideNotice(context: Context, db: AppDatabase, groupKey: String, kind: RideNoticeKind) {
    DataMaintenanceLock.withProcessingIfIdleOrReentrant {
        val still = when (kind) {
            RideNoticeKind.NEW -> setOf(RideStatus.WAITING, RideStatus.QUOTE, RideStatus.SCHEDULED)
            RideNoticeKind.CANCELLED -> setOf(RideStatus.CANCELLED)
            RideNoticeKind.DUE -> setOf(RideStatus.WAITING, RideStatus.SCHEDULED)
        }
        val rides = db.rides().group(groupKey).map { it.toRide() }.filter { it.status in still || (kind == RideNoticeKind.CANCELLED && it.cancelAskedAt != null) }
            .sortedByDescending { it.cancelAskedAt != null }
        val passenger = rides.firstOrNull()?.passengerId
        val erased = passenger != null && db.passengers().client(passenger)?.anonymizedAt != null
        if (rides.isEmpty() || (erased && kind != RideNoticeKind.DUE)) return@withProcessingIfIdleOrReentrant
        val notice = RideAlerts.notice(kind, rides, baseZone(db))
        // A hora marcada continua valendo: avisa pelo número da corrida, sem nada da pessoa.
        val safe = if (erased) notice.copy(title = notice.title.replaceBefore(", às ", "Corrida ${rides.first().number}"), text = "Abra o app para ver a corrida.") else notice
        RideAlerts(context).raise(safe)
    }
    // O robô marcou ou cancelou uma corrida com hora: o app pode estar fechado, e o alarme precisa mudar agora.
    if (kind != RideNoticeKind.DUE) ScheduledRideAlarm.refresh(context, db)
}
