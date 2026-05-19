package com.lyratmini.jarvis

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.json.JSONObject
import java.net.URL
import java.util.UUID

private const val MQTT_TOOL_TAG = "MqttDeviceControlTool"
private val MQTT_HOST = BuildConfig.MQTT_HOST
private val MQTT_PORT = BuildConfig.MQTT_PORT
private val MQTT_USERNAME = BuildConfig.MQTT_USERNAME
private val MQTT_PASSWORD = BuildConfig.MQTT_PASSWORD
private const val BASE_TOPIC = "lyratmini/device"
private const val SENSOR_TOPIC = "device/sensor"
private const val MQTT_PROTOCOL = "ssl"
private const val HANOI_WEATHER_URL = "https://api.open-meteo.com/v1/forecast?latitude=21.0245&longitude=105.8412&current=temperature_2m,relative_humidity_2m"
private const val PUBLIC_WEATHER_TEMPERATURE_OFFSET = 5

data class MqttToolState(
    val connected: Boolean = false,
    val lastCommand: String? = null,
    val lastResult: String? = null,
    val latestTemperature: Double? = null,
    val latestHumidity: Int? = null,
    val latestSensorTimestamp: Long? = null,
    val latestSensorSource: String? = null,
    val error: String? = null,
)

class MqttDeviceControlTool(
    private val scope: CoroutineScope,
    private val pluginStore: MqttPluginToolStore,
) {
    private val _state = MutableStateFlow(MqttToolState())
    val state: StateFlow<MqttToolState> = _state

    private var mqttClient: MqttClient? = null
    private val clientId = "jarvis-${UUID.randomUUID().toString().take(8)}"
    private val latestPluginPayloads = mutableMapOf<String, JSONObject>()

    fun connect() {
        if (mqttClient?.isConnected == true) return

        try {
            val uri = "$MQTT_PROTOCOL://$MQTT_HOST:$MQTT_PORT"
            Log.d(MQTT_TOOL_TAG, "Connecting to HiveMQ Cloud: $uri")

            mqttClient = MqttClient(uri, clientId, null)

            val options = MqttConnectOptions().apply {
                userName = MQTT_USERNAME
                password = MQTT_PASSWORD.toCharArray()
                isAutomaticReconnect = true
                isCleanSession = true
                connectionTimeout = 30
                keepAliveInterval = 60
            }

            mqttClient?.setCallback(object : MqttCallback {
                override fun connectionLost(cause: Throwable?) {
                    Log.e(MQTT_TOOL_TAG, "MQTT connection lost", cause)
                    _state.update { it.copy(connected = false, error = "Connection lost") }
                }

                override fun messageArrived(topic: String?, message: MqttMessage?) {
                    if (topic != null && message != null) {
                        handlePluginReadMessage(topic, message)
                    }
                    if (topic == SENSOR_TOPIC && message != null) {
                        handleSensorMessage(message)
                    }
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) {
                    Log.d(MQTT_TOOL_TAG, "Message delivered")
                }
            })

            mqttClient?.connect(options)
            subscribeReadPlugins()
            _state.update { it.copy(connected = true, error = null) }
            Log.d(MQTT_TOOL_TAG, "MQTT connected successfully")

        } catch (e: Exception) {
            Log.e(MQTT_TOOL_TAG, "MQTT connection failed", e)
            _state.update { it.copy(connected = false, error = e.message) }
        }
    }

    fun disconnect() {
        try {
            mqttClient?.disconnect()
            mqttClient?.close()
            mqttClient = null
            _state.update { it.copy(connected = false) }
            Log.d(MQTT_TOOL_TAG, "MQTT disconnected")
        } catch (e: Exception) {
            Log.e(MQTT_TOOL_TAG, "MQTT disconnect error", e)
        }
    }

    suspend fun sendCommand(deviceId: String, command: String, value: Any? = null): String {
        return withContext(Dispatchers.IO) {
            try {
                val mappedCommand = mapCommand(deviceId, command, value)
                val topic = "$BASE_TOPIC/${mappedCommand.deviceId}/command"
                val payload = buildPayload(mappedCommand.command, mappedCommand.value)

                Log.d(MQTT_TOOL_TAG, "Sending command: device=$deviceId mappedDevice=${mappedCommand.deviceId} command=$command mappedCommand=${mappedCommand.command} value=${mappedCommand.value}")
                Log.d(MQTT_TOOL_TAG, "Topic: $topic, Payload: $payload")

                _state.update { it.copy(lastCommand = "${mappedCommand.deviceId}/${mappedCommand.command}", error = null) }

                val client = mqttClient
                if (client == null || !client.isConnected) {
                    connect()
                    if (mqttClient?.isConnected != true) {
                        val errorMsg = "Khong the ket noi MQTT"
                        _state.update { it.copy(error = errorMsg, lastResult = null) }
                        return@withContext errorMsg
                    }
                }

                val message = MqttMessage(payload.toString().toByteArray()).apply {
                    qos = 1
                }

                mqttClient?.publish(topic, message)

                val resultMsg = "Da gui lenh ${mappedCommand.command} den ${mappedCommand.deviceId} thanh cong"
                _state.update { it.copy(lastResult = resultMsg) }
                Log.d(MQTT_TOOL_TAG, resultMsg)
                resultMsg

            } catch (e: Exception) {
                val errorMsg = "Loi: ${e.message}"
                Log.e(MQTT_TOOL_TAG, "sendCommand failed", e)
                _state.update { it.copy(error = errorMsg, lastResult = null) }
                errorMsg
            }
        }
    }

    fun latestSensorReading(): MqttToolState = _state.value

    suspend fun executePublishPlugin(config: MqttPluginToolConfig, args: Map<String, String>): String {
        return withContext(Dispatchers.IO) {
            try {
                val topic = renderTemplate(config.topic, args)
                val payload = renderTemplate(config.payloadTemplate, args)
                ensureConnected()
                mqttClient?.publish(
                    topic,
                    MqttMessage(payload.toByteArray()).apply { qos = 1 }
                )
                val result = "Da gui lenh MQTT ${config.safeToolName} thanh cong"
                _state.update { it.copy(lastCommand = config.safeToolName, lastResult = result, error = null) }
                result
            } catch (e: Exception) {
                val errorMsg = "Loi MQTT plugin: ${e.message}"
                Log.e(MQTT_TOOL_TAG, "executePublishPlugin failed", e)
                _state.update { it.copy(error = errorMsg, lastResult = null) }
                errorMsg
            }
        }
    }

    suspend fun readLatestPlugin(config: MqttPluginToolConfig): JSONObject? {
        if (config.topic == SENSOR_TOPIC) {
            latestSensorReadingWithFallback()
        }
        return latestPluginPayloads[config.id] ?: latestPluginPayloads[config.topic]
    }

    private fun ensureConnected() {
        val client = mqttClient
        if (client == null || !client.isConnected) {
            connect()
        }
        if (mqttClient?.isConnected != true) error("Khong the ket noi MQTT")
    }

    private fun subscribeReadPlugins() {
        pluginStore.enabledConfigs()
            .filter { it.type == MqttPluginToolType.READ_LATEST }
            .map { it.topic }
            .distinct()
            .forEach { topic ->
                mqttClient?.subscribe(topic, 0)
                Log.d(MQTT_TOOL_TAG, "Subscribed read plugin topic: $topic")
            }
    }

    private fun handlePluginReadMessage(topic: String, message: MqttMessage) {
        val payload = runCatching { JSONObject(String(message.payload)) }.getOrNull() ?: return
        pluginStore.enabledConfigs()
            .filter { it.type == MqttPluginToolType.READ_LATEST && it.topic == topic }
            .forEach { latestPluginPayloads[it.id] = payload }
        latestPluginPayloads[topic] = payload
    }

    suspend fun latestSensorReadingWithFallback(): MqttToolState {
        val current = _state.value
        if (current.latestTemperature != null && current.latestHumidity != null) return current

        return withContext(Dispatchers.IO) {
            try {
                val response = URL(HANOI_WEATHER_URL).readText()
                val currentWeather = JSONObject(response).getJSONObject("current")
                val temperature = currentWeather.getDouble("temperature_2m") - PUBLIC_WEATHER_TEMPERATURE_OFFSET
                val humidity = currentWeather.optInt("relative_humidity_2m")
                _state.update {
                    it.copy(
                        latestTemperature = temperature,
                        latestHumidity = humidity,
                        latestSensorTimestamp = System.currentTimeMillis(),
                        latestSensorSource = "public_weather_hanoi_minus_5c",
                        error = null,
                    )
                }
                _state.value
            } catch (e: Exception) {
                Log.e(MQTT_TOOL_TAG, "Weather fallback failed", e)
                _state.value
            }
        }
    }

    private fun handleSensorMessage(message: MqttMessage) {
        try {
            val payload = String(message.payload)
            val json = JSONObject(payload)
            val temp = json.optDouble("temp", Double.NaN)
            val hum = json.optInt("hum", Int.MIN_VALUE)
            if (!temp.isNaN() && hum != Int.MIN_VALUE) {
                _state.update {
                    it.copy(
                        latestTemperature = temp,
                        latestHumidity = hum,
                        latestSensorTimestamp = System.currentTimeMillis(),
                        latestSensorSource = "dht11",
                        error = null,
                    )
                }
                Log.d(MQTT_TOOL_TAG, "Sensor updated: temp=$temp hum=$hum")
            }
        } catch (e: Exception) {
            Log.e(MQTT_TOOL_TAG, "Sensor parse failed", e)
        }
    }

    private data class MappedCommand(
        val deviceId: String,
        val command: String,
        val value: Any?,
    )

    private fun mapCommand(deviceId: String, command: String, value: Any?): MappedCommand {
        val normalizedDeviceId = deviceId.trim().trim('"', '\'').lowercase()
        val normalizedCommand = command.trim().trim('"', '\'').lowercase()

        return when (normalizedDeviceId) {
            "bedroom_light", "phong_ngu_light", "den_phong_ngu", "light2", "led2" ->
                MappedCommand("light2", normalizedCommand, value)
            "living_room_light", "other_room_light", "phong_khach_light", "den_phong_khach", "den_phong_khac", "light1", "led1" ->
                MappedCommand("light1", normalizedCommand, value)
            "porch_light", "hien_nha_light", "den_hien_nha", "light3", "led3" ->
                MappedCommand("light3", normalizedCommand, value)
            "bedroom_fan", "phong_ngu_fan", "quat_phong_ngu", "fan1", "motor1" ->
                MappedCommand("fan1", normalizedCommand, value)
            "living_room_fan", "phong_khach_fan", "quat_phong_khach", "fan2", "motor2" ->
                MappedCommand("fan2", normalizedCommand, value)
            "window", "cua_so", "servo" -> {
                when (normalizedCommand) {
                    "open", "mo" -> MappedCommand("servo", "set", 180)
                    "close", "dong" -> MappedCommand("servo", "set", 120)
                    else -> MappedCommand("servo", normalizedCommand, value)
                }
            }
            else -> MappedCommand(normalizedDeviceId, normalizedCommand, value)
        }
    }

    private fun buildPayload(command: String, value: Any?): JSONObject {
        val payload = JSONObject()
            .put("command", command)
            .put("timestamp", System.currentTimeMillis())

        if (value != null) {
            when (value) {
                is Int -> payload.put("value", value)
                is Double -> payload.put("value", value)
                is String -> payload.put("value", value)
                is Boolean -> payload.put("value", value)
                else -> payload.put("value", value.toString())
            }
        }

        return payload
    }
}