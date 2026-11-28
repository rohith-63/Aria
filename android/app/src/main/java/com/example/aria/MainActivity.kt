package com.example.aria

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        AssistantCore.init(this)
        setContent { AriaTheme { Root() } }
    }
    override fun onStop() { super.onStop(); if (!OverlayService.running) AssistantCore.stopAll() }
}

class Ask(val title: String, val body: String, val go: () -> Unit)
fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

@Composable fun AriaTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xFF8AB4FF), onPrimary = Color(0xFF0E1117), background = Color(0xFF0E1117), surface = Color(0xFF171B24))
    else lightColorScheme(primary = Color(0xFF3D5AFE)), content = content)
}

@Composable fun Root() {
    val ctx = LocalContext.current
    var settings by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    val req = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    DisposableEffect(Unit) {
        val lc = (ctx as ComponentActivity).lifecycle
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        lc.addObserver(o); onDispose { lc.removeObserver(o) }
    }
    val micAsk = Ask("Microphone", "Aria needs the microphone so you can speak to it. It listens only while the mic is active on screen; nothing is recorded in the background.") { req.launch(Manifest.permission.RECORD_AUDIO) }
    val onMic: () -> Unit = { if (!has(ctx, Manifest.permission.RECORD_AUDIO)) { ask = micAsk } else { AssistantCore.toggleMic() } }
    val toggleFloat: () -> Unit = {
        if (OverlayService.running) { ctx.stopService(Intent(ctx, OverlayService::class.java)) }
        else if (!Settings.canDrawOverlays(ctx) || !has(ctx, Manifest.permission.RECORD_AUDIO)) { ask = Ask("Setup needed", "Allow the microphone and “Display over other apps” in Settings first.") { settings = true } }
        else { ContextCompat.startForegroundService(ctx, Intent(ctx, OverlayService::class.java)) }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.systemBarsPadding().imePadding().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Aria", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = toggleFloat) { Text(if (OverlayService.running) "Floating: on" else "Floating: off") }
                TextButton(onClick = { settings = !settings }) { Text(if (settings) "Back" else "Settings") }
            }
            if (settings) SettingsScreen(tick, { ask = it }, { req.launch(it) }) else Chat(onMic)
        }
    }
    ask?.let { a ->
        AlertDialog(onDismissRequest = { ask = null }, title = { Text(a.title) }, text = { Text(a.body) },
            confirmButton = { TextButton(onClick = { ask = null; a.go() }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("Not now") } })
    }
    AssistantCore.pending?.let { ConfirmDialog(it) }
}

@Composable fun ConfirmDialog(p: Pending) {
    var t by remember(p) { mutableStateOf(p.text) }
    AlertDialog(onDismissRequest = { AssistantCore.cancel() }, title = { Text("Confirm") },
        text = { Column { Text(p.title); if (p.editable) OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth()) else if (p.text.isNotBlank()) Text(p.text) } },
        confirmButton = { TextButton(onClick = { AssistantCore.confirm(t) }) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = { AssistantCore.cancel() }) { Text("Cancel") } })
}

@Composable fun ColumnScope.Chat(onMic: () -> Unit) {
    val msgs = AssistantCore.messages
    val ls = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) ls.animateScrollToItem(msgs.size - 1) }
    if (msgs.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
        Text("Tap the mic and just talk.\nTry: “Set an alarm for 6 AM”", textAlign = TextAlign.Center)
    } else LazyColumn(Modifier.weight(1f), state = ls, verticalArrangement = Arrangement.spacedBy(8.dp)) { items(msgs.size) { Bubble(msgs[it]) } }
    AssistantCore.screenText?.let { AssistChip(onClick = { AssistantCore.screenText = null }, label = { Text("● Screen content attached — tap to clear") }) }
    AssistantCore.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (AssistantCore.status == Status.Listening && AssistantCore.partial.isNotBlank()) Text(AssistantCore.partial)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Remind me to ", "Message ", "Search for ").forEach { s -> AssistChip(onClick = { input = s }, label = { Text(s.trim() + "…") }) }
    }
    Box(Modifier.fillMaxWidth(), Alignment.Center) { MicButton(onMic) }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Or type here") }, singleLine = true)
        TextButton(onClick = { AssistantCore.send(input); input = "" }) { Text("Send") }
    }
}

@Composable fun Bubble(m: Msg) {
    val me = m.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (me) Arrangement.End else Arrangement.Start) {
        Surface(shape = RoundedCornerShape(18.dp), modifier = Modifier.widthIn(max = 300.dp),
            color = if (me) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant) {
            Text(m.text, Modifier.padding(12.dp, 8.dp))
        }
    }
}

@Composable fun MicButton(onClick: () -> Unit) {
    val st = AssistantCore.status
    val target = when (st) { Status.Listening -> 1f + AssistantCore.level * 0.25f; Status.Thinking -> 1.08f; Status.Speaking -> 1.12f; else -> 1f }
    val scale by animateFloatAsState(target, label = "scale")
    val pulse by rememberInfiniteTransition(label = "p").animateFloat(1f, 1.08f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pp")
    val color = when (st) { Status.Listening -> Color(0xFFFF5470); Status.Thinking -> Color(0xFFFFB020); Status.Speaking -> Color(0xFF2ECC9A); else -> MaterialTheme.colorScheme.primary }
    Box(Modifier.padding(8.dp).size(112.dp)
        .graphicsLayer { val s = scale * (if (st != Status.Idle) pulse else 1f); scaleX = s; scaleY = s }
        .background(color, CircleShape)
        .clickable {
            if (st == Status.Speaking) { AssistantCore.voice.stopSpeaking(); AssistantCore.listen() } else onClick()
        }, contentAlignment = Alignment.Center) {
        Text(when (st) { Status.Listening -> "Listening"; Status.Thinking -> "Thinking"; Status.Speaking -> "Tap to interrupt"; else -> "Tap to talk" },
            color = Color.White, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
    }
}

@Composable fun Perm(title: String, why: String, ok: Boolean, act: () -> Unit, manage: () -> Unit, ask: (Ask) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.Bold); Text(why, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { if (ok) manage() else ask(Ask(title, why, act)) }) { Text(if (ok) "Granted — manage / revoke" else "Allow") }
        }
    }
}

@Composable fun ColumnScope.SettingsScreen(tick: Int, ask: (Ask) -> Unit, req: (String) -> Unit) {
    val ctx = LocalContext.current
    var server by remember { mutableStateOf(Store.get(ctx, "server", "http://10.0.2.2:8000")) }
    var token by remember { mutableStateOf(Store.get(ctx, "token", "")) }
    val appSettings = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
    val a11y = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    val overlay = { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Server", fontWeight = FontWeight.Bold)
        OutlinedTextField(server, { server = it; Store.put(ctx, "server", it) }, Modifier.fillMaxWidth(), label = { Text("URL") }, singleLine = true)
        OutlinedTextField(token, { token = it; Store.put(ctx, "token", it) }, Modifier.fillMaxWidth(), label = { Text("App token") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        Text("Language", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("English" to "en-IN", "తెలుగు" to "te-IN", "हिन्दी" to "hi-IN", "தமிழ்" to "ta-IN").forEach { (n, c) ->
                FilterChip(selected = AssistantCore.lang == c, onClick = { AssistantCore.changeLang(c) }, label = { Text(n) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Keep listening after replies", Modifier.weight(1f))
            Switch(AssistantCore.continuous, { AssistantCore.changeContinuous(it) })
        }
        Text("Permissions (you stay in control)", fontWeight = FontWeight.Bold)
        Perm("Microphone", "To hear your voice. Used only while the mic is active.", has(ctx, Manifest.permission.RECORD_AUDIO), { req(Manifest.permission.RECORD_AUDIO) }, appSettings, ask)
        Perm("Contacts", "To find who you want to message. Contacts are looked up on your phone and are not uploaded.", has(ctx, Manifest.permission.READ_CONTACTS), { req(Manifest.permission.READ_CONTACTS) }, appSettings, ask)
        if (Build.VERSION.SDK_INT >= 33) Perm("Notifications", "To show the “Aria is available” notice while the floating assistant runs.", has(ctx, Manifest.permission.POST_NOTIFICATIONS), { req(Manifest.permission.POST_NOTIFICATIONS) }, appSettings, ask)
        Perm("Display over other apps", "To show the floating Aria bubble above other apps. Android will open its settings page.", Settings.canDrawOverlays(ctx), overlay, overlay, ask)
        Perm("Screen reading (Accessibility)", "Lets Aria read text on your screen ONLY when you tap “Ask screen” or “Summarize”. It never reads in the background, skips password fields, and a notice shows while screen content is attached. Android will open Accessibility settings.", ScreenReaderService.instance != null, a11y, a11y, ask)
        OutlinedButton(onClick = { AssistantCore.clearHistory() }) { Text("Clear conversation history") }
    }
}
