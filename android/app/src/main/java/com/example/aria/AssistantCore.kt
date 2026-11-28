package com.example.aria

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class Status { Idle, Listening, Thinking, Speaking }
data class Pending(val act: Act, val title: String, val text: String, val number: String? = null, val editable: Boolean = false)

object AssistantCore : Voice.Callbacks {
    lateinit var app: Context
    lateinit var voice: Voice
    val messages = mutableStateListOf<Msg>()
    var status by mutableStateOf(Status.Idle)
    var partial by mutableStateOf("")
    var level by mutableStateOf(0f)
    var pending by mutableStateOf<Pending?>(null)
    var screenText by mutableStateOf<String?>(null)   // in memory only, never persisted
    var error by mutableStateOf<String?>(null)
    var lang by mutableStateOf("en-IN")
    var continuous by mutableStateOf(false)
    var onUpdate: (() -> Unit)? = null
    private val queue = ArrayDeque<Act>()
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val yes = Regex("^(yes|yeah|yep|confirm|send( it)?|ok(ay)?|do it)\\b", RegexOption.IGNORE_CASE)
    private val no = Regex("^(no|nope|cancel|stop|don't)\\b", RegexOption.IGNORE_CASE)

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        voice = Voice(app, this)
        lang = Store.get(app, "lang", "en-IN")
        continuous = Store.get(app, "cont", "0") == "1"
        runCatching {
            val a = JSONArray(Store.get(app, "history", "[]"))
            for (i in 0 until a.length()) messages.add(Msg(a.getJSONObject(i).getString("r"), a.getJSONObject(i).getString("t")))
        }
    }
    fun changeLang(l: String) { lang = l; Store.put(app, "lang", l) }
    fun changeContinuous(b: Boolean) { continuous = b; Store.put(app, "cont", if (b) "1" else "0") }
    fun clearHistory() { messages.clear(); Store.put(app, "history", "[]"); screenText = null; upd() }
    fun stopAll() { voice.stopListening(); voice.stopSpeaking(); status = Status.Idle; upd() }
    private fun upd() { onUpdate?.invoke() }

    private fun add(m: Msg) {
        messages.add(m)
        Store.put(app, "history", JSONArray(messages.takeLast(100).map { JSONObject().put("r", it.role).put("t", it.text) }).toString())
    }

    fun toggleMic() {
        if (status == Status.Listening) { voice.stopListening(); status = Status.Idle; upd() } else listen()
    }
    fun listen() { voice.stopSpeaking(); partial = ""; error = null; status = Status.Listening; voice.listen(lang); upd() }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        if (pending != null) {
            if (yes.containsMatchIn(t)) { confirm(); return }
            if (no.containsMatchIn(t)) { cancel(); return }
            pending = null; queue.clear()
        }
        add(Msg("user", t)); status = Status.Thinking; upd()
        scope.launch {
            try {
                val hist = messages.takeLast(12).dropWhile { it.role != "user" }
                val r = withContext(Dispatchers.IO) { Api.chat(app, hist, screenText, lang) }
                queue.addAll(r.actions)
                say(r.text)
                next()
            } catch (e: Exception) {
                error = e.message
                say("Sorry, I couldn't reach my server.")
            }
        }
    }

    private fun say(t: String) {
        val text = t.ifBlank { "Okay." }
        add(Msg("assistant", text)); status = Status.Speaking
        voice.speak(text.replace(Regex("[*_#`>]"), ""), lang); upd()
    }

    private fun next() {
        if (pending != null) return
        val a = queue.removeFirstOrNull() ?: return
        val g = a.args
        when (a.name) {
            "draft_message" -> {
                val who = g.optString("recipient")
                val m = Actions.findContact(app, who)
                when {
                    m == null -> { queue.clear(); say("I need contacts permission to find $who. You can allow it in Settings.") }
                    m.isEmpty() -> { queue.clear(); say("I couldn't find $who in your contacts. Who did you mean?") }
                    m.size > 1 -> { queue.clear(); say("I found several matches: ${m.map { it.first }.distinct().joinToString()}. Which one?") }
                    else -> hold(Pending(a, "Send to ${m[0].first} (${m[0].second}) via ${g.optString("app", "sms")}", g.optString("text"), m[0].second, true))
                }
            }
            "set_alarm" -> hold(Pending(a, "Set alarm for %02d:%02d".format(g.optInt("hour"), g.optInt("minute")), g.optString("label")))
            "create_calendar_event" -> hold(Pending(a, "Create event \"${g.optString("title")}\" at ${g.optString("start")}", g.optString("title")))
            "share_text" -> hold(Pending(a, "Share this text", g.optString("text"), editable = true))
            else -> { say(Actions.run(app, a)); next() }
        }
    }

    private fun hold(p: Pending) { pending = p; say("${p.title}. Say confirm, or tap Confirm.") }

    fun confirm(text: String? = null) {
        val p = pending ?: return
        pending = null
        say(Actions.run(app, p.act, text ?: p.text, p.number))
        next()
    }
    fun cancel() { pending = null; queue.clear(); say("Cancelled.") }

    // Voice.Callbacks
    override fun onPartial(t: String) { partial = t; upd() }
    override fun onFinal(t: String) { partial = ""; send(t) }
    override fun onError(m: String?) { status = Status.Idle; error = m; upd() }
    override fun onLevel(l: Float) { level = l }
    override fun onSpeakingDone() {
        if (status == Status.Speaking) { status = Status.Idle; upd(); if (continuous) listen() }
    }
}
