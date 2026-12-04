package com.example.messagerelay

import org.json.JSONObject
import java.util.UUID

enum class TargetType { SMS, WEBHOOK }
enum class SourceType { SMS, NOTIFICATION }

data class RelayRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val sourceType: SourceType = SourceType.SMS,
    val senderContains: String = "",
    val exactSmsSender: Boolean = false,
    val bodyContains: String = "",
    val targetType: TargetType,
    val target: String,
    val enabled: Boolean = true
) {
    fun matches(source: SourceType, sender: String, body: String) =
        enabled && sourceType == source &&
        senderMatches(source, sender) &&
        (bodyContains.isBlank() || body.contains(bodyContains, true))

    private fun senderMatches(source: SourceType, sender: String): Boolean {
        if (senderContains.isBlank()) return true
        if (source != SourceType.SMS || !exactSmsSender) {
            return sender.contains(senderContains, ignoreCase = true)
        }

        val expected = normalizePhoneNumber(senderContains)
        val actual = normalizePhoneNumber(sender)
        return if (expected.isNotBlank() && actual.isNotBlank()) {
            expected == actual
        } else {
            sender.equals(senderContains, ignoreCase = true)
        }
    }

    fun json() = JSONObject().apply {
        put("id", id); put("name", name); put("source", sourceType.name)
        put("sender", senderContains); put("exactSmsSender", exactSmsSender)
        put("body", bodyContains)
        put("type", targetType.name); put("target", target); put("enabled", enabled)
    }
    companion object {
        fun from(o: JSONObject) = RelayRule(
            id = o.getString("id"),
            name = o.getString("name"),
            sourceType = runCatching {
                SourceType.valueOf(o.optString("source", SourceType.SMS.name))
            }.getOrDefault(SourceType.SMS),
            senderContains = o.optString("sender"),
            exactSmsSender = o.optBoolean("exactSmsSender", false),
            bodyContains = o.optString("body"),
            targetType = TargetType.valueOf(o.getString("type")),
            target = o.getString("target"),
            enabled = o.optBoolean("enabled", true)
        )
    }
}

private fun normalizePhoneNumber(value: String): String {
    val digits = value.filter(Char::isDigit)
    return when {
        digits.startsWith("0082") -> "0${digits.drop(4)}"
        digits.startsWith("82") -> "0${digits.drop(2)}"
        else -> digits
    }
}

data class RelayLog(val time: Long, val ruleName: String, val sender: String, val success: Boolean, val detail: String) {
    fun json() = JSONObject().apply { put("time", time); put("rule", ruleName); put("sender", sender); put("success", success); put("detail", detail) }
    companion object { fun from(o: JSONObject) = RelayLog(o.getLong("time"), o.getString("rule"), o.getString("sender"), o.getBoolean("success"), o.getString("detail")) }
}

fun RelayRule.isValid(): Boolean = when {
    name.isBlank() || target.isBlank() -> false
    sourceType == SourceType.SMS && exactSmsSender && normalizePhoneNumber(senderContains).length < 7 -> false
    targetType == TargetType.SMS && normalizePhoneNumber(target).length < 7 -> false
    targetType == TargetType.WEBHOOK && !isValidHttpsUrl(target) -> false
    else -> true
}

private fun isValidHttpsUrl(value: String): Boolean = runCatching {
    val uri = java.net.URI(value.trim())
    uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
}.getOrDefault(false)
