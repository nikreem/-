package com.example.screentime

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            ) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }
}

// ---------- Данные ----------

data class AppUsage(val pkg: String, val label: String, val millis: Long)

class Data(
    val total: Long,
    val apps: List<AppUsage>,
    val days: List<Pair<String, Long>>
)

fun hasAccess(ctx: Context): Boolean {
    val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return ops.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        ctx.packageName
    ) == AppOpsManager.MODE_ALLOWED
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

/** Время в переднем плане по пакетам за период [from, to]. */
fun usageByPackage(ctx: Context, from: Long, to: Long): Map<String, Long> {
    val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val pm = ctx.packageManager
    val events = usm.queryEvents(from, to)
    val e = UsageEvents.Event()
    val open = HashMap<String, Long>()
    val total = HashMap<String, Long>()

    while (events.hasNextEvent()) {
        events.getNextEvent(e)
        val p = e.packageName ?: continue
        when (e.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> open[p] = e.timeStamp
            UsageEvents.Event.ACTIVITY_PAUSED -> {
                val start = open.remove(p)
                if (start != null) total[p] = (total[p] ?: 0L) + (e.timeStamp - start)
            }
        }
    }
    // приложения, которые открыты прямо сейчас
    val end = minOf(to, System.currentTimeMillis())
    for ((p, start) in open) {
        if (end > start) total[p] = (total[p] ?: 0L) + (end - start)
    }
    // оставляем только приложения, которые можно запустить с рабочего стола
    return total.filterKeys { pm.getLaunchIntentForPackage(it) != null }
}

fun label(ctx: Context, pkg: String): String = try {
    val pm = ctx.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
} catch (e: Exception) {
    pkg
}

fun load(ctx: Context, range: Int): Data {
    val now = System.currentTimeMillis()
    val (from, to) = when (range) {
        0 -> dayStart(0) to now
        1 -> dayStart(1) to dayStart(0)
        else -> dayStart(6) to now
    }
    val map = usageByPackage(ctx, from, to)
    val apps = map.entries
        .filter { it.value >= 30_000 }
        .map { AppUsage(it.key, label(ctx, it.key), it.value) }
        .sortedByDescending { it.millis }

    val fmt = SimpleDateFormat("EE", Locale("ru"))
    val days = (6 downTo 0).map { i ->
        val f = dayStart(i)
        val t = if (i == 0) now else dayStart(i - 1)
        fmt.format(Date(f)) to usageByPackage(ctx, f, t).values.sum()
    }
    return Data(map.values.sum(), apps, days)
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

// ---------- Интерфейс ----------

@Composable
fun App() {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasAccess(ctx)) }
    var refresh by remember { mutableStateOf(0) }
    val owner = LocalLifecycleOwner.current

    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) {
                granted = hasAccess(ctx)
                refresh++
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    if (!granted) {
        PermissionScreen(ctx)
    } else {
        StatsScreen(refresh)
    }
}

@Composable
fun PermissionScreen(ctx: Context) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Нужен доступ к статистике", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text("Откройте настройки, найдите «Экранное время» в списке и включите переключатель.")
        Spacer(Modifier.height(20.dp))
        Button(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }) { Text("Открыть настройки") }
    }
}

@Composable
fun StatsScreen(refresh: Int) {
    val ctx = LocalContext.current
    var range by remember { mutableStateOf(0) }
    var data by remember { mutableStateOf<Data?>(null) }

    LaunchedEffect(range, refresh) {
        data = withContext(Dispatchers.IO) { load(ctx, range) }
    }

    val d = data
    if (d == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val names = listOf("Сегодня", "Вчера", "7 дней")
    val top = (d.apps.firstOrNull()?.millis ?: 1L).coerceAtLeast(1L)

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Spacer(Modifier.height(32.dp))
            Text("Экранное время", fontSize = 16.sp)
            Text(fmt(d.total), fontSize = 38.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEachIndexed { i, n ->
                    FilterChip(
                        selected = range == i,
                        onClick = { range = i },
                        label = { Text(n) }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Bars(d.days)
            Spacer(Modifier.height(16.dp))
        }
        items(d.apps, key = { it.pkg }) { a ->
            AppRow(a, a.millis.toFloat() / top)
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun Bars(days: List<Pair<String, Long>>) {
    val max = (days.maxOfOrNull { it.second } ?: 1L).coerceAtLeast(1L)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        days.forEach { (name, v) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val hours = v / 3_600_000f
                Text(if (v < 60_000) "0" else String.format(Locale.US, "%.1f", hours), fontSize = 10.sp)
                Spacer(Modifier.height(2.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(maxOf(2f, v.toFloat() / max * 90f).dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
                Spacer(Modifier.height(2.dp))
                Text(name, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun AppRow(a: AppUsage, fraction: Float) {
    val ctx = LocalContext.current
    val icon = remember(a.pkg) {
        runCatching {
            ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(40.dp))
        } else {
            Spacer(Modifier.size(40.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(a.label, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(fmt(a.millis))
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
