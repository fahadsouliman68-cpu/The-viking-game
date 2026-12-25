package com.theviking.shared

import kotlinx.serialization.Serializable
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** الوثيقة التي ينشرها تطبيق النادي ويقرأها تطبيق الزبون. لا تحتوي الرمز السري. */
@Serializable data class CloudSub(val plan: String, val mode: Int, val remainingMs: Long, val end: Long)

/** جلسة جارية: since = بداية فعلية (0 إن كانت متوقفة مؤقتاً)، pausedMs = المدة المستهلكة عند الإيقاف المؤقت. */
@Serializable data class CloudPlay(val mode: Int, val since: Long = 0, val pausedMs: Long = 0)

@Serializable data class CloudMsg(val id: String, val text: String, val ts: Long)

@Serializable data class CloudDoc(
    val name: String,
    val subs: List<CloudSub> = emptyList(),
    val play: CloudPlay? = null,
    val msgs: List<CloudMsg> = emptyList(),
)

data class Balance(val mode: Int, val ms: Long, val end: Long)

/** الرصيد لكل نوع (لاعبين / أربعة) بعد طرح الجلسة الجارية. end = أقرب تاريخ انتهاء. */
fun balances(doc: CloudDoc, now: Long): List<Balance> =
    doc.subs.filter { it.end > now && it.remainingMs > 0 }.groupBy { it.mode }.map { (mode, list) ->
        val play = doc.play?.takeIf { it.mode == mode }
        val used = when {
            play == null -> 0L
            play.since > 0 -> (now - play.since).coerceAtLeast(0L)
            else -> play.pausedMs
        }
        Balance(mode, (list.sumOf { it.remainingMs } - used).coerceAtLeast(0L), list.minOf { it.end })
    }.sortedBy { it.mode }

fun daysLeft(end: Long, now: Long): Long = ((end - now).coerceAtLeast(0L) + 86_399_999L) / 86_400_000L

fun hoursText(ms: Long): String {
    val min = ms.coerceAtLeast(0L) / 60_000
    return String.format(Locale.US, "%d س %02d د", min / 60, min % 60)
}

/** توحيد الاسم حتى لا يمنع اختلاف الهمزة أو التاء المربوطة أو المسافات من الدخول. */
fun normalizeName(name: String): String = name.trim().lowercase(Locale.ROOT)
    .replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
    .replace(Regex("[أإآ]"), "ا").replace('ة', 'ه').replace('ى', 'ي')
    .replace(Regex("\\s+"), " ")

fun normalizeCode(code: String): String = code.filter { it.isLetterOrDigit() }.uppercase(Locale.ROOT)

/** مفتاح الوثيقة: مشتق من الاسم والرمز معاً (PBKDF2)، فلا يُقرأ رصيد أحد دون رمزه. */
fun memberKey(name: String, code: String): String {
    val spec = PBEKeySpec(normalizeCode(code).toCharArray(), "viking:${normalizeName(name)}".toByteArray(Charsets.UTF_8), 60_000, 256)
    val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    return bytes.joinToString("") { "%02x".format(it) }
}
