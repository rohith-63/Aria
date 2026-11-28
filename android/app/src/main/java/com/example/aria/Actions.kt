package com.example.aria

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.core.content.ContextCompat
import java.time.LocalDateTime
import java.time.ZoneId

object Actions {
    private fun start(c: Context, i: Intent) = c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Returns (name, number) pairs, or null when the contacts permission is missing. */
    fun findContact(c: Context, name: String): List<Pair<String, String>>? {
        if (ContextCompat.checkSelfPermission(c, android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val out = LinkedHashMap<String, String>()
        c.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$name%"), null)?.use { cur ->
            while (cur.moveToNext()) out.putIfAbsent(cur.getString(1).filter { it.isDigit() || it == '+' }, cur.getString(0))
        }
        return out.map { it.value to it.key }
    }

    fun run(c: Context, a: Act, text: String? = null, number: String? = null): String {
        val g = a.args
        try {
            return when (a.name) {
                "open_app" -> openApp(c, g.optString("name"))
                "web_search" -> {
                    start(c, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(g.optString("query")))))
                    "Searching for ${g.optString("query")}."
                }
                "set_alarm" -> {
                    start(c, Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, g.optInt("hour")).putExtra(AlarmClock.EXTRA_MINUTES, g.optInt("minute"))
                        .putExtra(AlarmClock.EXTRA_MESSAGE, text ?: g.optString("label")).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
                    "Alarm set for %02d:%02d.".format(g.optInt("hour"), g.optInt("minute"))
                }
                "create_calendar_event" -> {
                    val b = ms(g.getString("start"))
                    val e = g.optString("end").takeIf { it.isNotBlank() }?.let { ms(it) } ?: (b + 30 * 60_000)
                    start(c, Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, g.optString("title"))
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, b).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e)
                        .putExtra(CalendarContract.Events.HAS_ALARM, true))
                    "I opened your calendar with the event filled in. Tap Save to finish."
                }
                "draft_message" -> {
                    val num = number ?: return "I don't have a confirmed recipient."
                    val body = text ?: g.optString("text")
                    val wa = g.optString("app") == "whatsapp"
                    start(c, if (wa) Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${num.removePrefix("+")}?text=${Uri.encode(body)}"))
                    else Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$num")).putExtra("sms_body", body))
                    "I opened ${if (wa) "WhatsApp" else "Messages"} with your message ready. Tap Send to deliver it."
                }
                "share_text" -> {
                    start(c, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, text ?: g.optString("text")), null))
                    "Choose where to share it."
                }
                "copy_text" -> {
                    (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("Aria", g.optString("text")))
                    "Copied."
                }
                else -> "I can't do that yet."
            }
        } catch (e: Exception) { return "That didn't work: ${e.message}" }
    }

    private fun openApp(c: Context, name: String): String {
        val pm = c.packageManager
        val l = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val hit = l.firstOrNull { it.loadLabel(pm).toString().equals(name, true) }
            ?: l.firstOrNull { it.loadLabel(pm).toString().contains(name, true) }
            ?: return "I couldn't find an app called $name."
        start(c, pm.getLaunchIntentForPackage(hit.activityInfo.packageName) ?: return "I couldn't open $name.")
        return "Opening ${hit.loadLabel(pm)}."
    }
}
