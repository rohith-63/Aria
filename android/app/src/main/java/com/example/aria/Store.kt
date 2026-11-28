package com.example.aria

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

object Store {
    private fun p(c: Context) = c.getSharedPreferences("aria", Context.MODE_PRIVATE)
    fun get(c: Context, k: String, d: String) = p(c).getString(k, d) ?: d
    fun put(c: Context, k: String, v: String) = p(c).edit().putString(k, v).apply()
}

data class Msg(val role: String, val text: String)
data class Act(val id: String, val name: String, val args: JSONObject)
data class Reply(val text: String, val actions: List<Act>)

object Api {
    private val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()

    fun chat(c: Context, hist: List<Msg>, screen: String?, lang: String): Reply {
        val body = JSONObject()
            .put("messages", JSONArray(hist.map { JSONObject().put("role", it.role).put("text", it.text) }))
            .put("language", lang)
            .put("now", ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm xxx")))
        if (screen != null) body.put("screen_text", screen)
        val req = Request.Builder()
            .url(Store.get(c, "server", "http://10.0.2.2:8000").trimEnd('/') + "/chat")
            .header("Authorization", "Bearer " + Store.get(c, "token", ""))
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("Server error ${r.code}")
            val j = JSONObject(r.body!!.string())
            val a = j.getJSONArray("actions")
            return Reply(j.getString("reply"), (0 until a.length()).map {
                val o = a.getJSONObject(it); Act(o.getString("id"), o.getString("name"), o.getJSONObject("args"))
            })
        }
    }
}
