package com.theviking.member

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theviking.shared.balances
import com.theviking.shared.daysLeft
import com.theviking.shared.hoursText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Gold = Color(0xFFD9A441)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Gold, background = Color(0xFF0A0F14))) {
                    Column(
                        Modifier.fillMaxSize().background(Color(0xFF0A0F14)).safeDrawingPadding()
                            .verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("THE VIKING", color = Gold, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        App()
                    }
                }
            }
        }
    }
}

@Composable
private fun App() {
    val ctx: Context = LocalContext.current.applicationContext
    val repo = remember { Repo(ctx) }
    var logged by remember { mutableStateOf(repo.loggedIn) }
    if (logged) Account(ctx, repo) { repo.logout(); unschedule(ctx); logged = false }
    else Login(repo) { logged = true }
}

@Composable
private fun Login(repo: Repo, onDone: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    @Composable fun field(label: String, value: String, set: (String) -> Unit) =
        OutlinedTextField(value, set, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    field("رابط النادي", url) { url = it }
    field("الاسم", name) { name = it }
    field("الرمز السري", code) { code = it }
    Button(
        enabled = !busy && url.isNotBlank() && name.isNotBlank() && code.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            busy = true
            error = ""
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { repo.login(url, name, code) } }
                busy = false
                when (result.getOrNull()) {
                    true -> onDone()
                    false -> error = "الاسم أو الرمز غير صحيح"
                    null -> error = "تعذّر الاتصال. تأكد من الإنترنت ومن رابط النادي."
                }
            }
        },
    ) { Text(if (busy) "..." else "دخول") }
    if (error.isNotEmpty()) Text(error, color = Color(0xFFFF8A80))
}

@Composable
private fun Account(ctx: Context, repo: Repo, onLogout: () -> Unit) {
    var doc by remember { mutableStateOf(repo.cached()) }
    var offline by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        schedule(ctx)
        var seconds = 0
        while (true) {
            if (seconds % 30 == 0) {
                val result = withContext(Dispatchers.IO) { runCatching { repo.refresh()?.also { alerts(ctx, repo, it) } } }
                offline = result.isFailure
                if (result.isSuccess) doc = result.getOrNull()
            }
            now = System.currentTimeMillis()
            seconds++
            delay(1000)
        }
    }
    val d = doc
    if (d == null) {
        Text("لا توجد بيانات لهذا الحساب. راجع النادي.", color = Color.White)
    } else {
        Text("أهلاً ${d.name}", color = Color.White, fontSize = 20.sp)
        val list = balances(d, now)
        if (list.isEmpty()) Text("لا يوجد اشتراك فعّال", color = Color.White)
        list.forEach { b ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(if (b.mode == 2) "لاعبين" else "أربع لاعبين", color = Gold)
                    Text(hoursText(b.ms), fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
        d.subs.filter { it.end > now }.forEach {
            Text("${it.plan}: باقي ${daysLeft(it.end, now)} يوم", color = Color.White)
        }
        if (d.play != null) Text("▶ أنت تلعب الآن", color = Gold)
        d.msgs.asReversed().forEach { Card(Modifier.fillMaxWidth()) { Text(it.text, Modifier.padding(12.dp)) } }
    }
    val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(repo.updated))
    Text((if (offline) "غير متصل — " else "") + "آخر تحديث: $time", color = Color.Gray, fontSize = 12.sp)
    TextButton(onClick = onLogout) { Text("تسجيل الخروج") }
}
