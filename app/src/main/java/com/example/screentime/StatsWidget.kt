package com.example.screentime

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import java.util.Locale

/** Виджет «Огоньки и кольца»: кольца экрана, шагов и голодания плюс общая серия. */
class StatsWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        render(context, mgr, ids)
    }

    companion object {
        private const val D = 2.5f           // масштаб рисунка
        private fun dp(v: Float) = v * D

        fun refreshAll(ctx: Context) {
            val app = ctx.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, StatsWidget::class.java))
            if (ids.isNotEmpty()) render(app, mgr, ids)
        }

        private fun render(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
            val bmp = try {
                draw(ctx)
            } catch (e: Exception) {
                return
            }
            val views = RemoteViews(ctx.packageName, R.layout.widget_stats)
            views.setImageViewBitmap(R.id.widget_img, bmp)
            val open = PendingIntent.getActivity(
                ctx, 0,
                Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_img, open)
            for (id in ids) mgr.updateAppWidget(id, views)
        }

        private fun ring(c: Canvas, cx: Float, cy: Float, r: Float, stroke: Float, color: Int, prog: Float) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
            }
            val rect = RectF(cx - r, cy - r, cx + r, cy + r)
            p.color = ColorUtils.setAlphaComponent(color, 64)
            c.drawOval(rect, p)
            val a = prog.coerceAtLeast(0f)
            if (a > 0.001f) {
                p.color = color
                c.drawArc(rect, -90f, minOf(a, 1f) * 360f, false, p)
                if (a > 1f) {
                    p.color = ColorUtils.blendARGB(color, Color.WHITE, 0.3f)
                    c.drawArc(rect, -90f, minOf(a - 1f, 1f) * 360f, false, p)
                }
            }
        }

        private fun flamePath(ox: Float, oy: Float, w: Float, h: Float): Path {
            fun x(v: Float) = ox + v * w
            fun y(v: Float) = oy + v * h
            return Path().apply {
                moveTo(x(0.50f), y(1.00f))
                cubicTo(x(0.22f), y(1.00f), x(0.02f), y(0.84f), x(0.03f), y(0.60f))
                lineTo(x(0.09f), y(0.18f))
                lineTo(x(0.30f), y(0.30f))
                lineTo(x(0.54f), y(0.03f))
                quadTo(x(0.60f), y(0.00f), x(0.66f), y(0.06f))
                cubicTo(x(0.88f), y(0.32f), x(0.98f), y(0.50f), x(0.97f), y(0.66f))
                cubicTo(x(0.95f), y(0.88f), x(0.76f), y(1.00f), x(0.50f), y(1.00f))
                close()
            }
        }

        private fun flame(c: Canvas, ox: Float, oy: Float, w: Float, h: Float, lit: Boolean, top: Int, bottom: Int) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = if (lit) ColorUtils.blendARGB(top, Color.WHITE, 0.72f) else 0xFF3A3A3C.toInt()
            c.drawPath(flamePath(ox, oy, w, h), p)

            val ix = ox + w * 0.13f
            val iy = oy + h * 0.26f
            val iw = w * 0.74f
            val ih = h * 0.68f
            p.shader = LinearGradient(
                0f, oy + h * 0.3f, 0f, oy + h * 0.95f,
                if (lit) top else 0xFF8E8E93.toInt(),
                if (lit) bottom else 0xFF636366.toInt(),
                Shader.TileMode.CLAMP
            )
            c.drawPath(flamePath(ix, iy, iw, ih), p)
            p.shader = null

            val cx = ox + w * 0.5f
            val cy = oy + h * 0.70f
            val r = w * 0.14f
            val drop = Path().apply {
                moveTo(cx, oy + h * 0.50f)
                cubicTo(cx + r * 0.5f, oy + h * 0.58f, cx + r, cy - r * 0.4f, cx + r, cy)
                cubicTo(cx + r, cy + r * 0.8f, cx - r, cy + r * 0.8f, cx - r, cy)
                cubicTo(cx - r, cy - r * 0.4f, cx - r * 0.5f, oy + h * 0.58f, cx, oy + h * 0.50f)
                close()
            }
            p.color = if (lit) 0xFFFFF5F0.toInt() else 0xFFAEAEB2.toInt()
            c.drawPath(drop, p)
        }

        private fun draw(ctx: Context): Bitmap {
            val w = (320 * D).toInt()
            val h = (160 * D).toInt()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)

            p.color = 0xFF1C1C1E.toInt()
            c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), dp(22f), dp(22f), p)

            // Данные
            val now = System.currentTimeMillis()
            val f = computeFlames(ctx)
            val goalMin = f.screenGoalMin
            val screenToday = todayScreen(ctx)
            val screenP = if (goalMin > 0) screenToday / (goalMin * 60_000f) else 0f
            val stepsP = f.stepsToday / f.stepsGoal.toFloat()
            val st = FastStore.startTime(ctx)
            val el = if (st > 0L) (now - st).coerceAtLeast(0L) else 0L
            val fastP = el / (f.fastGoal * 3_600_000f)

            // Кольца справа
            val cx = dp(250f)
            val cy = dp(84f)
            val stroke = dp(14f)
            val gap = dp(3f)
            val r1 = dp(64f) - stroke / 2f
            val r2 = r1 - stroke - gap
            val r3 = r2 - stroke - gap
            ring(c, cx, cy, r1, stroke, 0xFF0A84FF.toInt(), screenP)
            ring(c, cx, cy, r2, stroke, 0xFFFF7A00.toInt(), stepsP)
            ring(c, cx, cy, r3, stroke, 0xFFFA114F.toInt(), fastP)

            // Общая серия
            flame(c, dp(16f), dp(12f), dp(22f), dp(26f), f.all[0], 0xFFFF6A00.toInt(), 0xFFF0397A.toInt())
            val streak = streakOf(f.all)
            p.color = 0xFFFF6A00.toInt()
            p.typeface = Typeface.DEFAULT_BOLD
            p.textSize = dp(15f)
            c.drawText("$streak ${daysWord(streak)} подряд", dp(46f), dp(31f), p)

            // Строки слева
            fun line(i: Int, label: String, value: String, color: Int) {
                val base = dp(62f + 36f * i)
                p.typeface = Typeface.DEFAULT
                p.color = Color.WHITE
                p.textSize = dp(11f)
                c.drawText(label, dp(16f), base, p)
                p.typeface = Typeface.DEFAULT_BOLD
                p.color = color
                p.textSize = dp(16f)
                c.drawText(value, dp(16f), base + dp(18f), p)
            }
            line(
                0,
                if (goalMin > 0) "Экран · цель ${fmt(goalMin * 60_000L)}" else "Экран",
                fmt(screenToday), 0xFF0A84FF.toInt()
            )
            line(1, "Шаги · цель ${nf(f.stepsGoal.toLong())}", nf(f.stepsToday), 0xFFFF7A00.toInt())
            line(
                2,
                "Голодание · цель ${f.fastGoal} ч",
                if (st > 0L) String.format(Locale("ru"), "%.1f / %d ч", el / 3_600_000f, f.fastGoal) else "не идёт",
                0xFFFA114F.toInt()
            )
            return bmp
        }
    }
}
