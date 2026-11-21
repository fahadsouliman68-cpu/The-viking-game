package com.theviking.lounge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** اختبارات منطق الحساب: الوقت والتقريب والباقات والتعديل والمخزون. */
class CalcTest {
    private val cfg = Cfg(rate2 = 7000, rate4 = 14000, roundStep = 100, minMinutes = 0)

    @Test fun roundMoneyRoundsToStep() {
        assertEquals(1200L, roundMoney(1234.0, 100))
        assertEquals(1300L, roundMoney(1250.0, 100))
        assertEquals(1234L, roundMoney(1234.0, 0)) // الخطوة الدنيا 1
    }

    @Test fun oneHourBillsRate() {
        val s = Session(listOf(Seg(2, 7000, 0L, 3_600_000L)))
        val lines = timeLines(s, 0L, cfg)
        assertEquals(1, lines.size)
        assertEquals(60, lines[0].minutes)
        assertEquals(7000L, lines[0].amount)
    }

    @Test fun pauseAndResumeAtSameRateDoNotAccumulateRounding() {
        // ساعة مقسّمة إلى ثلاثة أجزاء بمعدل واحد يجب أن تُحسب كساعة كاملة بالضبط
        val s = Session(listOf(
            Seg(2, 7000, 0L, 1_000_000L),          // 1,000,000
            Seg(2, 7000, 2_000_000L, 3_500_000L),  // 1,500,000
            Seg(2, 7000, 4_000_000L, 5_100_000L),  // 1,100,000 ← المجموع ساعة كاملة
        ))
        assertEquals(7000L, timeLines(s, 0L, cfg).sumOf { it.amount })
    }

    @Test fun minimumSessionIsBilled() {
        val c = cfg.copy(minMinutes = 10)
        val s = Session(listOf(Seg(2, 7000, 0L, 5 * 60_000L)))
        // 10 دقائق بمعدل 7000 بالساعة = 1166.67 ← تقريب إلى 1200
        assertEquals(1200L, timeLines(s, 0L, c).sumOf { it.amount })
    }

    @Test fun countdownAddsOvertimeOnly() {
        val price = 5000L
        val allot = allotByPrice(price, 7000)
        val s = Session(listOf(Seg(2, 7000, 0L, 3_600_000L)), cd = Countdown(price, allot))
        // ساعة كاملة مقابل 5000 مسبقاً، فتجاوز الوقت حتى الساعة يُضاف بسعر الجزء
        assertEquals(7000L, timeLines(s, 0L, cfg).sumOf { it.amount })
    }

    @Test fun allotByPriceMatchesRate() {
        assertEquals(3_600_000L, allotByPrice(7000, 7000))
    }

    @Test fun setElapsedShrinksAndGrows() {
        val s = Session(listOf(Seg(2, 7000, 0L)))
        val shrunk = setElapsed(s, 1_800_000L, 3_600_000L)
        assertEquals(1_800_000L, runMs(shrunk, 3_600_000L))
        val grown = setElapsed(s, 5_400_000L, 3_600_000L)
        assertEquals(5_400_000L, runMs(grown, 3_600_000L))
    }

    @Test fun applyStockAccountsForEditsAndDeletes() {
        val menu = listOf(MenuItem("tea", "شاي", stock = 5))
        val old = listOf(ItemLine("tea", "شاي", 2, 100))
        val new = listOf(ItemLine("tea", "شاي", 1, 100))
        assertEquals(6, applyStock(menu, old, new)[0].stock)
        // حذف السجل يعيد الكميات كلها
        assertEquals(7, applyStock(menu, old, emptyList())[0].stock)
    }

    @Test fun stockNeverGoesNegative() {
        val menu = listOf(MenuItem("tea", "شاي", stock = 1))
        assertEquals(0, applyStock(menu, emptyList(), listOf(ItemLine("tea", "شاي", 3, 100)))[0].stock)
    }

    // ---------- تعديل الوقت بوقت البدء ----------
    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(h: Int, m: Int, sec: Int = 0): Long = Calendar.getInstance(utc).apply {
        clear(); set(2026, Calendar.NOVEMBER, 21, h, m, sec)
    }.timeInMillis

    @Test fun clockStartEarlierTodayGivesElapsed() {
        // الآن 22:30، البدء 20:00 ← ساعتان ونصف
        assertEquals(150 * 60_000L, elapsedSinceClock(20, 0, at(22, 30), utc))
    }

    @Test fun clockStartLaterThanNowIsYesterday() {
        // الآن 00:30، البدء 23:00 ← ساعة ونصف (جلسة عبرت منتصف الليل)
        assertEquals(90 * 60_000L, elapsedSinceClock(23, 0, at(0, 30), utc))
    }

    @Test fun clockStartEqualToNowMinuteIsAtMostAMinute() {
        val e = elapsedSinceClock(22, 30, at(22, 30, 40), utc)!!
        assertEquals(40_000L, e)
    }

    @Test fun clockRejectsOutOfRange() {
        assertNull(elapsedSinceClock(24, 0, at(12, 0), utc))
        assertNull(elapsedSinceClock(12, 60, at(12, 0), utc))
        assertNull(elapsedSinceClock(-1, 0, at(12, 0), utc))
    }

    @Test fun clockPartsRoundTrip() {
        assertEquals(20 to 5, clockParts(at(20, 5), utc))
    }

    // ---------- التحقق من الحالة ----------
    @Test fun defaultStateIsValid() { assertNull(stateProblems(defaultState())) }

    @Test fun duplicateDeviceIdsRejected() {
        val d = Device("a", "A")
        assertNotNull(stateProblems(defaultState().copy(devices = listOf(d, d))))
    }

    @Test fun negativeValuesRejected() {
        val base = defaultState()
        assertNotNull(stateProblems(base.copy(menu = listOf(MenuItem("x", "x", price = -1)))))
        assertNotNull(stateProblems(base.copy(menu = listOf(MenuItem("x", "x", stock = -2)))))
        assertNotNull(stateProblems(base.copy(cfg = base.cfg.copy(roundStep = 0))))
        assertNotNull(stateProblems(base.copy(expenses = listOf(Expense("e", 0, 1, "t", -5)))))
    }

    @Test fun invalidSessionRejected() {
        val bad = Device("a", "A", session = Session(segs = emptyList()))
        assertNotNull(stateProblems(defaultState().copy(devices = listOf(bad))))
        val ok = Device("a", "A", session = Session(listOf(Seg(2, 7000, 0L))))
        assertNull(stateProblems(defaultState().copy(devices = listOf(ok))))
    }

    @Test fun invalidPackRejected() {
        assertNotNull(stateProblems(defaultState().copy(packs = listOf(Pack("p", "p", 3, 10, 100)))))
    }

    // ---------- نظام 12 ساعة ----------
    @Test fun to24Conversions() {
        assertEquals(0, to24(12, false))   // 12 ص = منتصف الليل
        assertEquals(12, to24(12, true))   // 12 م = الظهر
        assertEquals(1, to24(1, false))
        assertEquals(13, to24(1, true))
        assertEquals(23, to24(11, true))
        assertNull(to24(0, false))
        assertNull(to24(13, true))
    }

    @Test fun to12Conversions() {
        assertEquals(12 to false, to12(0))
        assertEquals(12 to true, to12(12))
        assertEquals(8 to true, to12(20))
        assertEquals(11 to false, to12(11))
    }

    @Test fun to12And24AreInverse() {
        for (h in 0..23) { val (h12, pm) = to12(h); assertEquals(h, to24(h12, pm)) }
    }

    @Test fun clock12Formatting() {
        assertEquals("08:05 م", fmtClock12(20, 5, "ar"))
        assertEquals("12:00 ص", fmtClock12(0, 0, "ar"))
        assertEquals("12:30 PM", fmtClock12(12, 30, "en"))
    }
}
