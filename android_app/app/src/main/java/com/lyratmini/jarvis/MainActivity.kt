package com.lyratmini.jarvis

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

private const val SETTINGS_PREFS_NAME = "jarvis_settings"
private const val PREF_VOICE_NAME = "voice_name"
private const val PREF_THINKING_BUDGET = "thinking_budget"
private const val PREF_SYSTEM_INSTRUCTION = "system_instruction"
private const val DEFAULT_VOICE_NAME = "Kore"
private const val DEFAULT_THINKING_BUDGET = 0
private const val DEFAULT_SYSTEM_INSTRUCTION = "You are a helpful assistant."

private enum class AppPage {
    ASSISTANT,
    SETTINGS,
    MQTT_TOOLS,
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFF7F8FF)) {
                    JarvisApp()
                }
            }
        }
    }
}

@Composable
private fun JarvisApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val settingsPrefs = remember(context) {
        context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
    }

    var voiceName by remember {
        mutableStateOf(settingsPrefs.getString(PREF_VOICE_NAME, DEFAULT_VOICE_NAME) ?: DEFAULT_VOICE_NAME)
    }
    var thinkingBudget by remember {
        mutableIntStateOf(settingsPrefs.getInt(PREF_THINKING_BUDGET, DEFAULT_THINKING_BUDGET))
    }
    var systemInstruction by remember {
        mutableStateOf(
            settingsPrefs.getString(PREF_SYSTEM_INSTRUCTION, DEFAULT_SYSTEM_INSTRUCTION)
                ?: DEFAULT_SYSTEM_INSTRUCTION
        )
    }
    var currentPage by remember { mutableStateOf(AppPage.ASSISTANT) }

    val pluginStore = remember(context) {
        MqttPluginToolStore(context)
    }
    val livingRoomCameraTool = remember(context, lifecycleOwner) {
        LivingRoomCameraTool(context, lifecycleOwner)
    }
    val mqttDeviceControlTool = remember(scope, pluginStore) {
        MqttDeviceControlTool(scope, pluginStore)
    }
    val firebaseLiveClient = remember {
        FirebaseLiveClient(
            context = context,
            scope = scope,
            livingRoomCameraTool = livingRoomCameraTool,
            mqttDeviceControlTool = mqttDeviceControlTool,
            pluginStore = pluginStore,
            voiceName = voiceName,
            thinkingBudget = thinkingBudget,
            systemInstruction = systemInstruction,
        )
    }

    var hasRequiredPermissions by remember {
        mutableStateOf(
            listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA).all { permission ->
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            }
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasRequiredPermissions = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA).all { permission ->
            grants[permission] == true ||
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    if (!hasRequiredPermissions) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "Microphone and camera permissions are required for voice control and the living room camera tool.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = {
                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA))
                }
            ) {
                Text("Grant permissions")
            }
        }
        return
    }

    DisposableEffect(Unit) {
        mqttDeviceControlTool.connect()
        onDispose {
            livingRoomCameraTool.stop()
            mqttDeviceControlTool.disconnect()
            firebaseLiveClient.disconnect()
        }
    }

    val liveUiState by firebaseLiveClient.state.collectAsState()

    Box(modifier = Modifier.fillMaxSize()) {
        when (currentPage) {
            AppPage.ASSISTANT -> JarvisOrb(
                firebaseLiveClient = firebaseLiveClient,
                onOpenSettings = { currentPage = AppPage.SETTINGS },
                onOpenMqttTools = { currentPage = AppPage.MQTT_TOOLS },
            )
            AppPage.SETTINGS -> SettingsPage(
                voiceName = voiceName,
                thinkingBudget = thinkingBudget,
                systemInstruction = systemInstruction,
                connected = liveUiState.connected,
                onVoiceChange = { newVoice ->
                    voiceName = newVoice
                    settingsPrefs.edit().putString(PREF_VOICE_NAME, newVoice).apply()
                    firebaseLiveClient.voiceName = newVoice
                },
                onThinkingChange = { newThinking ->
                    thinkingBudget = newThinking
                    settingsPrefs.edit().putInt(PREF_THINKING_BUDGET, newThinking).apply()
                    firebaseLiveClient.thinkingBudget = newThinking
                },
                onSystemInstructionChange = { newInstruction ->
                    systemInstruction = newInstruction
                    settingsPrefs.edit().putString(PREF_SYSTEM_INSTRUCTION, newInstruction).apply()
                    firebaseLiveClient.systemInstruction = newInstruction
                },
                onBack = { currentPage = AppPage.ASSISTANT },
            )
            AppPage.MQTT_TOOLS -> MqttToolsPage(
                pluginStore = pluginStore,
                connected = liveUiState.connected,
                onBack = { currentPage = AppPage.ASSISTANT },
            )
        }

        if (currentPage == AppPage.ASSISTANT) {
            AndroidView(
                factory = { ctx ->
                    androidx.camera.view.PreviewView(ctx).apply {
                        scaleType = androidx.camera.view.PreviewView.ScaleType.FILL_CENTER
                        livingRoomCameraTool.surfaceProvider = this.surfaceProvider
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .size(120.dp, 160.dp)
            )
        }
    }
}
