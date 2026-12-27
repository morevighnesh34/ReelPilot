package com.reelpilot.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelpilot.app.automation.ScrollState
import com.reelpilot.app.automation.CompletionStatus
import com.reelpilot.app.settings.AutoScrollMode
import com.reelpilot.app.accessibility.AccessibilityConnectionState
import com.reelpilot.app.commands.Command
import com.reelpilot.app.permissions.PermissionState
import com.reelpilot.app.settings.AppSettings
import com.reelpilot.app.settings.ListeningMode
import com.reelpilot.app.speech.VoiceState
import com.reelpilot.app.ui.AppStateViewModel
import com.reelpilot.app.utils.HistoryEntry

private enum class Page(val label: String, val icon: ImageVector) {
    HOME("Pilot", Icons.Default.PlayArrow), SETTINGS("Settings", Icons.Default.Tune),
    COMMANDS("Commands", Icons.Default.RecordVoiceOver), PERMISSIONS("Setup", Icons.Default.Security)
}

@Composable
fun ReelPilotApp(model: AppStateViewModel) {
    var page by remember { mutableStateOf(Page.HOME) }
    val context = LocalContext.current
    val permissions by model.permissions.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val voice by model.voice.collectAsStateWithLifecycle()
    val scroll by model.scroll.collectAsStateWithLifecycle()
    val connected by model.connected.collectAsStateWithLifecycle()
    val connection by model.connection.collectAsStateWithLifecycle()
    val completion by model.completion.collectAsStateWithLifecycle()
    val playbackHold by model.playbackHold.collectAsStateWithLifecycle()
    val latency by model.latency.collectAsStateWithLifecycle()
    val overlay by model.overlay.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val foregroundApp by model.foregroundApp.collectAsStateWithLifecycle()
    var pendingMic by remember { mutableStateOf(false) }
    val micRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.refreshPermissions()
        if (granted && pendingMic) model.toggleVoice(context)
        else if (!granted) model.showMessage("Microphone denied. Grant it in Android app settings to use voice; touch controls still work.")
        pendingMic = false
    }
    val notificationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.refreshPermissions() }
    val listen: () -> Unit = {
        if (permissions.microphone) model.toggleVoice(context)
        else { pendingMic = true; micRequest.launch(Manifest.permission.RECORD_AUDIO) }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Page.entries.forEach { destination ->
                    NavigationBarItem(selected = page == destination, onClick = { page = destination },
                        icon = { Icon(destination.icon, contentDescription = null) }, label = { Text(destination.label) })
                }
            }
        }
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 24.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Brand()
                AnimatedVisibility(message.isNotBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            IconButton(onClick = model::dismissMessage) { Icon(Icons.Default.Close, "Dismiss message") }
                        }
                    }
                }
                when (page) {
                    Page.HOME -> MainScreen(settings, permissions, voice, scroll, connected, overlay, foregroundApp, history,
                        listen, model::stopAll, { model.execute(it) }, model::saveSettings,
                        { if (permissions.overlay) model.toggleOverlay(context) else safeOpen(context, model.permissionManager.overlayIntent(), model::showMessage) },
                        { page = Page.PERMISSIONS }, { page = Page.SETTINGS }, connectionState = connection,
                        completion = completion, playbackHold = playbackHold, latency = latency)
                    Page.SETTINGS -> SettingsScreen(settings, model::saveSettings)
                    Page.COMMANDS -> CommandReferenceScreen()
                    Page.PERMISSIONS -> PermissionSetupScreen(permissions, connected,
                        { safeOpen(context, model.permissionManager.accessibilityIntent(), model::showMessage) },
                        { pendingMic = false; micRequest.launch(Manifest.permission.RECORD_AUDIO) },
                        { safeOpen(context, model.permissionManager.overlayIntent(), model::showMessage) },
                        { if (Build.VERSION.SDK_INT >= 33) notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        { safeOpen(context, model.permissionManager.appSettingsIntent(), model::showMessage) }, connectionState = connection,
                        mediaAccess = { safeOpen(context, model.permissionManager.mediaAccessIntent(), model::showMessage) })
                }
            }
        }
    }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(54.dp).background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)), RoundedCornerShape(17.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayArrow, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        Column {
            Text("REELPILOT", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
            Text("Your voice. Your next video.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MainScreen(
    settings: AppSettings, permissions: PermissionState, voice: VoiceState, scroll: ScrollState,
    connected: Boolean, overlay: Boolean, foregroundApp: String, history: List<HistoryEntry>,
    onListen: () -> Unit, onStop: () -> Unit, onCommand: (Command) -> Unit,
    onSettings: (AppSettings) -> Unit, onOverlay: () -> Unit, onSetup: () -> Unit, onNavigateSettings: () -> Unit,
    connectionState: AccessibilityConnectionState = AccessibilityConnectionState.PERMISSION_DISABLED,
    completion: CompletionStatus = CompletionStatus(), playbackHold: Boolean = false, latency: String = ""
) {
    Section("Ready for takeoff", "Enable the permissions you want to use.") {
        StatusRow("Accessibility", connected, connectionState.name.lowercase().replace('_', ' '))
        StatusRow("Microphone", permissions.microphone)
        StatusRow("Floating controls", permissions.overlay)
        TextButton(onClick = onSetup) { Text("Open permission setup") }
    }
    Section("Voice control", "${settings.language} · ${if (settings.listeningMode == ListeningMode.HANDS_FREE) "Hands-free" else "Push-to-talk"}") {
        Text(voice.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
        if (voice.transcript.isNotBlank()) Text("Heard: ${voice.transcript}", style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onListen, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
            Icon(if (voice.active) Icons.Default.MicOff else Icons.Default.Mic, null)
            Spacer(Modifier.width(10.dp))
            Text(if (voice.active) "Stop listening" else "${if (settings.listeningMode == ListeningMode.HANDS_FREE) "Start hands-free" else "Tap to speak"}")
        }
        ToggleRow("Hands-free sessions", "Restarts with cooldown; stops after repeated errors or 15 minutes.",
            settings.listeningMode == ListeningMode.HANDS_FREE) {
            if (voice.active) onListen()
            onSettings(settings.copy(listeningMode = if (it) ListeningMode.HANDS_FREE else ListeningMode.PUSH_TO_TALK))
        }
    }
    Section("Auto-scroll", "${scroll.name.lowercase().replaceFirstChar { it.uppercase() }} · explicit start required") {
        ModeSelector(settings, onSettings)
        ToggleRow("Automatic next video", if (settings.autoScrollMode == AutoScrollMode.SMART) "Wait for verified completion; unavailable signals never trigger a swipe." else "Wait ${settings.intervalSeconds}s, then swipe up.", scroll != ScrollState.STOPPED) {
            onCommand(if (it) Command.AUTO_SCROLL_ON else Command.AUTO_SCROLL_OFF)
        }
        if (scroll != ScrollState.STOPPED) {
            OutlinedButton(onClick = { onCommand(if (scroll == ScrollState.RUNNING) Command.SCROLL_PAUSE else Command.SCROLL_RESUME) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (scroll == ScrollState.RUNNING) "Pause scrolling" else "Resume scrolling")
            }
        }
        if (settings.autoScrollDefault && scroll == ScrollState.STOPPED) Text("Preferred default is on. Tap the switch to start this session.", style = MaterialTheme.typography.bodySmall)
        SettingSlider("Video interval", settings.intervalSeconds.toFloat(), 3f..120f, "${settings.intervalSeconds} seconds") {
            onSettings(settings.copy(intervalSeconds = it.toInt()))
        }
        SettingSlider("Swipe duration", settings.gestureDurationMs.toFloat(), 150f..1500f, "${settings.gestureDurationMs} ms") {
            onSettings(settings.copy(gestureDurationMs = it.toInt()))
        }
        Text("Auto-scroll runs in Instagram, Facebook and YouTube. Enable other apps in Settings for other vertical feeds. Locking the phone pauses scrolling.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Section("Video playback & smart detection", "Playback and scrolling are independent controls.") {
        Text("Playback: ${completion.playback.name.lowercase()}")
        Text("Completion detection: ${if (completion.available) "timeline available" else "waiting / unavailable"}", color = MaterialTheme.colorScheme.secondary)
        Text(completion.message, style = MaterialTheme.typography.bodySmall)
        if (playbackHold) Text("Auto-scroll is armed but held by playback pause/buffering or your Pause video request.", color = MaterialTheme.colorScheme.tertiary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ControlButton("Play video", Icons.Default.PlayArrow, Modifier.weight(1f)) { onCommand(Command.VIDEO_PLAY) }
            ControlButton("Pause video", Icons.Default.Pause, Modifier.weight(1f)) { onCommand(Command.VIDEO_PAUSE) }
        }
        Text("For media-session controls and duration/position detection, grant optional media access in Setup. Apps may expose neither; Smart mode then waits safely.", style = MaterialTheme.typography.bodySmall)
    }
    Section("Take control", if (foregroundApp.isBlank()) "Open a video feed to use gestures." else "Foreground: $foregroundApp") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ControlButton("Previous", Icons.Default.KeyboardArrowUp, Modifier.weight(1f)) { onCommand(Command.PREVIOUS) }
            ControlButton("Next", Icons.Default.KeyboardArrowDown, Modifier.weight(1f)) { onCommand(Command.NEXT) }
            ControlButton("Back", Icons.AutoMirrored.Filled.ArrowBack, Modifier.weight(1f)) { onCommand(Command.BACK) }
        }
        OutlinedButton(onClick = onOverlay, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PictureInPictureAlt, null); Spacer(Modifier.width(8.dp))
            Text(if (overlay) "Hide floating controls" else "Show floating controls")
        }
        Text("Drag the floating grip to move it. Tap + to expand controls. The microphone uses your selected listening mode.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = onStop, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
            Icon(Icons.Default.Stop, null); Spacer(Modifier.width(8.dp)); Text("Stop scrolling & listening")
        }
    }
    Section("Command history", "This session only · no recordings saved") {
        if (history.isEmpty()) Text("Your recognized commands will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        history.take(12).forEach { entry ->
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text("${entry.time}  ${entry.phrase}", fontWeight = FontWeight.Medium)
                Text(entry.result, style = MaterialTheme.typography.bodySmall, color = if (entry.success) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
        TextButton(onClick = onNavigateSettings) { Text("Customize ReelPilot") }
        Text(latency, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
fun SettingsScreen(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    Section("Scrolling", "Applied immediately and saved on this device.") {
        ModeSelector(settings, onSettings)
        SettingSlider("Interval", settings.intervalSeconds.toFloat(), 3f..120f, "${settings.intervalSeconds}s") { onSettings(settings.copy(intervalSeconds = it.toInt())) }
        SettingSlider("Gesture duration", settings.gestureDurationMs.toFloat(), 150f..1500f, "${settings.gestureDurationMs} ms") { onSettings(settings.copy(gestureDurationMs = it.toInt())) }
        ToggleRow("Prefer auto-scroll on", "Shows an on preference at startup. You must tap Start each session.", settings.autoScrollDefault) { onSettings(settings.copy(autoScrollDefault = it)) }
        ToggleRow("Allow other vertical apps", "Auto-scroll may act in any foreground app except ReelPilot and protected system screens. Enable only when using a vertical feed.", settings.otherAppsEnabled) { onSettings(settings.copy(otherAppsEnabled = it)) }
        ToggleRow("Scroll while video is paused", "Separate opt-in: automatic scrolling may continue during a playback pause request or reported paused/buffering state.", settings.scrollWhilePaused) { onSettings(settings.copy(scrollWhilePaused = it)) }
    }
    Section("Floating controls", "Compact controls stay within screen boundaries.") {
        SettingSlider("Opacity", settings.overlayOpacity, 0.35f..1f, "${(settings.overlayOpacity * 100).toInt()}%") { onSettings(settings.copy(overlayOpacity = it)) }
        SettingSlider("Size", settings.overlayScale, 0.75f..1.25f, "${(settings.overlayScale * 100).toInt()}%") { onSettings(settings.copy(overlayScale = it)) }
    }
    Section("Voice & feedback", "Commands are in English. Android supplies recognition.") {
        AppSettings.languages.forEach { (tag, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = settings.language == tag, onClick = { onSettings(settings.copy(language = tag)) })
                Text(label)
            }
        }
        ToggleRow("Hands-free mode", "New sessions restart after a cooldown when Android allows it.", settings.listeningMode == ListeningMode.HANDS_FREE) { onSettings(settings.copy(listeningMode = if (it) ListeningMode.HANDS_FREE else ListeningMode.PUSH_TO_TALK)) }
        Text("Scroll sound effects: Off · Next/Previous and automatic swipes never generate ReelPilot tones.")
        ToggleRow("Voice feedback", "Optional spoken control status when the microphone is off. No Next/Previous confirmations.", settings.voiceFeedback) { onSettings(settings.copy(voiceFeedback = it)) }
        ToggleRow("Vibration feedback", "Brief vibration after a successful command.", settings.vibrationFeedback) { onSettings(settings.copy(vibrationFeedback = it)) }
    }
    Section("Performance", "One command per utterance · duplicate protection always enabled.") {
        ToggleRow("Fast command processing", "Accept stable high-confidence partial Next/Previous/Back results. Providers without confidence scores use final results.", settings.fastCommands) { onSettings(settings.copy(fastCommands = it)) }
        Text("Manual controls take priority over pending automatic work. Debug timings are available in command history and adb logcat under ReelPilotLatency.", style = MaterialTheme.typography.bodySmall)
    }
    Section("Privacy", "No account, backend, API key or saved audio.") {
        Text("ReelPilot prefers on-device speech recognition. Android's provider may process audio online under its privacy policy. No recordings are saved. Optional media access uses published sessions; notification contents are not read or stored. Smart/timer automation may inspect explicit playback controls and timelines, which are not saved.")
        Text("Pause / Pause scrolling pauses scrolling. Pause video / Pause reel controls playback and holds automation by default. Stop turns off scrolling and listening.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun CommandReferenceScreen() {
    Section("Say it. Pilot it.", "One command per phrase; speak after the listening indicator.") {
        Command.entries.forEach { command ->
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(command.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(command.action, style = MaterialTheme.typography.bodyMedium)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
        Text("Also try: “Go to next video”, “Scroll down”, “Previous video”, “Pause scrolling”, “Resume scrolling”, or “Go back”.", style = MaterialTheme.typography.bodyMedium)
        Text("Up means previous, and Down means next. Physical swipe direction is the reverse: next swipes up. Pause controls automatic scrolling, not the video's playback.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun PermissionSetupScreen(state: PermissionState, connected: Boolean, accessibility: () -> Unit,
    microphone: () -> Unit, overlay: () -> Unit, notifications: () -> Unit, appSettings: () -> Unit,
    connectionState: AccessibilityConnectionState = AccessibilityConnectionState.PERMISSION_DISABLED,
    mediaAccess: () -> Unit = {}) {
    Section("Permission setup", "Android requires you to grant each permission yourself.") {
        PermissionCard("Accessibility", connected, "Enables swipes and Android Back. Open Accessibility → Downloaded / Installed apps → ReelPilot scrolling controls → Enable. It can inspect exposed controls for Play. No screen content is stored.", "Open Accessibility Settings", accessibility)
        Text("Connection: ${connectionState.name.lowercase().replace('_', ' ')}")
        if (connectionState == AccessibilityConnectionState.PERMISSION_DISABLED) Text("Android has not enabled this service. A force-stop can also remove it from Android's enabled services list; enable it manually in Settings if that happened.")
        if (connectionState == AccessibilityConnectionState.CONNECTING) Text("Permission is enabled. Waiting for Android to bind the service; passive checks continue automatically.")
        if (connectionState == AccessibilityConnectionState.DISCONNECTED) Text("Permission is enabled but Android has not bound the service. Reopen the app, wait, and check phone battery restrictions. After a force-stop Android or your phone manufacturer may delay binding. ReelPilot cannot start or toggle this service itself.", color = MaterialTheme.colorScheme.error)
        PermissionCard("Microphone", state.microphone, "Used only during an explicitly started voice session. Android's recognition provider may process audio online. Stop immediately using the app, floating stop control or persistent notification.", "Grant microphone", microphone)
        PermissionCard("Display over other apps", state.overlay, "Shows a draggable control panel over your video app. After granting, return to Pilot and tap Show floating controls.", "Open overlay settings", overlay)
        PermissionCard("Notifications", state.notifications, "Shows ongoing voice and overlay controls with Stop actions. Android 13+ asks separately. Foreground services still appear in Android's active apps controls when notifications are denied.", "Grant notifications", notifications)
        PermissionCard("Optional media access", state.mediaAccess, "Android grants access to published media sessions through notification-listener access. ReelPilot does not read or store notification contents. This enables Play/Pause and Smart completion only when the foreground app exposes reliable media data. Android's consent grants broad notification access; this permission is optional.", "Open optional media access", mediaAccess)
        OutlinedButton(onClick = appSettings, modifier = Modifier.fillMaxWidth()) { Text("Open Android app settings") }
        Text("On newer Android versions, a sideloaded app may require App info → ⋮ → Allow restricted settings before you can manually enable accessibility. ReelPilot cannot grant this permission itself.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ModeSelector(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    Text("Auto-scroll mode", style = MaterialTheme.typography.titleSmall)
    AutoScrollMode.entries.forEach { mode ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = settings.autoScrollMode == mode, onClick = { onSettings(settings.copy(autoScrollMode = mode)) })
            Text(mode.label)
        }
    }
}

@Composable
private fun Section(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp)); content()
        }
    }
}

@Composable
private fun StatusRow(label: String, enabled: Boolean, override: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (enabled) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null, Modifier.size(18.dp), tint = if (enabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f).padding(start = 10.dp))
        Text(override ?: if (enabled) "Ready" else "Setup needed", style = MaterialTheme.typography.labelMedium,
            color = if (enabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ToggleRow(title: String, description: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = enabled, onCheckedChange = onChange)
    }
}

@Composable
private fun SettingSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, onCommit: (Float) -> Unit) {
    var pending by remember(value) { mutableFloatStateOf(value) }
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text(if (pending == value) display else if (range.endInclusive > 2) pending.toInt().toString() else "${(pending * 100).toInt()}%", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
    Slider(value = pending, onValueChange = { pending = it }, valueRange = range, onValueChangeFinished = { onCommit(pending) })
}

@Composable
private fun ControlButton(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp), shape = RoundedCornerShape(16.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, null); Text(label, style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun PermissionCard(title: String, enabled: Boolean, description: String, button: String, onClick: () -> Unit) {
    StatusRow(title, enabled)
    Text(description, style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(button) }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}

private fun safeOpen(context: Context, intent: Intent, message: (String) -> Unit) {
    runCatching { context.startActivity(intent) }.onFailure { message("Android could not open this settings screen. Use your phone's Settings app.") }
}
