package com.theviking.lounge

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** نتيجة تحميل الحالة: يعرف الواجهة إن استُرجعت نسخة احتياطية أو أُعيد الضبط. */
enum class LoadStatus { OK, RECOVERED_FROM_BACKUP, RESET }

class Store(private val ctx: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(ctx.filesDir, "state.json")
    private val backups = File(ctx.filesDir, "backups")

    var loadStatus = LoadStatus.OK
        private set

    fun encode(s: AppState): String = json.encodeToString(AppState.serializer(), s)
    fun decode(t: String): AppState = json.decodeFromString(AppState.serializer(), t)

    fun load(): AppState {
        if (!file.exists()) return defaultState()
        return try {
            val s = decode(file.readText())
            problems(s)?.let { error(it) }
            s
        } catch (e: Exception) {
            Log.e(TAG, "state.json unreadable, trying backups", e)
            runCatching { file.copyTo(File(ctx.filesDir, "state_corrupt_${System.currentTimeMillis()}.json"), true) }
            val b = latestBackup()
            if (b != null) {
                loadStatus = LoadStatus.RECOVERED_FROM_BACKUP
                b
            } else {
                loadStatus = LoadStatus.RESET
                defaultState()
            }
        }
    }

    /** كتابة ذرّية مع مزامنة للقرص: ملف مؤقت ثم إعادة تسمية. */
    fun save(s: AppState) {
        val tmp = File(ctx.filesDir, "state.json.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(encode(s).toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (!tmp.renameTo(file)) tmp.copyTo(file, overwrite = true)
        } catch (e: Exception) {
            Log.e(TAG, "failed to save state", e)
        } finally {
            tmp.delete()
        }
    }

    fun autoBackup(s: AppState) {
        runCatching {
            backups.mkdirs()
            val name = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())
            File(backups, "backup_$name.json").writeText(encode(s))
            backups.listFiles()?.sortedBy { it.name }?.dropLast(15)?.forEach { it.delete() }
        }.onFailure { Log.e(TAG, "auto backup failed", it) }
    }

    private fun latestBackup(): AppState? = runCatching {
        backups.listFiles()?.sortedBy { it.name }?.asReversed()?.firstNotNullOfOrNull { f ->
            runCatching { decode(f.readText()).takeIf { problems(it) == null } }.getOrNull()
        }
    }.getOrNull()

    fun writeText(uri: Uri, text: String) {
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: error("cannot open output")
    }

    /** يقرأ ملف النسخة ويتحقق من صحته قبل أن يُقبل. */
    fun readJson(uri: Uri): AppState {
        val t = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("empty")
        val s = decode(t)
        problems(s)?.let { error(it) }
        return s
    }

    /**
     * يتحقق من منطقية البيانات: أسعار سالبة، مخزون سالب، معرّفات مكررة، باقات بنوع غير صالح...
     * يعيد وصف أول مشكلة، أو null إن كانت الحالة سليمة.
     */
    fun problems(s: AppState): String? {
        if (s.devices.map { it.id }.size != s.devices.map { it.id }.toSet().size) return "devices: duplicate id"
        if (s.menu.map { it.id }.size != s.menu.map { it.id }.toSet().size) return "menu: duplicate id"
        if (s.devices.any { it.name.isBlank() }) return "devices: blank name"
        if (s.devices.any { (it.rate2 ?: 0) < 0 || (it.rate4 ?: 0) < 0 }) return "devices: negative rate"
        if (s.menu.any { it.price < 0 || (it.stock ?: 0) < 0 }) return "menu: negative price or stock"
        if (s.packs.any { it.mode !in listOf(2, 4) || it.minutes < 0 || it.price < 0 }) return "packs: invalid"
        if (s.cfg.rate2 < 0 || s.cfg.rate4 < 0 || s.cfg.roundStep < 1 || s.cfg.minMinutes < 0) return "cfg: invalid"
        if (s.shift < 1) return "shift: invalid"
        s.log.forEach { r ->
            if (r.discount < 0) return "log: negative discount"
            if (r.times.any { it.amount < 0 || it.minutes < 0 }) return "log: negative time"
            if (r.items.any { it.qty < 0 || it.price < 0 }) return "log: negative item"
        }
        if (s.expenses.any { it.amount < 0 }) return "expenses: negative amount"
        return null
    }

    fun csv(s: AppState): String {
        fun q(x: String) = "\"" + x.replace("\"", "\"\"") + "\""
        val sb = StringBuilder("﻿")
        sb.append("date,time,shift,type,device,time_min,time_amount,items,discount,total,status,customer,note\n")
        s.log.forEach { r ->
            val items = r.items.joinToString(" | ") { "${it.name} x${it.qty}" }
            sb.append(listOf(
                fmtDate(r.ts), fmtTime(r.ts), r.shift.toString(), r.kind, q(r.device),
                r.times.sumOf { it.minutes }.toString(), r.times.sumOf { it.amount }.toString(), q(items),
                r.discount.toString(), r.total.toString(), if (r.paid) "paid" else "debt", q(r.customer), q(r.note),
            ).joinToString(",")).append('\n')
        }
        return sb.toString()
    }

    companion object { private const val TAG = "VikingStore" }
}
