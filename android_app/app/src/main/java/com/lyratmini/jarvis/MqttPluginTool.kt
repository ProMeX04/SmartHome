package com.lyratmini.jarvis

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class MqttPluginToolType {
    PUBLISH,
    READ_LATEST,
}

data class MqttPluginParameter(
    val name: String,
    val description: String,
    val enumValues: List<String> = emptyList(),
)

data class MqttPluginToolConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String,
    val type: MqttPluginToolType,
    val topic: String,
    val payloadTemplate: String = "",
    val parameters: List<MqttPluginParameter> = emptyList(),
    val enabled: Boolean = true,
) {
    val safeToolName: String
        get() = name.normalizedToolName()
}

fun String.normalizedToolName(): String {
    val normalized = trim().lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_')
    return normalized.ifBlank { "mqtt_tool" }
}

fun MqttPluginToolConfig.toJson(): JSONObject {
    return JSONObject()
        .put("id", id)
        .put("name", name)
        .put("description", description)
        .put("type", type.name)
        .put("topic", topic)
        .put("payloadTemplate", payloadTemplate)
        .put("enabled", enabled)
        .put(
            "parameters",
            JSONArray().apply {
                parameters.forEach { parameter ->
                    put(
                        JSONObject()
                            .put("name", parameter.name)
                            .put("description", parameter.description)
                            .put("enumValues", JSONArray(parameter.enumValues))
                    )
                }
            }
        )
}

fun JSONObject.toMqttPluginToolConfig(): MqttPluginToolConfig {
    val paramsJson = optJSONArray("parameters") ?: JSONArray()
    val params = buildList {
        for (index in 0 until paramsJson.length()) {
            val item = paramsJson.optJSONObject(index) ?: continue
            val enumJson = item.optJSONArray("enumValues") ?: JSONArray()
            add(
                MqttPluginParameter(
                    name = item.optString("name"),
                    description = item.optString("description"),
                    enumValues = buildList {
                        for (enumIndex in 0 until enumJson.length()) {
                            add(enumJson.optString(enumIndex))
                        }
                    }.filter { it.isNotBlank() },
                )
            )
        }
    }

    return MqttPluginToolConfig(
        id = optString("id", UUID.randomUUID().toString()),
        name = optString("name", "mqtt_tool"),
        description = optString("description"),
        type = runCatching { MqttPluginToolType.valueOf(optString("type")) }.getOrDefault(MqttPluginToolType.PUBLISH),
        topic = optString("topic"),
        payloadTemplate = optString("payloadTemplate"),
        parameters = params,
        enabled = optBoolean("enabled", true),
    )
}

fun renderTemplate(template: String, args: Map<String, String>): String {
    return args.entries.fold(template) { current, (key, value) ->
        current.replace("{$key}", value)
    }
}

fun firebaseArgsToStrings(args: Map<String, kotlinx.serialization.json.JsonElement>): Map<String, String> {
    return args.mapValues { (_, value) -> value.jsonPrimitive.content }
}
