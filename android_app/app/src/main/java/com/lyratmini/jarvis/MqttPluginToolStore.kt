package com.lyratmini.jarvis

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

private const val MQTT_PLUGIN_PREFS_NAME = "mqtt_plugin_tools"
private const val MQTT_PLUGIN_CONFIGS_KEY = "configs"
private const val MQTT_PLUGIN_SEEDED_KEY = "seeded_defaults"

class MqttPluginToolStore(context: Context) {
    private val prefs = context.getSharedPreferences(MQTT_PLUGIN_PREFS_NAME, Context.MODE_PRIVATE)
    private val _configs = MutableStateFlow(loadOrSeed())
    val configs: StateFlow<List<MqttPluginToolConfig>> = _configs

    fun enabledConfigs(): List<MqttPluginToolConfig> = _configs.value.filter { it.enabled }

    fun upsert(config: MqttPluginToolConfig) {
        val normalizedConfig = config.copy(name = config.safeToolName)
        val next = _configs.value.filterNot { it.id == normalizedConfig.id } + normalizedConfig
        save(next)
    }

    fun delete(id: String) {
        save(_configs.value.filterNot { it.id == id })
    }

    private fun loadOrSeed(): List<MqttPluginToolConfig> {
        val stored = prefs.getString(MQTT_PLUGIN_CONFIGS_KEY, null)
        val loaded = stored?.let(::parseConfigs).orEmpty()
        if (loaded.isNotEmpty() || prefs.getBoolean(MQTT_PLUGIN_SEEDED_KEY, false)) return loaded

        val defaults = defaultConfigs()
        saveToPrefs(defaults)
        prefs.edit().putBoolean(MQTT_PLUGIN_SEEDED_KEY, true).apply()
        return defaults
    }

    private fun save(configs: List<MqttPluginToolConfig>) {
        _configs.value = configs
        saveToPrefs(configs)
    }

    private fun saveToPrefs(configs: List<MqttPluginToolConfig>) {
        val json = JSONArray().apply {
            configs.forEach { put(it.toJson()) }
        }
        prefs.edit().putString(MQTT_PLUGIN_CONFIGS_KEY, json.toString()).apply()
    }

    private fun parseConfigs(raw: String): List<MqttPluginToolConfig> {
        return runCatching {
            val json = JSONArray(raw)
            buildList {
                for (index in 0 until json.length()) {
                    val item = json.optJSONObject(index) ?: continue
                    add(item.toMqttPluginToolConfig())
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun defaultConfigs(): List<MqttPluginToolConfig> {
        return listOf(
            MqttPluginToolConfig(
                name = "control_device",
                description = "Dieu khien thiet bi nha thong minh qua MQTT.",
                type = MqttPluginToolType.PUBLISH,
                topic = "lyratmini/device/{device_id}/command",
                payloadTemplate = "{\"command\":\"{command}\"}",
                parameters = listOf(
                    MqttPluginParameter(
                        name = "device_id",
                        description = "Thiet bi can dieu khien",
                        enumValues = listOf("bedroom_light", "living_room_light", "porch_light", "bedroom_fan", "living_room_fan", "window", "buzzer", "all"),
                    ),
                    MqttPluginParameter(
                        name = "command",
                        description = "Lenh dieu khien",
                        enumValues = listOf("on", "off", "toggle", "blink", "open", "close", "beep"),
                    ),
                ),
            ),
            MqttPluginToolConfig(
                name = "read_sensor",
                description = "Lay nhiet do va do am moi nhat tu cam bien.",
                type = MqttPluginToolType.READ_LATEST,
                topic = "device/sensor",
                parameters = emptyList(),
            ),
        )
    }
}
