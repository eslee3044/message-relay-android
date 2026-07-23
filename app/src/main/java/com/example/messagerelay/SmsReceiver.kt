package com.example.messagerelay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val store = RelayStore(context)
        if (!store.isRunning()) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        val grouped = messages.groupBy { it.originatingAddress.orEmpty() }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            grouped.forEach { (sender, parts) ->
                val body = parts.joinToString("") { it.messageBody.orEmpty() }
                store.rules()
                    .filter { it.matches(SourceType.SMS, sender, body) }
                    .forEach {
                        RelayDispatcher.forward(
                            context, store, it, SourceType.SMS, sender, body
                        )
                    }
            }
            pending.finish()
        }
    }
}
