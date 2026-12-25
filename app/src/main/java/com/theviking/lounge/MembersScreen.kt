package com.theviking.lounge

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theviking.shared.daysLeft
import com.theviking.shared.hoursText

@Composable
fun MembersScreen(vm: AppViewModel) {
    var add by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<String?>(null) }
    var all by remember { mutableStateOf(false) }
    val st = vm.st
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(t("tab_members"), color = Gold, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("＋ " + t("addMember"), { add = true }, Modifier.weight(1f), Gold)
                if (st.members.isNotEmpty()) Btn(t("msgAll"), { all = true }, Modifier.weight(1f), SurfV)
            }
        }
        if (st.members.isEmpty()) item { Text(t("noMembers"), color = Mut) }
        items(st.members, key = { it.id }) { m ->
            Panel(Modifier.clickable { open = m.id }) {
                Text(m.name, fontWeight = FontWeight.Bold)
                BalanceLines(vm, m.id)
            }
        }
    }
    if (add) FormDialog(
        title = t("addMember"), labels = listOf(t("memberName")), init = listOf(""), numeric = listOf(false),
        onSave = { v -> vm.addMember(v[0]); add = false }, onDelete = null, onDismiss = { add = false },
    )
    if (all) FormDialog(
        title = t("msgAll"), labels = listOf(t("msgText")), init = listOf(""), numeric = listOf(false),
        onSave = { v -> vm.sendNotice("", v[0]); all = false }, onDelete = null, onDismiss = { all = false },
    )
    open?.let { id -> MemberDialog(vm, id) { open = null } }
}

@Composable
private fun BalanceLines(vm: AppViewModel, memberId: String) {
    val now = vm.now
    val subs = vm.st.subs.filter { it.memberId == memberId && it.end > now && it.usedMs < it.totalMs }.sortedBy { it.end }
    if (subs.isEmpty()) Text(t("noSub"), color = Mut, fontSize = 13.sp)
    subs.forEach {
        Text(
            "${it.planName} • ${modeName(vm.st.lang, it.mode)} • ${hoursText(it.totalMs - it.usedMs)} • ${daysLeft(it.end, now)} ${t("days")}",
            color = Mut, fontSize = 13.sp,
        )
    }
}

@Composable
private fun MemberDialog(vm: AppViewModel, id: String, onDone: () -> Unit) {
    val m = vm.st.members.firstOrNull { it.id == id } ?: return
    val ctx = LocalContext.current
    var plan by remember { mutableStateOf<Plan?>(null) }
    var text by remember { mutableStateOf("") }
    var confirmDel by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    val reminder = tr(vm.st.lang, "reminderText")
    val loginText = "${t("memberName")}: ${m.name}\n${t("code")}: ${m.code}" +
        (if (vm.cloudUrl.isNotBlank()) "\n${t("clubUrl")}: ${vm.cloudUrl}" else "")
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(m.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${t("code")}: ${m.code}", color = Gold, fontWeight = FontWeight.Bold)
                Btn(t("shareLogin"), { shareText(ctx, loginText) }, Modifier.fillMaxWidth(), SurfV)
                HorizontalDivider()
                BalanceLines(vm, id)
                SectionTitle(t("sellSub"))
                if (vm.st.plans.isEmpty()) Text(t("noPlans"), color = Mut)
                vm.st.plans.forEach { p ->
                    Btn("${p.name} • ${modeName(vm.st.lang, p.mode)}\n${p.hours} ${t("hoursF")} / ${p.days} ${t("days")} • ${vm.m(p.price)}",
                        { plan = p }, Modifier.fillMaxWidth(), SurfV)
                }
                HorizontalDivider()
                TxtField(t("msgText"), text, { text = it; sent = false }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn(t("sendMsg"), { vm.sendNotice(id, text); text = ""; sent = true }, Modifier.weight(1f), Ok, enabled = text.isNotBlank())
                    Btn(t("sendReminder"), { vm.sendNotice(id, reminder); sent = true }, Modifier.weight(1f), Gold)
                }
                if (sent) Text(t(if (vm.cloudConnected) "msgQueued" else "cloudOff"), color = Mut, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = { if (confirmDel) { vm.deleteMember(id); onDone() } else confirmDel = true },
                    enabled = !isPlaying(vm.st, id),
                ) { Text(t(if (confirmDel) "confirmDelete" else "delete"), color = Bad) }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(t("close")) } },
    )
    plan?.let { p ->
        var disc by remember(p.id) { mutableStateOf("") }
        var paid by remember(p.id) { mutableStateOf(true) }
        var cust by remember(p.id) { mutableStateOf(m.name) }
        AlertDialog(
            onDismissRequest = { plan = null },
            title = { Text("${p.name} — ${m.name}") },
            text = {
                Column {
                    PayFields(disc, { disc = it }, paid, { paid = it }, cust, { cust = it })
                    LineRow(t("total"), vm.m((p.price - disc.num()).coerceAtLeast(0L)), bold = true)
                }
            },
            confirmButton = {
                Btn(t("confirm"), { vm.sellSub(id, p, disc.num(), paid, cust); plan = null }, color = Ok, enabled = paid || cust.isNotBlank())
            },
            dismissButton = { TextButton(onClick = { plan = null }) { Text(t("cancel")) } },
        )
    }
}

/** زر على الجهاز المتاح لبدء جلسة من رصيد مشترك. */
@Composable
fun MemberStartButton(vm: AppViewModel, d: Device) {
    var open by remember { mutableStateOf(false) }
    val now = vm.now
    val choices = vm.st.members.filter { !isPlaying(vm.st, it.id) }.flatMap { m ->
        listOf(2, 4).mapNotNull { mode -> remainingMs(vm.st, m.id, mode, now).takeIf { it > 0 }?.let { Triple(m, mode, it) } }
    }
    if (choices.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    Btn("👤 " + t("startMember"), { open = true }, Modifier.fillMaxWidth(), Gold)
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(t("startMember")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { (m, mode, left) ->
                    Btn("${m.name}\n${modeName(vm.st.lang, mode)} • ${hoursText(left)}",
                        { vm.startMember(d.id, m.id, mode); open = false }, Modifier.fillMaxWidth(), SurfV)
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(t("cancel")) } },
    )
}

/** الإعدادات: باقات الاشتراك. */
@Composable
fun PlansPanel(vm: AppViewModel) {
    var edit by remember { mutableStateOf<Plan?>(null) }
    Panel {
        SectionTitle(t("plans"))
        vm.st.plans.forEach { p ->
            Row(Modifier.fillMaxWidth().clickable { edit = p }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${p.name} • ${p.hours} ${t("hoursF")} / ${p.days} ${t("days")} • ${modeName(vm.st.lang, p.mode)}", Modifier.weight(1f))
                Text(vm.m(p.price), color = Mut, fontSize = 12.sp)
            }
            HorizontalDivider()
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val weekly = t("weekly")
            val monthly = t("monthly")
            Btn("＋ $weekly", { edit = Plan(uid(), weekly, 7, 10, 0) }, Modifier.weight(1f), SurfV)
            Btn("＋ $monthly", { edit = Plan(uid(), monthly, 30, 40, 0) }, Modifier.weight(1f), SurfV)
        }
    }
    edit?.let { p ->
        val isNew = vm.st.plans.none { it.id == p.id }
        FormDialog(
            title = t("plans"),
            labels = listOf(t("packName"), t("planDays"), t("planHours"), t("packMode"), t("price")),
            init = listOf(p.name, p.days.toString(), p.hours.toString(), p.mode.toString(), p.price.toString()),
            numeric = listOf(false, true, true, true, true),
            onSave = { v ->
                val days = v[1].num().coerceAtMost(3650L).toInt()
                val hours = v[2].num().coerceAtMost(10_000L).toInt()
                if (v[0].isNotBlank() && days > 0 && hours > 0) {
                    vm.savePlan(p.copy(name = v[0].trim(), days = days, hours = hours, mode = if (v[3].num() == 4L) 4 else 2, price = v[4].num()))
                }
                edit = null
            },
            onDelete = if (isNew) null else ({ vm.deletePlan(p.id); edit = null }),
            onDismiss = { edit = null },
        )
    }
}

/** الإعدادات: ربط تطبيق الزبائن. */
@Composable
fun CloudPanel(vm: AppViewModel) {
    var url by remember { mutableStateOf(vm.cloudUrl) }
    var key by remember { mutableStateOf(vm.cloudApiKey) }
    var mail by remember { mutableStateOf(vm.cloudEmail) }
    var pass by remember { mutableStateOf("") }
    Panel {
        SectionTitle(t("cloud"))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TxtField(t("clubUrl"), url, { url = it }, Modifier.fillMaxWidth())
            TxtField("Web API Key", key, { key = it }, Modifier.fillMaxWidth())
            TxtField(t("email"), mail, { mail = it }, Modifier.fillMaxWidth())
            TxtField(t("password"), pass, { pass = it }, Modifier.fillMaxWidth())
            Btn(t("connect"), { vm.cloudConnect(url, key, mail, pass); pass = "" }, Modifier.fillMaxWidth(), Ok,
                enabled = url.isNotBlank() && key.isNotBlank() && mail.isNotBlank() && pass.isNotBlank())
            if (vm.cloudConnected) Btn(t("disconnect"), { vm.cloudDisconnect() }, Modifier.fillMaxWidth(), SurfV)
            val status = vm.cloudStatus
            Text(
                when {
                    status == "ok" -> t("cloudOk")
                    status.isNotEmpty() -> t("cloudErr") + " " + status
                    vm.cloudConnected -> t("cloudReady")
                    else -> t("cloudOff")
                },
                color = if (status.isNotEmpty() && status != "ok") Bad else Mut, fontSize = 12.sp,
            )
        }
    }
}
