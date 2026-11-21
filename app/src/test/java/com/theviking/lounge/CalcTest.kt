package com.theviking.lounge

import org.junit.Assert.assertEquals
import org.junit.Test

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
            Seg(2, 7000, 0L, 1_000_000L),
            Seg(2, 7000, 2_000_000L, 2_500_000L),
            Seg(2, 7000, 3_000_000L, 3_600_000L),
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
}
