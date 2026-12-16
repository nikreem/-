package com.example.screentime

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class GuardService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var overlayKind = ""
    private var lastPkg: String? = null
    private var imePkgs: Set<String> = emptySet()
    private var timeView: TextView? = null
    private var unlockBtn: Button? = null
    private var confirmUntil = 0L
    private var cacheAt = 0L
    private var cache: Map<String, Long> = emptyMap()

    private val tick = object : Runnable {
        override fun run() {
            evaluate()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imePkgs = imm.enabledInputMethodList.map { it.packageName }.toSet()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = event.packageName?.toString() ?: return
        if (p == "com.android.systemui" || p == "android" || p in imePkgs) return
        lastPkg = p
        evaluate()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        hide()
        super.onDestroy()
    }

    private fun isAllowed(p: String): Boolean {
        if (p == packageName) return true
        if (p == "com.android.settings" || p == "com.google.android.permissioncontroller") return true
        if (p.contains("dialer") || p.contains("incallui") || p.contains("telecom")) return true
        val tm = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        return p == tm.defaultDialerPackage
    }

    private fun todayMillis(pkg: String): Long {
        val now = System.currentTimeMillis()
        if (now - cacheAt > 15_000) {
            cache = scan(this, dayStart(0), now).perApp
            cacheAt = now
        }
        return cache[pkg] ?: 0L
    }

    private fun evaluate() {
        val pkg = lastPkg
        if (Prefs.detoxActive(this)) {
            val pass = System.currentTimeMillis() < Prefs.passUntil(this)
            if (pkg == null || pass || isAllowed(pkg)) hide() else showDetox()
            return
        }
        if (pkg == null || pkg == packageName || pkg == homePackage(this)) {
            hide()
            return
        }
        val lim = Prefs.limit(this, pkg)
        if (lim > 0 && todayMillis(pkg) >= lim * 60_000L) showLimit(pkg, lim) else hide()
    }

    private fun dp(n: Int): Int = (n * resources.displayMetrics.density).toInt()

    private fun makeRoot(): LinearLayout {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.gravity = Gravity.CENTER
        l.setBackgroundColor(0xFF1B2A4A.toInt())
        l.setPadding(dp(32), dp(32), dp(32), dp(32))
        l.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        return l
    }

    private fun tv(text: String, size: Float, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(0xFFFFFFFF.toInt())
        t.gravity = Gravity.CENTER
        if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
        t.setPadding(0, dp(8), 0, dp(8))
        return t
    }

    private fun btn(text: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(12)
        b.layoutParams = lp
        return b
    }

    private fun attach(root: View, kind: String) {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm.addView(root, lp)
        overlay = root
        overlayKind = kind
    }

    private fun hide() {
        val v = overlay ?: return
        try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(v)
        } catch (e: Exception) {
        }
        overlay = null
        overlayKind = ""
        timeView = null
        unlockBtn = null
    }

    private fun showDetox() {
        if (overlayKind != "detox") {
            hide()
            val root = makeRoot()
            root.addView(tv("Режим детокса", 28f, true))
            val t = tv("", 20f)
            timeView = t
            root.addView(t)
            root.addView(btn("Позвонить") {
                startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            val u = btn("") { onUnlockClick() }
            unlockBtn = u
            root.addView(u)
            attach(root, "detox")
        }
        val left = Prefs.unlocksLeft(this)
        val remain = Prefs.detoxEnd(this) - System.currentTimeMillis()
        timeView?.text = "До конца: ${fmt(remain)}"
        val b = unlockBtn
        if (b != null) {
            b.isEnabled = left > 0
            b.text = when {
                left <= 0 -> "Срочных разблокировок не осталось"
                System.currentTimeMillis() < confirmUntil -> "Нажмите ещё раз, чтобы подтвердить"
                else -> "Это срочно: открыть на ${Prefs.PASS_MIN} мин (осталось $left)"
            }
        }
    }

    private fun onUnlockClick() {
        val now = System.currentTimeMillis()
        if (now < confirmUntil) {
            confirmUntil = 0L
            if (Prefs.useUnlock(this)) hide()
        } else {
            confirmUntil = now + 4000
            unlockBtn?.text = "Нажмите ещё раз, чтобы подтвердить"
        }
    }

    private fun showLimit(pkg: String, lim: Int) {
        if (overlayKind == "limit:$pkg") return
        hide()
        val root = makeRoot()
        root.addView(tv("Лимит исчерпан", 28f, true))
        root.addView(
            tv("Лимит для «${label(this, pkg)}» на сегодня (${fmt(lim * 60_000L)}) закончился.", 18f)
        )
        root.addView(btn("На главный экран") { performGlobalAction(GLOBAL_ACTION_HOME) })
        attach(root, "limit:$pkg")
    }
}
