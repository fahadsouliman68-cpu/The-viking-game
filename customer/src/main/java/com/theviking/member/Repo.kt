package com.theviking.member

import android.content.Context
import com.theviking.shared.CloudDoc
import com.theviking.shared.memberKey
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

/** يحفظ مفتاح الدخول (لا الرمز نفسه) وآخر نسخة من الرصيد لعرضها دون إنترنت. */
class Repo(context: Context) {
    private val prefs = context.getSharedPreferences("member", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    val loggedIn: Boolean get() = !prefs.getString("key", "").isNullOrEmpty()
    val url: String get() = prefs.getString("url", "") ?: ""
    val updated: Long get() = prefs.getLong("updated", 0)

    fun cached(): CloudDoc? = prefs.getString("doc", null)?.let { runCatching { json.decodeFromString(CloudDoc.serializer(), it) }.getOrNull() }

    /** يعمل على خيط خلفي. null = لا يوجد حساب بهذا المفتاح (أو حُذف). */
    private fun fetch(base: String, key: String): String? {
        require(base.startsWith("https://")) { "https" }
        val c = URL("$base/members/$key.json").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val text = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.trim()
            return if (text == "null") null else text
        } finally {
            c.disconnect()
        }
    }

    fun login(base: String, name: String, code: String): Boolean {
        val clean = base.trim().trimEnd('/')
        val key = memberKey(name, code)
        val text = fetch(clean, key) ?: return false
        json.decodeFromString(CloudDoc.serializer(), text)
        prefs.edit().clear().putString("url", clean).putString("key", key)
            .putString("doc", text).putLong("updated", System.currentTimeMillis()).apply()
        return true
    }

    fun refresh(): CloudDoc? {
        val key = prefs.getString("key", "") ?: ""
        if (key.isEmpty()) return null
        val text = fetch(url, key)
        if (text == null) {
            prefs.edit().remove("doc").apply()
            return null
        }
        val doc = json.decodeFromString(CloudDoc.serializer(), text)
        if (prefs.getString("key", "") != key) return null // سُجّل الخروج أثناء التحميل
        prefs.edit().putString("doc", text).putLong("updated", System.currentTimeMillis()).apply()
        return doc
    }

    /** يعيد true مرة واحدة فقط لكل معرّف تنبيه. */
    @Synchronized
    fun firstTime(id: String): Boolean {
        val seen = prefs.getStringSet("seen", emptySet()).orEmpty()
        if (id in seen) return false
        prefs.edit().putStringSet("seen", seen + id).apply()
        return true
    }

    fun logout() = prefs.edit().clear().apply()
}
