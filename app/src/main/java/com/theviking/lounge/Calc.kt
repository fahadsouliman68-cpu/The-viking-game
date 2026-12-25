package com.theviking.lounge

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

const val HOUR_MS = 3_600_000.0

fun roundMoney(v: Double, step: Long): Long {
    val s = max(step, 1L)
    return Math.round(v / s) * s
}

fun runMs(s: Session, now: Long): Long = s.segs.sumOf { (it.end ?: now) - it.start }

fun rateOf(d: Device, c: Cfg, mode: Int): Long = if (mode == 2) (d.rate2 ?: c.rate2) else (d.rate4 ?: c.rate4)

fun allotByPrice(price: Long, rate: Long): Long = (price.toDouble() / max(rate, 1L) * HOUR_MS).toLong()

/**
 * حساب الوقت: يُجمَّع الزمن لكل (نوع + سعر مثبّت) ثم يُقرَّب مرة واحدة فقط،
 * فلا يتراكم خطأ التقريب مع الإيقاف المؤقت والتبديل. الأسعار مثبّتة لحظة بدء كل جزء.
 */
fun timeLines(s: Session, now: Long, c: Cfg): List<TimeLine> {
    val run = runMs(s, now)
    val cd = s.cd
    if (cd != null) {
        val over = max(0L, run - cd.allotMs)
        val extra = roundMoney(over / HOUR_MS * s.segs[0].rate, c.roundStep)
        return listOf(TimeLine(s.segs[0].mode, (run / 60000).toInt(), cd.price + extra, true))
    }
    val groups = LinkedHashMap<Pair<Int, Long>, Long>()
    s.segs.forEach { g ->
        val k = g.mode to g.rate
        groups[k] = (groups[k] ?: 0L) + ((g.end ?: now) - g.start)
    }
    val minMs = c.minMinutes * 60000L
    if (run < minMs && groups.isNotEmpty()) {
        val k = groups.keys.first()
        groups[k] = (groups[k] ?: 0L) + (minMs - run)
    }
    return groups.map { (k, ms) -> TimeLine(k.first, (ms / 60000).toInt(), roundMoney(ms / HOUR_MS * k.second, c.roundStep)) }
}

fun itemLines(s: Session, menu: List<MenuItem>, lang: String): List<ItemLine> =
    menu.filter { (s.items[it.id] ?: 0) > 0 }.map { ItemLine(it.id, it.label(lang), s.items[it.id] ?: 0, it.price) }

fun buildRecord(d: Device, now: Long, st: AppState, discount: Long, paid: Boolean, customer: String): Rec {
    val s = d.session ?: error("no session")
    val member = st.members.firstOrNull { it.id == s.memberId }?.name ?: ""
    val use = splitUsage(st, s, now)
    return Rec(
        member = member, subUse = use,
        id = uid(), ts = now, shift = st.shift, kind = "session", device = d.name,
        times = chargeUncovered(timeLines(s, now, st.cfg), s, now, use, st.cfg), items = itemLines(s, st.menu, st.lang),
        discount = discount, paid = paid, paidShift = if (paid) st.shift else 0, customer = customer.ifBlank { member },
    )
}

fun applyStock(menu: List<MenuItem>, old: List<ItemLine>, new: List<ItemLine>): List<MenuItem> = menu.map { m ->
    val stock = m.stock
    if (stock == null) m else {
        val o = old.filter { it.id == m.id }.sumOf { it.qty }
        val n = new.filter { it.id == m.id }.sumOf { it.qty }
        m.copy(stock = (stock + o - n).coerceAtLeast(0))
    }
}

fun setElapsed(s: Session, target: Long, now: Long): Session {
    val delta = target - runMs(s, now)
    var segs = s.segs
    if (delta > 0) {
        segs = segs.toMutableList().also { it[0] = it[0].copy(start = it[0].start - delta) }
    } else if (delta < 0) {
        var r = -delta
        segs = segs.map { g ->
            if (r <= 0) g else {
                val dur = (g.end ?: now) - g.start
                val k = minOf(dur, r)
                r -= k
                g.copy(start = g.start + k)
            }
        }
    }
    val moved = s.copy(segs = segs)
    val cd = s.cd
    return if (cd != null) moved.copy(cd = cd.copy(done = runMs(moved, now) >= cd.allotMs)) else moved
}

/** أقصى مدة يمكن ضبطها يدوياً: 7 أيام (بالدقائق)، لمنع الأرقام الخاطئة الضخمة. */
const val MAX_ADJUST_MINUTES = 7 * 24 * 60L

/**
 * يحوّل وقت بدء (ساعة:دقيقة بتوقيت الجهاز) إلى مدة منقضية بالميلي ثانية.
 * إذا كان الوقت المُدخل بعد اللحظة الحالية فيُعتبر البدء بالأمس (جلسة تعدّت منتصف الليل).
 * يعيد null إن كانت الساعة أو الدقيقة خارج المدى.
 */
fun elapsedSinceClock(hour: Int, minute: Int, now: Long, tz: TimeZone = TimeZone.getDefault()): Long? {
    if (hour !in 0..23 || minute !in 0..59) return null
    val cal = Calendar.getInstance(tz)
    cal.timeInMillis = now
    cal.set(Calendar.HOUR_OF_DAY, hour)
    cal.set(Calendar.MINUTE, minute)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    if (cal.timeInMillis > now) cal.add(Calendar.DAY_OF_YEAR, -1)
    return now - cal.timeInMillis
}

/** ساعة ودقيقة (بتوقيت الجهاز) للحظة معيّنة. */
fun clockParts(ts: Long, tz: TimeZone = TimeZone.getDefault()): Pair<Int, Int> {
    val cal = Calendar.getInstance(tz)
    cal.timeInMillis = ts
    return cal.get(Calendar.HOUR_OF_DAY) to cal.get(Calendar.MINUTE)
}

/** يحوّل ساعة بنظام 12 (1-12) + مساءً/صباحاً إلى نظام 24. null إن كانت الساعة خارج 1..12. */
fun to24(hour12: Int, pm: Boolean): Int? = if (hour12 !in 1..12) null else hour12 % 12 + (if (pm) 12 else 0)

/** يحوّل ساعة بنظام 24 إلى (ساعة 1-12، مساءً؟). */
fun to12(hour24: Int): Pair<Int, Boolean> = (if (hour24 % 12 == 0) 12 else hour24 % 12) to (hour24 >= 12)

/** عرض الوقت بنظام 12 ساعة: 08:05 م / 08:05 PM. */
fun fmtClock12(hour24: Int, minute: Int, lang: String): String {
    val (h, pm) = to12(hour24)
    val suffix = if (lang == "en") (if (pm) "PM" else "AM") else (if (pm) "م" else "ص")
    return String.format(Locale.US, "%02d:%02d %s", h, minute, suffix)
}

fun money(n: Long, cur: String): String = String.format(Locale.US, "%,d", n) + " " + cur
fun clock(ms: Long): String {
    val s = max(ms, 0L) / 1000
    return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
}
fun fmtDate(ts: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ts))
fun fmtTime(ts: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(ts))
fun modeName(lang: String, m: Int): String = tr(lang, if (m == 2) "p2" else "p4")

fun receiptText(r: Rec, st: AppState, lang: String): String {
    val cur = st.cfg.currency
    val sb = StringBuilder("THE VIKING\n${fmtDate(r.ts)} ${fmtTime(r.ts)}\n")
    if (r.device.isNotBlank()) sb.append(tr(lang, "device")).append(": ").append(r.device).append('\n')
    if (r.member.isNotBlank()) sb.append(tr(lang, "member")).append(": ").append(r.member).append('\n')
    r.times.forEach { sb.append("${modeName(lang, it.mode)} ${it.minutes} ${tr(lang, "min")}: ${money(it.amount, cur)}\n") }
    r.items.forEach { sb.append("${it.name} × ${it.qty}: ${money(it.price * it.qty, cur)}\n") }
    if (r.discount > 0) sb.append(tr(lang, "discount")).append(": -").append(money(r.discount, cur)).append('\n')
    sb.append(tr(lang, "total")).append(": ").append(money(r.total, cur))
    if (!r.paid) sb.append("\n").append(tr(lang, "debt")).append(": ").append(r.customer)
    return sb.toString()
}
