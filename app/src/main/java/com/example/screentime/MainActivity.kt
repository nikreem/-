package com.example.screentime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Reports.schedule(this)
        setContent {
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            ) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }
}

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

    if (!granted) PermissionScreen(ctx) else Root(refresh)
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
fun Loader() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
fun Root(refresh: Int) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var range by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<String?>(null) }
    var data by remember { mutableStateOf<Data?>(null) }

    LaunchedEffect(range, refresh) {
        data = withContext(Dispatchers.IO) { load(ctx, range) }
        withContext(Dispatchers.IO) { WidgetProvider.refreshAll(ctx) }
    }
    BackHandler(enabled = selected != null) { selected = null }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Статистика", "Детокс", "Настройки").forEachIndexed { i, n ->
                FilterChip(
                    selected = tab == i,
                    onClick = { tab = i; selected = null },
                    label = { Text(n) }
                )
            }
        }
        val d = data
        val sel = selected
        when (tab) {
            0 -> {
                if (d == null) {
                    Loader()
                } else if (sel != null) {
                    DetailScreen(d, sel, onBack = { selected = null })
                } else {
                    StatsScreen(d, range, onRange = { range = it }, onPick = { selected = it })
                }
            }
            1 -> DetoxScreen(refresh)
            else -> SettingsScreen()
        }
    }
}

// ---------- Статистика ----------

@Composable
fun H(t: String) {
    Spacer(Modifier.height(18.dp))
    Text(t, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(8.dp))
}

@Composable
fun StatsScreen(d: Data, range: Int, onRange: (Int) -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val names = listOf("Сегодня", "Вчера", "7 дней")
    val top = (d.apps.firstOrNull()?.millis ?: 1L).coerceAtLeast(1L)
    val goal = Prefs.goal(ctx)
    val today = d.days.last().second

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Spacer(Modifier.height(12.dp))
            Text("Экранное время", fontSize = 16.sp)
            Text(fmt(d.total), fontSize = 38.sp, fontWeight = FontWeight.Bold)
            Text("Разблокировок телефона: ${d.unlocks}")
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEachIndexed { i, n ->
                    FilterChip(selected = range == i, onClick = { onRange(i) }, label = { Text(n) })
                }
            }

            if (goal > 0) {
                H("Цель")
                val gm = goal * 60_000L
                Text("Сегодня ${fmt(today)} из ${fmt(gm)} · серия: ${d.streak} дн.")
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (today.toFloat() / gm.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            H("Последние 7 дней")
            Bars(d.days)
            Spacer(Modifier.height(8.dp))
            val diff = d.weekAvg - d.prevAvg
            Text(
                when {
                    d.prevAvg < 0 -> "Сравнение с прошлой неделей появится через неделю использования."
                    abs(diff) < 60_000 -> "В среднем в день ${fmt(d.weekAvg)}, как и неделей ранее."
                    else -> "В среднем в день ${fmt(d.weekAvg)}: на ${fmt(abs(diff))} " +
                        "${if (diff < 0) "меньше" else "больше"}, чем неделей ранее."
                },
                fontSize = 14.sp
            )

            H("Активность по часам")
            HeatStrip(d.hours)

            if (d.categories.isNotEmpty()) {
                H("Категории")
                CategoryBar(d.categories)
            }

            H("Приложения")
        }
        items(d.apps, key = { it.pkg }) { a ->
            AppRow(
                a = a,
                fraction = a.millis.toFloat() / top,
                launches = d.launches[a.pkg] ?: 0,
                limit = Prefs.limit(ctx, a.pkg),
                onClick = { onPick(a.pkg) }
            )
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
                Text(
                    if (v < 60_000) "0" else String.format(Locale.US, "%.1f", hours),
                    fontSize = 10.sp
                )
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
fun HeatStrip(h: LongArray) {
    val max = (h.maxOrNull() ?: 1L).coerceAtLeast(1L).toFloat()
    Row(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(6.dp))) {
        for (i in 0 until 24) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f + 0.92f * h[i].toFloat() / max)
                    )
            )
        }
    }
    Spacer(Modifier.height(2.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("0", "6", "12", "18", "24").forEach { Text(it, fontSize = 11.sp) }
    }
}

@Composable
fun CategoryBar(cats: List<Pair<String, Long>>) {
    val colors = listOf(0xFF5AB1FF, 0xFFFF7A59, 0xFFFFC857, 0xFF7BD389, 0xFFB794F4, 0xFF94A3B8)
        .map { Color(it) }
    Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
        cats.forEachIndexed { i, c ->
            Box(
                Modifier
                    .weight(c.second.toFloat().coerceAtLeast(1f))
                    .fillMaxSize()
                    .background(colors[i % colors.size])
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    cats.forEachIndexed { i, c ->
        Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(colors[i % colors.size]))
            Spacer(Modifier.width(8.dp))
            Text("${c.first}: ${fmt(c.second)}", fontSize = 14.sp)
        }
    }
}

@Composable
fun AppRow(a: AppUsage, fraction: Float, launches: Int, limit: Int, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val icon = remember(a.pkg) {
        runCatching {
            ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 8.dp),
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
            val sub = buildString {
                append("запусков: $launches")
                if (limit > 0) append(" · лимит ${fmt(limit * 60_000L)}")
            }
            Text(sub, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        }
    }
}

// ---------- Страница приложения ----------

@Composable
fun DetailScreen(d: Data, pkg: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val name = remember(pkg) { label(ctx, pkg) }
    val perDay = d.dayMaps.mapIndexed { idx, m -> d.days[idx].first to (m[pkg] ?: 0L) }
    val avg = perDay.sumOf { it.second } / 7
    var limit by remember(pkg) { mutableStateOf(Prefs.limit(ctx, pkg)) }
    val icon = remember(pkg) {
        runCatching {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        TextButton(onClick = onBack) { Text("← Назад") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(48.dp))
            Spacer(Modifier.width(12.dp))
            Text(name, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        H("Последние 7 дней")
        Bars(perDay)
        Spacer(Modifier.height(8.dp))
        Text("В среднем в день: ${fmt(avg)}")
        Text("Запусков за выбранный период: ${d.launches[pkg] ?: 0}")

        H("Лимит в день")
        Text(if (limit == 0) "Нет лимита" else fmt(limit * 60_000L), fontSize = 20.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                limit = (limit - 15).coerceAtLeast(0)
                Prefs.setLimit(ctx, pkg, limit)
            }) { Text("−15 мин") }
            Button(onClick = {
                limit += 15
                Prefs.setLimit(ctx, pkg, limit)
            }) { Text("+15 мин") }
            TextButton(onClick = {
                limit = 0
                Prefs.setLimit(ctx, pkg, 0)
            }) { Text("Убрать") }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Когда лимит выбран, приложение закрывается заставкой. Для этого должна быть включена служба защиты (вкладка «Детокс»).",
            fontSize = 12.sp
        )
    }
}

// ---------- Детокс ----------

@Composable
fun DetoxScreen(refresh: Int) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var hours by remember { mutableStateOf(2) }
    var phrase by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    val refreshKey = tick + refresh
    val on = guardEnabled(ctx)
    val active = Prefs.detoxActive(ctx)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Режим детокса", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        if (active) {
            val remain = Prefs.detoxEnd(ctx) - System.currentTimeMillis()
            Text("До конца: ${fmt(remain)}", fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Срочных разблокировок осталось: ${Prefs.unlocksLeft(ctx)} из ${Prefs.UNLOCKS}")
            Spacer(Modifier.height(8.dp))
            Text("Остальные приложения закрыты заставкой. Доступны звонки, настройки и это приложение.")
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = phrase,
                onValueChange = { phrase = it },
                label = { Text("Чтобы выйти раньше, напишите «сдаюсь»") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(
                enabled = phrase.trim().lowercase() == "сдаюсь",
                onClick = {
                    Prefs.endDetoxEarly(ctx)
                    phrase = ""
                }
            ) { Text("Завершить досрочно") }
        } else {
            Text(
                "Телефон закрывается заставкой на выбранное время. Открыты звонки, настройки и это приложение. " +
                    "На период даётся ${Prefs.UNLOCKS} срочные разблокировки по ${Prefs.PASS_MIN} минут."
            )
            Spacer(Modifier.height(16.dp))
            if (!on) {
                Text("Сначала включите службу защиты. Она нужна для детокса и для лимитов приложений.", fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }) { Text("Включить службу защиты") }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Найдите «Экранное время» в списке служб. Если переключатель серый: Настройки → Приложения → Экранное время → меню ⋮ → «Разрешить ограниченные настройки».",
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(16.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 4, 8).forEach { h ->
                    FilterChip(selected = hours == h, onClick = { hours = h }, label = { Text("$h ч") })
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(enabled = on, onClick = { Prefs.startDetox(ctx, hours * 60) }) {
                Text("Начать детокс на $hours ч")
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Завершённых детоксов: ${Prefs.detoxDone(ctx)}")
    }
}

// ---------- Настройки ----------

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    var goal by remember { mutableStateOf(Prefs.goal(ctx)) }
    var on by remember { mutableStateOf(Prefs.reportOn(ctx)) }
    var hour by remember { mutableStateOf(Prefs.reportHour(ctx)) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Дневная цель", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(if (goal == 0) "Не задана" else fmt(goal * 60_000L), fontSize = 20.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                goal = (goal - 30).coerceAtLeast(0)
                Prefs.setGoal(ctx, goal)
            }) { Text("−30 мин") }
            Button(onClick = {
                goal += 30
                Prefs.setGoal(ctx, goal)
            }) { Text("+30 мин") }
        }
        Spacer(Modifier.height(4.dp))
        Text("Серия считает дни подряд, когда вы уложились в цель.", fontSize = 12.sp)

        Spacer(Modifier.height(28.dp))
        Text("Вечерний отчёт", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = on, onCheckedChange = {
                on = it
                Prefs.setReportOn(ctx, it)
                Reports.schedule(ctx)
                if (it && Build.VERSION.SDK_INT >= 33) {
                    notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            })
            Spacer(Modifier.width(12.dp))
            Text(if (on) "Включён" else "Выключен")
        }
        Spacer(Modifier.height(8.dp))
        Text("Время: ${String.format(Locale.US, "%02d:00", hour)}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                hour = (hour + 23) % 24
                Prefs.setReportHour(ctx, hour)
                Reports.schedule(ctx)
            }) { Text("−1 ч") }
            Button(onClick = {
                hour = (hour + 1) % 24
                Prefs.setReportHour(ctx, hour)
                Reports.schedule(ctx)
            }) { Text("+1 ч") }
            TextButton(onClick = {
                if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                Reports.sendTest(ctx)
            }) { Text("Пробный отчёт") }
        }

        Spacer(Modifier.height(28.dp))
        Text("Виджет", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Долгое нажатие на рабочем столе → Виджеты → Экранное время.")
    }
}
