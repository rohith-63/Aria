package com.example.aria

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ServiceCompat
import kotlin.math.abs

class OverlayService : Service() {
    companion object { var running by mutableStateOf(false) }

    private lateinit var wm: WindowManager
    private var bubble: TextView? = null
    private var panel: LinearLayout? = null
    private var panelShown = false
    private lateinit var status: TextView
    private lateinit var indicator: TextView
    private lateinit var confirmRow: LinearLayout

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        startFg()
        if (bubble == null) {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            AssistantCore.init(this)
            buildPanel(); buildBubble()
            AssistantCore.onUpdate = { refresh() }
            running = true
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        AssistantCore.onUpdate = null; AssistantCore.stopAll()
        bubble?.let { wm.removeView(it) }
        if (panelShown) panel?.let { wm.removeView(it) }
        running = false
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lp(w: Int, h: Int, g: Int) = WindowManager.LayoutParams(w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT).apply { gravity = g }

    private fun buildBubble() {
        val b = TextView(this).apply {
            text = "AI"; gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 16f
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF3D5AFE.toInt()) }
        }
        val p = lp(dp(56), dp(56), Gravity.TOP or Gravity.START).apply { x = dp(16); y = dp(200) }
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
        b.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = p.x; sy = p.y; dx = e.rawX; dy = e.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - dx) > 10 || abs(e.rawY - dy) > 10) moved = true
                    p.x = sx + (e.rawX - dx).toInt(); p.y = sy + (e.rawY - dy).toInt(); wm.updateViewLayout(v, p); true
                }
                MotionEvent.ACTION_UP -> { if (!moved) togglePanel(); true }
                else -> false
            }
        }
        wm.addView(b, p); bubble = b
    }

    private fun btn(t: String, f: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 12f; setOnClickListener { f() }
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    private fun buildPanel() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xF21B1F2A.toInt()) }
        }
        status = TextView(this).apply { setTextColor(Color.WHITE); textSize = 15f; maxLines = 8; text = "Tap Listen and speak." }
        indicator = TextView(this).apply {
            setTextColor(0xFFFFB020.toInt()); textSize = 12f; visibility = View.GONE
            text = "● Screen content attached — tap to clear"
            setOnClickListener { AssistantCore.screenText = null; refresh() }
        }
        confirmRow = LinearLayout(this).apply {
            visibility = View.GONE
            addView(btn("Confirm") { AssistantCore.confirm() }); addView(btn("Cancel") { AssistantCore.cancel() })
        }
        val row = LinearLayout(this).apply {
            addView(btn("Listen") { AssistantCore.toggleMic() })
            addView(btn("Ask screen") { if (grab()) AssistantCore.listen() })
            addView(btn("Summarize") { if (grab()) AssistantCore.send("Summarize what's on my screen.") })
            addView(btn("Hide") { togglePanel() })
        }
        col.addView(status); col.addView(indicator); col.addView(confirmRow); col.addView(row)
        panel = col
    }

    private fun togglePanel() {
        val p = panel ?: return
        if (panelShown) wm.removeView(p) else { wm.addView(p, lp(dp(340), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { y = dp(48) }); refresh() }
        panelShown = !panelShown
    }

    private fun grab(): Boolean {
        val s = ScreenReaderService.snapshot()
        if (s == null) { status.text = "Screen reading is off. Enable it in Aria's settings."; return false }
        AssistantCore.screenText = s
        Toast.makeText(this, "Aria is reading your screen", Toast.LENGTH_SHORT).show()
        refresh(); return true
    }

    private fun refresh() {
        if (!panelShown) return
        val c = AssistantCore; val p = c.pending
        status.text = when {
            p != null -> p.title
            c.status == Status.Listening -> "Listening… ${c.partial}"
            c.status == Status.Thinking -> "Thinking…"
            else -> c.messages.lastOrNull { it.role == "assistant" }?.text ?: "Tap Listen and speak."
        }
        confirmRow.visibility = if (p != null) View.VISIBLE else View.GONE
        indicator.visibility = if (c.screenText != null) View.VISIBLE else View.GONE
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("aria", "Aria assistant", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, OverlayService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "aria").setContentTitle("Aria is available")
            .setContentText("Floating assistant is on. Tap Stop to turn it off.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(Notification.Action.Builder(0, "Stop", stop).build()).build()
        ServiceCompat.startForeground(this, 1, n, if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
    }
}
