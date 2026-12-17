package com.otomater.calls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Keeps a light connection to Odoo so new-lead / follow-up alerts and calls started with the Call button in Odoo reach the phone even when the app is closed. */
class NoticeService : Service() {
    @Volatile private var running = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("svc", "Call Center running", NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel("lead", "New leads & follow-ups", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("callnow", "Call from Odoo", NotificationManager.IMPORTANCE_HIGH))
        val fg = Notification.Builder(this, "svc").setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle("OTOCRM").setContentText("Listening for new leads").build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, fg, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, fg)
        if (!running) { running = true; thread { loop(nm) } }
        return START_STICKY
    }

    override fun onDestroy() { running = false; super.onDestroy() }

    private fun loop(nm: NotificationManager) {
        val sp = getSharedPreferences("otm_calls", Context.MODE_PRIVATE)
        var tick = 0
        while (running) {
            try {
                val base = Prefs.url(this); val key = Prefs.key(this)
                if (base.isNotEmpty() && key.isNotEmpty()) {
                    pollCommands(nm, base, key)                       // every 6 s: calls started from Odoo
                    if (tick % 5 == 0) pollNotices(nm, sp, base, key)  // every 30 s
                }
            } catch (_: Exception) { Prefs.setPoll(this, 0) /* offline: try again */ }
            tick++
            try { Thread.sleep(6_000) } catch (_: InterruptedException) { return }
        }
    }

    private fun conn(base: String, key: String, path: String): HttpURLConnection {
        val con = URL(base + path).openConnection() as HttpURLConnection
        con.setRequestProperty("Authorization", "Bearer $key"); con.connectTimeout = 10000; con.readTimeout = 10000
        return con
    }

    private fun pollNotices(nm: NotificationManager, sp: android.content.SharedPreferences, base: String, key: String) {
        val after = sp.getLong("notice_after", -1L)
        val con = conn(base, key, "/otm/mobile/notifications?after=${maxOf(after, 0)}")
        if (con.responseCode == 200) {
            val items = JSONObject(con.inputStream.bufferedReader().readText()).getJSONArray("items")
            var max = after
            for (i in 0 until items.length()) {
                val n = items.getJSONObject(i); val id = n.getLong("id"); if (id > max) max = id
                if (after >= 0) show(nm, id.toInt(), n.getString("title"), n.optString("message"))   // first run only records the position
            }
            if (max != after) sp.edit().putLong("notice_after", max).apply()
            else if (after < 0) sp.edit().putLong("notice_after", 0).apply()
        }
        con.disconnect()
    }

    /** Calls the officer started with the Call button in Odoo: start them on this phone. */
    private fun pollCommands(nm: NotificationManager, base: String, key: String) {
        val con = conn(base, key, "/otm/mobile/commands")
        Prefs.setPoll(this, con.responseCode)
        if (con.responseCode == 200) {
            val items = JSONObject(con.inputStream.bufferedReader().readText()).getJSONArray("items")
            for (i in 0 until items.length()) {
                val c = items.getJSONObject(i)
                callNow(nm, c.getInt("id"), c.getString("number"), c.optString("name"))
            }
        }
        con.disconnect()
    }

    private fun callNow(nm: NotificationManager, id: Int, number: String, name: String) {
        val canCall = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val intent = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // works at once when the app / screen is in front; Android blocks it from the background, so also notify
        try { startActivity(intent) } catch (_: Exception) { }
        val pi = PendingIntent.getActivity(this, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = Notification.Builder(this, "callnow").setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle("Call " + (if (name.isNotEmpty()) name else number))
            .setContentText("Tap to call from this phone").setAutoCancel(true).setContentIntent(pi)
            .setCategory(Notification.CATEGORY_CALL).setTimeoutAfter(120_000)
        try { b.setFullScreenIntent(pi, true) } catch (_: Exception) { }
        nm.notify(5000 + id, b.build())
    }

    private fun show(nm: NotificationManager, id: Int, title: String, msg: String) {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(1000 + id, Notification.Builder(this, "lead").setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(title).setContentText(msg).setAutoCancel(true).setContentIntent(open).build())
    }
}
