package com.example.messagerelay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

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
                store.rules().filter { it.matches(sender, body) }.forEach { forward(context, store, it, sender, body) }
            }
            pending.finish()
        }
    }

    private fun forward(context: Context, store: RelayStore, rule: RelayRule, sender: String, body: String) {
        val result = runCatching {
            when (rule.targetType) {
                TargetType.SMS -> {
                    val manager = context.getSystemService(SmsManager::class.java)
                    val text = "[$sender]\n$body"
                    manager.sendMultipartTextMessage(rule.target, null, manager.divideMessage(text), null, null)
                }
                TargetType.WEBHOOK -> {
                    val payload = JSONObject().put("sender", sender).put("message", body).put("receivedAt", System.currentTimeMillis()).toString()
                    val req = Request.Builder().url(rule.target).post(payload.toRequestBody("application/json".toMediaType())).build()
                    OkHttpClient().newCall(req).execute().use { if (!it.isSuccessful) error("HTTP ${it.code}") }
                }
            }
        }
        store.addLog(RelayLog(System.currentTimeMillis(), rule.name, sender, result.isSuccess, result.exceptionOrNull()?.message ?: "전달 완료"))
    }
}
