package com.lyratmini.jarvis

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.Part
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveAudioConversationConfig
import com.google.firebase.ai.type.liveGenerationConfig
import com.google.firebase.ai.type.LiveSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Locale

private const val LIVING_ROOM_CAMERA_TOOL_NAME = "camera_phong_khach"
private const val MQTT_CONTROL_TOOL_NAME = "control_device"
private const val SENSOR_TOOL_NAME = "read_sensor"
private const val READ_MEMORY_TOOL_NAME = "read_memory"
private const val UPDATE_MEMORY_TOOL_NAME = "update_memory"
private const val DELETE_MEMORY_TOOL_NAME = "delete_memory"

@OptIn(PublicPreviewAPI::class)
class FirebaseLiveClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val livingRoomCameraTool: LivingRoomCameraTool,
    private val mqttDeviceControlTool: MqttDeviceControlTool,
    private val pluginStore: MqttPluginToolStore,
    var voiceName: String = "Kore",
    var thinkingBudget: Int = 0,
    var systemInstruction: String = "You are a helpful assistant.",
) {
    private val _state = MutableStateFlow(GeminiLiveUiState())
    val state: StateFlow<GeminiLiveUiState> = _state

    private var session: LiveSession? = null
    private var connectJob: Job? = null
    private val assistantTurnCaption = StringBuilder()
    private val memoryStore = AssistantMemoryStore(context)

    fun connect() {
        if (connectJob?.isActive == true || session?.isClosed() == false) return
        connectJob = scope.launch {
            assistantTurnCaption.clear()
            _state.update { it.copy(transcript = "", userTranscript = "") }
            updateStatus("Connecting...", connected = false, ready = false, thinkingStatus = "connecting")
            runCatching {
                ensureFirebaseReady()
                val pluginConfigs = pluginStore.enabledConfigs()
                val model = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                    modelName = BuildConfig.GEMINI_MODEL,
                    generationConfig = liveGenerationConfig {
                        responseModality = ResponseModality.AUDIO
                        speechConfig = SpeechConfig(Voice(voiceName.uppercase(Locale.US)))
                        inputAudioTranscription = AudioTranscriptionConfig()
                        outputAudioTranscription = AudioTranscriptionConfig()
                    },
                    tools = listOf(
                        livingRoomCameraToolDeclaration(),
                        readMemoryToolDeclaration(),
                        updateMemoryToolDeclaration(),
                        deleteMemoryToolDeclaration(),
                    ) + pluginToolDeclarations(pluginConfigs),
                    systemInstruction = content(role = "user") {
                        text(
                            "$systemInstruction\n\n" +
                                "Ban co cac tool he thong: camera_phong_khach, read_memory, update_memory, delete_memory.\n" +
                                "Ban cung co cac MQTT plugin tool duoc cau hinh trong app. Khi nguoi dung yeu cau dieu khien thiet bi hoac doc cam bien, hay chon MQTT plugin phu hop.\n" +
                                pluginInstruction(pluginConfigs) +
                                "Neu nguoi dung thay doi cau hinh MQTT tool, can reconnect de tool moi co hieu luc."

                        )
                    },
                )
                val liveSession = model.connect()
                session = liveSession
                _state.update {
                    it.copy(
                        status = "Ready",
                        connected = true,
                        ready = true,
                        error = null,
                        thinkingStatus = "listening",
                        activeTool = null,
                        events = (it.events + "Firebase AI Logic session ready").takeLast(80),
                    )
                }
                liveSession.startAudioConversation(
                    liveAudioConversationConfig {
                        enableInterruptions = true
                        functionCallHandler = ::handleFunctionCall
                        transcriptHandler = { input, output ->
                            input?.text?.takeIf { it.isNotBlank() }?.let { text ->
                                assistantTurnCaption.clear()
                                _state.update {
                                    it.copy(
                                        transcript = "",
                                        userTranscript = text,
                                        thinkingStatus = "thinking",
                                        error = null,
                                    )
                                }
                            }
                            output?.text?.takeIf { it.isNotBlank() }?.let { text ->
                                appendEvent("Gemini: $text")
                                assistantTurnCaption.append(text)
                                _state.update {
                                    it.copy(
                                        transcript = assistantTurnCaption.toString().trim(),
                                        thinkingStatus = "speaking",
                                        error = null,
                                    )
                                }
                            }
                        }
                        goAwayHandler = {
                            appendEvent("Firebase Live session will close soon")
                        }
                    }
                )
            }.onFailure { error ->
                session = null
                setError(error.message ?: "Firebase AI Logic Live connection failed")
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        val liveSession = session
        session = null
        assistantTurnCaption.clear()
        _state.update { it.copy(transcript = "", userTranscript = "") }
        runCatching { liveSession?.stopAudioConversation() }
        scope.launch {
            runCatching { liveSession?.close() }
            _state.update {
                it.copy(
                    status = "Idle",
                    connected = false,
                    ready = false,
                    error = null,
                    thinkingStatus = "idle",
                    activeTool = null,
                    transcript = "",
                    userTranscript = "",
                )
            }
        }
    }

    fun clearTranscript() {
        _state.update { it.copy(transcript = "", userTranscript = "") }
    }

    private fun ensureFirebaseReady() {
        if (FirebaseApp.getApps(context).isNotEmpty()) return
        if (
            BuildConfig.FIREBASE_API_KEY.isBlank() ||
            BuildConfig.FIREBASE_PROJECT_ID.isBlank() ||
            BuildConfig.FIREBASE_APP_ID.isBlank()
        ) {
            error(
                "Missing Firebase config. Put google-services.json in app/ or add FIREBASE_API_KEY, FIREBASE_PROJECT_ID, and FIREBASE_APP_ID to local.properties."
            )
        }
        val options = FirebaseOptions.Builder()
            .setApiKey(BuildConfig.FIREBASE_API_KEY)
            .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
            .setApplicationId(BuildConfig.FIREBASE_APP_ID)
            .build()
        FirebaseApp.initializeApp(context, options)
    }

    private fun updateStatus(
        status: String,
        connected: Boolean,
        ready: Boolean,
        thinkingStatus: String = _state.value.thinkingStatus,
    ) {
        _state.update {
            it.copy(
                status = status,
                connected = connected,
                ready = ready,
                thinkingStatus = thinkingStatus,
                error = null,
            )
        }
    }

    private fun appendEvent(event: String) {
        _state.update { current ->
            current.copy(events = (current.events + event).takeLast(80), error = null)
        }
    }

    private fun setError(message: String) {
        _state.update {
            it.copy(
                status = "Error",
                connected = false,
                ready = false,
                error = message,
                thinkingStatus = "error",
                activeTool = null,
                events = (it.events + "Error: $message").takeLast(80),
            )
        }
    }

    private fun livingRoomCameraToolDeclaration(): Tool {
        return Tool.functionDeclarations(
            listOf(
                FunctionDeclaration(
                    name = LIVING_ROOM_CAMERA_TOOL_NAME,
                    description = "Chup anh moi bang camera sau cua dien thoai, dai dien cho camera phong khach, roi tra anh ve de AI doc va phan tich.",
                    parameters = emptyMap(),
                    optionalParameters = emptyList(),
                )
            )
        )
    }

    private fun pluginToolDeclarations(configs: List<MqttPluginToolConfig>): List<Tool> {
        return configs.map { config ->
            Tool.functionDeclarations(
                listOf(
                    FunctionDeclaration(
                        name = config.safeToolName,
                        description = config.description,
                        parameters = config.parameters.associate { parameter ->
                            parameter.name to if (parameter.enumValues.isNotEmpty()) {
                                Schema.enumeration(parameter.enumValues, parameter.description)
                            } else {
                                Schema.string(parameter.description)
                            }
                        },
                        optionalParameters = emptyList(),
                    )
                )
            )
        }
    }

    private fun pluginInstruction(configs: List<MqttPluginToolConfig>): String {
        if (configs.isEmpty()) return "Khong co MQTT plugin nao dang bat.\n"
        return configs.joinToString(separator = "\n", postfix = "\n") { config ->
            val params = config.parameters.joinToString { parameter ->
                if (parameter.enumValues.isEmpty()) parameter.name else "${parameter.name}=${parameter.enumValues.joinToString("/")}"
            }.ifBlank { "khong co tham so" }
            "- ${config.safeToolName}: ${config.description}. Type=${config.type.name}. Params: $params"
        }
    }

    private fun readMemoryToolDeclaration(): Tool {
        return Tool.functionDeclarations(
            listOf(
                FunctionDeclaration(
                    name = READ_MEMORY_TOOL_NAME,
                    description = "Doc toan bo bo nho lau dai cua tro ly.",
                    parameters = emptyMap(),
                    optionalParameters = emptyList(),
                )
            )
        )
    }

    private fun updateMemoryToolDeclaration(): Tool {
        return Tool.functionDeclarations(
            listOf(
                FunctionDeclaration(
                    name = UPDATE_MEMORY_TOOL_NAME,
                    description = "Them moi hoac cap nhat mot thong tin trong bo nho lau dai.",
                    parameters = mapOf(
                        "key" to Schema.string("Khoa ngan gon de luu thong tin, vi du user_name hoac preference"),
                        "value" to Schema.string("Noi dung can ghi nho")
                    ),
                    optionalParameters = emptyList(),
                )
            )
        )
    }

    private fun deleteMemoryToolDeclaration(): Tool {
        return Tool.functionDeclarations(
            listOf(
                FunctionDeclaration(
                    name = DELETE_MEMORY_TOOL_NAME,
                    description = "Xoa mot thong tin khoi bo nho lau dai.",
                    parameters = mapOf(
                        "key" to Schema.string("Khoa cua thong tin can xoa")
                    ),
                    optionalParameters = emptyList(),
                )
            )
        )
    }

    private fun handleFunctionCall(call: FunctionCallPart): FunctionResponsePart {
        when (call.name) {
            LIVING_ROOM_CAMERA_TOOL_NAME -> return handleCameraTool(call)
            READ_MEMORY_TOOL_NAME -> return handleReadMemoryTool(call)
            UPDATE_MEMORY_TOOL_NAME -> return handleUpdateMemoryTool(call)
            DELETE_MEMORY_TOOL_NAME -> return handleDeleteMemoryTool(call)
            else -> {
                val pluginConfig = pluginStore.enabledConfigs().firstOrNull { it.safeToolName == call.name }
                if (pluginConfig != null) return handlePluginTool(call, pluginConfig)
                return FunctionResponsePart(
                    call.name,
                    buildJsonObject {
                        put("ok", JsonPrimitive(false))
                        put("error", JsonPrimitive("Unknown tool: ${call.name}"))
                    },
                    call.id,
                )
            }
        }
    }

    private fun handleCameraTool(call: FunctionCallPart): FunctionResponsePart {
        appendEvent("AI called camera phong khach")
        _state.update {
            it.copy(
                thinkingStatus = "capturing image",
                activeTool = LIVING_ROOM_CAMERA_TOOL_NAME,
                error = null,
            )
        }
        return try {
            android.util.Log.d("JarvisLive", "[handleCameraTool] Bắt đầu chụp ảnh blocking")
            val jpeg = livingRoomCameraTool.captureJpegBlocking()
            android.util.Log.d("JarvisLive", "[handleCameraTool] Chụp xong size=${jpeg.size}")
            appendEvent("Camera captured ${jpeg.size} bytes")
            _state.update {
                it.copy(
                    thinkingStatus = "analyzing camera image",
                    activeTool = null,
                    error = null,
                )
            }
            FunctionResponsePart(
                name = call.name,
                response = buildJsonObject {
                    put("ok", JsonPrimitive(true))
                    put("description", JsonPrimitive("Anh camera phong khach moi chup. Hay phan tich anh va mo ta bang tieng Viet."))
                },
                id = call.id,
                parts = listOf(InlineDataPart(jpeg, "image/jpeg")),
            )
        } catch (e: Exception) {
            android.util.Log.e("JarvisLive", "[handleCameraTool] Lỗi chụp ảnh", e)
            val message = e.message ?: "Camera error"
            appendEvent("Camera failed: $message")
            _state.update {
                it.copy(
                    thinkingStatus = "tool failed",
                    activeTool = null,
                    error = message,
                )
            }
            FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("ok", JsonPrimitive(false))
                    put("error", JsonPrimitive(message))
                },
                call.id,
            )
        }
    }

    private fun handleReadMemoryTool(call: FunctionCallPart): FunctionResponsePart {
        appendEvent("AI called read_memory")
        return FunctionResponsePart(
            call.name,
            buildJsonObject {
                put("ok", JsonPrimitive(true))
                put("memory", JsonPrimitive(memoryStore.toJsonObject().toString()))
            },
            call.id,
        )
    }

    private fun handleUpdateMemoryTool(call: FunctionCallPart): FunctionResponsePart {
        appendEvent("AI called update_memory")
        val key = call.args["key"]?.jsonPrimitive?.contentOrNull ?: ""
        val value = call.args["value"]?.jsonPrimitive?.contentOrNull ?: ""

        return if (key.isBlank() || value.isBlank()) {
            FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("ok", JsonPrimitive(false))
                    put("error", JsonPrimitive("Thieu key hoac value"))
                },
                call.id,
            )
        } else {
            memoryStore.upsert(key, value)
            FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("ok", JsonPrimitive(true))
                    put("key", JsonPrimitive(key))
                    put("value", JsonPrimitive(value))
                },
                call.id,
            )
        }
    }

    private fun handleDeleteMemoryTool(call: FunctionCallPart): FunctionResponsePart {
        appendEvent("AI called delete_memory")
        val key = call.args["key"]?.jsonPrimitive?.contentOrNull ?: ""

        return if (key.isBlank()) {
            FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("ok", JsonPrimitive(false))
                    put("error", JsonPrimitive("Thieu key"))
                },
                call.id,
            )
        } else {
            memoryStore.delete(key)
            FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("ok", JsonPrimitive(true))
                    put("deleted_key", JsonPrimitive(key))
                },
                call.id,
            )
        }
    }

    private fun handlePluginTool(call: FunctionCallPart, config: MqttPluginToolConfig): FunctionResponsePart {
        appendEvent("AI called ${config.safeToolName}")
        return when (config.type) {
            MqttPluginToolType.PUBLISH -> {
                val args = firebaseArgsToStrings(call.args)
                val mappedArgs = if (config.safeToolName == "control_device") mapControlDeviceArgs(args) else args
                val result = runBlocking { mqttDeviceControlTool.executePublishPlugin(config, mappedArgs) }
                FunctionResponsePart(
                    call.name,
                    buildJsonObject {
                        put("ok", JsonPrimitive(!result.startsWith("Loi")))
                        put("result", JsonPrimitive(result))
                    },
                    call.id,
                )
            }
            MqttPluginToolType.READ_LATEST -> {
                val payload = runBlocking { mqttDeviceControlTool.readLatestPlugin(config) }
                if (payload != null) {
                    FunctionResponsePart(
                        call.name,
                        buildJsonObject {
                            put("ok", JsonPrimitive(true))
                            put("payload", JsonPrimitive(payload.toString()))
                        },
                        call.id,
                    )
                } else {
                    FunctionResponsePart(
                        call.name,
                        buildJsonObject {
                            put("ok", JsonPrimitive(false))
                            put("error", JsonPrimitive("Chua co du lieu moi nhat"))
                        },
                        call.id,
                    )
                }
            }
        }
    }

    private fun mapControlDeviceArgs(args: Map<String, String>): Map<String, String> {
        val deviceId = args["device_id"].orEmpty()
        val command = args["command"].orEmpty()
        val mapped = when (deviceId.trim().trim('"', '\'').lowercase()) {
            "bedroom_light", "phong_ngu_light", "den_phong_ngu", "light2", "led2" -> "light2" to command
            "living_room_light", "other_room_light", "phong_khach_light", "den_phong_khach", "den_phong_khac", "light1", "led1" -> "light1" to command
            "porch_light", "hien_nha_light", "den_hien_nha", "light3", "led3" -> "light3" to command
            "bedroom_fan", "phong_ngu_fan", "quat_phong_ngu", "fan1", "motor1" -> "fan1" to command
            "living_room_fan", "phong_khach_fan", "quat_phong_khach", "fan2", "motor2" -> "fan2" to command
            "window", "cua_so", "servo" -> when (command.trim().trim('"', '\'').lowercase()) {
                "open", "mo" -> "servo" to "set\",\"value\":180"
                "close", "dong" -> "servo" to "set\",\"value\":120"
                else -> "servo" to command
            }
            else -> deviceId to command
        }
        return args + mapOf("device_id" to mapped.first, "command" to mapped.second)
    }

    private fun handleMqttControlTool(call: FunctionCallPart): FunctionResponsePart {
        appendEvent("AI called control_device")
        _state.update {
            it.copy(
                thinkingStatus = "controlling device",
                activeTool = MQTT_CONTROL_TOOL_NAME,
                error = null,
            )
        }

        val args = call.args
        android.util.Log.d("JarvisLive", "[handleMqttControlTool] raw args=$args")
        val deviceId = args["device_id"]?.jsonPrimitive?.contentOrNull ?: args["device"]?.jsonPrimitive?.contentOrNull ?: ""
        val command = args["command"]?.jsonPrimitive?.contentOrNull ?: ""
        val value = args["value"]?.jsonPrimitive?.contentOrNull ?: args["value"]?.toString()

        android.util.Log.d("JarvisLive", "[handleMqttControlTool] device=$deviceId command=$command value=$value")

        if (deviceId.isBlank() || command.isBlank()) {
            val errorMsg = "Thieu thong so device_id hoac command"
            appendEvent("Control failed: $errorMsg")
            _state.update {
                it.copy(
                    thinkingStatus = "idle",
                    activeTool = null,
                    error = errorMsg,
                )
            }
            return FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("ok", JsonPrimitive(false))
                    put("error", JsonPrimitive(errorMsg))
                },
                call.id,
            )
        }

        return try {
            val result = runBlocking { mqttDeviceControlTool.sendCommand(deviceId, command, value) }
            appendEvent("Device control: $result")
            _state.update {
                it.copy(
                    thinkingStatus = "idle",
                    activeTool = null,
                    error = null,
                )
            }
            FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("ok", JsonPrimitive(true))
                    put("result", JsonPrimitive(result))
                },
                call.id,
            )
        } catch (e: Exception) {
            android.util.Log.e("JarvisLive", "[handleMqttControlTool] Lỗi", e)
            val result = e.message ?: "MQTT control error"
            appendEvent("Control failed: $result")
            _state.update {
                it.copy(
                    thinkingStatus = "tool failed",
                    activeTool = null,
                    error = result,
                )
            }
            FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("ok", JsonPrimitive(false))
                    put("error", JsonPrimitive(result))
                },
                call.id,
            )
        }
    }
}
