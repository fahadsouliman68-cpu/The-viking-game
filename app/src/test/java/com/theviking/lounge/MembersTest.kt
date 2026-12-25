package com.theviking.lounge

import com.theviking.shared.balances
import com.theviking.shared.daysLeft
import com.theviking.shared.memberKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MembersTest {
    private val h = 3_600_000L
    private val m = Member("m", "أحمد", "ABCD2345")
    private fun sub(id: String, hours: Long, end: Long) = Sub(id, "m", "p", 2, 0, end, hours * h)
    private fun state(vararg subs: Sub) = defaultState().copy(members = listOf(m), subs = subs.toList())
    private fun session(left: Long) = Session(listOf(Seg(2, 7000, 0L)), cd = Countdown(0, left), memberId = "m")

    @Test fun usageComesFromEarliestExpiryFirst() {
        val st = state(sub("late", 5, 20 * DAY_MS), sub("soon", 1, 10 * DAY_MS))
        assertEquals(mapOf("soon" to h, "late" to 2 * h), splitUsage(st, session(6 * h), 3 * h))
    }

    @Test fun overtimeIsChargedAndNotDeducted() {
        val st = state(sub("a", 1, DAY_MS))
        val d = Device("d0", "I", session = session(h))
        val r = buildRecord(d, 2 * h, st, 0, true, "")
        assertEquals(7000L, r.total)
        assertEquals(mapOf("a" to h), r.subUse)
        assertEquals("أحمد", r.customer)
    }

    @Test fun removedSubscriptionDoesNotMakeTimeFree() {
        val d = Device("d0", "I", session = session(h))
        assertEquals(7000L, buildRecord(d, h, state(), 0, true, "").total)
    }

    @Test fun revertRestoresHoursAndRemovesSoldSub() {
        val used = sub("a", 5, DAY_MS).copy(usedMs = 2 * h)
        val st = state(used, sub("sold", 1, DAY_MS))
        val r = Rec("r", 0, 1, "sale", subUse = mapOf("a" to 2 * h), soldSub = "sold")
        assertEquals(listOf(used.copy(usedMs = 0)), revertSubs(st, r))
    }

    @Test fun expiredSubscriptionHasNoBalance() {
        assertEquals(0L, remainingMs(state(sub("a", 5, DAY_MS)), "m", 2, DAY_MS + 1))
    }

    @Test fun customerSeesLiveAndPausedBalance() {
        val live = Session(listOf(Seg(2, 7000, h)), cd = Countdown(0, 5 * h), memberId = "m")
        val running = state(sub("a", 5, DAY_MS)).copy(devices = listOf(Device("d0", "I", session = live)))
        assertEquals(4 * h, balances(cloudDoc(running, m, 2 * h), 2 * h)[0].ms)
        val paused = Session(listOf(Seg(2, 7000, h, 2 * h)), paused = true, memberId = "m")
        val st = running.copy(devices = listOf(Device("d0", "I", session = paused)))
        assertEquals(4 * h, balances(cloudDoc(st, m, 3 * h), 3 * h)[0].ms)
    }

    @Test fun daysRoundUp() {
        assertEquals(1L, daysLeft(1000, 0))
        assertEquals(7L, daysLeft(7 * DAY_MS, 0))
    }

    @Test fun keyIgnoresNameSpellingButNeedsCode() {
        assertEquals(memberKey("أحمد", "abcd-2345"), memberKey(" احمد ", "ABCD2345"))
        assertNotEquals(memberKey("أحمد", "ABCD2345"), memberKey("أحمد", "ABCD2346"))
    }
}
