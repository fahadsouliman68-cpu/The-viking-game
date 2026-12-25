package com.theviking.lounge

import com.theviking.shared.CloudDoc
import com.theviking.shared.CloudMsg
import com.theviking.shared.CloudPlay
import com.theviking.shared.CloudSub

const val DAY_MS = 86_400_000L

private const val CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

fun newCode(): String {
    val r = java.security.SecureRandom()
    return (1..8).map { CODE_CHARS[r.nextInt(CODE_CHARS.length)] }.joinToString("")
}

/** اشتراكات الزبون الصالحة لنوع اللعب، الأقرب انتهاءً أولاً. */
fun activeSubs(st: AppState, memberId: String, mode: Int, at: Long): List<Sub> =
    st.subs.filter { it.memberId == memberId && it.mode == mode && it.end > at && it.usedMs < it.totalMs }.sortedBy { it.end }

fun remainingMs(st: AppState, memberId: String, mode: Int, at: Long): Long =
    activeSubs(st, memberId, mode, at).sumOf { it.totalMs - it.usedMs }

fun isPlaying(st: AppState, memberId: String): Boolean = st.devices.any { it.session?.memberId == memberId }

/** يوزّع المدة المستهلكة على الاشتراكات (الأقرب انتهاءً أولاً). الزائد عن الرصيد يُحاسب نقداً. */
fun splitUsage(st: AppState, s: Session, now: Long): Map<String, Long> {
    val memberId = s.memberId ?: return emptyMap()
    var left = minOf(runMs(s, now), s.cd?.allotMs ?: 0L)
    val out = LinkedHashMap<String, Long>()
    for (sub in activeSubs(st, memberId, s.segs.first().mode, s.segs.first().start)) {
        if (left <= 0) break
        val take = minOf(left, sub.totalMs - sub.usedMs)
        out[sub.id] = take
        left -= take
    }
    return out
}

/** إن أُلغي الاشتراك أثناء اللعب (حذف سجل بيعه) يُحاسب الوقت غير المغطّى نقداً بدل أن يصير مجانياً. */
fun chargeUncovered(lines: List<TimeLine>, s: Session, now: Long, use: Map<String, Long>, c: Cfg): List<TimeLine> {
    if (s.memberId == null) return lines
    val missing = minOf(runMs(s, now), s.cd?.allotMs ?: 0L) - use.values.sum()
    if (missing <= 0) return lines
    val extra = roundMoney(missing / HOUR_MS * s.segs.first().rate, c.roundStep)
    return lines.mapIndexed { i, l -> if (i == 0) l.copy(amount = l.amount + extra) else l }
}

fun addUsage(subs: List<Sub>, use: Map<String, Long>, sign: Int): List<Sub> =
    subs.map { s -> use[s.id]?.let { s.copy(usedMs = (s.usedMs + sign * it).coerceIn(0L, s.totalMs)) } ?: s }

/** إلغاء أثر سجل (تراجع أو حذف): يعيد الساعات المخصومة ويحذف الاشتراك المباع به. */
fun revertSubs(st: AppState, r: Rec): List<Sub> =
    addUsage(st.subs, r.subUse, -1).filter { it.id != r.soldSub }

fun cloudDoc(st: AppState, m: Member, now: Long): CloudDoc {
    val subs = st.subs.filter { it.memberId == m.id && it.end > now && it.usedMs < it.totalMs }
        .sortedBy { it.end }.map { CloudSub(it.planName, it.mode, it.totalMs - it.usedMs, it.end) }
    val play = st.devices.firstNotNullOfOrNull { d -> d.session?.takeIf { it.memberId == m.id } }?.let { s ->
        val mode = s.segs.first().mode
        val closed = s.segs.sumOf { g -> g.end?.let { it - g.start } ?: 0L }
        val open = s.segs.last().takeIf { it.end == null }
        if (open != null) CloudPlay(mode, since = open.start - closed) else CloudPlay(mode, pausedMs = closed)
    }
    val msgs = st.notices.filter { it.memberId == m.id || it.memberId.isEmpty() }
        .takeLast(5).map { CloudMsg(it.id, it.text, it.ts) }
    return CloudDoc(m.name, subs, play, msgs)
}
