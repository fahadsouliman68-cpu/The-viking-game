package com.theviking.lounge

import android.content.Context
import android.util.Log
import com.theviking.shared.CloudDoc
import com.theviking.shared.memberKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * ينشر رصيد المشتركين إلى Firebase Realtime Database عبر REST.
 * تُحفظ الإعدادات خارج حالة التطبيق حتى لا تدخل ملفات النسخ الاحتياطي، ولا تُحفظ كلمة المرور.
 */
class CloudSync(context: Context, private val onStatus: (String) -> Unit) {
    private val prefs = context.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    private val exec = Executors.newSingleThreadExecutor()
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val keys = HashMap<Pair<String, String>, String>()
    private val pushed = HashMap<String, String>()
    private var idToken = ""
    private var tokenUntil = 0L

    val url: String get() = prefs.getString("url", "") ?: ""
    val apiKey: String get() = prefs.getString("apiKey", "") ?: ""
    val email: String get() = prefs.getString("email", "") ?: ""
    val connected: Boolean get() = url.isNotBlank() && !prefs.getString("refresh", "").isNullOrBlank()

    fun connect(dbUrl: String, key: String, mail: String, password: String, then: () -> Unit) = exec.execute {
        runCatching {
            val clean = dbUrl.trim().trimEnd('/')
            require(clean.startsWith("https://")) { "https://" }
            val body = """{"email":${quote(mail.trim())},"password":${quote(password)},"returnSecureToken":true}"""
            val res = obj(http("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${enc(key.trim())}", body, "application/json"))
            prefs.edit().putString("url", clean).putString("apiKey", key.trim()).putString("email", mail.trim())
                .putString("refresh", res.getValue("refreshToken").jsonPrimitive.content).apply()
            idToken = res.getValue("idToken").jsonPrimitive.content
            tokenUntil = System.currentTimeMillis() + 50 * 60_000L
            pushed.clear()
        }.onSuccess { onStatus("ok"); then() }.onFailure { fail(it) }
    }

    fun disconnect() = exec.execute {
        prefs.edit().remove("refresh").apply()
        idToken = ""
        pushed.clear()
        onStatus("")
    }

    /** يرسل ما تغيّر فقط، ويحذف وثائق المشتركين المحذوفين. عند الفشل يعاد المحاولة لاحقاً. */
    fun sync(st: AppState) {
        if (!connected) return
        exec.execute {
            runCatching {
                val now = System.currentTimeMillis()
                val docs = st.members.associate { m ->
                    val key = keys.getOrPut(m.name to m.code) { memberKey(m.name, m.code) }
                    key to json.encodeToString(CloudDoc.serializer(), cloudDoc(st, m, now))
                }
                val old = prefs.getStringSet("keys", emptySet()).orEmpty()
                val changed = docs.filter { pushed[it.key] != it.value }
                val removed = old - docs.keys
                if (changed.isEmpty() && removed.isEmpty()) return@execute
                val auth = enc(token())
                // نسجّل المفاتيح قبل الإرسال حتى يمكن حذفها لاحقاً ولو انقطع الاتصال في المنتصف
                prefs.edit().putStringSet("keys", old + docs.keys).apply()
                changed.forEach { (key, body) ->
                    http("PUT", "$url/members/$key.json?auth=$auth", body, "application/json")
                    pushed[key] = body
                }
                removed.forEach { key ->
                    http("DELETE", "$url/members/$key.json?auth=$auth", null, null)
                    pushed.remove(key)
                }
                prefs.edit().putStringSet("keys", docs.keys.toSet()).apply()
                onStatus("ok")
            }.onFailure { fail(it) }
        }
    }

    private fun token(): String {
        if (idToken.isNotBlank() && System.currentTimeMillis() < tokenUntil) return idToken
        val body = "grant_type=refresh_token&refresh_token=${enc(prefs.getString("refresh", "") ?: "")}"
        val res = obj(http("POST", "https://securetoken.googleapis.com/v1/token?key=${enc(apiKey)}", body, "application/x-www-form-urlencoded"))
        idToken = res.getValue("id_token").jsonPrimitive.content
        tokenUntil = System.currentTimeMillis() + 50 * 60_000L
        return idToken
    }

    private fun fail(e: Throwable) {
        Log.e("VikingCloud", "sync failed: ${e.javaClass.simpleName} ${e.message}")
        onStatus(e.message ?: e.javaClass.simpleName)
    }

    private fun http(method: String, address: String, body: String?, type: String?): String {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", type)
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            // لا نضع العنوان في رسالة الخطأ لأنه يحوي رمز الدخول
            if (code !in 200..299) error("HTTP $code: " + (c.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty().take(200)))
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    private fun obj(text: String) = json.parseToJsonElement(text).jsonObject
    private fun quote(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
