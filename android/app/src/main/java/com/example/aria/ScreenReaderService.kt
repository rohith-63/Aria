package com.example.aria

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Reads visible text ONLY when snapshot() is called from a user tap. Events are ignored. */
class ScreenReaderService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(i: Intent?): Boolean { instance = null; return super.onUnbind(i) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object {
        var instance: ScreenReaderService? = null
        fun snapshot(): String? {
            val root = instance?.rootInActiveWindow ?: return null
            val sb = StringBuilder(); walk(root, sb); return sb.toString().trim()
        }
        private fun walk(n: AccessibilityNodeInfo?, sb: StringBuilder) {
            if (n == null || sb.length > 8000 || !n.isVisibleToUser || n.isPassword) return
            (n.text ?: n.contentDescription)?.let { if (it.isNotBlank()) sb.append(it).append('\n') }
            for (i in 0 until n.childCount) walk(n.getChild(i), sb)
        }
    }
}
