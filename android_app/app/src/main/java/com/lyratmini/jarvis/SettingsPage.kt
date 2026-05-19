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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun SettingsPage(
    voiceName: String,
    thinkingBudget: Int,
    systemInstruction: String,
    connected: Boolean,
    onVoiceChange: (String) -> Unit,
    onThinkingChange: (Int) -> Unit,
    onSystemInstructionChange: (String) -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onBack) { Text("Back") }
            Spacer(modifier = Modifier.width(12.dp))
            Text("Settings", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF182033))
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = systemInstruction,
                    onValueChange = onSystemInstructionChange,
                    label = { Text("System Instruction") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )

                Text("Voice", style = MaterialTheme.typography.titleMedium, color = Color(0xFF182033))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    VoiceOption.ALL.take(4).forEach { voice ->
                        PickerChip(
                            text = voice.displayName,
                            selected = voice.voiceName == voiceName,
                            onClick = { onVoiceChange(voice.voiceName) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    VoiceOption.ALL.drop(4).forEach { voice ->
                        PickerChip(
                            text = voice.displayName,
                            selected = voice.voiceName == voiceName,
                            onClick = { onVoiceChange(voice.voiceName) },
                        )
                    }
                }

                Text("Thinking", style = MaterialTheme.typography.titleMedium, color = Color(0xFF182033))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThinkingLevel.ALL.forEach { level ->
                        PickerChip(
                            text = level.displayName,
                            selected = level.thinkingBudget == thinkingBudget,
                            onClick = { onThinkingChange(level.thinkingBudget) },
                        )
                    }
                }

                if (connected) {
                    Text(
                        "Reconnect de voice/system instruction moi co hieu luc.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF66708A),
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text,
        modifier = Modifier
            .background(if (selected) Color(0xFF5B8DEF) else Color(0xFFEAF0FF), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = if (selected) Color.White else Color(0xFF2B3856),
    )
}
