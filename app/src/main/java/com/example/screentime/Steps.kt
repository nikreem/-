package com.example.screentime

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

val StepColor = Color(0xFFFF4E1B)

private val RU = Locale("ru")

// ---------- Хранилище ----------

/** Шаги по часам: ключ "yyyyMMddHH" -> количество. */
class StepData(val hourly: Map<String, Long>) {
    val daily: Map<String, Long>
    val monthly: Map<String, Long>

    init {
        val d = HashMap<String, Long>()
        val m = HashMap<String, Long>()
        for ((k, v) in hourly) {
            if (k.length < 10) continue
            val dk = k.substring(0, 8)
            val mk = k.substring(0, 6)
            d[dk] = (d[dk] ?: 0L) + v
            m[mk] = (m[mk] ?: 0L) + v
        }
        daily = d
        monthly = m
    }
}

object StepStore {
    private const val FILE = "steps_store"
    private const val LAST = "last_counter"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun goal(ctx: Context): Int = prefs(ctx).getInt("goal", 8000)

    fun setGoal(ctx: Context, g: Int) {
        prefs(ctx).edit().putInt("goal", g).apply()
    }

    private fun hourKey(): String =
        SimpleDateFormat("yyyyMMddHH", Locale.US).format(Date())

    /**
     * Датчик TYPE_STEP_COUNTER отдаёт сумму шагов с момента перезагрузки телефона.
     * Мы считаем разницу с прошлым показанием и добавляем её в текущий час.
     */
    @Synchronized
    fun record(ctx: Context, counter: Float) {
        val p = prefs(ctx)
        val last = p.getFloat(LAST, -1f)
        val delta = when {
            last < 0f -> 0L                                  // первое чтение: только запоминаем
            counter >= last -> (counter - last).toLong()
            else -> counter.toLong()                         // телефон перезагружался
        }
        val ed = p.edit().putFloat(LAST, counter)
        if (delta > 0L) {
            val k = "h" + hourKey()
            ed.putLong(k, p.getLong(k, 0L) + delta)
        }
        ed.apply()
    }

    fun load(ctx: Context): StepData {
        val m = HashMap<String, Long>()
        for ((k, v) in prefs(ctx).all) {
            if (k.startsWith("h") && v is Long) m[k.substring(1)] = v
        }
        return StepData(m)
    }
}

object StepSync {
    fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED

    fun hasSensor(ctx: Context): Boolean {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        return sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null
    }

    /** Один раз читает датчик (из фона), записывает дельту и вызывает done. */
    fun readOnce(ctx: Context, done: () -> Unit) {
        val app = ctx.applicationContext
        val sm = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (sensor == null) {
            done()
            return
        }
        var finished = false
        val holder = arrayOfNulls<SensorEventListener>(1)
        fun finish() {
            if (finished) return
            finished = true
            holder[0]?.let { sm.unregisterListener(it) }
            done()
        }
        holder[0] = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                StepStore.record(app, e.values[0])
                finish()
            }

            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(holder[0], sensor, SensorManager.SENSOR_DELAY_NORMAL)
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 5000)
    }
}

/** Раз в час снимает показание датчика, чтобы шаги копились и при закрытом приложении. */
class StepsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) schedule(ctx)
        if (!StepSync.allowed(ctx)) return
        val res = goAsync()
        StepSync.readOnce(ctx) {
            Thread {
                runCatching { StatsWidget.refreshAll(ctx) }
                res.finish()
            }.start()
        }
    }

    companion object {
        private const val CODE = 7731

        fun schedule(ctx: Context) {
            val app = ctx.applicationContext
            val flags = PendingIntent.FLAG_IMMUTABLE
            val intent = Intent(app, StepsReceiver::class.java)
            if (PendingIntent.getBroadcast(app, CODE, intent, flags or PendingIntent.FLAG_NO_CREATE) != null) return
            val pi = PendingIntent.getBroadcast(app, CODE, intent, flags or PendingIntent.FLAG_UPDATE_CURRENT)
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + AlarmManager.INTERVAL_HOUR,
                AlarmManager.INTERVAL_HOUR,
                pi
            )
        }
    }
}

// ---------- Периоды ----------

class Period(
    val bars: List<Long>,
    val labels: List<String?>,
    val titles: List<String>,
    val centered: Boolean,
    val isTotal: Boolean,
    val value: Long,
    val dateText: String,
    val minAxis: Long
)

private fun cal(daysFromToday: Int): Calendar = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    add(Calendar.DAY_OF_YEAR, daysFromToday)
}

private fun plusDays(c: Calendar, n: Int): Calendar =
    (c.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, n) }

private fun dkey(c: Calendar): String =
    String.format(Locale.US, "%04d%02d%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))

private fun fd(c: Calendar, p: String): String = SimpleDateFormat(p, RU).format(c.time)

private fun cap(s: String): String = s.replaceFirstChar { it.uppercase() }

private fun avgActive(values: Collection<Long>): Long {
    val act = values.filter { it > 0L }
    return if (act.isEmpty()) 0L else act.sum() / act.size
}

fun nf(n: Long): String = String.format(RU, "%,d", n)

fun stepsWord(n: Long): String {
    val a = n % 100
    val b = n % 10
    return when {
        a in 11..14 -> "шагов"
        b == 1L -> "шаг"
        b in 2..4 -> "шага"
        else -> "шагов"
    }
}

private fun sundayOf(c: Calendar): Calendar =
    plusDays(c, -(c.get(Calendar.DAY_OF_WEEK) - 1))

fun buildPeriod(d: StepData, range: Int, offset: Int): Period {
    val today = cal(0)
    when (range) {
        0 -> {
            val day = cal(offset)
            val k = dkey(day)
            val bars = (0 until 24).map { h -> d.hourly[k + String.format(Locale.US, "%02d", h)] ?: 0L }
            return Period(
                bars = bars,
                labels = (0 until 24).map { if (it % 6 == 0) String.format(Locale.US, "%02d", it) else null },
                titles = (0 until 24).map { fd(day, "d MMM") + ", " + String.format(Locale.US, "%02d:00", it) },
                centered = false,
                isTotal = true,
                value = bars.sum(),
                dateText = fd(day, "d MMM yyyy 'г.'"),
                minAxis = 300L
            )
        }
        1 -> {
            val start = sundayOf(plusDays(today, offset * 7))
            val days = (0..6).map { plusDays(start, it) }
            val bars = days.map { d.daily[dkey(it)] ?: 0L }
            return Period(
                bars = bars,
                labels = listOf("Вс", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб"),
                titles = days.map { fd(it, "d MMM yyyy 'г.'") },
                centered = true,
                isTotal = false,
                value = avgActive(bars),
                dateText = fd(days[0], "d MMM") + "—" + fd(days[6], "d MMM yyyy 'г.'"),
                minAxis = 3000L
            )
        }
        2 -> {
            val first = cal(0).apply {
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, offset)
            }
            val n = first.getActualMaximum(Calendar.DAY_OF_MONTH)
            val days = (0 until n).map { plusDays(first, it) }
            val bars = days.map { d.daily[dkey(it)] ?: 0L }
            return Period(
                bars = bars,
                labels = (1..n).map { if (it == 1 || it == 8 || it == 15 || it == 22 || it == 29) "$it" else null },
                titles = days.map { fd(it, "d MMM yyyy 'г.'") },
                centered = false,
                isTotal = false,
                value = avgActive(bars),
                dateText = cap(fd(first, "LLLL yyyy 'г.'")),
                minAxis = 3000L
            )
        }
        3 -> {
            val lastWeek = sundayOf(plusDays(today, offset * 26 * 7))
            val weeks = (0 until 26).map { plusDays(lastWeek, -(25 - it) * 7) }
            val all = ArrayList<Long>()
            val bars = weeks.map { ws ->
                var s = 0L
                for (i in 0..6) {
                    val v = d.daily[dkey(plusDays(ws, i))] ?: 0L
                    all.add(v)
                    s += v
                }
                s
            }
            val labels = weeks.mapIndexed { i, ws ->
                if (i == 0 || ws.get(Calendar.MONTH) != weeks[i - 1].get(Calendar.MONTH)) fd(ws, "LLL") else null
            }
            val end = plusDays(weeks.last(), 6)
            return Period(
                bars = bars,
                labels = labels,
                titles = weeks.map { fd(it, "d MMM") + "—" + fd(plusDays(it, 6), "d MMM") },
                centered = false,
                isTotal = false,
                value = avgActive(all),
                dateText = fd(weeks.first(), "d MMM") + "—" + fd(end, "d MMM yyyy 'г.'"),
                minAxis = 21000L
            )
        }
        else -> {
            val year = today.get(Calendar.YEAR) + offset
            val months = (0 until 12).map { m ->
                cal(0).apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.MONTH, m)
                }
            }
            val bars = months.map { d.monthly[dkey(it).substring(0, 6)] ?: 0L }
            val prefix = year.toString()
            val dayVals = d.daily.filterKeys { it.startsWith(prefix) }.values
            return Period(
                bars = bars,
                labels = listOf("Я", "Ф", "М", "А", "М", "И", "И", "А", "С", "О", "Н", "Д"),
                titles = months.map { cap(fd(it, "LLLL yyyy 'г.'")) },
                centered = true,
                isTotal = false,
                value = avgActive(dayVals),
                dateText = "$year г.",
                minAxis = 90000L
            )
        }
    }
}

/** Шаг горизонтальной сетки так, чтобы 3 шага покрывали максимум: 5 000 / 10 000 / 15 000 и т.п. */
private fun niceStep(maxV: Long, minMax: Long): Long {
    val raw = maxOf(maxV, minMax).toDouble() / 3.0
    val mag = 10.0.pow(floor(log10(raw)))
    val f = raw / mag
    val nice = when {
        f <= 1.0 -> 1.0
        f <= 2.0 -> 2.0
        f <= 5.0 -> 5.0
        else -> 10.0
    }
    return maxOf(1L, (nice * mag).roundToLong())
}

// ---------- График ----------

@Composable
fun StepsChart(
    bars: List<Long>,
    step: Long,
    labels: List<String?>,
    centered: Boolean,
    selected: Int?,
    onSelect: (Int?) -> Unit
) {
    val chartH = 190.dp
    val grid = Color(0x33888888)
    val axisMax = (step * 3).toFloat()
    val n = bars.size
    val selNow by rememberUpdatedState(selected)
    val cb by rememberUpdatedState(onSelect)

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(chartH)) {
            Canvas(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(n) {
                        detectTapGestures { off ->
                            val i = (off.x / (size.width.toFloat() / n)).toInt().coerceIn(0, n - 1)
                            cb(if (selNow == i) null else i)
                        }
                    }
                    .pointerInput(n) {
                        detectHorizontalDragGestures(
                            onDragStart = { off ->
                                cb((off.x / (size.width.toFloat() / n)).toInt().coerceIn(0, n - 1))
                            },
                            onHorizontalDrag = { change, _ ->
                                cb((change.position.x / (size.width.toFloat() / n)).toInt().coerceIn(0, n - 1))
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height
                val slot = w / n

                for (j in 0..3) {
                    val y = (h - 1f) * j / 3f
                    drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 2f)
                }

                val s = selected
                if (s != null && s in 0 until n) {
                    val cx = s * slot + slot / 2f
                    drawLine(
                        Muted.copy(alpha = 0.7f), Offset(cx, 0f), Offset(cx, h),
                        strokeWidth = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                    )
                }

                val bw = slot * 0.62f
                val r = CornerRadius(minOf(8f, bw / 2f), minOf(8f, bw / 2f))
                bars.forEachIndexed { i, v ->
                    if (v > 0L) {
                        val x = i * slot + (slot - bw) / 2f
                        val bh = maxOf(4f, v.toFloat() / axisMax * h).coerceAtMost(h)
                        val p = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    rect = Rect(x, h - bh, x + bw, h),
                                    topLeft = r,
                                    topRight = r,
                                    bottomRight = CornerRadius.Zero,
                                    bottomLeft = CornerRadius.Zero
                                )
                            )
                        }
                        drawPath(p, StepColor)
                    }
                }
            }
            Box(Modifier.width(56.dp).fillMaxHeight()) {
                for (j in 0..3) {
                    Text(
                        nf(step * j),
                        fontSize = 12.sp,
                        color = Muted,
                        modifier = Modifier.offset(x = 8.dp, y = chartH * (1f - j / 3f) - 9.dp)
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(end = 56.dp, top = 4.dp)) {
            labels.forEach { l ->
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

@Composable
fun MiniWeek(values: List<Long>, avg: Long) {
    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
        val w = size.width
        val h = size.height
        val n = values.size
        val slot = w / n
        val mx = maxOf(values.maxOrNull() ?: 1L, avg, 1L).toFloat()
        values.forEachIndexed { i, v ->
            if (v > 0L) {
                val bw = slot * 0.5f
                val x = i * slot + (slot - bw) / 2f
                val bh = maxOf(3f, v / mx * h)
                drawRect(
                    Color(0xFFC7C7CC), Offset(x, h - bh),
                    androidx.compose.ui.geometry.Size(bw, bh)
                )
            }
        }
        if (avg > 0L) {
            val y = h - avg / mx * h
            drawLine(
                Color(0xFFFF3B30), Offset(0f, y), Offset(w, y),
                strokeWidth = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            )
        }
    }
}

// ---------- Экран ----------

@Composable
fun StepsScreen(refresh: Int) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(StepSync.allowed(ctx)) }
    val hasSensor = remember { StepSync.hasSensor(ctx) }
    var range by remember { mutableStateOf(1) }
    var offset by remember { mutableStateOf(0) }
    var sel by remember { mutableStateOf<Int?>(null) }
    var tick by remember { mutableStateOf(0) }
    var goal by remember { mutableStateOf(StepStore.goal(ctx)) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) StepsReceiver.schedule(ctx)
    }

    // Пока экран открыт, слушаем датчик напрямую.
    DisposableEffect(granted, hasSensor) {
        if (!granted || !hasSensor) return@DisposableEffect onDispose { }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        var lastUi = 0L
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                StepStore.record(ctx, e.values[0])
                val now = System.currentTimeMillis()
                if (now - lastUi > 1500L) {
                    lastUi = now
                    tick++
                }
            }

            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }

    val data = remember(tick, refresh) { StepStore.load(ctx) }
    val p = remember(data, range, offset) { buildPeriod(data, range, offset) }
    val prev = remember(data, range, offset) {
        if (range == 0) null else buildPeriod(data, range, offset - 1)
    }
    val week = remember(data) {
        (6 downTo 0).map { data.daily[dkey(cal(-it))] ?: 0L }
    }
    val weekAvg = avgActive(week)
    val todaySteps = data.daily[dayKey(0)] ?: 0L
    val flames = rememberFlames(Triple(todaySteps >= goal, goal, refresh))

    val s = sel?.takeIf { it in p.bars.indices }
    val shownValue = if (s != null) p.bars[s] else p.value
    val caps = if (s != null || p.isTotal) "ВСЕГО" else "В СРЕДНЕМ"
    val sub = if (s != null) p.titles[s] else p.dateText
    val step = niceStep(p.bars.maxOrNull() ?: 0L, p.minAxis)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Title("Шаги")
        StepsFlameCard(flames)
        Spacer(Modifier.height(12.dp))
        Segmented(listOf("Д", "Н", "М", "6М", "Г"), range) {
            range = it
            offset = 0
            sel = null
        }
        Spacer(Modifier.height(16.dp))

        if (!hasSensor) {
            CardBox { Text("На этом телефоне нет датчика шагов.", fontSize = 15.sp) }
            Spacer(Modifier.height(12.dp))
        } else if (!granted) {
            CardBox {
                Column {
                    Text(
                        "Чтобы считать шаги, нужно разрешение «Физическая активность».",
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= 29) {
                            launcher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                        }
                    }) { Text("Разрешить") }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        CardBox {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(caps, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Muted)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(nf(shownValue), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                            Text(
                                " " + stepsWord(shownValue),
                                fontSize = 17.sp, color = Muted,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }
                        Text(sub, fontSize = 14.sp, color = Muted)
                    }
                    Row {
                        Text(
                            "‹", fontSize = 30.sp, color = AccentBlue,
                            modifier = Modifier
                                .clickable { offset--; sel = null }
                                .padding(horizontal = 10.dp)
                        )
                        Text(
                            "›", fontSize = 30.sp,
                            color = if (offset < 0) AccentBlue else Muted.copy(alpha = 0.4f),
                            modifier = Modifier
                                .clickable(enabled = offset < 0) { offset++; sel = null }
                                .padding(horizontal = 10.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                StepsChart(
                    bars = p.bars,
                    step = step,
                    labels = p.labels,
                    centered = p.centered,
                    selected = s,
                    onSelect = { sel = it }
                )
            }
        }

        if (data.hourly.isEmpty() && granted && hasSensor) {
            Text(
                "Подсчёт только начался: история копируется с этого момента.",
                fontSize = 13.sp, color = Muted,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp)
            )
        }

        // Тренд
        Spacer(Modifier.height(12.dp))
        val trend: String = run {
            val pv = prev
            if (pv == null || pv.value <= 0L || p.value <= 0L) {
                "Недоступно"
            } else {
                val pct = ((p.value - pv.value) * 100.0 / pv.value).roundToLong()
                (if (pct > 0) "+" else if (pct < 0) "−" else "") + abs(pct) + " %"
            }
        }
        CardBox {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Тренд", fontSize = 16.sp, color = Muted)
                Text(trend, fontSize = 16.sp, color = Muted, fontWeight = FontWeight.Medium)
            }
        }

        // Цель на день
        Cap("Цель на день")
        CardBox {
            Column {
                Text("Сегодня ${nf(todaySteps)} из ${nf(goal.toLong())}", fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (todaySteps.toFloat() / goal.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(5000, 8000, 10000, 12000, 15000).forEach { g ->
                        FilterChip(
                            selected = goal == g,
                            onClick = {
                                goal = g
                                StepStore.setGoal(ctx, g)
                            },
                            label = { Text(nf(g.toLong())) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Цель выполнена: огонёк горит, серия растёт.", fontSize = 12.sp, color = Muted)
            }
        }

        // Подборки
        Cap("Подборки")
        CardBox {
            Column {
                Text("🔥 Шаги", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = StepColor)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (weekAvg > 0L) {
                        "Ваш средний показатель в течение последних 7 дней составил ${nf(weekAvg)} ${stepsWord(weekAvg)}."
                    } else {
                        "Пока нет данных за последние 7 дней."
                    },
                    fontSize = 17.sp, fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(14.dp))
                Text("Среднее кол-во шагов", fontSize = 12.sp, color = Muted)
                Spacer(Modifier.height(6.dp))
                MiniWeek(week, weekAvg)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
