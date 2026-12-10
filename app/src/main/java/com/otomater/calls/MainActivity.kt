package com.otomater.calls

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var url: EditText
    private lateinit var key: EditText
    private lateinit var portal: EditText
    private lateinit var status: TextView
    private lateinit var chipAccess: TextView
    private lateinit var chipBattery: TextView
    private var keyVisible = false

    private val BLUE = Color.parseColor("#1E3A8A")
    private val BLUE2 = Color.parseColor("#2563EB")
    private val GREEN = Color.parseColor("#16A34A")
    private val INK = Color.parseColor("#0F172A")
    private val MUTED = Color.parseColor("#64748B")
    private val LINE = Color.parseColor("#CBD5E1")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: Int, r: Int = 14, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat(); if (stroke != null) setStroke(dp(1), stroke)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Already set up -> go straight to the Call Center (set up screen: Settings inside the app)
        if (Prefs.portal(this).isNotEmpty() && Prefs.key(this).isNotEmpty() && !intent.getBooleanExtra("settings", false)) {
            startActivity(Intent(this, WebActivity::class.java)); finish(); return
        }
        window.statusBarColor = BLUE
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#F1F5F9")) }

        // Header
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(BLUE, BLUE2))
            setPadding(dp(20), dp(22), dp(20), dp(22))
            addView(TextView(context).apply { text = "OTOCRM"; setTextColor(Color.WHITE); textSize = 26f; typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(context).apply { text = "Phone sync for your CRM"; setTextColor(Color.parseColor("#DBEAFE")); textSize = 14f })
        })

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(24)) }

        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(Color.WHITE, 16, Color.parseColor("#E2E8F0"))
            setPadding(dp(16), dp(14), dp(16), dp(16))
            elevation = dp(1).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        fun title(t: String) = TextView(this).apply { text = t; setTextColor(INK); textSize = 16f; typeface = Typeface.DEFAULT_BOLD }
        fun small(t: String) = TextView(this).apply { text = t; setTextColor(MUTED); textSize = 13f }
        fun label(t: String) = TextView(this).apply { text = t; setTextColor(MUTED); textSize = 12f; setPadding(0, dp(12), 0, dp(4)) }
        fun field(prefix: String?, hint: String, input: Int, value: String): Pair<LinearLayout, EditText> {
            val et = EditText(this).apply {
                setText(value); this.hint = hint; inputType = input; textSize = 16f; setTextColor(INK)
                setHintTextColor(Color.parseColor("#94A3B8")); background = null; setSingleLine(true)
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                setPadding(if (prefix == null) dp(12) else dp(2), 0, dp(8), 0)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = round(Color.parseColor("#F8FAFC"), 10, LINE)
                if (prefix != null) addView(TextView(context).apply { text = prefix; setTextColor(MUTED); textSize = 15f; setPadding(dp(12), 0, 0, 0) })
                addView(et)
            }
            return row to et
        }
        fun primary(t: String, f: () -> Unit) = Button(this).apply {
            text = t; isAllCaps = false; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            background = round(BLUE2, 12); stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) }
            setOnClickListener { f() }
        }
        fun step(num: String, t: String, sub: String, chip: TextView?, f: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10)); isClickable = true; setOnClickListener { f() }
            addView(TextView(context).apply {
                text = num; setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
                background = round(BLUE2, 16); layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { rightMargin = dp(12) }
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                addView(TextView(context).apply { text = t; setTextColor(INK); textSize = 15f; typeface = Typeface.DEFAULT_BOLD })
                addView(small(sub))
            })
            if (chip != null) addView(chip)
        }
        fun chip() = TextView(this).apply { textSize = 12f; typeface = Typeface.DEFAULT_BOLD; setPadding(dp(10), dp(4), dp(10), dp(4)) }

        // About
        box.addView(card().apply { addView(small("Your calls with a lead's number are added to that lead in Odoo, with the call recording. Calls with other numbers are never sent.")) })

        // Connection
        box.addView(card().apply {
            addView(title("Connection"))
            addView(small("Type only the domain, no https:// needed."))
            addView(label("Call Center domain"))
            val (r1, e1) = field("https://", "app.example.com", InputType.TYPE_TEXT_VARIATION_URI, Prefs.show(Prefs.portal(this@MainActivity)))
            portal = e1; addView(r1)
            addView(label("Odoo domain"))
            val (r2, e2) = field("https://", "erp.example.com", InputType.TYPE_TEXT_VARIATION_URI, Prefs.show(Prefs.url(this@MainActivity)))
            url = e2; addView(r2)
            addView(label("Phone App Key  (Odoo > Leads Management > Phone App Key > Make my key)"))
            val (r3, e3) = field(null, "Paste your key", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, Prefs.key(this@MainActivity))
            key = e3
            r3.addView(TextView(context).apply {
                text = "Paste"; setTextColor(BLUE2); textSize = 14f; typeface = Typeface.DEFAULT_BOLD; setPadding(dp(10), dp(10), dp(6), dp(10))
                setOnClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val t = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                    if (t.isNotEmpty()) key.setText(t)
                }
            })
            r3.addView(TextView(context).apply {
                text = "Show"; setTextColor(MUTED); textSize = 14f; setPadding(dp(8), dp(10), dp(12), dp(10))
                setOnClickListener {
                    keyVisible = !keyVisible; text = if (keyVisible) "Hide" else "Show"
                    key.inputType = InputType.TYPE_CLASS_TEXT or (if (keyVisible) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD)
                    key.setSelection(key.text.length)
                }
            })
            addView(r3)
            addView(primary("Save & Connect") { saveAndTest() })
        })

        // Setup steps
        chipAccess = chip(); chipBattery = chip()
        box.addView(card().apply {
            addView(title("Setup"))
            addView(step("1", "Allow access", "Call log, recordings and notifications", chipAccess) { askPermissions() })
            addView(step("2", "Sync now", "Send new calls right away", null) { syncNow() })
            addView(step("3", "Keep running in background", "Stops the phone from pausing the app", chipBattery) { batterySettings() })
        })

        // Status
        status = TextView(this).apply { text = Prefs.status(this@MainActivity); setTextColor(INK); textSize = 13f }
        box.addView(card().apply { addView(title("Status")); addView(status.apply { setPadding(0, dp(6), 0, 0) }) })

        box.addView(Button(this).apply {
            text = "Open Call Center"; isAllCaps = false; textSize = 16f; setTextColor(BLUE2); typeface = Typeface.DEFAULT_BOLD
            background = round(Color.WHITE, 12, BLUE2); stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(-1, dp(52))
            setOnClickListener { Prefs.savePortal(this@MainActivity, portal.text.toString()); startActivity(Intent(this@MainActivity, WebActivity::class.java)); finish() }
        })

        root.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(box, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        refreshChips()
        if (Prefs.key(this).isNotEmpty()) { SyncWorker.schedulePeriodic(this); startNotices() }
    }

    private fun setChip(c: TextView, ok: Boolean, okText: String, noText: String) {
        c.text = if (ok) okText else noText
        c.setTextColor(if (ok) GREEN else Color.parseColor("#B45309"))
        c.background = round(if (ok) Color.parseColor("#DCFCE7") else Color.parseColor("#FEF3C7"), 12)
    }

    private fun refreshChips() {
        val granted = checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
        setChip(chipAccess, granted, "Allowed", "Needed")
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        setChip(chipBattery, pm.isIgnoringBatteryOptimizations(packageName), "On", "Needed")
    }

    private fun startNotices() {
        try { startForegroundService(Intent(this, NoticeService::class.java)) } catch (_: Exception) { }
    }

    override fun onResume() {
        super.onResume()
        status.text = Prefs.status(this)
        refreshChips()
    }

    private fun askPermissions() {
        val p = mutableListOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS)
        p += if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        requestPermissions(p.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Some phones (Xiaomi) keep call recordings in a folder Android's media index never lists;
        // "All files access" lets the app read that folder directly.
        if (Build.VERSION.SDK_INT >= 30 && !android.os.Environment.isExternalStorageManager()) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
        refreshChips()
    }

    private fun saveAndTest() {
        if (portal.text.isBlank() || url.text.isBlank() || key.text.isBlank()) { status.text = "Please fill both domains and the Phone App Key."; return }
        Prefs.savePortal(this, portal.text.toString())
        Prefs.saveLogin(this, url.text.toString(), key.text.toString())
        status.text = "Connecting..."
        thread {
            val r = SyncWorker.ping(this)
            runOnUiThread {
                status.text = r
                if (r.startsWith("Connected")) { SyncWorker.schedulePeriodic(this); startNotices() }
            }
        }
    }

    private fun syncNow() {
        Prefs.saveLogin(this, url.text.toString(), key.text.toString())
        status.text = "Syncing..."
        thread {
            val r = SyncWorker.runSync(this)
            runOnUiThread { status.text = r }
        }
    }

    private fun batterySettings() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } else {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }
}
