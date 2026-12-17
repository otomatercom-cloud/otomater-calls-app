package com.otomater.calls

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/** The EduOS Call Center (Next.js) inside this app, plus a small bridge to the phone's dialler and call log. */
class WebActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var pill: android.widget.TextView
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private val tickHealth = object : Runnable {
        override fun run() { refreshPill(); ui.postDelayed(this, 5_000) }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun refreshPill() {
        val r = Health.report(this)
        val (color, text) = when (r.level) {
            Health.GREEN -> "#16A34A" to "\u25CF Connected"
            Health.AMBER -> "#D97706" to "\u25CF Check"
            else -> "#DC2626" to "\u25CF Offline"
        }
        pill.text = text
        pill.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.parseColor(color)); cornerRadius = dp(14).toFloat()
        }
    }

    private fun showHealth() {
        val r = Health.report(this)
        val msg = r.checks.joinToString("\n\n") {
            (when (it.level) { Health.GREEN -> "\u2705 "; Health.AMBER -> "\u26A0\uFE0F "; else -> "\u274C " }) + it.title + "\n" + it.detail
        }
        android.app.AlertDialog.Builder(this).setTitle("Phone status").setMessage(msg)
            .setPositiveButton("Sync now") { _, _ ->
                Thread { SyncWorker.runSyncResult(this); runOnUiThread { refreshPill() } }.start()
            }
            .setNeutralButton("Settings") { _, _ -> startActivity(Intent(this, MainActivity::class.java).putExtra("settings", true)) }
            .setNegativeButton("Close", null).show()
    }

    override fun onResume() { super.onResume(); tickHealth.run() }
    override fun onPause() { super.onPause(); ui.removeCallbacks(tickHealth) }
    private val host get() = Uri.parse(Prefs.portal(this)).host

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { startForegroundService(Intent(this, NoticeService::class.java)) } catch (_: Exception) { }
        web = WebView(this)
        // Android 15+ draws apps edge-to-edge: keep the page below the status bar and above the nav bar / keyboard
        val navy = android.graphics.Color.parseColor("#07122F")
        val spacer = android.view.View(this).apply { setBackgroundColor(navy) }
        // slim bar under the status bar: app name on the left, phone health pill on the right (green = all working)
        val barTitle = android.widget.TextView(this).apply {
            text = "OTOCRM"; setTextColor(android.graphics.Color.WHITE); textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        pill = android.widget.TextView(this).apply {
            textSize = 12f; setTextColor(android.graphics.Color.WHITE); gravity = android.view.Gravity.CENTER
            setPadding(dp(12), dp(3), dp(12), dp(3))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setOnClickListener { showHealth() }
        }
        val bar = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(navy)
            setPadding(dp(14), 0, dp(10), 0)
            addView(barTitle, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            addView(pill, android.widget.LinearLayout.LayoutParams(-2, -2))
        }
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.WHITE)
            addView(spacer, android.widget.LinearLayout.LayoutParams(-1, 0))
            addView(bar, android.widget.LinearLayout.LayoutParams(-1, dp(34)))
            addView(web, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.setOnApplyWindowInsetsListener { v, ins ->
            val top: Int; val bottom: Int
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                val ime = ins.getInsets(android.view.WindowInsets.Type.ime())
                top = bars.top; bottom = maxOf(bars.bottom, ime.bottom)
            } else {
                @Suppress("DEPRECATION") run { top = ins.systemWindowInsetTop; bottom = ins.systemWindowInsetBottom }
            }
            spacer.layoutParams = spacer.layoutParams.apply { height = top }
            v.setPadding(0, 0, 0, bottom)
            ins
        }
        setContentView(root)
        window.statusBarColor = navy
        window.navigationBarColor = android.graphics.Color.WHITE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = userAgentString + " OtomaterCallsApp/1"
        }
        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(Bridge(), "OtmApp")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                return when (u.scheme) {
                    "tel", "sms", "mailto" -> { startActivity(Intent(if (u.scheme == "tel") Intent.ACTION_DIAL else Intent.ACTION_VIEW, u)); true }
                    "http", "https" -> if (u.host == host) false else { startActivity(Intent(Intent.ACTION_VIEW, u)); true }  // WhatsApp etc. open outside
                    else -> true
                }
            }
        }
        val base = Prefs.portal(this)
        web.loadUrl(if (base.startsWith("https://")) "$base/callcenter" else "about:blank")
        if (!base.startsWith("https://")) startActivity(Intent(this, MainActivity::class.java).putExtra("settings", true))
    }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_BACK && web.canGoBack()) { web.goBack(); return true }
        return super.onKeyDown(code, e)
    }

    inner class Bridge {
        @JavascriptInterface fun isApp() = true

        /** Opens the chat in the officer's own WhatsApp (or WhatsApp Business) with the text prefilled. */
        @JavascriptInterface fun openWhatsApp(number: String, text: String) {
            var d = number.filter { it.isDigit() }
            if (d.length == 10) d = "91$d"
            if (d.length < 7) return
            val uri = Uri.parse("https://wa.me/$d?text=" + Uri.encode(text))
            runOnUiThread {
                for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b", null)) {
                    try {
                        val i = Intent(Intent.ACTION_VIEW, uri)
                        if (pkg != null) i.setPackage(pkg)
                        startActivity(i)
                        return@runOnUiThread
                    } catch (_: Exception) { /* try next */ }
                }
            }
        }

        @JavascriptInterface fun openSettings() {
            runOnUiThread { startActivity(Intent(this@WebActivity, MainActivity::class.java).putExtra("settings", true)) }
        }

        /** Latest call-log entry for [number] at/after [sinceMs]: {found,type,duration,date}. Read-only, nothing is sent. */
        @JavascriptInterface fun callInfo(number: String, sinceMs: Long): String {
            val o = JSONObject().put("found", false)
            try {
                val tail = number.filter { it.isDigit() }.takeLast(10)
                if (tail.length < 7) return o.toString()
                contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DURATION, CallLog.Calls.DATE),
                    "${CallLog.Calls.DATE} >= ?", arrayOf((sinceMs - 5000).toString()),
                    "${CallLog.Calls.DATE} DESC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val n = (c.getString(0) ?: "").filter { it.isDigit() }
                        if (n.takeLast(10) == tail) {
                            val t = c.getInt(1)
                            return o.put("found", true).put("duration", c.getInt(2)).put("date", c.getLong(3))
                                .put("type", when (t) { CallLog.Calls.OUTGOING_TYPE -> "outgoing"; CallLog.Calls.MISSED_TYPE -> "missed"; CallLog.Calls.INCOMING_TYPE -> "incoming"; else -> "other" })
                                .toString()
                        }
                    }
                }
            } catch (_: SecurityException) { o.put("error", "permission") }
            return o.toString()
        }
    }
}
