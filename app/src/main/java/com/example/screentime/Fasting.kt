package com.example.screentime

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

private val RUF = Locale("ru")
private const val HOUR = 3_600_000L

val FastRed = Color(0xFFFA114F)
val FastGreen = Color(0xFFB6F500)
val FastCyan = Color(0xFF1EEAEF)
val FastDark = Color(0xFF1C1C1E)

// ---------- Хранилище ----------

class Fast(val start: Long, val end: Long, val goalH: Int) {
    val ms: Long get() = end - start
    val ok: Boolean get() = ms >= goalH * HOUR
}

object FastStore {
    private fun p(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("fasting_store", Context.MODE_PRIVATE)

    fun startTime(ctx: Context): Long = p(ctx).getLong("start", 0L)
    fun setStart(ctx: Context, t: Long) {
        p(ctx).edit().putLong("start", t).apply()
    }

    fun goal(ctx: Context): Int = p(ctx).getInt("goal", 16)
    fun setGoal(ctx: Context, h: Int) {
        p(ctx).edit().putInt("goal", h).apply()
    }

    fun weekGoal(ctx: Context): Int = p(ctx).getInt("weekGoal", 5)
    fun setWeekGoal(ctx: Context, d: Int) {
        p(ctx).edit().putInt("weekGoal", d).apply()
    }

    fun target(ctx: Context): Float = p(ctx).getFloat("target", 0f)
    fun setTarget(ctx: Context, kg: Float) {
        p(ctx).edit().putFloat("target", kg).apply()
    }

    fun history(ctx: Context): List<Fast> {
        val s = p(ctx).getString("history", null) ?: return emptyList()
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Fast(o.getLong("s"), o.getLong("e"), o.getInt("g"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun finish(ctx: Context, now: Long) {
        val st = startTime(ctx)
        if (st <= 0L) return
        val list = (history(ctx) + Fast(st, now, goal(ctx))).takeLast(1000)
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("s", it.start).put("e", it.end).put("g", it.goalH)) }
        p(ctx).edit().putString("history", a.toString()).putLong("start", 0L).apply()
    }

    fun cancel(ctx: Context) = setStart(ctx, 0L)

    /** Вес по дням: "yyyyMMdd" -> кг, по возрастанию даты. */
    fun weights(ctx: Context): Map<String, Float> {
        val s = p(ctx).getString("weights", null) ?: return emptyMap()
        return try {
            val o = JSONObject(s)
            val m = java.util.TreeMap<String, Float>()
            for (k in o.keys()) m[k] = o.getDouble(k).toFloat()
            m
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun setWeight(ctx: Context, key: String, kg: Float) {
        val m = java.util.TreeMap<String, Float>(weights(ctx))
        m[key] = kg
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v.toDouble())
        p(ctx).edit().putString("weights", o.toString()).apply()
    }
}

// ---------- Расчёты ----------

fun dayNum(ms: Long): Long = (ms + TimeZone.getDefault().getOffset(ms)) / 86_400_000L

/** (текущая серия, лучшая серия) в днях: день засчитан, если в него завершено голодание не короче цели. */
private fun streaks(h: List<Fast>, nowMs: Long): Pair<Int, Int> {
    val days = h.filter { it.ok }.map { dayNum(it.end) }.toSortedSet()
    if (days.isEmpty()) return 0 to 0
    var best = 0
    var run = 0
    var prev = Long.MIN_VALUE
    for (d in days) {
        run = if (d == prev + 1) run + 1 else 1
        best = maxOf(best, run)
        prev = d
    }
    var cur = 0
    var d = dayNum(nowMs)
    if (d !in days) d -= 1
    while (d in days) {
        cur++
        d--
    }
    return cur to best
}

private fun f1(x: Float): String = String.format(RUF, "%.1f", x)

private fun hms(ms: Long): String {
    val s = ms / 1000
    return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
}

private fun fdate(ms: Long, p: String): String = SimpleDateFormat(p, RUF).format(Date(ms))

private fun keyText(key: String): String {
    if (key == dayKey(0)) return "Сегодня"
    if (key == dayKey(1)) return "Вчера"
    return try {
        val d = SimpleDateFormat("yyyyMMdd", Locale.US).parse(key)
        if (d == null) key else fdate(d.time, "d MMM yyyy")
    } catch (e: Exception) {
        key
    }
}

private fun parseKg(s: String): Float? =
    s.trim().replace(',', '.').toFloatOrNull()?.takeIf { it in 20f..400f }

// ---------- Элементы ----------

@Composable
fun Rings(p1: Float, p2: Float, p3: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val d = size.minDimension
        val stroke = d * 0.12f
        val gap = d * 0.015f
        val c = Offset(size.width / 2f, size.height / 2f)

        fun ring(r: Float, color: Color, p: Float) {
            val tl = Offset(c.x - r, c.y - r)
            val sz = Size(2f * r, 2f * r)
            drawArc(
                color.copy(alpha = 0.25f), 0f, 360f, false,
                topLeft = tl, size = sz, style = Stroke(stroke)
            )
            val a = p.coerceAtLeast(0f)
            if (a > 0.001f) {
                drawArc(
                    color, -90f, minOf(a, 1f) * 360f, false,
                    topLeft = tl, size = sz, style = Stroke(stroke, cap = StrokeCap.Round)
                )
                if (a > 1f) {
                    drawArc(
                        lerp(color, Color.White, 0.3f), -90f, minOf(a - 1f, 1f) * 360f, false,
                        topLeft = tl, size = sz, style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
            }
        }

        val r1 = d / 2f - stroke / 2f
        val r2 = r1 - stroke - gap
        val r3 = r2 - stroke - gap
        ring(r1, FastRed, p1)
        ring(r2, FastGreen, p2)
        ring(r3, FastCyan, p3)
    }
}

@Composable
private fun StatLine(label: String, value: String, color: Color) {
    Text(label, fontSize = 15.sp, color = Color.White)
    Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
}

@Composable
private fun KV(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, fontSize = 15.sp, color = Muted)
        Text(v, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun WeightChart(values: List<Float>, target: Float) {
    val rawLo = minOf(values.minOrNull() ?: 0f, if (target > 0f) target else Float.MAX_VALUE)
    val rawHi = maxOf(values.maxOrNull() ?: 0f, if (target > 0f) target else 0f)
    val span = maxOf(rawHi - rawLo, 0.5f)
    val lo = rawLo - span * 0.15f
    val hi = rawLo + span * 1.15f
    val grid = Color(0x33888888)

    Row(Modifier.fillMaxWidth().height(110.dp)) {
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            val w = size.width
            val h = size.height
            fun y(v: Float) = h - (v - lo) / (hi - lo) * h
            fun x(i: Int) = if (values.size == 1) w / 2f else i * (w / (values.size - 1))

            drawLine(grid, Offset(0f, 1f), Offset(w, 1f), strokeWidth = 2f)
            drawLine(grid, Offset(0f, h - 1f), Offset(w, h - 1f), strokeWidth = 2f)

            if (target > 0f) {
                drawLine(
                    FastGreen, Offset(0f, y(target)), Offset(w, y(target)),
                    strokeWidth = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                )
            }
            val path = Path()
            values.forEachIndexed { i, v ->
                if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v))
            }
            drawPath(path, FastCyan, style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            values.forEachIndexed { i, v ->
                drawCircle(FastCyan, if (i == values.lastIndex) 9f else 5f, Offset(x(i), y(v)))
            }
        }
        Column(
            Modifier.width(52.dp).fillMaxHeight().padding(start = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(f1(hi), fontSize = 12.sp, color = Muted)
            Text(f1(lo), fontSize = 12.sp, color = Muted)
        }
    }
}

// ---------- Экран ----------

@Composable
fun FastingScreen() {
    val ctx = LocalContext.current
    var ver by remember { mutableStateOf(0) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }

    val start = remember(ver) { FastStore.startTime(ctx) }
    val goal = remember(ver) { FastStore.goal(ctx) }
    val weekGoal = remember(ver) { FastStore.weekGoal(ctx) }
    val history = remember(ver) { FastStore.history(ctx) }
    val weights = remember(ver) { FastStore.weights(ctx) }
    val target = remember(ver) { FastStore.target(ctx) }

    val fasting = start > 0L
    val elapsed = if (fasting) (now - start).coerceAtLeast(0L) else 0L
    val goalMs = goal * HOUR
    val p24 = elapsed / (24f * HOUR)
    val pGoal = elapsed / goalMs.toFloat()
    val today = dayNum(now)
    val weekDays = history.filter { it.ok && dayNum(it.end) >= today - 6 }.map { dayNum(it.end) }.toSet().size
    val pWeek = if (weekGoal > 0) weekDays / weekGoal.toFloat() else 0f
    val (curStreak, bestStreak) = remember(history, today) { streaks(history, now) }
    val longest = history.maxByOrNull { it.ms }
    val hrs = String.format(RUF, "%.1f", elapsed / HOUR.toFloat())

    var wText by remember(ver) {
        mutableStateOf(
            (weights[dayKey(0)] ?: weights.values.lastOrNull())?.let { String.format(Locale.US, "%.1f", it) } ?: ""
        )
    }
    var tText by remember(ver) {
        mutableStateOf(if (target > 0f) String.format(Locale.US, "%.1f", target) else "")
    }
    var err by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Title("Голодание")
        FastFlameCard(rememberFlames(ver))
        Spacer(Modifier.height(12.dp))

        // Кольца в стиле «Активность»
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(FastDark).padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    StatLine("Круг 24 ч", "$hrs/24 ч", FastRed)
                    Spacer(Modifier.height(10.dp))
                    StatLine("Цель", "$hrs/$goal ч", FastGreen)
                    Spacer(Modifier.height(10.dp))
                    StatLine("Неделя", "$weekDays/$weekGoal дн", FastCyan)
                }
                Rings(p24, pGoal, pWeek, Modifier.size(140.dp))
            }
        }

        Spacer(Modifier.height(12.dp))

        // Таймер
        CardBox {
            Column {
                if (fasting) {
                    Text("Вы голодаете", fontSize = 15.sp, color = Muted)
                    Text(hms(elapsed), fontSize = 44.sp, fontWeight = FontWeight.Bold)
                    Text("Начало: ${fdate(start, "d MMM, HH:mm")}", fontSize = 14.sp, color = Muted)
                    Spacer(Modifier.height(4.dp))
                    if (elapsed < goalMs) {
                        Text("До цели: ${fmt(goalMs - elapsed)}", fontSize = 16.sp)
                    } else {
                        Text(
                            "Цель достигнута, сверху ${fmt(elapsed - goalMs)}",
                            fontSize = 16.sp, color = Color(0xFF34C759), fontWeight = FontWeight.Medium
                        )
                    }
                    if (longest != null && elapsed > longest.ms) {
                        Text("🏆 Новый рекорд по длине голодания", fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {
                            FastStore.finish(ctx, System.currentTimeMillis())
                            ver++
                        }) { Text("Завершить") }
                        TextButton(onClick = {
                            FastStore.cancel(ctx)
                            ver++
                        }) { Text("Отменить") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Сдвинуть начало", fontSize = 12.sp, color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { FastStore.setStart(ctx, start - HOUR); ver++ }) { Text("−1 ч") }
                        TextButton(onClick = { FastStore.setStart(ctx, start - HOUR / 2); ver++ }) { Text("−30 мин") }
                        TextButton(onClick = {
                            FastStore.setStart(ctx, minOf(start + HOUR / 2, System.currentTimeMillis()))
                            ver++
                        }) { Text("+30 мин") }
                    }
                } else {
                    Text("Готовы начать?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    val last = history.lastOrNull()
                    Text(
                        if (last != null) "Последнее голодание: ${fmt(last.ms)}" else "Пока нет завершённых голоданий.",
                        fontSize = 14.sp, color = Muted
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        FastStore.setStart(ctx, System.currentTimeMillis())
                        ver++
                    }) { Text("Начать голодание") }
                    Text(
                        "Если забыли нажать вовремя, после старта можно сдвинуть начало назад.",
                        fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }

        // Цели
        Cap("Цель голодания")
        CardBox {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(12, 14, 16, 18, 20, 24).forEach { h ->
                        FilterChip(
                            selected = goal == h,
                            onClick = { FastStore.setGoal(ctx, h); ver++ },
                            label = { Text("$h ч") }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Дней в неделю с выполненной целью", fontSize = 14.sp, color = Muted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3, 4, 5, 6, 7).forEach { d ->
                        FilterChip(
                            selected = weekGoal == d,
                            onClick = { FastStore.setWeekGoal(ctx, d); ver++ },
                            label = { Text("$d") }
                        )
                    }
                }
            }
        }

        // Вес
        Cap("Вес")
        CardBox {
            Column {
                val lastEntry = weights.entries.lastOrNull()
                val prevEntry = weights.entries.toList().let { if (it.size >= 2) it[it.size - 2] else null }
                Text(
                    if (lastEntry != null) "${f1(lastEntry.value)} кг" else "Нет записей",
                    fontSize = 34.sp, fontWeight = FontWeight.Bold
                )
                if (lastEntry != null) {
                    val delta = if (prevEntry != null) lastEntry.value - prevEntry.value else null
                    val dText = when {
                        delta == null -> ""
                        abs(delta) < 0.05f -> " · без изменений"
                        delta > 0 -> " · +${f1(delta)} кг"
                        else -> " · −${f1(abs(delta))} кг"
                    }
                    Text(keyText(lastEntry.key) + dText, fontSize = 14.sp, color = Muted)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = wText,
                        onValueChange = { wText = it; err = null },
                        label = { Text("Вес сегодня, кг") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val kg = parseKg(wText)
                        if (kg == null) {
                            err = "Введите вес от 20 до 400 кг"
                        } else {
                            FastStore.setWeight(ctx, dayKey(0), kg)
                            err = null
                            ver++
                        }
                    }) { Text("Сохранить") }
                }
                err?.let { Text(it, fontSize = 13.sp, color = FastRed, modifier = Modifier.padding(top = 4.dp)) }

                Spacer(Modifier.height(14.dp))
                if (weights.size >= 2) {
                    WeightChart(weights.values.toList().takeLast(30), target)
                } else {
                    Text("График появится, когда будет хотя бы две записи за разные дни.", fontSize = 13.sp, color = Muted)
                }

                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = tText,
                        onValueChange = { tText = it },
                        label = { Text("Цель по весу, кг") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = {
                        val t = parseKg(tText)
                        if (tText.isBlank()) {
                            FastStore.setTarget(ctx, 0f)
                            ver++
                        } else if (t != null) {
                            FastStore.setTarget(ctx, t)
                            ver++
                        } else {
                            err = "Цель: вес от 20 до 400 кг"
                        }
                    }) { Text("Задать") }
                }

                if (target > 0f && weights.isNotEmpty()) {
                    val first = weights.values.first()
                    val last = weights.values.last()
                    val tot = target - first
                    val raw = if (abs(tot) < 0.05f) 1f else (last - first) / tot
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (raw >= 1f) "Цель по весу достигнута 🎉"
                        else "До цели ${f1(abs(target - last))} кг (цель ${f1(target)} кг)",
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { raw.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (weights.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    val list = weights.entries.toList().takeLast(6).reversed()
                    list.forEachIndexed { i, e ->
                        if (i > 0) RowDivider(0.dp)
                        val all = weights.entries.toList()
                        val idx = all.indexOfFirst { it.key == e.key }
                        val d = if (idx > 0) e.value - all[idx - 1].value else null
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(keyText(e.key), fontSize = 15.sp, color = Muted)
                            Text(
                                f1(e.value) + " кг" + when {
                                    d == null || abs(d) < 0.05f -> ""
                                    d > 0 -> "  +${f1(d)}"
                                    else -> "  −${f1(abs(d))}"
                                },
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }
        }

        // Рекорды
        Cap("Рекорды")
        CardBox {
            Column {
                KV(
                    "Самое долгое голодание",
                    if (longest != null) "${fmt(longest.ms)} · ${fdate(longest.start, "d MMM")}" else "—"
                )
                RowDivider(0.dp)
                KeyValueStreak("Текущая серия", curStreak)
                RowDivider(0.dp)
                KeyValueStreak("Лучшая серия", bestStreak)
                RowDivider(0.dp)
                KV("Всего голоданий", "${history.size}")
                RowDivider(0.dp)
                val minW = weights.entries.minByOrNull { it.value }
                KV("Минимальный вес", if (minW != null) "${f1(minW.value)} кг · ${keyText(minW.key)}" else "—")
            }
        }

        // История
        Cap("История")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cardBg())) {
            val recent = history.takeLast(10).reversed()
            if (recent.isEmpty()) {
                Text("Пока пусто", color = Muted, modifier = Modifier.padding(16.dp))
            }
            recent.forEachIndexed { i, f ->
                if (i > 0) RowDivider(16.dp)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(fmt(f.ms), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Text(
                            fdate(f.start, "d MMM, HH:mm") + " — " + fdate(f.end, "HH:mm"),
                            fontSize = 13.sp, color = Muted
                        )
                    }
                    Text(
                        if (f.ok) "✓ ${f.goalH} ч" else "цель ${f.goalH} ч",
                        fontSize = 14.sp,
                        color = if (f.ok) Color(0xFF34C759) else Muted
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun KeyValueStreak(k: String, days: Int) = KV(k, "$days дн.")
