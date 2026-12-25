package com.theviking.lounge

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val store = Store(ctx)
    private val io = Executors.newSingleThreadExecutor()

    var st by mutableStateOf(store.load())
        private set
    var now by mutableLongStateOf(System.currentTimeMillis())
        private set
    /** حالة تحميل البيانات عند الفتح: تُستخدم لعرض تنبيه إن استُرجعت نسخة احتياطية. */
    val loadStatus: LoadStatus get() = store.loadStatus
    var stopRequest by mutableStateOf<String?>(null)
        private set
    val ringing = mutableStateListOf<String>()
    var cloudStatus by mutableStateOf("")
        private set
    private val cloud = CloudSync(ctx) { s -> viewModelScope.launch { cloudStatus = s } }
    val cloudUrl: String get() = cloud.url
    val cloudApiKey: String get() = cloud.apiKey
    val cloudEmail: String get() = cloud.email
    val cloudConnected: Boolean get() { cloudStatus; return cloud.connected }

    init {
        Alarms.ensureChannels(ctx)
        // بعد استرجاع نسخة أو إعادة ضبط نكتب حالة سليمة فوراً، فلا يتكرر التنبيه في كل فتح
        if (store.loadStatus != LoadStatus.OK) io.execute { store.save(st) }
        Pal.cur = paletteOf(st.cfg)
        st.devices.forEach { syncAlarm(it.id) }
        cloud.sync(st)
        viewModelScope.launch {
            var ticks = 0
            while (true) {
                if (++ticks % 60 == 0) cloud.sync(st) // إعادة المحاولة بعد انقطاع الإنترنت
                now = System.currentTimeMillis()
                checkAlarms()
                delay(1000)
            }
        }
    }

    // ---------- أساسيات ----------
    private fun commit(s: AppState) {
        st = s
        Pal.cur = paletteOf(s.cfg)
        io.execute { store.save(s) }
        cloud.sync(s)
    }

    /** يُسجَّل التراجع داخل الحالة نفسها، فيبقى متاحاً حتى لو أُغلق التطبيق وأُعيد فتحه خلال المهلة. */
    private fun withUndo(s: AppState, info: UndoInfo?): AppState = s.copy(undo = info)
    private fun upd(f: (AppState) -> AppState) = commit(f(st))
    private fun dev(id: String): Device = st.devices.first { it.id == id }
    private fun updDev(id: String, f: (Device) -> Device) =
        upd { s -> s.copy(devices = s.devices.map { if (it.id == id) f(it) else it }) }
    private fun updSes(id: String, f: (Session) -> Session) =
        updDev(id) { d -> d.session?.let { d.copy(session = f(it)) } ?: d }

    fun m(n: Long): String = money(n, st.cfg.currency)
    fun setLang(l: String) = upd { it.copy(lang = l) }

    // ---------- المنبّه ----------
    private fun syncAlarm(id: String) {
        val d = st.devices.firstOrNull { it.id == id } ?: return
        Alarms.cancel(ctx, id)
        val s = d.session ?: return
        val cd = s.cd ?: return
        if (s.paused || cd.done) return
        val left = cd.allotMs - runMs(s, System.currentTimeMillis())
        Alarms.schedule(ctx, id, d.name, System.currentTimeMillis() + left.coerceAtLeast(500L))
    }

    private fun checkAlarms() {
        val n = now
        st.devices.forEach { d ->
            val s = d.session ?: return@forEach
            val cd = s.cd ?: return@forEach
            if (!s.paused && !cd.done && runMs(s, n) >= cd.allotMs) {
                updSes(d.id) { it.copy(cd = it.cd?.copy(done = true)) }
                if (d.id !in ringing) ringing.add(d.id)
                AlarmPlayer.start(ctx)
            }
        }
    }

    fun silence() {
        ringing.clear()
        AlarmPlayer.stop(ctx)
    }
    fun requestStop(id: String) { stopRequest = id }
    fun clearStopRequest() { stopRequest = null }

    // ---------- الجلسات ----------
    private fun startWith(id: String, mode: Int, mk: ((Long) -> Countdown)?) {
        val d = dev(id)
        if (d.session != null) return
        val rate = rateOf(d, st.cfg, mode)
        val n = System.currentTimeMillis()
        updDev(id) { it.copy(session = Session(listOf(Seg(mode, rate, n)), cd = mk?.invoke(rate))) }
        syncAlarm(id)
    }
    fun start(id: String, mode: Int) = startWith(id, mode, null)
    fun startPrice(id: String, mode: Int, price: Long) = startWith(id, mode) { rate -> Countdown(price, allotByPrice(price, rate)) }
    fun startPack(id: String, p: Pack) = startWith(id, p.mode) { Countdown(p.price, p.minutes * 60000L) }

    fun startMember(id: String, memberId: String, mode: Int) {
        val d = dev(id)
        val n = System.currentTimeMillis()
        val left = remainingMs(st, memberId, mode, n)
        if (d.session != null || left <= 0 || isPlaying(st, memberId)) return
        val seg = Seg(mode, rateOf(d, st.cfg, mode), n)
        updDev(id) { it.copy(session = Session(listOf(seg), cd = Countdown(0, left), memberId = memberId)) }
        syncAlarm(id)
    }

    fun switchMode(id: String, mode: Int) {
        val d = dev(id)
        val s = d.session ?: return
        if (s.paused || s.cd != null || s.segs.last().mode == mode) return
        val n = System.currentTimeMillis()
        val segs = s.segs.dropLast(1) + s.segs.last().copy(end = n) + Seg(mode, rateOf(d, st.cfg, mode), n)
        updSes(id) { it.copy(segs = segs) }
    }

    fun pause(id: String) {
        val s = dev(id).session ?: return
        if (s.paused) return
        val n = System.currentTimeMillis()
        updSes(id) { it.copy(segs = it.segs.dropLast(1) + it.segs.last().copy(end = n), paused = true) }
        syncAlarm(id)
    }

    fun resume(id: String) {
        val s = dev(id).session ?: return
        if (!s.paused) return
        val last = s.segs.last()
        updSes(id) { it.copy(segs = it.segs + Seg(last.mode, last.rate, System.currentTimeMillis()), paused = false) }
        syncAlarm(id)
    }

    fun changeItem(id: String, itemId: String, delta: Int) {
        val m = st.menu.firstOrNull { it.id == itemId } ?: return
        updSes(id) { s ->
            val q = ((s.items[itemId] ?: 0) + delta).coerceAtLeast(0)
            val stock = m.stock
            if (delta > 0 && (m.price <= 0 || (stock != null && q > stock))) s
            else s.copy(items = s.items + (itemId to q))
        }
    }

    fun adjust(id: String, targetMs: Long) {
        val n = System.currentTimeMillis()
        updSes(id) { setElapsed(it, targetMs, n) }
        syncAlarm(id)
    }

    fun preview(id: String, at: Long, discount: Long, paid: Boolean, customer: String): Rec? {
        val d = dev(id)
        if (d.session == null) return null
        return buildRecord(d, at, st, discount, paid, customer)
    }

    fun stop(id: String, discount: Long, paid: Boolean, customer: String) {
        val d = dev(id)
        if (d.session == null) return
        val n = System.currentTimeMillis()
        val r = buildRecord(d, n, st, discount, paid, customer)
        upd { x ->
            x.copy(
                devices = x.devices.map { if (it.id == id) it.copy(session = null) else it },
                log = x.log + r,
                menu = applyStock(x.menu, emptyList(), r.items),
                subs = addUsage(x.subs, r.subUse, 1),
            )
        }
        Alarms.cancel(ctx, id)
        ringing.remove(id)
        if (ringing.isEmpty()) AlarmPlayer.stop(ctx)
        upd { withUndo(it, UndoInfo(r.id, d, n + UNDO_MS)) }
    }

    fun undoLast() {
        val u = st.undo ?: return
        if (System.currentTimeMillis() > u.until) { upd { withUndo(it, null) }; return }
        val pd = u.prevDevice
        // بدأت جلسة جديدة على الجهاز منذ الإيقاف: لا نلغي شيئاً فوقها
        if (pd != null && st.devices.firstOrNull { it.id == pd.id }?.session != null) {
            upd { withUndo(it, null) }
            return
        }
        // المشترك بدأ جلسة على جهاز آخر: لا نعيد جلسته القديمة حتى لا يلعب مرتين من الرصيد نفسه
        val pm = pd?.session?.memberId
        if (pm != null && isPlaying(st, pm)) {
            upd { withUndo(it, null) }
            return
        }
        val r = st.log.firstOrNull { it.id == u.recordId }
        upd { x ->
            val devices = when {
                pd == null -> x.devices
                x.devices.any { it.id == pd.id } -> x.devices.map { if (it.id == pd.id) pd else it }
                else -> x.devices + pd // الجهاز حُذف بعد الإيقاف: نعيده
            }
            x.copy(
                devices = devices,
                log = x.log.filter { it.id != u.recordId },
                menu = if (r != null) applyStock(x.menu, r.items, emptyList()) else x.menu,
                undo = null,
                subs = if (r != null) revertSubs(x, r) else x.subs,
            )
        }
        if (pd != null) syncAlarm(pd.id)
    }
    fun dismissUndo() = upd { withUndo(it, null) }

    // ---------- البيع المباشر ----------
    fun sell(cart: Map<String, Int>, freeAmt: Long, freeNote: String, discount: Long, paid: Boolean, customer: String) {
        val lines = st.menu.filter { (cart[it.id] ?: 0) > 0 }
            .map { ItemLine(it.id, it.label(st.lang), cart[it.id] ?: 0, it.price) } +
            (if (freeAmt > 0) listOf(ItemLine("free", freeNote.ifBlank { tr(st.lang, "freeAmt") }, 1, freeAmt)) else emptyList())
        if (lines.isEmpty()) return
        val n = System.currentTimeMillis()
        val r = Rec(uid(), n, st.shift, "sale", items = lines, discount = discount, paid = paid,
            paidShift = if (paid) st.shift else 0, customer = customer)
        upd { x -> withUndo(x.copy(log = x.log + r, menu = applyStock(x.menu, emptyList(), r.items)), UndoInfo(r.id, null, n + UNDO_MS)) }
    }

    // ---------- الاشتراكات ----------
    fun savePlan(p: Plan) = upd { x ->
        x.copy(plans = if (x.plans.any { it.id == p.id }) x.plans.map { if (it.id == p.id) p else it } else x.plans + p)
    }
    fun deletePlan(id: String) = upd { x -> x.copy(plans = x.plans.filter { it.id != id }) }

    fun addMember(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        upd { x -> x.copy(members = x.members + Member(uid(), n, newCode())) }
    }
    fun deleteMember(id: String) {
        if (isPlaying(st, id)) return
        upd { x ->
            x.copy(members = x.members.filter { it.id != id }, subs = x.subs.filter { it.memberId != id },
                notices = x.notices.filter { it.memberId != id })
        }
    }

    fun sellSub(memberId: String, p: Plan, discount: Long, paid: Boolean, customer: String) {
        val n = System.currentTimeMillis()
        val sub = Sub(uid(), memberId, p.name, p.mode, n, n + p.days * DAY_MS, p.hours * 3_600_000L)
        val name = st.members.firstOrNull { it.id == memberId }?.name ?: return
        val line = ItemLine("sub", "${tr(st.lang, "subscription")} ${p.name}", 1, p.price)
        val r = Rec(uid(), n, st.shift, "sale", items = listOf(line), discount = discount, paid = paid,
            paidShift = if (paid) st.shift else 0, customer = customer, member = name, soldSub = sub.id)
        upd { x -> withUndo(x.copy(log = x.log + r, subs = x.subs + sub), UndoInfo(r.id, null, n + UNDO_MS)) }
    }

    fun sendNotice(memberId: String, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        upd { x -> x.copy(notices = (x.notices + Notice(uid(), memberId, t, System.currentTimeMillis())).takeLast(100)) }
    }

    fun cloudConnect(url: String, apiKey: String, email: String, password: String) =
        cloud.connect(url, apiKey, email, password) { viewModelScope.launch { cloud.sync(st) } }
    fun cloudDisconnect() = cloud.disconnect()

    // ---------- السجل ----------
    fun saveRecord(new: Rec) {
        val old = st.log.firstOrNull { it.id == new.id } ?: return
        if (new.copy(history = old.history) == old) return
        val n = System.currentTimeMillis()
        val h = "${tr(st.lang, "edited")} ${fmtDate(n)} ${fmtTime(n)}: ${old.total} → ${new.total}"
        val ps = if (!new.paid) 0 else if (old.paid) old.paidShift else st.shift
        val r = new.copy(history = old.history + h, paidShift = ps)
        upd { x -> x.copy(log = x.log.map { if (it.id == r.id) r else it }, menu = applyStock(x.menu, old.items, r.items)) }
    }

    fun deleteRecord(id: String) {
        val old = st.log.firstOrNull { it.id == id } ?: return
        upd { x ->
            x.copy(log = x.log.filter { it.id != id }, menu = applyStock(x.menu, old.items, emptyList()), subs = revertSubs(x, old))
        }
    }

    fun settleDebt(id: String) {
        val n = System.currentTimeMillis()
        upd { x ->
            x.copy(log = x.log.map {
                if (it.id == id) it.copy(paid = true, paidShift = x.shift,
                    history = it.history + "${tr(x.lang, "settled")} ${fmtDate(n)} ${fmtTime(n)}") else it
            })
        }
    }

    // ---------- الصندوق والورديات ----------
    fun addExpense(title: String, amount: Long) {
        if (amount <= 0) return
        upd { x -> x.copy(expenses = x.expenses + Expense(uid(), System.currentTimeMillis(), x.shift, title, amount)) }
    }
    fun deleteExpense(id: String) = upd { x -> x.copy(expenses = x.expenses.filter { it.id != id }) }

    fun closeShift() {
        val s = st
        val n = System.currentTimeMillis()
        val recs = s.log.filter { it.shift == s.shift }
        val cs = ClosedShift(
            id = s.shift, opened = s.shiftOpened, closed = n,
            revenue = s.log.filter { it.paid && it.paidShift == s.shift }.sumOf { it.total },
            debts = recs.filter { !it.paid }.sumOf { it.total },
            expenses = s.expenses.filter { it.shift == s.shift }.sumOf { it.amount },
            count = recs.size,
        )
        val next = s.copy(shifts = s.shifts + cs, shift = s.shift + 1, shiftOpened = n)
        commit(next)
        io.execute { store.autoBackup(next) }
    }

    // ---------- الإعدادات ----------
    fun setCfg(c: Cfg) = upd { it.copy(cfg = c) }
    fun setTheme(mode: String, bg: String = st.cfg.customBg, accent: String = st.cfg.customAccent) =
        upd { it.copy(cfg = it.cfg.copy(themeMode = mode, customBg = bg, customAccent = accent)) }
    fun setAlarmSound(uri: String) = upd { it.copy(cfg = it.cfg.copy(alarmSound = uri)) }
    fun saveDevice(d: Device) = upd { x ->
        val ex = x.devices.firstOrNull { it.id == d.id }
        val nd = d.copy(session = ex?.session)
        x.copy(devices = if (ex == null) x.devices + nd else x.devices.map { if (it.id == d.id) nd else it })
    }
    fun deleteDevice(id: String) {
        if (dev(id).session != null) return
        upd { x -> x.copy(devices = x.devices.filter { it.id != id }) }
    }
    fun saveMenu(m: MenuItem) = upd { x ->
        x.copy(menu = if (x.menu.any { it.id == m.id }) x.menu.map { if (it.id == m.id) m else it } else x.menu + m)
    }
    fun deleteMenu(id: String) = upd { x -> x.copy(menu = x.menu.filter { it.id != id }) }
    fun savePack(p: Pack) = upd { x ->
        x.copy(packs = if (x.packs.any { it.id == p.id }) x.packs.map { if (it.id == p.id) p else it } else x.packs + p)
    }
    fun deletePack(id: String) = upd { x -> x.copy(packs = x.packs.filter { it.id != id }) }

    // ---------- النسخ الاحتياطي ----------
    fun needsBackup(): Boolean = st.log.isNotEmpty() && now - st.lastExport > 24 * 3_600_000L

    fun exportJson(uri: Uri, onResult: (Boolean) -> Unit = {}) {
        runCatching { store.writeText(uri, store.encode(st)) }
            .onSuccess { upd { it.copy(lastExport = System.currentTimeMillis()) }; onResult(true) }
            .onFailure { onResult(false) }
    }
    fun exportCsv(uri: Uri, onResult: (Boolean) -> Unit = {}) {
        runCatching { store.writeText(uri, store.csv(st)) }.onSuccess { onResult(true) }.onFailure { onResult(false) }
    }

    /**
     * يستورد نسخة بعد التحقق من صحتها. قبل الاستبدال تُحفظ نسخة احتياطية تلقائية من الحالة الحالية،
     * فلا يضيع شيء إن كان الملف غير مرغوب فيه.
     */
    fun importJson(uri: Uri, onResult: (Boolean) -> Unit) {
        val imported = runCatching { store.readJson(uri) }.getOrNull()
        if (imported == null) { onResult(false); return }
        store.autoBackup(st)
        Alarms.ensureChannels(ctx)
        st.devices.forEach { Alarms.cancel(ctx, it.id) }
        ringing.clear()
        AlarmPlayer.stop(ctx)
        commit(imported.copy(undo = null))
        imported.devices.forEach { syncAlarm(it.id) }
        onResult(true)
    }

    companion object {
        const val UNDO_MS = 60_000L
    }
}
