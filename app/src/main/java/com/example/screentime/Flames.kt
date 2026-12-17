package com.example.screentime

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

// Цвета огоньков: экранное время, шаги, голодание, общий
val FlameScreenTop = Color(0xFF0A84FF)
val FlameScreenBottom = Color(0xFF5AC8FA)
val FlameStepsTop = Color(0xFFFF7A00)
val FlameStepsBottom = Color(0xFFFF3B30)
val FlameFastTop = Color(0xFFFF5E8E)
val FlameFastBottom = Color(0xFFFA114F)
val FlameAllTop = Color(0xFFFF6A00)
val FlameAllBottom = Color(0xFFF0397A)

private const val DAYS = 400

/** met[i] = цель выполнена i дней назад (0 = сегодня). */
class Flames(
    val screen: BooleanArray,
    val steps: BooleanArray,
    val fast: BooleanArray,
    val all: BooleanArray,
    val screenGoalMin: Int,
    val stepsGoal: Int,
    val stepsToday: Long,
    val fastGoal: Int
)

fun streakOf(met: BooleanArray): Int {
    var i = if (met[0]) 0 else 1
    var c = 0
    while (i < met.size && met[i]) {
        c++
        i++
    }
    return c
}

fun daysWord(n: Int): String {
    val a = n % 100
    val b = n % 10
    return when {
        a in 11..14 -> "дней"
        b == 1 -> "день"
        b in 2..4 -> "дня"
        else -> "дней"
    }
}

private var screenCacheAt = 0L
private var screenCacheVal = 0L

private fun todayScreen(ctx: Context): Long {
    val now = System.currentTimeMillis()
    if (now - screenCacheAt > 60_000L) {
        screenCacheVal = scan(ctx, dayStart(0), now).perApp.values.sum()
        screenCacheAt = now
    }
    return screenCacheVal
}

fun computeFlames(ctx: Context): Flames {
    // Экранное время: день засчитан, если не превышена дневная цель из «Настроек».
    val goalMin = Prefs.goal(ctx)
    val screen = BooleanArray(DAYS)
    if (goalMin > 0) {
        val lim = goalMin * 60_000L
        for (i in 1 until DAYS) {
            val t = Prefs.dayTotal(ctx, dayKey(i))
            screen[i] = t >= 0 && t <= lim
        }
        screen[0] = todayScreen(ctx) <= lim
    }

    // Шаги
    val stepsGoal = StepStore.goal(ctx)
    val daily = StepStore.load(ctx).daily
    val steps = BooleanArray(DAYS) { i -> (daily[dayKey(i)] ?: 0L) >= stepsGoal }
    val stepsToday = daily[dayKey(0)] ?: 0L

    // Голодание: в день завершено голодание не короче цели
    val hist = FastStore.history(ctx)
    val okDays = hist.filter { it.ok }.map { dayNum(it.end) }.toSet()
    val today = dayNum(System.currentTimeMillis())
    val fast = BooleanArray(DAYS) { i -> (today - i) in okDays }

    val all = BooleanArray(DAYS) { i -> goalMin > 0 && screen[i] && steps[i] && fast[i] }
    return Flames(screen, steps, fast, all, goalMin, stepsGoal, stepsToday, FastStore.goal(ctx))
}

@Composable
fun rememberFlames(trigger: Any): Flames? {
    val ctx = LocalContext.current
    var f by remember { mutableStateOf<Flames?>(null) }
    LaunchedEffect(trigger) {
        f = withContext(Dispatchers.IO) { computeFlames(ctx) }
    }
    return f
}

// ---------- Рисунок огонька ----------

private fun flamePath(ox: Float, oy: Float, w: Float, h: Float): Path {
    fun x(v: Float) = ox + v * w
    fun y(v: Float) = oy + v * h
    return Path().apply {
        moveTo(x(0.50f), y(1.00f))
        cubicTo(x(0.22f), y(1.00f), x(0.02f), y(0.84f), x(0.03f), y(0.60f))
        lineTo(x(0.09f), y(0.18f))
        lineTo(x(0.30f), y(0.30f))
        lineTo(x(0.54f), y(0.03f))
        quadraticBezierTo(x(0.60f), y(0.00f), x(0.66f), y(0.06f))
        cubicTo(x(0.88f), y(0.32f), x(0.98f), y(0.50f), x(0.97f), y(0.66f))
        cubicTo(x(0.95f), y(0.88f), x(0.76f), y(1.00f), x(0.50f), y(1.00f))
        close()
    }
}

@Composable
fun FlameIcon(lit: Boolean, top: Color, bottom: Color, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val outer = when {
            lit -> lerp(top, Color.White, 0.72f)
            dark -> Color(0xFF3A3A3C)
            else -> Color(0xFFD1D1D6)
        }
        drawPath(flamePath(0f, 0f, w, h), outer)

        val colors = if (lit) listOf(top, bottom) else listOf(Color(0xFF8E8E93), Color(0xFF636366))
        drawPath(
            flamePath(w * 0.13f, h * 0.26f, w * 0.74f, h * 0.68f),
            Brush.verticalGradient(colors, startY = h * 0.3f, endY = h * 0.95f)
        )

        val cx = w * 0.5f
        val cy = h * 0.70f
        val r = w * 0.14f
        val drop = Path().apply {
            moveTo(cx, h * 0.50f)
            cubicTo(cx + r * 0.5f, h * 0.58f, cx + r, cy - r * 0.4f, cx + r, cy)
            cubicTo(cx + r, cy + r * 0.8f, cx - r, cy + r * 0.8f, cx - r, cy)
            cubicTo(cx - r, cy - r * 0.4f, cx - r * 0.5f, h * 0.58f, cx, h * 0.50f)
            close()
        }
        drawPath(drop, if (lit) Color(0xFFFFF5F0) else Color(0xFFAEAEB2))
    }
}

// ---------- Карточка ----------

@Composable
fun WeekRow(met: BooleanArray, top: Color, bottom: Color) {
    val pos = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1 // Вс = 0
    val names = listOf("Вс", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (p in 0..6) {
            val ago = pos - p
            val done = ago >= 0 && met[ago]
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(names[p], fontSize = 12.sp, color = Muted, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                val base = Modifier.size(30.dp).clip(CircleShape)
                val mod = when {
                    done -> base.background(Brush.verticalGradient(listOf(top, bottom)))
                    ago == 0 -> base.border(2.dp, top, CircleShape)
                    else -> base.background(Color(0x22888888))
                }
                Box(mod, contentAlignment = Alignment.Center) {
                    if (done) Text("✓", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1C1C1E))
                }
            }
        }
    }
}

@Composable
fun FlameCard(
    title: String,
    streak: Int,
    lit: Boolean,
    top: Color,
    bottom: Color,
    sub: String,
    met: BooleanArray?,
    dots: List<Pair<Color, Boolean>> = emptyList()
) {
    var open by remember { mutableStateOf(false) }
    CardBox {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open },
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlameIcon(lit, top, bottom, Modifier.size(width = 44.dp, height = 52.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            "$streak", fontSize = 30.sp, fontWeight = FontWeight.Bold,
                            color = if (lit) top else Muted
                        )
                        Text(
                            " ${daysWord(streak)} подряд", fontSize = 14.sp, color = Muted,
                            modifier = Modifier.padding(bottom = 5.dp)
                        )
                    }
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(sub, fontSize = 12.sp, color = Muted)
                }
                dots.forEach { (c, on) ->
                    Box(
                        Modifier
                            .padding(start = 5.dp)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(if (on) c else Color(0x33888888))
                    )
                }
            }
            if (open && met != null) {
                Spacer(Modifier.height(14.dp))
                WeekRow(met, top, bottom)
            }
        }
    }
}

@Composable
fun ScreenFlameCard(f: Flames?) {
    if (f == null) return
    val on = f.screenGoalMin > 0
    FlameCard(
        title = "Экранное время",
        streak = streakOf(f.screen),
        lit = on && f.screen[0],
        top = FlameScreenTop, bottom = FlameScreenBottom,
        sub = if (!on) "Задайте цель в «Настройках»"
        else "Не больше ${fmt(f.screenGoalMin * 60_000L)} в день" +
            if (f.screen[0]) "" else " · сегодня превышено",
        met = if (on) f.screen else null
    )
}

@Composable
fun StepsFlameCard(f: Flames?) {
    if (f == null) return
    FlameCard(
        title = "Шаги",
        streak = streakOf(f.steps),
        lit = f.steps[0],
        top = FlameStepsTop, bottom = FlameStepsBottom,
        sub = "${nf(f.stepsToday)} из ${nf(f.stepsGoal.toLong())} сегодня",
        met = f.steps
    )
}

@Composable
fun FastFlameCard(f: Flames?) {
    if (f == null) return
    FlameCard(
        title = "Голодание",
        streak = streakOf(f.fast),
        lit = f.fast[0],
        top = FlameFastTop, bottom = FlameFastBottom,
        sub = "От ${f.fastGoal} ч · " + if (f.fast[0]) "сегодня выполнено" else "сегодня ещё нет",
        met = f.fast
    )
}

@Composable
fun AllFlameCard(f: Flames?) {
    if (f == null) return
    val closed = listOf(f.screenGoalMin > 0 && f.screen[0], f.steps[0], f.fast[0])
    FlameCard(
        title = "Общая серия",
        streak = streakOf(f.all),
        lit = f.all[0],
        top = FlameAllTop, bottom = FlameAllBottom,
        sub = "Сегодня закрыто ${closed.count { it }} из 3",
        met = f.all,
        dots = listOf(
            FlameScreenTop to closed[0],
            FlameStepsTop to closed[1],
            FlameFastBottom to closed[2]
        )
    )
}
