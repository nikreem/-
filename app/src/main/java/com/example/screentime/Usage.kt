package com.example.screentime

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

const val CAT_ENT = "Развлечения"
const val CAT_COM = "Общение"
const val CAT_CRE = "Креативность"
const val CAT_OTH = "Прочее"
val CAT_ORDER = listOf(CAT_ENT, CAT_COM, CAT_CRE, CAT_OTH)

class Stats(
    val perApp: Map<String, Long>,
    val launches: Map<String, Int>,
    val unlocks: Int,
    val hours: LongArray,
    val hoursByPkg: Map<String, LongArray>
)

data class AppUsage(val pkg: String, val label: String, val millis: Long)

class Data(
    val total: Long,
    val apps: List<AppUsage>,
    val launches: Map<String, Int>,
    val unlocks: Int,
    val hours: LongArray,
    val categories: List<Pair<String, Long>>,
    val days: List<Pair<String, Long>>,
    val dayMaps: List<Map<String, Long>>,
    val dayCats: List<Map<String, Long>>,
    val hourCats: Map<String, LongArray>,
    val weekAvg: Long,
    val prevAvg: Long,
    val streak: Int
)

fun hasAccess(ctx: Context): Boolean {
    val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return ops.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        ctx.packageName
    ) == AppOpsManager.MODE_ALLOWED
}

fun guardEnabled(ctx: Context): Boolean {
    val s = Settings.Secure.getString(
        ctx.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    val me = ComponentName(ctx, GuardService::class.java)
    return s.split(':').any { ComponentName.unflattenFromString(it) == me }
}

fun dayStart(daysAgo: Int): Long {
    val c = Calendar.getInstance()
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    c.add(Calendar.DAY_OF_YEAR, -daysAgo)
    return c.timeInMillis
}

fun dayKey(daysAgo: Int): String =
    SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(dayStart(daysAgo)))

fun homePackage(ctx: Context): String? {
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return ctx.packageManager
        .resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName
}

fun scan(ctx: Context, from: Long, to: Long): Stats {
    val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val pm = ctx.packageManager
    val home = homePackage(ctx)
    val cache = HashMap<String, Boolean>()
    fun ok(p: String): Boolean =
        cache.getOrPut(p) { p != home && pm.getLaunchIntentForPackage(p) != null }

    val open = HashMap<String, Long>()
    val total = HashMap<String, Long>()
    val launches = HashMap<String, Int>()
    val hours = LongArray(24)
    val hp = HashMap<String, LongArray>()
    var unlocks = 0
    var lastFg: String? = null

    fun addSession(p: String, s: Long, t: Long) {
        if (t <= s) return
        total[p] = (total[p] ?: 0L) + (t - s)
        val arr = hp.getOrPut(p) { LongArray(24) }
        var cur = s
        val cal = Calendar.getInstance()
        while (cur < t) {
            cal.timeInMillis = cur
            val h = cal.get(Calendar.HOUR_OF_DAY)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.add(Calendar.HOUR_OF_DAY, 1)
            val next = minOf(cal.timeInMillis, t)
            hours[h] += next - cur
            arr[h] += next - cur
            cur = next
        }
    }

    val events = usm.queryEvents(from, to)
    val e = UsageEvents.Event()
    while (events.hasNextEvent()) {
        events.getNextEvent(e)
        val p = e.packageName ?: continue
        when (e.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> {
                open[p] = e.timeStamp
                if (ok(p) && p != lastFg) launches[p] = (launches[p] ?: 0) + 1
                lastFg = p
            }
            UsageEvents.Event.ACTIVITY_PAUSED -> {
                val s = open.remove(p)
                if (s != null && ok(p)) addSession(p, s, e.timeStamp)
            }
            UsageEvents.Event.KEYGUARD_HIDDEN -> unlocks++
        }
    }
    val end = minOf(to, System.currentTimeMillis())
    for ((p, s) in open) {
        if (ok(p)) addSession(p, s, end)
    }
    return Stats(total, launches, unlocks, hours, hp)
}

fun label(ctx: Context, pkg: String): String = try {
    val pm = ctx.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
} catch (e: Exception) {
    pkg
}

fun categoryOf(ctx: Context, pkg: String): String {
    val byAndroid = try {
        when (ctx.packageManager.getApplicationInfo(pkg, 0).category) {
            ApplicationInfo.CATEGORY_GAME,
            ApplicationInfo.CATEGORY_VIDEO,
            ApplicationInfo.CATEGORY_AUDIO -> CAT_ENT
            ApplicationInfo.CATEGORY_SOCIAL -> CAT_COM
            ApplicationInfo.CATEGORY_IMAGE -> CAT_CRE
            else -> CAT_OTH
        }
    } catch (e: Exception) {
        CAT_OTH
    }
    if (byAndroid != CAT_OTH) return byAndroid
    val p = pkg.lowercase()
    val com = listOf("telegram", "whatsapp", "viber", "vkontakte", "messenger", "discord", "instagram", "snapchat", "signal")
    val ent = listOf("youtube", "musically", "ugc.trill", "netflix", "twitch", "spotify", "kinopoisk", "ivi", "okko", "game")
    val cre = listOf("camera", "gallery", "photos", "capcut", "lightroom", "picsart", "vsco")
    return when {
        com.any { p.contains(it) } -> CAT_COM
        ent.any { p.contains(it) } -> CAT_ENT
        cre.any { p.contains(it) } -> CAT_CRE
        else -> CAT_OTH
    }
}

fun fmt(ms: Long): String {
    val m = ms / 60000
    val h = m / 60
    return when {
        h > 0 -> "$h ч ${m % 60} мин"
        m > 0 -> "$m мин"
        else -> "<1 мин"
    }
}

fun load(ctx: Context, range: Int): Data {
    val now = System.currentTimeMillis()
    val (from, to) = when (range) {
        0 -> dayStart(0) to now
        1 -> dayStart(1) to dayStart(0)
        else -> dayStart(6) to now
    }
    val s = scan(ctx, from, to)
    val catCache = HashMap<String, String>()
    fun cat(p: String): String = catCache.getOrPut(p) { categoryOf(ctx, p) }

    val apps = s.perApp.entries
        .filter { it.value >= 30_000 }
        .map { AppUsage(it.key, label(ctx, it.key), it.value) }
        .sortedByDescending { it.millis }
    val cats = apps
        .groupBy { cat(it.pkg) }
        .map { (k, v) -> k to v.sumOf { it.millis } }
        .sortedByDescending { it.second }

    val hourCats = HashMap<String, LongArray>()
    for ((p, arr) in s.hoursByPkg) {
        val a = hourCats.getOrPut(cat(p)) { LongArray(24) }
        for (i in 0 until 24) a[i] += arr[i]
    }

    val dayStats = (6 downTo 0).map { i ->
        scan(ctx, dayStart(i), if (i == 0) now else dayStart(i - 1))
    }
    val fmtDay = SimpleDateFormat("EE", Locale("ru"))
    val days = dayStats.mapIndexed { idx, st ->
        fmtDay.format(Date(dayStart(6 - idx))) to st.perApp.values.sum()
    }
    val dayCats = dayStats.map { st ->
        val m = HashMap<String, Long>()
        for ((p, v) in st.perApp) {
            val c = cat(p)
            m[c] = (m[c] ?: 0L) + v
        }
        m as Map<String, Long>
    }
    for (idx in 0..5) Prefs.saveDay(ctx, dayKey(6 - idx), days[idx].second)

    val goal = Prefs.goal(ctx)
    var streak = 0
    if (goal > 0) {
        for (i in 1..365) {
            val t = Prefs.dayTotal(ctx, dayKey(i))
            if (t >= 0 && t <= goal * 60_000L) streak++ else break
        }
    }
    val prev = (7..13).map { Prefs.dayTotal(ctx, dayKey(it)) }.filter { it >= 0 }
    val prevAvg = if (prev.isEmpty()) -1L else prev.sum() / prev.size
    val weekAvg = days.sumOf { it.second } / 7

    return Data(
        total = s.perApp.values.sum(),
        apps = apps,
        launches = s.launches,
        unlocks = s.unlocks,
        hours = s.hours,
        categories = cats,
        days = days,
        dayMaps = dayStats.map { it.perApp },
        dayCats = dayCats,
        hourCats = hourCats,
        weekAvg = weekAvg,
        prevAvg = prevAvg,
        streak = streak
    )
}
