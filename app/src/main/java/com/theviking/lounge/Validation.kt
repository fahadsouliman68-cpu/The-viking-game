package com.theviking.lounge

/**
 * يتحقق من منطقية الحالة (أسعار سالبة، مخزون سالب، معرّفات مكررة، باقات غير صالحة...).
 * يعيد وصف أول مشكلة، أو null إن كانت الحالة سليمة. دالة نقية بلا اعتماد على أندرويد فيمكن اختبارها.
 */
fun stateProblems(s: AppState): String? {
    if (s.devices.map { it.id }.size != s.devices.map { it.id }.toSet().size) return "devices: duplicate id"
    if (s.menu.map { it.id }.size != s.menu.map { it.id }.toSet().size) return "menu: duplicate id"
    if (s.packs.map { it.id }.size != s.packs.map { it.id }.toSet().size) return "packs: duplicate id"
    if (s.log.map { it.id }.size != s.log.map { it.id }.toSet().size) return "log: duplicate id"
    if (s.devices.any { it.name.isBlank() }) return "devices: blank name"
    if (s.devices.any { (it.rate2 ?: 0) < 0 || (it.rate4 ?: 0) < 0 }) return "devices: negative rate"
    for (d in s.devices) {
        val ses = d.session ?: continue
        if (ses.segs.isEmpty()) return "session: no segments"
        if (ses.segs.any { it.mode != 2 && it.mode != 4 || it.rate < 0 }) return "session: invalid segment"
        if (ses.segs.dropLast(1).any { it.end == null }) return "session: open segment in the middle"
        if (ses.items.values.any { it < 0 }) return "session: negative item"
    }
    if (s.menu.any { it.price < 0 || (it.stock ?: 0) < 0 }) return "menu: negative price or stock"
    if (s.packs.any { it.mode != 2 && it.mode != 4 || it.minutes < 0 || it.price < 0 }) return "packs: invalid"
    if (s.cfg.rate2 < 0 || s.cfg.rate4 < 0 || s.cfg.roundStep < 1 || s.cfg.minMinutes < 0) return "cfg: invalid"
    if (s.shift < 1) return "shift: invalid"
    for (r in s.log) {
        if (r.discount < 0) return "log: negative discount"
        if (r.times.any { it.amount < 0 || it.minutes < 0 }) return "log: negative time"
        if (r.items.any { it.qty < 0 || it.price < 0 }) return "log: negative item"
    }
    if (s.expenses.any { it.amount < 0 }) return "expenses: negative amount"
    if (s.plans.any { it.days <= 0 || it.hours <= 0 || it.price < 0 || it.mode != 2 && it.mode != 4 }) return "plans: invalid"
    if (s.members.map { it.id }.toSet().size != s.members.size) return "members: duplicate id"
    if (s.subs.any { it.totalMs < 0 || it.usedMs < 0 }) return "subs: invalid"
    return null
}
