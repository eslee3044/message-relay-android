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
    val bodyContains: String = "",
    val targetType: TargetType,
    val target: String,
    val enabled: Boolean = true
) {
    fun matches(source: SourceType, sender: String, body: String) =
        enabled && sourceType == source &&
        (senderContains.isBlank() || sender.contains(senderContains, true)) &&
        (bodyContains.isBlank() || body.contains(bodyContains, true))

    fun json() = JSONObject().apply {
        put("id", id); put("name", name); put("source", sourceType.name)
        put("sender", senderContains); put("body", bodyContains)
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
            bodyContains = o.optString("body"),
            targetType = TargetType.valueOf(o.getString("type")),
            target = o.getString("target"),
            enabled = o.optBoolean("enabled", true)
        )
    }
}

data class RelayLog(val time: Long, val ruleName: String, val sender: String, val success: Boolean, val detail: String) {
    fun json() = JSONObject().apply { put("time", time); put("rule", ruleName); put("sender", sender); put("success", success); put("detail", detail) }
    companion object { fun from(o: JSONObject) = RelayLog(o.getLong("time"), o.getString("rule"), o.getString("sender"), o.getBoolean("success"), o.getString("detail")) }
}
