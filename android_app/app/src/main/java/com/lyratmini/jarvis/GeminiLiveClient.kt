package com.lyratmini.jarvis

import android.util.Base64
import android.util.Log
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val LIVE_API_URL = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
private const val TAG = "JarvisGeminiLive"

sealed interface GeminiEvent {
    data class Audio(val pcm: ByteArray) : GeminiEvent
    data object Interrupted : GeminiEvent
}

data class GeminiLiveUiState(
    val status: String = "Idle",
    val connected: Boolean = false,
    val ready: Boolean = false,
    val events: List<String> = emptyList(),
    val error: String? = null,
    val transcript: String = "",
    val userTranscript: String = "",
    val thinkingStatus: String = "idle",
    val activeTool: String? = null,
)

data class VoiceOption(val voiceName: String, val displayName: String) {
    companion object {
        val ALL = listOf(
            VoiceOption("Kore", "Kore"),
            VoiceOption("Zephyr", "Zephyr"),
            VoiceOption("Aoede", "Aoede"),
            VoiceOption("Puck", "Puck"),
            VoiceOption("Charon", "Charon"),
            VoiceOption("Fenrir", "Fenrir"),
            VoiceOption("Orion", "Orion"),
            VoiceOption("Ikarus", "Ikarus"),
        )
    }
}

data class ThinkingLevel(val thinkingBudget: Int, val displayName: String) {
    companion object {
        val ALL = listOf(
            ThinkingLevel(0, "Fast"),
            ThinkingLevel(1024, "Balanced"),
            ThinkingLevel(8192, "Deep"),
        )
    }
}

class GeminiLiveClient(
    private val apiKey: String,
    private val currentModel: String,
    private val scope: CoroutineScope,
    private val onEvent: (GeminiEvent) -> Unit,
    var voiceName: String = "Kore",
    var thinkingBudget: Int = 0,
    var systemInstruction: String = "You are a helpful assistant.",
) {
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .connectTimeout(20, TimeUnit.SECONDS)
        .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
        .build()
    private val _state = MutableStateFlow(GeminiLiveUiState())
    val state: StateFlow<GeminiLiveUiState> = _state
    @Volatile private var webSocket: WebSocket? = null
    private var audioChunksSent = 0
    private var handshakeTimeoutRunnable: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var pendingTranscript = StringBuilder()

    fun connect() {
        _state.update { it.copy(connected = false, ready = false) }
        pendingTranscript.clear()
        doConnect()
    }

    private fun doConnect() {
        Log.d(TAG, "connect called apiKeyBlank=${apiKey.isBlank()} model=$currentModel voice=$voiceName thinking=$thinkingBudget")
        if (apiKey.isBlank()) {
            setError("Missing GEMINI_API_KEY")
            return
        }
        if (webSocket != null) return

        updateStatus("Connecting...", connected = false, ready = false)
        val request = Request.Builder()
            .url("$LIVE_API_URL?key=$apiKey")
            .build()
        Log.d(TAG, "creating websocket requestHost=${request.url.host} path=${request.url.encodedPath}")
        webSocket = httpClient.newWebSocket(request, listener)
        Log.d(TAG, "newWebSocket returned socketCreated=${webSocket != null}")
        handshakeTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        handshakeTimeoutRunnable = Runnable {
            Log.e(TAG, "websocket handshake timeout after 30s (ready=false)")
            setError("WebSocket handshake timeout - no setupComplete after 30s")
            this@GeminiLiveClient.webSocket?.cancel()
            this@GeminiLiveClient.webSocket = null
        }
        mainHandler.postDelayed(handshakeTimeoutRunnable!!, 30_000)
    }

    fun sendAudio(pcm: ByteArray) {
        if (!_state.value.ready) return
        val socket = webSocket ?: return
        val payload = JSONObject()
            .put(
                "realtimeInput",
                JSONObject().put(
                    "audio",
                    JSONObject()
                        .put("mimeType", "audio/pcm;rate=16000")
                        .put("data", Base64.encodeToString(pcm, Base64.NO_WRAP))
                )
            )
        if (socket.send(payload.toString())) {
            audioChunksSent += 1
            if (audioChunksSent == 1 || audioChunksSent % 25 == 0) {
                appendEvent("Sent audio chunks: $audioChunksSent")
            }
        }
    }

    fun sendText(text: String) {
        if (!_state.value.ready) return
        val socket = webSocket ?: return
        val payload = JSONObject()
            .put("realtimeInput", JSONObject().put("text", text))
        if (socket.send(payload.toString())) {
            appendEvent("Sent text: $text")
        }
    }

    fun setTranscript(text: String) {
        _state.update { it.copy(transcript = text) }
    }

    fun clearTranscript() {
        _state.update { it.copy(transcript = "") }
        pendingTranscript.clear()
    }

    fun disconnect() {
        handshakeTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        handshakeTimeoutRunnable = null
        webSocket?.cancel()
        webSocket = null
        audioChunksSent = 0
        pendingTranscript.clear()
        updateStatus("Idle", connected = false, ready = false)
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            Log.d(TAG, "onOpen http=${response.code} protocol=${response.protocol}")
            if (webSocket != this@GeminiLiveClient.webSocket) return
            handshakeTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            handshakeTimeoutRunnable = null
            _state.update { it.copy(status = "Setting up session...", connected = true, ready = false, error = null) }
            appendEvent("WebSocket opened; sending setup for $currentModel")
            val setup = setupMessage()
            Log.d(TAG, "sending setup: $setup")
            webSocket.send(setup)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (webSocket != this@GeminiLiveClient.webSocket) return
            Log.d(TAG, "onMessage TEXT len=${text.length} first=${text.take(300)}")
            handleMessage(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (webSocket != this@GeminiLiveClient.webSocket) return
            Log.d(TAG, "onMessage BYTES len=${bytes.size} hex=${bytes.hex()}")
            val text = bytes.string(Charsets.UTF_8)
            Log.d(TAG, "onMessage decoded='$text'")
            handleMessage(text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, "onClosing code=$code reason=$reason")
            if (webSocket != this@GeminiLiveClient.webSocket) return
            appendEvent("Closing: $code $reason")
            webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, "onClosed code=$code reason=$reason")
            if (webSocket != this@GeminiLiveClient.webSocket) return
            mainHandler.removeCallbacks(handshakeTimeoutRunnable ?: return)
            handshakeTimeoutRunnable = null
            this@GeminiLiveClient.webSocket = null
            pendingTranscript.clear()
            _state.update { it.copy(status = "Closed: $code", connected = false, ready = false, events = (it.events + "Closed: $code $reason").takeLast(80)) }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.e(TAG, "onFailure http=${response?.code} message=${t.message}")
            Log.e(TAG, "onFailure stacktrace:", t)
            if (webSocket != this@GeminiLiveClient.webSocket) return
            mainHandler.removeCallbacks(handshakeTimeoutRunnable ?: return)
            handshakeTimeoutRunnable = null
            this@GeminiLiveClient.webSocket = null
            pendingTranscript.clear()
            _state.update { it.copy(status = "Connection failed", connected = false, ready = false) }
            setError("${response?.code ?: "network"}: ${t.message ?: "Gemini Live connection failed"}")
        }
    }

    private fun setupMessage(): String {
        val genConfig = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
        if (voiceName.isNotBlank()) {
            genConfig.put("speechConfig", JSONObject()
                .put("voiceConfig", JSONObject()
                    .put("prebuiltVoiceConfig", JSONObject()
                        .put("voiceName", voiceName))))
        }
        if (thinkingBudget > 0) {
            genConfig.put("thinkingConfig", JSONObject()
                .put("thinkingBudget", thinkingBudget))
        }
        val setupJson = JSONObject()
            .put("model", currentModel)
            .put("generationConfig", genConfig)
            .put(
                "realtimeInputConfig",
                JSONObject()
                    .put(
                        "automaticActivityDetection",
                        JSONObject()
                            .put("disabled", false)
                            .put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                            .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                            .put("prefixPaddingMs", 20)
                            .put("silenceDurationMs", 350)
                    )
                    .put("activityHandling", "START_OF_ACTIVITY_INTERRUPTS")
                    .put("turnCoverage", "TURN_INCLUDES_ONLY_ACTIVITY")
            )
            .put("systemInstruction", JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
        return JSONObject().put("setup", setupJson).toString()
    }

    private fun handleMessage(text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        Log.d(TAG, "handleMessage JSON keys=${json.keys().asSequence().toList()}")
        if (json.has("setupComplete") || json.has("setup_complete")) {
            Log.d(TAG, "handleMessage: setupComplete detected!")
            _state.update { it.copy(status = "Ready", connected = true, ready = true, events = (it.events + "Gemini session ready").takeLast(80), error = null) }
            return
        }
        if (json.toString().contains("setupComplete") || json.toString().contains("setup_complete")) {
            Log.d(TAG, "handleMessage: setupComplete found in nested json!")
            _state.update { it.copy(status = "Ready", connected = true, ready = true, events = (it.events + "Gemini session ready (nested)").takeLast(80), error = null) }
            return
        }
        (json.optJSONObject("serverContent") ?: json.optJSONObject("server_content"))?.let { serverContent ->
            if (serverContent.optBoolean("interrupted", false)) {
                appendEvent("Interrupted")
                pendingTranscript.clear()
                onEvent(GeminiEvent.Interrupted)
                return@let
            }
            (serverContent.optJSONObject("modelTurn") ?: serverContent.optJSONObject("model_turn"))?.optJSONArray("parts")?.let { parts ->
                for (index in 0 until parts.length()) {
                    val part = parts.optJSONObject(index) ?: continue
                    part.optString("text").takeIf { it.isNotBlank() }?.let(::appendEvent)
                    (part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data"))?.let { inlineData ->
                        val mimeType = inlineData.optString("mimeType", inlineData.optString("mime_type"))
                        val data = inlineData.optString("data")
                        if (mimeType.startsWith("audio/") && data.isNotBlank()) {
                            onEvent(GeminiEvent.Audio(Base64.decode(data, Base64.DEFAULT)))
                        }
                    }
                }
            }
            serverContent.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { appendEvent("User: $it") }
            serverContent.optJSONObject("input_transcription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { appendEvent("User: $it") }
            val outputText = serverContent.optJSONObject("outputTranscription")?.optString("text")
                ?: serverContent.optJSONObject("output_transcription")?.optString("text")
            if (outputText?.isNotBlank() == true) {
                appendEvent("Gemini: $outputText")
                pendingTranscript.append(outputText)
                setTranscript(pendingTranscript.toString().trim())
            }
            if (serverContent.optBoolean("turnComplete", false) || serverContent.optBoolean("turn_complete", false)) {
                appendEvent("Turn complete")
                val finalTranscript = pendingTranscript.toString().trim()
                if (finalTranscript.isNotBlank()) {
                    setTranscript(finalTranscript)
                }
                pendingTranscript.clear()
            }
        }
        json.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let(::setError)
        if (!json.has("serverContent") && !json.has("server_content") && !json.has("error")) {
            appendEvent("Gemini message: ${text.take(240)}")
        }
    }

    private fun updateStatus(status: String, connected: Boolean, ready: Boolean) {
        _state.update { it.copy(status = status, connected = connected, ready = ready, error = null) }
    }

    private fun appendEvent(event: String) {
        _state.update { current ->
            current.copy(events = (current.events + event).takeLast(80), error = null)
        }
    }

    private fun setError(message: String) {
        _state.update { it.copy(status = "Error", connected = false, ready = false, error = message, events = (it.events + "Error: $message").takeLast(80)) }
    }
}
