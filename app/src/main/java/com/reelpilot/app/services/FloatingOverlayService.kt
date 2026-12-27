package com.reelpilot.app.services

import android.app.Service
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ServiceCompat
import com.reelpilot.app.ReelPilotApplication
import com.reelpilot.app.automation.ScrollState
import com.reelpilot.app.commands.Command
import com.reelpilot.app.settings.AppSettings
import com.reelpilot.app.settings.AutoScrollMode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A genuine TYPE_APPLICATION_OVERLAY window owned and removed by this foreground service. */
class FloatingOverlayService : Service() {
    private val runtime get() = (application as ReelPilotApplication).runtime
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowContext: Context
    private lateinit var manager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var root: LinearLayout? = null
    private var mic: Button? = null
    private var auto: Button? = null
    private var pause: Button? = null
    private var modeButton: Button? = null
    private var indicator: TextView? = null
    private var expanded = false
    private var observing = false
    private var scale = 1f
    private var windowReady = false

    override fun onCreate() {
        super.onCreate()
        try {
            val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
                ?: error("No default display")
            val displayContext = createDisplayContext(display)
            windowContext = if (Build.VERSION.SDK_INT >= 30) displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null) else displayContext
            manager = windowContext.getSystemService(WindowManager::class.java)
            params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = dp(12f); y = dp(150f) }
            windowReady = true
        } catch (_: Exception) {
            runtime.showMessage("Android could not initialize the floating display. Start again from ReelPilot.")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!windowReady) { stopSelf(); return START_NOT_STICKY }
        if (intent?.action == ACTION_STOP_ALL) { runtime.stopAll(); stopSelf(); return START_NOT_STICKY }
        if (!Settings.canDrawOverlays(this)) {
            runtime.showMessage("Overlay permission is missing. Grant Display over other apps in Setup.")
            stopSelf(); return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(this, ServiceNotifications.OVERLAY_ID,
                ServiceNotifications.create(this, false, "Floating controls active · Stop all available here"),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
            if (root == null) rebuild(runtime.settings.value)
            runtime.overlayVisible(root != null)
        } catch (_: Exception) {
            runtime.showMessage("Android could not display floating controls. Check overlay permission and start again from ReelPilot.")
            stopSelf(); return START_NOT_STICKY
        }
        if (!observing) {
            observing = true
            scope.launch {
                runtime.settings.collect { settings ->
                    if (root != null && scale != settings.overlayScale) rebuild(settings)
                    else if (root != null) {
                        params.alpha = settings.overlayOpacity.coerceAtMost(if (Build.VERSION.SDK_INT >= 31) 0.8f else 1f)
                        updatePosition(); updateIndicators()
                    }
                }
            }
            scope.launch {
                combine(runtime.voice.state, runtime.autoScroll.state, runtime.connection, runtime.completion.status, runtime.autoScroll.heldByPlayback) { _, _, _, _, _ -> Unit }
                    .collect { updateIndicators() }
            }
            scope.launch {
                combine(runtime.voice.state.map { it.active to it.listening }.distinctUntilChanged(), runtime.autoScroll.state, runtime.autoScroll.mode, runtime.autoScroll.heldByPlayback, runtime.connection) { voice, scroll, mode, held, connection ->
                    "$connection · $mode ${scroll.name.lowercase()}${if (held) " (playback held)" else ""} · ${if (voice.first) "Microphone active" else "Microphone off"}"
                }.distinctUntilChanged().collect { status ->
                    getSystemService(NotificationManager::class.java).notify(ServiceNotifications.OVERLAY_ID,
                        ServiceNotifications.create(this@FloatingOverlayService, false, status))
                }
            }
            scope.launch { runtime.message.collect { message -> if (message.isNotBlank()) Toast.makeText(this@FloatingOverlayService, message, Toast.LENGTH_LONG).show() } }
        }
        return START_NOT_STICKY
    }

    private fun rebuild(settings: AppSettings) {
        if (!Settings.canDrawOverlays(this)) { runtime.stopAll(); stopSelf(); return }
        removeWindow()
        scale = settings.overlayScale
        // Android 12+ limits the opacity of untrusted windows for pass-through touches.
        params.alpha = settings.overlayOpacity.coerceAtMost(if (Build.VERSION.SDK_INT >= 31) 0.8f else 1f)
        val panel = LinearLayout(windowContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            background = shape(Color.rgb(24, 24, 43), 20f, Color.rgb(100, 81, 160))
            elevation = dp(8f).toFloat()
            isSoundEffectsEnabled = false
        }
        val row = LinearLayout(windowContext).apply { gravity = Gravity.CENTER_VERTICAL }
        val grip = TextView(windowContext).apply {
            text = "⋮⋮"; textSize = 22f; setTextColor(Color.rgb(180, 154, 255)); gravity = Gravity.CENTER
            contentDescription = "Drag floating controls"; isClickable = true
            isSoundEffectsEnabled = false
        }
        row.addView(grip, LinearLayout.LayoutParams(dp(28f), buttonSize()))
        attachDrag(grip)
        mic = control("Mic", "Start microphone") { runtime.toggleVoice(this, fromOverlay = true) }
        row.addView(mic)
        row.addView(control("↓", "Next video") { runtime.execute(Command.NEXT) })
        row.addView(control(if (expanded) "−" else "+", if (expanded) "Collapse controls" else "Expand controls") { expanded = !expanded; rebuild(runtime.settings.value) })
        row.addView(control("■", "Stop scrolling and listening") { runtime.stopAll() })
        panel.addView(row)
        if (expanded) {
            indicator = TextView(windowContext).apply {
                setTextColor(Color.rgb(127, 180, 255)); textSize = 11f; setPadding(dp(5f), dp(4f), dp(5f), dp(4f))
                maxLines = 3; ellipsize = TextUtils.TruncateAt.END
                text = "${runtime.autoScroll.state.value.name.lowercase()} · ${settings.intervalSeconds}s"
            }
            panel.addView(indicator, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(62f)))
            val actions = LinearLayout(windowContext).apply { gravity = Gravity.CENTER }
            actions.addView(control("↑", "Previous video") { runtime.execute(Command.PREVIOUS) })
            actions.addView(control("Back", "Android Back") { runtime.execute(Command.BACK) })
            actions.addView(control("Play", "Play video") { runtime.execute(Command.VIDEO_PLAY) })
            actions.addView(control("Pause\nvideo", "Pause video") { runtime.execute(Command.VIDEO_PAUSE) })
            panel.addView(actions)
            val automation = LinearLayout(windowContext).apply { gravity = Gravity.CENTER }
            pause = control("Pause\nscroll", "Pause scrolling") { runtime.execute(Command.SCROLL_PAUSE) }
            automation.addView(pause)
            automation.addView(control("Resume\nscroll", "Resume scrolling") { runtime.execute(Command.SCROLL_RESUME) })
            auto = control(if (runtime.autoScroll.state.value == ScrollState.STOPPED) "Auto" else "Auto ✓", "Toggle auto-scroll") {
                runtime.execute(if (runtime.autoScroll.state.value == ScrollState.STOPPED) Command.AUTO_SCROLL_ON else Command.AUTO_SCROLL_OFF)
            }
            automation.addView(auto)
            modeButton = control(settings.autoScrollMode.name.substringBefore('_').lowercase(), "Change auto-scroll mode") {
                val current = runtime.settings.value
                val next = AutoScrollMode.entries[(current.autoScrollMode.ordinal + 1) % AutoScrollMode.entries.size]
                runtime.saveSettings(current.copy(autoScrollMode = next))
            }
            automation.addView(modeButton)
            panel.addView(automation)
            panel.addView(TextView(windowContext).apply {
                text = "Hide floating controls"; textSize = 12f; gravity = Gravity.CENTER
                setTextColor(Color.rgb(185, 182, 205)); setPadding(0, dp(8f), 0, dp(8f))
                contentDescription = "Hide floating controls and stop automation"
                isSoundEffectsEnabled = false
                setOnClickListener { stopSelf() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42f)))
        } else { auto = null; pause = null; indicator = null; modeButton = null }
        try {
            manager.addView(panel, params); root = panel
            panel.post { clampPosition(); updatePosition(); updateIndicators() }
        } catch (_: Exception) {
            root = null
            runtime.showMessage("Floating window could not be added. Check display-over-apps permission.")
            stopSelf()
        }
    }

    private fun updateIndicators() {
        val voice = runtime.voice.state.value
        mic?.text = if (voice.listening) "●" else "Mic"
        mic?.setTextColor(if (voice.active) Color.rgb(104, 223, 196) else Color.WHITE)
        mic?.contentDescription = if (voice.active) "Stop listening" else "Start microphone"
        val settings = runtime.settings.value
        val scroll = runtime.autoScroll.state.value
        val completion = runtime.completion.status.value
        auto?.text = if (scroll == ScrollState.STOPPED) "Auto" else "Auto ✓"
        auto?.contentDescription = if (scroll == ScrollState.STOPPED) "Enable auto-scroll" else "Disable auto-scroll"
        modeButton?.text = settings.autoScrollMode.name.substringBefore('_').lowercase()
        indicator?.text = "A11y ${runtime.connection.value.name.lowercase()} · Mic ${if (voice.listening) "listening" else if (voice.active) "ready" else "off"}\n" +
            "${settings.autoScrollMode.label} ${scroll.name.lowercase()}${if (runtime.autoScroll.heldByPlayback.value) " · held" else ""}\nVideo ${completion.playback.name.lowercase()} · ${if (completion.available) "timeline ready" else "no verified end"}"
    }

    private fun control(label: String, description: String, action: () -> Unit) = Button(windowContext).apply {
        text = label; contentDescription = description; textSize = 12f; setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD; isAllCaps = false; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(0, 0, 0, 0)
        background = shape(Color.rgb(41, 37, 67), 13f)
        isSoundEffectsEnabled = false
        layoutParams = LinearLayout.LayoutParams(buttonSize(), buttonSize()).apply { setMargins(dp(2f), dp(2f), dp(2f), dp(2f)) }
        setOnClickListener { action() }
    }

    @Suppress("ClickableViewAccessibility")
    private fun attachDrag(grip: View) {
        var initialX = 0; var initialY = 0; var touchX = 0f; var touchY = 0f
        grip.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { initialX = params.x; initialY = params.y; touchX = event.rawX; touchY = event.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt(); params.y = initialY + (event.rawY - touchY).toInt()
                    clampPosition(); updatePosition(); true
                }
                MotionEvent.ACTION_UP -> { view.performClick(); true }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }
    private fun clampPosition() {
        val bounds = screenBounds()
        val window = root ?: return
        params.x = params.x.coerceIn(0, (bounds.width() - window.measuredWidth).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (bounds.height() - window.measuredHeight).coerceAtLeast(0))
    }
    private fun screenBounds(): Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = manager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return Rect(0, 0, metrics.bounds.width() - insets.left - insets.right, metrics.bounds.height() - insets.top - insets.bottom)
        }
        @Suppress("DEPRECATION")
        return Rect().also { manager.defaultDisplay.getRectSize(it) }
    }
    private fun updatePosition() {
        root?.let { view -> try { manager.updateViewLayout(view, params) } catch (_: Exception) { runtime.stopAll(); stopSelf() } }
    }
    private fun removeWindow() {
        root?.let { runCatching { manager.removeViewImmediate(it) } }
        root = null; mic = null; auto = null; pause = null; indicator = null; modeButton = null
    }
    private fun dp(value: Float) = (value * resources.displayMetrics.density).toInt()
    private fun buttonSize(): Int {
        val maximum = ((screenBounds().width() - dp(62f)) / 4).coerceAtLeast(dp(36f))
        return dp((48f * scale).coerceAtLeast(48f)).coerceAtMost(maximum)
    }
    private fun shape(color: Int, radius: Float, border: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (border != null) setStroke(dp(1f), border)
    }
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); if (root != null) rebuild(runtime.settings.value) }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        runtime.overlayVisible(false)
        runtime.stopAll()
        scope.cancel(); removeWindow()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    companion object { const val ACTION_STOP_ALL = "com.reelpilot.app.OVERLAY_STOP_ALL" }
}
