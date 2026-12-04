package com.example.messagerelay

import android.content.Context
import android.telephony.SmsManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

object RelayDispatcher {
    private val httpClient = OkHttpClient.Builder()
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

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
                    require(rule.target.filter(Char::isDigit).length >= 7) { "Invalid recipient phone number" }
                    val manager = context.getSystemService(SmsManager::class.java)
                        ?: error("SMS service is unavailable")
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
                    val uri = URI(rule.target.trim())
                    require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
                        "Webhook must be a valid HTTPS URL"
                    }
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
        val failure = result.exceptionOrNull()
        store.addLog(
            RelayLog(
                time = System.currentTimeMillis(),
                ruleName = rule.name,
                sender = sender,
                success = failure == null,
                detail = if (failure != null) {
                    failure.message?.takeIf { it.isNotBlank() } ?: "전달 실패"
                } else if (rule.targetType == TargetType.SMS) {
                    "SMS 전송 요청 접수"
                } else {
                    "웹훅 전달 완료"
                }
            )
        )
    }
}
