package com.lyratmini.jarvis

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun JarvisOrb(
    firebaseLiveClient: FirebaseLiveClient,
    onOpenSettings: () -> Unit,
    onOpenMqttTools: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by firebaseLiveClient.state.collectAsState()

    val orbColor = when {
        uiState.error != null -> Color(0xFFE85D75)
        !uiState.connected -> Color(0xFFB7C0D8)
        uiState.status == "Connecting..." -> Color(0xFF5B8DEF)
        uiState.ready -> Color(0xFF27C786)
        else -> Color(0xFF5B8DEF)
    }

    val pulseSpeed = when {
        uiState.error != null -> 450
        !uiState.connected -> 2200
        uiState.ready -> 1800
        else -> 900
    }

    val animatedColor by animateColorAsState(
        targetValue = orbColor,
        animationSpec = tween(600),
        label = "orbColor"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orb")
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(pulseSpeed, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(pulseSpeed, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Jarvis",
                style = MaterialTheme.typography.headlineLarge,
                color = Color(0xFF182033),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                uiState.status,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF66708A),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            if (uiState.transcript.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                ) {
                    Text(
                        uiState.transcript,
                        modifier = Modifier.padding(18.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFF182033),
                        textAlign = TextAlign.Center,
                        maxLines = 5
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(230.dp)
                .scale(scale)
                .background(animatedColor.copy(alpha = alpha), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(modifier = Modifier.size(166.dp).background(Color.White.copy(alpha = 0.35f), CircleShape))
            Box(modifier = Modifier.size(108.dp).background(animatedColor.copy(alpha = 0.45f), CircleShape))
            Box(modifier = Modifier.size(52.dp).background(Color.White.copy(alpha = 0.8f), CircleShape))
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (uiState.error != null) {
                Text(uiState.error!!, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE85D75), maxLines = 2)
                Spacer(modifier = Modifier.height(8.dp))
            }
            Text(
                when {
                    uiState.error != null -> "error"
                    !uiState.connected && uiState.status == "Connecting..." -> "connecting..."
                    !uiState.connected -> "disconnected"
                    uiState.ready -> "listening"
                    else -> "setting up session..."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF66708A)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = {
                    if (uiState.connected || uiState.status == "Connecting...") {
                        firebaseLiveClient.disconnect()
                    } else {
                        firebaseLiveClient.connect()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (uiState.connected || uiState.status == "Connecting...") Color(0xFF66708A) else Color(0xFF5B8DEF)
                )
            ) {
                Text(if (uiState.connected || uiState.status == "Connecting...") "Disconnect" else "Connect")
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onOpenSettings) {
                    Text("Settings")
                }
                OutlinedButton(onClick = onOpenMqttTools) {
                    Text("MQTT Tools")
                }
            }
        }
    }
}
