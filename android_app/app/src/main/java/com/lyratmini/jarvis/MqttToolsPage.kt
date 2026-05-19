package com.lyratmini.jarvis

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MqttToolsPage(
    pluginStore: MqttPluginToolStore,
    connected: Boolean,
    onBack: () -> Unit,
) {
    val configs by pluginStore.configs.collectAsState()
    var showEditor by remember { mutableStateOf(false) }
    var toolName by remember { mutableStateOf("custom_mqtt_tool") }
    var toolDescription by remember { mutableStateOf("MQTT tool") }
    var toolType by remember { mutableStateOf(MqttPluginToolType.PUBLISH) }
    var toolTopic by remember { mutableStateOf("lyratmini/device/light3/command") }
    var payloadTemplate by remember { mutableStateOf("{\"command\":\"{command}\"}") }
    var paramsText by remember { mutableStateOf("command:on,off,toggle,blink") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onBack) { Text("Back") }
            Spacer(modifier = Modifier.width(12.dp))
            Text("MQTT Tools", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF182033))
        }

        Text(
            "Them/sua tool khi disconnect. Sau khi thay doi, reconnect de AI thay tool moi.",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF66708A),
        )

        configs.forEach { config ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 5.dp),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        config.safeToolName,
                        style = MaterialTheme.typography.titleSmall,
                        fontSize = 14.sp,
                        color = Color(0xFF182033),
                    )
                    Text(config.type.name, style = MaterialTheme.typography.bodySmall, fontSize = 11.sp, color = Color(0xFF5B8DEF))
                    Text(config.description, style = MaterialTheme.typography.bodySmall, fontSize = 12.sp, color = Color(0xFF66708A))
                    Text("Topic: ${config.topic}", style = MaterialTheme.typography.bodySmall, fontSize = 11.sp, color = Color(0xFF2B3856))
                    if (config.payloadTemplate.isNotBlank()) {
                        Text("Payload: ${config.payloadTemplate}", style = MaterialTheme.typography.bodySmall, fontSize = 11.sp, color = Color(0xFF2B3856))
                    }
                    if (config.parameters.isNotEmpty()) {
                        Text(
                            "Params: " + config.parameters.joinToString("; ") { parameter ->
                                if (parameter.enumValues.isEmpty()) parameter.name else "${parameter.name}:${parameter.enumValues.joinToString(",")}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.sp,
                            color = Color(0xFF2B3856),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Delete",
                            modifier = Modifier.clickable(enabled = !connected) { pluginStore.delete(config.id) },
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 12.sp,
                            color = if (connected) Color(0xFFB7C0D8) else Color(0xFFE85D75),
                        )
                    }
                }
            }
        }

        Button(onClick = { showEditor = !showEditor }, enabled = !connected) {
            Text(if (showEditor) "Hide editor" else "Add MQTT tool")
        }

        if (showEditor) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(value = toolName, onValueChange = { toolName = it }, label = { Text("Tool name") }, modifier = Modifier.fillMaxWidth(), minLines = 1, maxLines = 3)
                    OutlinedTextField(value = toolDescription, onValueChange = { toolDescription = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TypeChip("Publish", toolType == MqttPluginToolType.PUBLISH) { toolType = MqttPluginToolType.PUBLISH }
                        TypeChip("Read", toolType == MqttPluginToolType.READ_LATEST) { toolType = MqttPluginToolType.READ_LATEST }
                    }
                    OutlinedTextField(value = toolTopic, onValueChange = { toolTopic = it }, label = { Text("MQTT topic") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                    if (toolType == MqttPluginToolType.PUBLISH) {
                        OutlinedTextField(value = payloadTemplate, onValueChange = { payloadTemplate = it }, label = { Text("Payload template") }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 8)
                    }
                    OutlinedTextField(value = paramsText, onValueChange = { paramsText = it }, label = { Text("Params: name:a,b,c;other") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 6)
                    Button(
                        onClick = {
                            pluginStore.upsert(
                                MqttPluginToolConfig(
                                    name = toolName,
                                    description = toolDescription,
                                    type = toolType,
                                    topic = toolTopic,
                                    payloadTemplate = if (toolType == MqttPluginToolType.PUBLISH) payloadTemplate else "",
                                    parameters = parsePluginParams(paramsText),
                                )
                            )
                            showEditor = false
                        },
                    ) {
                        Text("Save tool")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun TypeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier
            .background(if (selected) Color(0xFF5B8DEF) else Color(0xFFEAF0FF), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        color = if (selected) Color.White else Color(0xFF2B3856),
        style = MaterialTheme.typography.bodySmall,
        fontSize = 12.sp,
    )
}

private fun parsePluginParams(raw: String): List<MqttPluginParameter> {
    return raw.split(';')
        .mapNotNull { item ->
            val trimmed = item.trim()
            if (trimmed.isBlank()) return@mapNotNull null
            val name = trimmed.substringBefore(':').trim()
            val values = trimmed.substringAfter(':', "")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() }
            MqttPluginParameter(name = name, description = name, enumValues = values)
        }
}
