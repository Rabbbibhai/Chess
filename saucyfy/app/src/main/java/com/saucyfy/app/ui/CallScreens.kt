package com.saucyfy.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.saucyfy.app.CallCenter

/** Returns a function that asks for microphone (+ camera for video) first, then runs the action. */
@Composable
fun rememberCallStarter(): (Boolean, () -> Unit) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) pending?.invoke()
        pending = null
    }
    return { video, action ->
        val needed = if (video) {
            listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            listOf(Manifest.permission.RECORD_AUDIO)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pending = action
            launcher.launch(missing.toTypedArray())
        }
    }
}

@Composable
private fun RoundBtn(label: String, active: Boolean, onClick: () -> Unit, red: Boolean = false, big: Boolean = false) {
    val container = when {
        red -> Color(0xFFE53935)
        active -> Color.White
        else -> Color(0x40FFFFFF)
    }
    val content = if (active && !red) Color.Black else Color.White
    FilledIconButton(
        onClick = onClick,
        modifier = Modifier.size(if (big) 72.dp else 58.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = content)
    ) { Text(label, fontSize = if (big) 28.sp else 22.sp) }
}

@Composable
private fun PeerCover(name: String, avatar: String?, line: String) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0E2A55), Color(0xFF05070D)))),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(avatar, name, 120.dp)
            Text(name, style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text(line, style = MaterialTheme.typography.bodyLarge, color = Color(0xB3FFFFFF))
        }
    }
}

/** The call in progress (audio or video). */
@Composable
fun CallScreen(st: CallCenter.State) {
    val info = st.active ?: return
    val connected = st.phase == "Connected"
    Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            if (st.mediaReady) {
                AndroidView(
                    factory = { ctx -> CallCenter.webView() ?: View(ctx) },
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (!info.video || !connected) {
                PeerCover(info.name, info.avatar, st.phase.ifBlank { "Calling..." })
            }
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoundBtn(if (st.muted) "\uD83D\uDD07" else "\uD83C\uDFA4", st.muted, { CallCenter.setMuted(!st.muted) })
                if (info.video) {
                    RoundBtn("\uD83D\uDCF7", st.camOff, { CallCenter.setCamOff(!st.camOff) })
                    RoundBtn("\uD83D\uDD04", false, { CallCenter.flip() })
                }
                RoundBtn("\uD83D\uDD0A", st.speaker, { CallCenter.setSpeaker(!st.speaker) })
                RoundBtn("\u2715", false, { CallCenter.hangUp() }, red = true, big = true)
            }
        }
    }
}

/** Pop-up for a ringing call: Accept or Decline. */
@Composable
fun IncomingCallScreen(info: CallCenter.Info, onAccept: () -> Unit, onDecline: () -> Unit) {
    Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().systemBarsPadding()) {
            PeerCover(
                info.name,
                info.avatar,
                if (info.video) "Incoming video call" else "Incoming voice call"
            )
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 56.dp),
                horizontalArrangement = Arrangement.spacedBy(64.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledIconButton(
                        onClick = onDecline,
                        modifier = Modifier.size(76.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFE53935), contentColor = Color.White)
                    ) { Text("\u2715", fontSize = 30.sp) }
                    Text("Decline", color = Color.White)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledIconButton(
                        onClick = onAccept,
                        modifier = Modifier.size(76.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF2E9E4F), contentColor = Color.White)
                    ) { Text("\uD83D\uDCDE", fontSize = 30.sp) }
                    Text("Accept", color = Color.White)
                }
            }
        }
    }
}
