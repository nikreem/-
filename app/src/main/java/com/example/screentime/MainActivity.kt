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
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

val AccentBlue = Color(0xFF0A84FF)
val Muted = Color(0xFF8E8E93)

class Seg(val color: Color, val v: Long)

fun catColor(n: String): Color = when (n) {
    CAT_ENT -> Color(0xFF0A84FF)
    CAT_COM -> Color(0xFF00C7BE)
    CAT_CRE -> Color(0xFFFF9500)
    else -> Color(0xFFC7C7CC)
}

@Composable
fun cardBg(): Color = if (isSystemInDarkTheme()) Color(0xFF1C1C1E) else Color.White

@Composable
fun dividerColor(): Color = if (isSystemInDarkTheme()) Color(0xFF38383A) else Color(0xFFE5E5EA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Reports.schedule(this)
        if (StepSync.allowed(this)) StepsReceiver.schedule(this)
        setContent { AppTheme { App() } }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(primary = AccentBlue, background = Color.Black, surface = Color.Black)
    } else {
        lightColorScheme(
            primary = AccentBlue,
            background = Color(0xFFF2F2F7),
            surface = Color(0xFFF2F2F7)
        )
    }
    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            content()
        }
    }
}

// ---------- Общие элементы ----------

@Composable
fun CardBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(cardBg())
            .padding(16.dp)
    ) { content() }
}

@Composable
fun Cap(t: String) {
    Text(
        t,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = Muted,
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp)
    )
}

@Composable
fun Title(t: String) {
    Spacer(Modifier.height(16.dp))
    Text(t, fontSize = 34.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val dark = isSystemInDarkTheme()
    val track = if (dark) Color(0xFF1C1C1E) else Color(0xFFE3E3E8)
    val pill = if (dark) Color(0xFF636366) else Color.White
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(track)
            .padding(3.dp)
    ) {
        options.forEachIndexed { i, o ->
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (i == selected) pill else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    o,
                    fontSize = 15.sp,
                    fontWeight = if (i == selected) FontWeight.Medium else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
fun BottomBar(tab: Int, onTab: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(cardBg())
            .navigationBarsPadding()
            .padding(vertical = 6.dp)
    ) {
        listOf("Статистика", "Шаги", "Пост", "Детокс", "Настройки").forEachIndexed { i, n ->
            val on = i == tab
            Column(
                Modifier.weight(1f).clickable { onTab(i) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .size(width = 24.dp, height = 3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (on) AccentBlue else Color.Transparent)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    n,
                    fontSize = 12.sp,
                    color = if (on) AccentBlue else Muted,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
fun Loader() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

// ---------- Графики ----------

@Composable
fun StackChart(
    bars: List<List<Seg>>,
    maxMs: Float,
    vEvery: Int,
    avg: Long?,
    rightLabels: List<Pair<Float, String>>,
    bottomLabels: List<String?>,
    centered: Boolean
) {
    val chartH = 130.dp
    val grid = Color(0x33888888)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(chartH)) {
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                val w = size.width
                val h = size.height
                val n = bars.size
                val slot = w / n
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))

                for (i in 0..n step vEvery) {
                    val x = (i * slot).coerceAtMost(w - 1f)
                    drawLine(grid, Offset(x, 0f), Offset(x, h), strokeWidth = 2f, pathEffect = dash)
                }
                for (k in 0..2) {
                    val y = (h - 1f) * k / 2f
                    drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 2f)
                }

                val bw = slot * (if (n > 10) 0.7f else 0.5f)
                bars.forEachIndexed { i, segs ->
                    val total = segs.sumOf { it.v }
                    if (total > 0L) {
                        val x = i * slot + (slot - bw) / 2f
                        val barH = maxOf(4f, total.toFloat() / maxMs * h).coerceAtMost(h)
                        val clip = Path().apply {
                            addRoundRect(
                                RoundRect(Rect(x, h - barH, x + bw, h), CornerRadius(6f, 6f))
                            )
                        }
                        clipPath(clip) {
                            var y = h
                            for (s in segs) {
                                val sh = s.v.toFloat() / maxMs * h
                                drawRect(s.color, Offset(x, y - sh), Size(bw, sh))
                                y -= sh
                            }
                        }
                    }
                }

                if (avg != null && avg > 0L) {
                    val y = h - avg.toFloat() / maxMs * h
                    drawLine(Muted, Offset(0f, y), Offset(w, y), strokeWidth = 3f, pathEffect = dash)
                }
            }
            Box(Modifier.width(56.dp).fillMaxHeight()) {
                rightLabels.forEach { (frac, text) ->
                    Text(
                        text,
                        fontSize = 12.sp,
                        color = Muted,
                        modifier = Modifier.offset(x = 8.dp, y = chartH * (1f - frac) - 9.dp)
                    )
                }
                if (avg != null && avg > 0L) {
                    val frac = (avg.toFloat() / maxMs).coerceIn(0f, 1f)
                    Text(
                        "средн.",
                        fontSize = 12.sp,
                        color = Muted,
                        modifier = Modifier.offset(x = 8.dp, y = chartH * (1f - frac) - 9.dp)
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(end = 56.dp, top = 4.dp)) {
            bottomLabels.forEach { l ->
                Box(Modifier.weight(1f)) {
                    if (l != null) {
                        if (centered) {
                            Text(
                                l, fontSize = 12.sp, color = Muted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                l, fontSize = 12.sp, color = Muted, softWrap = false,
                                modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                            )
                        }
                    }
                }
            }
        }
    }
}

fun minTxt(ms: Float): String = "${(ms / 60_000f).toInt()} мин"

// ---------- Вход и корень ----------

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
        Modifier.fillMaxSize().statusBarsPadding().padding(24.dp),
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

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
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
                1 -> StepsScreen(refresh)
                2 -> FastingScreen()
                3 -> DetoxScreen(refresh)
                else -> SettingsScreen()
            }
        }
        BottomBar(tab) {
            tab = it
            selected = null
        }
    }
}

// ---------- Статистика ----------

@Composable
fun StatsScreen(d: Data, range: Int, onRange: (Int) -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val names = listOf("Сегодня", "Вчера", "7 дней")
    var showCats by remember { mutableStateOf(false) }
    val goal = Prefs.goal(ctx)
    val today = d.days.last().second
    val ru = Locale("ru")
    val dateText = when (range) {
        0 -> SimpleDateFormat("EEEE, d MMMM", ru).format(Date())
        1 -> SimpleDateFormat("EEEE, d MMMM", ru).format(Date(dayStart(1)))
        else -> "Последние 7 дней"
    }

    val weekMax = maxOf(d.days.maxOf { it.second }, d.weekAvg)
    val weekH = ceil(weekMax / 3_600_000f).toInt().coerceAtLeast(1)
    val weekBars = d.dayCats.map { m -> CAT_ORDER.map { Seg(catColor(it), m[it] ?: 0L) } }

    val hourBars = (0 until 24).map { h ->
        CAT_ORDER.map { c -> Seg(catColor(c), d.hourCats[c]?.get(h) ?: 0L) }
    }
    val hourMax = hourBars.maxOf { b -> b.sumOf { it.v } }
    val hm = maxOf(3_600_000f, ceil(hourMax / 1_800_000f) * 1_800_000f)
    val hourLabels = (0 until 24).map {
        when (it) {
            0 -> "00"
            6 -> "06"
            12 -> "12"
            18 -> "18"
            else -> null
        }
    }
    val top3 = d.categories.take(3)
    val topApps = d.apps.take(30)
    val topMs = (topApps.firstOrNull()?.millis ?: 1L).coerceAtLeast(1L)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        val flames = rememberFlames(d)
        AllFlameCard(flames)
        Spacer(Modifier.height(8.dp))
        ScreenFlameCard(flames)
        Spacer(Modifier.height(12.dp))
        Segmented(names, range, onRange)

        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, top = 22.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Экранное время", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Muted)
            Text(names[range], fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AccentBlue)
        }

        CardBox {
            Column {
                Text(dateText, fontSize = 15.sp, color = Muted)
                Text(fmt(d.total), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text("Разблокировок телефона: ${d.unlocks}", fontSize = 13.sp, color = Muted)
                Spacer(Modifier.height(14.dp))

                StackChart(
                    bars = weekBars,
                    maxMs = weekH * 3_600_000f,
                    vEvery = 1,
                    avg = d.weekAvg,
                    rightLabels = listOf(1f to "$weekH ч", 0f to "0"),
                    bottomLabels = d.days.map { it.first.take(1).uppercase() },
                    centered = true
                )

                Spacer(Modifier.height(20.dp))

                StackChart(
                    bars = hourBars,
                    maxMs = hm,
                    vEvery = 6,
                    avg = null,
                    rightLabels = listOf(1f to minTxt(hm), 0.5f to minTxt(hm / 2f), 0f to "0"),
                    bottomLabels = hourLabels,
                    centered = false
                )

                if (top3.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth()) {
                        top3.forEach { (name, ms) ->
                            Column(Modifier.weight(1f)) {
                                Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = catColor(name))
                                Text(fmt(ms), fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
        }

        val upd = SimpleDateFormat("HH:mm", ru).format(Date())
        Text(
            "Обновлено: сегодня, $upd",
            fontSize = 13.sp,
            color = Muted,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp)
        )

        if (goal > 0) {
            Cap("Цель")
            CardBox {
                Column {
                    val gm = goal * 60_000L
                    Text("Сегодня ${fmt(today)} из ${fmt(gm)}", fontSize = 16.sp)
                    Text("Серия: ${d.streak} дн.", fontSize = 14.sp, color = Muted)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (today.toFloat() / gm.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, top = 22.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                if (showCats) "Категории" else "Часто используемые",
                fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Muted
            )
            Text(
                if (showCats) "Приложения" else "Категории",
                fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AccentBlue,
                modifier = Modifier.clickable { showCats = !showCats }
            )
        }

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cardBg())
        ) {
            if (showCats) {
                val catMax = (d.categories.firstOrNull()?.second ?: 1L).coerceAtLeast(1L)
                d.categories.forEachIndexed { i, c ->
                    if (i > 0) RowDivider(16.dp)
                    CatRow(c.first, c.second, c.second.toFloat() / catMax)
                }
            } else {
                topApps.forEachIndexed { i, a ->
                    if (i > 0) RowDivider(72.dp)
                    AppRow(
                        a = a,
                        fraction = a.millis.toFloat() / topMs,
                        limit = Prefs.limit(ctx, a.pkg),
                        onClick = { onPick(a.pkg) }
                    )
                }
                if (topApps.isEmpty()) {
                    Text("Пока нет данных", color = Muted, modifier = Modifier.padding(16.dp))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun RowDivider(start: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = start)
            .height(0.5.dp)
            .background(dividerColor())
    )
}

@Composable
fun BarLine(fraction: Float, text: String, color: Color) {
    val f = fraction.coerceIn(0.03f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 14.sp, color = Muted)
        if (f < 0.999f) Spacer(Modifier.weight(1f - f))
    }
}

@Composable
fun AppRow(a: AppUsage, fraction: Float, limit: Int, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val icon = remember(a.pkg) {
        runCatching {
            ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Image(
                icon, contentDescription = null,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
            )
        } else {
            Spacer(Modifier.size(44.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(a.label, fontSize = 17.sp, maxLines = 1)
                if (limit > 0) {
                    Text("  · лимит ${fmt(limit * 60_000L)}", fontSize = 13.sp, color = Muted)
                }
            }
            Spacer(Modifier.height(4.dp))
            BarLine(fraction, fmt(a.millis), Color(0xFFC7C7CC))
        }
        Spacer(Modifier.width(8.dp))
        Text("›", fontSize = 26.sp, color = Muted)
    }
}

@Composable
fun CatRow(name: String, ms: Long, fraction: Float) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(catColor(name)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 17.sp)
            Spacer(Modifier.height(4.dp))
            BarLine(fraction, fmt(ms), catColor(name))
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
    val maxDay = maxOf(perDay.maxOf { it.second }, avg)
    val maxH = ceil(maxDay / 3_600_000f).toInt().coerceAtLeast(1)
    var limit by remember(pkg) { mutableStateOf(Prefs.limit(ctx, pkg)) }
    val icon = remember(pkg) {
        runCatching {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        TextButton(onClick = onBack) { Text("‹ Назад", color = AccentBlue, fontSize = 17.sp) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Image(
                    icon, contentDescription = null,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(13.dp))
                )
            }
            Spacer(Modifier.width(14.dp))
            Text(name, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))

        CardBox {
            Column {
                Text("В среднем в день", fontSize = 15.sp, color = Muted)
                Text(fmt(avg), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                StackChart(
                    bars = perDay.map { listOf(Seg(AccentBlue, it.second)) },
                    maxMs = maxH * 3_600_000f,
                    vEvery = 1,
                    avg = avg,
                    rightLabels = listOf(1f to "$maxH ч", 0f to "0"),
                    bottomLabels = perDay.map { it.first.take(1).uppercase() },
                    centered = true
                )
                Spacer(Modifier.height(10.dp))
                Text("Запусков за выбранный период: ${d.launches[pkg] ?: 0}", fontSize = 14.sp, color = Muted)
            }
        }

        Cap("Лимит в день")
        CardBox {
            Column {
                Text(if (limit == 0) "Нет лимита" else fmt(limit * 60_000L), fontSize = 22.sp)
                Spacer(Modifier.height(10.dp))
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
                    "Когда лимит выбран, приложение закрывается заставкой. Нужна включённая служба защиты (вкладка «Детокс»).",
                    fontSize = 12.sp, color = Muted
                )
            }
        }
        Spacer(Modifier.height(24.dp))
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

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Title("Детокс")

        if (active) {
            val remain = Prefs.detoxEnd(ctx) - System.currentTimeMillis()
            CardBox {
                Column {
                    Text("До конца", fontSize = 15.sp, color = Muted)
                    Text(fmt(remain), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("Срочных разблокировок: ${Prefs.unlocksLeft(ctx)} из ${Prefs.UNLOCKS}", fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Остальные приложения закрыты заставкой. Доступны звонки, настройки и это приложение.",
                        fontSize = 13.sp, color = Muted
                    )
                }
            }
            Cap("Выйти раньше")
            CardBox {
                Column {
                    OutlinedTextField(
                        value = phrase,
                        onValueChange = { phrase = it },
                        label = { Text("Напишите «сдаюсь»") },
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
                }
            }
        } else {
            CardBox {
                Text(
                    "Телефон закрывается заставкой на выбранное время. Открыты звонки, настройки и это приложение. " +
                        "На период даётся ${Prefs.UNLOCKS} срочные разблокировки по ${Prefs.PASS_MIN} минут.",
                    fontSize = 15.sp
                )
            }
            if (!on) {
                Cap("Служба защиты")
                CardBox {
                    Column {
                        Text("Она нужна для детокса и для лимитов приложений.", fontSize = 15.sp)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) { Text("Включить службу защиты") }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Найдите «Экранное время» в списке служб. Если переключатель серый: Настройки → Приложения → Экранное время → меню ⋮ → «Разрешить ограниченные настройки».",
                            fontSize = 12.sp, color = Muted
                        )
                    }
                }
            }
            Cap("Длительность")
            CardBox {
                Column {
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
            }
        }
        Text(
            "Завершённых детоксов: ${Prefs.detoxDone(ctx)}",
            fontSize = 14.sp, color = Muted,
            modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 24.dp)
        )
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

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Title("Настройки")

        Cap("Дневная цель")
        CardBox {
            Column {
                Text(if (goal == 0) "Не задана" else fmt(goal * 60_000L), fontSize = 22.sp)
                Spacer(Modifier.height(10.dp))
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
                Spacer(Modifier.height(6.dp))
                Text("Серия считает дни подряд, когда вы уложились в цель.", fontSize = 12.sp, color = Muted)
            }
        }

        Cap("Вечерний отчёт")
        CardBox {
            Column {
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
                    Text(if (on) "Включён" else "Выключен", fontSize = 16.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text("Время: ${String.format(Locale.US, "%02d:00", hour)}", fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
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
                        if (Build.VERSION.SDK_INT >= 33) {
                            notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        Reports.sendTest(ctx)
                    }) { Text("Пробный") }
                }
            }
        }

        Cap("Виджет")
        CardBox {
            Text("Долгое нажатие на рабочем столе → Виджеты → Экранное время.", fontSize = 15.sp)
        }
        Spacer(Modifier.height(24.dp))
    }
}
