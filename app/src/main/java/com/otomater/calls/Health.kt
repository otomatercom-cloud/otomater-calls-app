package com.otomater.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import org.json.JSONArray

/** One-glance health of this phone: server link, call-log/recording access, and sync. Read-only, nothing is sent. */
object Health {
    const val GREEN = 2
    const val AMBER = 1
    const val RED = 0

    data class Check(val level: Int, val title: String, val detail: String)
    data class Report(val level: Int, val checks: List<Check>)

    private fun ago(ms: Long): String {
        val s = (System.currentTimeMillis() - ms) / 1000
        return when {
            ms <= 0 -> "never"
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} min ago"
            s < 86400 -> "${s / 3600} h ago"
            else -> "${s / 86400} d ago"
        }
    }

    fun report(c: Context): Report {
        val now = System.currentTimeMillis()
        val list = ArrayList<Check>()

        // 1) phone <-> server link (the background service polls the server every few seconds)
        val link = when {
            Prefs.url(c).isEmpty() || Prefs.key(c).isEmpty() ->
                Check(RED, "Phone connected", "Not set up - open Settings and enter the server and key")
            Prefs.pollCode(c) == 401 || Prefs.pollCode(c) == 403 ->
                Check(RED, "Phone connected", "Server rejected the key (401). Make a new key in Odoo and save it in Settings")
            Prefs.pollCode(c) == 0 ->
                Check(RED, "Phone connected", "Cannot reach the server - check internet")
            Prefs.pollCode(c) == 200 && now - Prefs.pollOkAt(c) < 2 * 60_000 ->
                Check(GREEN, "Phone connected", "Linked to the server (${ago(Prefs.pollOkAt(c))})")
            Prefs.pollAt(c) == 0L || now - Prefs.pollAt(c) > 2 * 60_000 ->
                Check(AMBER, "Phone connected", "Background service paused - open the app / allow battery 'Unrestricted'")
            else -> Check(AMBER, "Phone connected", "Server answered ${Prefs.pollCode(c)}")
        }
        list += link

        // 2) call recording: can the app see the call log and the recording files?
        val missing = ArrayList<String>()
        if (c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) missing += "Call log"
        val audio = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (c.checkSelfPermission(audio) != PackageManager.PERMISSION_GRANTED) missing += "Music & audio"
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) missing += "All files access"
        list += if (missing.isNotEmpty()) Check(RED, "Call recording", "Allow: " + missing.joinToString(", "))
        else Check(GREEN, "Call recording", "Call log and recordings are accessible")

        // 3) sync
        val waiting = try { JSONArray(Prefs.pending(c)) } catch (_: Exception) { JSONArray() }
        var oldestMs = 0L
        for (i in 0 until waiting.length()) {
            val t = waiting.getJSONObject(i).optLong("time", 0L)
            if (t > 0 && (oldestMs == 0L || t < oldestMs)) oldestMs = t
        }
        val stuck = waiting.length() > 0 && oldestMs > 0 && now - oldestMs > 30 * 60_000
        list += when {
            Prefs.key(c).isEmpty() -> Check(RED, "Sync", "Not set up")
            Prefs.syncFailed(c) -> Check(RED, "Sync", "Last sync failed (${ago(Prefs.syncAt(c))}) - will retry")
            Prefs.syncOkAt(c) == 0L -> Check(AMBER, "Sync", "No sync yet - tap Sync now")
            now - Prefs.syncOkAt(c) > 45 * 60_000 -> Check(AMBER, "Sync", "Last sync ${ago(Prefs.syncOkAt(c))}")
            stuck -> Check(AMBER, "Sync", "${waiting.length()} recording(s) still waiting to be matched")
            else -> Check(GREEN, "Sync", "Working - last sync ${ago(Prefs.syncOkAt(c))}")
        }

        // 4) recordings the phone never saved (older than 10 min and still not found)
        var notFound = 0
        for (i in 0 until waiting.length()) {
            val t = waiting.getJSONObject(i).optLong("time", 0L)
            if (t > 0 && now - t > 10 * 60_000) notFound++
        }
        if (notFound > 0) list += Check(AMBER, "Recording files",
            "$notFound call(s): recording file NOT found on this phone. Turn ON call recording in the Phone app (Settings > Call recording > Record all calls)")

        val level = if (list.any { it.level == RED }) RED else if (list.any { it.level == AMBER }) AMBER else GREEN
        return Report(level, list)
    }
}
