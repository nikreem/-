package com.example.screentime

import android.content.Context

object Prefs {
    const val UNLOCKS = 3
    const val PASS_MIN = 5

    private fun sp(c: Context) = c.getSharedPreferences("st", Context.MODE_PRIVATE)

    fun limit(c: Context, pkg: String): Int = sp(c).getInt("lim_$pkg", 0)
    fun setLimit(c: Context, pkg: String, minutes: Int) {
        sp(c).edit().putInt("lim_$pkg", minutes).apply()
    }

    fun goal(c: Context): Int = sp(c).getInt("goal", 0)
    fun setGoal(c: Context, minutes: Int) {
        sp(c).edit().putInt("goal", minutes).apply()
    }

    fun reportOn(c: Context): Boolean = sp(c).getBoolean("report_on", false)
    fun setReportOn(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("report_on", on).apply()
    }

    fun reportHour(c: Context): Int = sp(c).getInt("report_hour", 21)
    fun setReportHour(c: Context, h: Int) {
        sp(c).edit().putInt("report_hour", h).apply()
    }

    fun saveDay(c: Context, key: String, ms: Long) {
        sp(c).edit().putLong("day_$key", ms).apply()
    }
    fun dayTotal(c: Context, key: String): Long = sp(c).getLong("day_$key", -1L)

    fun detoxEnd(c: Context): Long = sp(c).getLong("d_end", 0L)
    fun unlocksLeft(c: Context): Int = sp(c).getInt("d_left", 0)
    fun passUntil(c: Context): Long = sp(c).getLong("d_pass", 0L)
    fun detoxDone(c: Context): Int = sp(c).getInt("d_done", 0)

    fun startDetox(c: Context, minutes: Int) {
        sp(c).edit()
            .putLong("d_end", System.currentTimeMillis() + minutes * 60_000L)
            .putInt("d_left", UNLOCKS)
            .putLong("d_pass", 0L)
            .apply()
    }

    fun detoxActive(c: Context): Boolean {
        val end = detoxEnd(c)
        val now = System.currentTimeMillis()
        if (end != 0L && now >= end) {
            sp(c).edit().putLong("d_end", 0L).putInt("d_done", detoxDone(c) + 1).apply()
            return false
        }
        return end > now
    }

    fun useUnlock(c: Context): Boolean {
        if (!detoxActive(c)) return false
        val left = unlocksLeft(c)
        if (left <= 0) return false
        sp(c).edit()
            .putInt("d_left", left - 1)
            .putLong("d_pass", System.currentTimeMillis() + PASS_MIN * 60_000L)
            .apply()
        return true
    }

    fun endDetoxEarly(c: Context) {
        sp(c).edit().putLong("d_end", 0L).apply()
    }

    fun allLimits(c: Context): Map<String, Int> {
        val out = HashMap<String, Int>()
        for ((k, v) in sp(c).all) {
            if (k.startsWith("lim_") && v is Int && v > 0) out[k.removePrefix("lim_")] = v
        }
        return out
    }
}
