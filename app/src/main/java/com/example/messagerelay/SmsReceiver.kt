package com.example.messagerelay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val store = RelayStore(context)
        if (!store.isRunning()) return
        val messages = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }
            .getOrDefault(emptyArray<android.telephony.SmsMessage>())
        if (messages.isEmpty()) return
        val grouped = messages.groupBy { it.originatingAddress.orEmpty() }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val rules = store.rules()
                grouped.forEach { (sender, parts) ->
                    val body = parts.joinToString("") { it.messageBody.orEmpty() }
                    coroutineScope {
                        rules.filter { it.matches(SourceType.SMS, sender, body) }
                            .map { rule ->
                                async {
                                    RelayDispatcher.forward(
                                        context.applicationContext, store, rule, SourceType.SMS, sender, body
                                    )
                                }
                            }
                            .awaitAll()
                        }
                    }
            } finally {
                pending.finish()
            }
        }
    }
}
