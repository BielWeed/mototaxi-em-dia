package com.barberflow.app.mototaxi.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import com.barberflow.app.clientes.waMeDigits
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.ManualNotifyEcho
import com.barberflow.app.messaging.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.messaging.isWhatsAppBusinessInstalled
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val WHATSAPP_MISSING_MESSAGE = "WhatsApp Business não encontrado neste celular."
internal const val WHATSAPP_BLOCKED_MESSAGE = "Não foi possível abrir o WhatsApp Business neste celular."
internal const val DIAL_FAILED_MESSAGE = "Não foi possível abrir o telefone neste celular."

/** Abrir não é enviar: quem toca em "enviar" é a secretária, no WhatsApp. */
internal enum class ChatOpened { CHAT, CHOOSE_CONTACT }

/**
 * Abre a conversa com o texto pronto. Sem número, o WhatsApp abre a escolha do contato.
 * [conversationId]: conversa que o robô atende; o texto fica anotado antes, senão ele acharia que a secretária assumiu e se calaria.
 */
internal suspend fun openChat(context: Context, db: AppDatabase, phone: String, text: String, conversationId: String? = null): ChatOpened {
    if (!isWhatsAppBusinessInstalled(context)) throw FeedbackNotice(WHATSAPP_MISSING_MESSAGE)
    val binding = conversationId?.let { db.dao().messagingBinding(it) }
    if (binding != null && text.isNotBlank()) {
        try {
            finishDespiteRotation { ManualNotifyEcho.record(db, binding.conversationId, text) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Sem a anotação o robô só pausa esta conversa por um tempo; a mensagem importa mais.
        }
    }
    // A conversa em que a corrida foi pedida vale mais que o cadastro: quem tem dois números receberia no outro.
    val digits = binding?.detectedPhone?.let { waMeDigits("+" + it.trimStart('+')) } ?: waMeDigits(phone)
    return withContext(Dispatchers.Main.immediate) { launchChat(context, digits, text) }
}

private fun launchChat(context: Context, digits: String?, text: String): ChatOpened {
    if (digits != null) {
        val query = if (text.isBlank()) "" else "?text=${Uri.encode(text)}"
        val chat = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits$query")).setPackage(WHATSAPP_BUSINESS_PACKAGE)
        if (start(context, chat)) return ChatOpened.CHAT
    }
    val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(WHATSAPP_BUSINESS_PACKAGE)
    if (text.isNotBlank() && start(context, share)) return ChatOpened.CHOOSE_CONTACT
    throw FeedbackNotice(WHATSAPP_BLOCKED_MESSAGE)
}

/** Abre o discador com o número; quem liga é a secretária. */
internal fun dial(context: Context, phone: String) {
    if (!start(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null)))) throw FeedbackNotice(DIAL_FAILED_MESSAGE)
}

private fun start(context: Context, intent: Intent): Boolean {
    if (context.findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
