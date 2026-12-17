package com.example.screentime

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import java.util.Locale

// ---------- Оформление приложения ----------

object Look {
    var theme by mutableStateOf(0)   // 0 система, 1 светлая, 2 тёмная, 3 AMOLED
    var accent by mutableStateOf(0)
    var radius by mutableStateOf(1)  // 0 меньше, 1 средне, 2 больше
    var icon by mutableStateOf(0)
    var startTab = 0

    val accents = listOf(
        0xFF0A84FF, 0xFF30D158, 0xFFFF9F0A, 0xFFFF375F, 0xFFBF5AF2, 0xFF64D2FF, 0xFFFF453A
    )
    val accentColor: Color get() = Color(accents[accent.coerceIn(0, accents.lastIndex)])
    val cardRadius: Dp get() = when (radius) {
        0 -> 16.dp
        2 -> 32.dp
        else -> 24.dp
    }

    private fun p(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("look", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val s = p(ctx)
        theme = s.getInt("theme", 0)
        accent = s.getInt("accent", 0)
        radius = s.getInt("radius", 1)
        icon = s.getInt("icon", 0)
        startTab = s.getInt("startTab", 0)
    }

    fun setTheme(ctx: Context, v: Int) {
        theme = v
        p(ctx).edit().putInt("theme", v).apply()
    }

    fun setAccent(ctx: Context, v: Int) {
        accent = v
        p(ctx).edit().putInt("accent", v).apply()
    }

    fun setRadius(ctx: Context, v: Int) {
        radius = v
        p(ctx).edit().putInt("radius", v).apply()
    }

    fun setIcon(ctx: Context, v: Int) {
        icon = v
        p(ctx).edit().putInt("icon", v).apply()
    }

    fun setStartTab(ctx: Context, v: Int) {
        startTab = v
        p(ctx).edit().putInt("startTab", v).apply()
    }

    /** Общая длительность текущего детокса, нужна для кольца прогресса. */
    fun noteDetox(ctx: Context, totalMs: Long) {
        p(ctx).edit().putLong("detoxTotal", totalMs).apply()
    }

    fun detoxTotal(ctx: Context): Long = p(ctx).getLong("detoxTotal", 0L)
}

@Composable
fun appDark(): Boolean = when (Look.theme) {
    1 -> false
    2, 3 -> true
    else -> isSystemInDarkTheme()
}

private val ICON_ALIASES = listOf("IconDefault", "IconFlame", "IconRings", "IconClock")

fun setAppIcon(ctx: Context, idx: Int) {
    val pm = ctx.packageManager
    ICON_ALIASES.forEachIndexed { i, n ->
        pm.setComponentEnabledSetting(
            ComponentName(ctx, "com.example.screentime.$n"),
            if (i == idx) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }
}

private fun iconRes(i: Int): Int = when (i) {
    1 -> R.mipmap.ic_alt_flame
    2 -> R.mipmap.ic_alt_rings
    3 -> R.mipmap.ic_alt_clock
    else -> R.mipmap.ic_launcher
}

// ---------- Общие элементы ----------

@Composable
fun SectionHeader(title: String) {
    Text(
        title,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, top = 26.dp, bottom = 10.dp)
    )
}

@Composable
private fun HeroLine(label: String, value: String, color: Color) {
    Text(label, fontSize = 15.sp, color = Color.White)
    Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
}

@Composable
private fun Hero(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Look.cardRadius))
            .background(FastDark)
            .padding(16.dp)
    ) { content() }
}

private fun hmsD(ms: Long): String {
    val s = ms.coerceAtLeast(0L) / 1000
    return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
}

@Composable
private fun BigButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text(text, fontSize = 17.sp, fontWeight = FontWeight.Medium) }
}

// ---------- Детокс ----------

@Composable
fun DetoxScreen(refresh: Int) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var hours by remember { mutableStateOf(2) }
    var phrase by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val on = guardEnabled(ctx)
    val active = Prefs.detoxActive(ctx)
    val remain = if (active) (Prefs.detoxEnd(ctx) - now).coerceAtLeast(0L) else 0L
    val total = Look.detoxTotal(ctx)
    val progress = if (active && total > 0L) (1f - remain.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val unlocks = Prefs.UNLOCKS.toString().toFloat()
    val left = if (active) Prefs.unlocksLeft(ctx).toString().toFloat() else unlocks
    val leftFrac = if (unlocks > 0f) left / unlocks else 0f

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Title("Детокс")

        Hero {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    HeroLine("Осталось", if (active) fmt(remain) else "—", FastRed)
                    Spacer(Modifier.height(10.dp))
                    HeroLine("Разблокировки", "${left.toInt()}/${unlocks.toInt()}", FastGreen)
                    Spacer(Modifier.height(10.dp))
                    HeroLine("Служба защиты", if (on) "включена" else "выключена", FastCyan)
                }
                Rings(progress, if (active) leftFrac else 0f, if (on) 1f else 0f, Modifier.size(140.dp))
            }
        }

        if (active) {
            Spacer(Modifier.height(12.dp))
            CardBox {
                Column {
                    Text("До конца детокса", fontSize = 15.sp, color = Muted)
                    Text(hmsD(remain), fontSize = 44.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Остальные приложения закрыты заставкой. Доступны звонки, настройки и это приложение. " +
                            "Срочная разблокировка даёт ${Prefs.PASS_MIN} минут.",
                        fontSize = 13.sp, color = Muted
                    )
                }
            }
            SectionHeader("Выйти раньше")
            CardBox {
                Column {
                    OutlinedTextField(
                        value = phrase,
                        onValueChange = { phrase = it },
                        label = { Text("Напишите «сдаюсь»") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    BigButton("Завершить досрочно", enabled = phrase.trim().lowercase() == "сдаюсь") {
                        Prefs.endDetoxEarly(ctx)
                        phrase = ""
                    }
                }
            }
        } else {
            SectionHeader("Длительность")
            CardBox {
                Column {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(1, 2, 4, 8, 12).forEach { h ->
                            FilterChip(selected = hours == h, onClick = { hours = h }, label = { Text("$h ч") })
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    BigButton("Начать детокс на $hours ч", enabled = on) {
                        Look.noteDetox(ctx, hours * 3_600_000L)
                        Prefs.startDetox(ctx, hours * 60)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Телефон закрывается заставкой на выбранное время. Открыты звонки, настройки и это приложение. " +
                            "На период даётся ${Prefs.UNLOCKS} срочные разблокировки по ${Prefs.PASS_MIN} минут.",
                        fontSize = 13.sp, color = Muted
                    )
                }
            }
            if (!on) {
                SectionHeader("Служба защиты")
                CardBox {
                    Column {
                        Text("Она нужна для детокса и для лимитов приложений.", fontSize = 15.sp)
                        Spacer(Modifier.height(10.dp))
                        BigButton("Включить службу защиты") {
                            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Найдите «Экранное время» в списке служб. Если переключатель серый: Настройки → Приложения → Экранное время → меню ⋮ → «Разрешить ограниченные настройки».",
                            fontSize = 12.sp, color = Muted
                        )
                    }
                }
            }
        }

        SectionHeader("Итоги")
        CardBox {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Завершённых детоксов", fontSize = 16.sp)
                Text(
                    "${Prefs.detoxDone(ctx)}",
                    fontSize = 30.sp, fontWeight = FontWeight.Bold, color = FastCyan
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------- Настройки ----------

@Composable
private fun IconPreview(kind: Int, selected: Boolean, label: String, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val bmp = remember(kind) {
        runCatching {
            ContextCompat.getDrawable(ctx, iconRes(kind))?.toBitmap(128, 128)?.asImageBitmap()
        }.getOrNull()
    }
    Column(
        Modifier.clickable { onClick() }.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val shape = RoundedCornerShape(16.dp)
        Box(
            Modifier
                .size(64.dp)
                .clip(shape)
                .background(Color(0x22888888))
                .border(if (selected) 3.dp else 0.dp, if (selected) AccentBlue else Color.Transparent, shape),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(bmp, contentDescription = label, modifier = Modifier.size(64.dp).clip(shape))
            } else {
                Text("?", fontSize = 22.sp, color = Muted)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label, fontSize = 12.sp,
            color = if (selected) AccentBlue else Muted,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    var goal by remember { mutableStateOf(Prefs.goal(ctx)) }
    var on by remember { mutableStateOf(Prefs.reportOn(ctx)) }
    var hour by remember { mutableStateOf(Prefs.reportHour(ctx)) }
    var startTab by remember { mutableStateOf(Look.startTab) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Title("Настройки")

        // ----- Оформление -----
        SectionHeader("Оформление")
        CardBox {
            Column {
                Text("Тема", fontSize = 15.sp, color = Muted)
                Spacer(Modifier.height(8.dp))
                Segmented(listOf("Система", "Светлая", "Тёмная", "AMOLED"), Look.theme) {
                    Look.setTheme(ctx, it)
                }
                Spacer(Modifier.height(18.dp))

                Text("Акцентный цвет", fontSize = 15.sp, color = Muted)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Look.accents.forEachIndexed { i, c ->
                        val sel = Look.accent == i
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(if (sel) 3.dp else 0.dp, if (sel) Color.White else Color.Transparent, CircleShape)
                                .clickable { Look.setAccent(ctx, i) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (sel) Text("✓", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))

                Text("Скругление карточек", fontSize = 15.sp, color = Muted)
                Spacer(Modifier.height(8.dp))
                Segmented(listOf("Меньше", "Средне", "Больше"), Look.radius) { Look.setRadius(ctx, it) }
            }
        }

        SectionHeader("Иконка приложения")
        CardBox {
            Column {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    listOf("Стандарт", "Огонь", "Кольца", "Часы").forEachIndexed { i, n ->
                        IconPreview(i, Look.icon == i, n) {
                            Look.setIcon(ctx, i)
                            setAppIcon(ctx, i)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Иконка на рабочем столе сменится через несколько секунд. Если ярлык пропал, найдите приложение в списке и добавьте его на экран заново.",
                    fontSize = 12.sp, color = Muted
                )
            }
        }

        SectionHeader("Стартовая вкладка")
        CardBox {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Статистика", "Шаги", "Пост", "Детокс", "Настройки").forEachIndexed { i, n ->
                    FilterChip(
                        selected = startTab == i,
                        onClick = {
                            startTab = i
                            Look.setStartTab(ctx, i)
                        },
                        label = { Text(n) }
                    )
                }
            }
        }

        // ----- Цели и отчёты -----
        SectionHeader("Дневная цель")
        CardBox {
            Column {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Экранное время", fontSize = 15.sp, color = Muted)
                        Text(
                            if (goal == 0) "Не задана" else fmt(goal * 60_000L),
                            fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AccentBlue
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            goal = (goal - 30).coerceAtLeast(0)
                            Prefs.setGoal(ctx, goal)
                        }, shape = RoundedCornerShape(14.dp)) { Text("−30") }
                        Button(onClick = {
                            goal += 30
                            Prefs.setGoal(ctx, goal)
                        }, shape = RoundedCornerShape(14.dp)) { Text("+30") }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Серия считает дни подряд, когда вы уложились в цель. Огонёк экранного времени тоже зависит от неё.",
                    fontSize = 12.sp, color = Muted
                )
            }
        }

        SectionHeader("Вечерний отчёт")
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
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Время отправки", fontSize = 15.sp, color = Muted)
                        Text(
                            String.format(Locale.US, "%02d:00", hour),
                            fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AccentBlue
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            hour = (hour + 23) % 24
                            Prefs.setReportHour(ctx, hour)
                            Reports.schedule(ctx)
                        }, shape = RoundedCornerShape(14.dp)) { Text("−1 ч") }
                        Button(onClick = {
                            hour = (hour + 1) % 24
                            Prefs.setReportHour(ctx, hour)
                            Reports.schedule(ctx)
                        }, shape = RoundedCornerShape(14.dp)) { Text("+1 ч") }
                    }
                }
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33) {
                        notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    Reports.sendTest(ctx)
                }) { Text("Отправить пробный отчёт") }
            }
        }

        SectionHeader("Виджеты")
        CardBox {
            Text(
                "Долгое нажатие на рабочем столе → Виджеты. Новый виджет называется «Огоньки и кольца», старый — «Экранное время».",
                fontSize = 15.sp
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
