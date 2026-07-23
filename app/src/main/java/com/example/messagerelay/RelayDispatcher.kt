package com.example.messagerelay

import android.content.Context
import android.telephony.SmsManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

object RelayDispatcher {
    private val httpClient = OkHttpClient()

    fun forward(
        context: Context,
        store: RelayStore,
        rule: RelayRule,
        source: SourceType,
        sender: String,
        body: String
    ) {
        val result = runCatching {
            when (rule.targetType) {
                TargetType.SMS -> {
                    val manager = context.getSystemService(SmsManager::class.java)
                    val text = "[$sender]\n$body"
                    manager.sendMultipartTextMessage(
                        rule.target,
                        null,
                        manager.divideMessage(text),
                        null,
                        null
                    )
                }
                TargetType.WEBHOOK -> {
                    val payload = JSONObject()
                        .put("source", source.name.lowercase())
                        .put("sender", sender)
                        .put("message", body)
                        .put("receivedAt", System.currentTimeMillis())
                        .toString()
                    val request = Request.Builder()
                        .url(rule.target)
                        .post(payload.toRequestBody("application/json".toMediaType()))
                        .build()
                    httpClient.newCall(request).execute().use {
                        if (!it.isSuccessful) error("HTTP ${it.code}")
                    }
                }
            }
        }
        store.addLog(
            RelayLog(
                time = System.currentTimeMillis(),
                ruleName = rule.name,
                sender = sender,
                success = result.isSuccess,
                detail = result.exceptionOrNull()?.message ?: "전달 완료"
            )
        )
    }
}
