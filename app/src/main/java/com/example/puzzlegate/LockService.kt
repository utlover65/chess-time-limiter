package com.example.puzzlegate

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

/**
 * Counts foreground time spent in the selected apps. When the total reaches the limit,
 * a full-screen overlay with the puzzle appears over those apps until it is solved.
 */
class LockService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var attached = false
    private var locked = false
    private var lastQuery = 0L
    private var lastForeground: String? = null

    private val ticker = object : Runnable {
        override fun run() {
            step()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel("lock", "Puzzle Gate", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = Notification.Builder(this, "lock")
            .setContentTitle("Puzzle Gate is watching selected apps")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .build()
        startForeground(1, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(ticker)
        lastQuery = System.currentTimeMillis() - 10_000
        handler.post(ticker)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        detach()
        web?.destroy()
        web = null
        super.onDestroy()
    }

    private fun step() {
        val p = getSharedPreferences("pg", Context.MODE_PRIVATE)
        val selected = p.getStringSet("apps", emptySet()) ?: emptySet()
        val limitMs = p.getInt("minutes", 10).coerceIn(1, 60) * 60_000L
        val inSelected = foreground()?.let { it in selected } ?: false

        if (!locked) {
            var active = p.getLong("active_ms", 0L)
            if (inSelected) active += 1000
            if (active >= limitMs) {
                locked = true
                active = 0
            }
            p.edit().putLong("active_ms", active).apply()
        }

        if (locked) {
            if (inSelected) attach() else detach()
        }
    }

    /** Package name of the app most recently moved to the foreground. */
    @Suppress("DEPRECATION")
    private fun foreground(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(lastQuery, now)
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                lastForeground = event.packageName
            }
        }
        lastQuery = now
        return lastForeground
    }

    private fun attach() {
        if (attached) return
        val view = web ?: WebView(this).also { w ->
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.addJavascriptInterface(Bridge(), "Android")
            w.loadUrl("file:///android_asset/puzzle.html")
            web = w
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        (getSystemService(WINDOW_SERVICE) as WindowManager).addView(view, params)
        attached = true
    }

    private fun detach() {
        if (!attached) return
        val view = web ?: return
        (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(view)
        attached = false
    }

    private fun unlock() {
        locked = false
        getSharedPreferences("pg", Context.MODE_PRIVATE).edit().putLong("active_ms", 0L).apply()
        detach()
        web?.destroy()
        web = null
    }

    /** Called from the puzzle page through window.Android. */
    inner class Bridge {
        @JavascriptInterface
        fun getSettings(): String {
            val p = getSharedPreferences("pg", Context.MODE_PRIVATE)
            return JSONObject()
                .put("board", p.getString("board", "classic"))
                .put("pieces", p.getString("pieces", "classic"))
                .toString()
        }

        @JavascriptInterface
        fun getPuzzles(): String {
            return PuzzleDatabase.readJson(this@LockService) ?: "[]"
        }

        @JavascriptInterface
        fun getChessJs(): String {
            return PuzzleDatabase.readChessJs(this@LockService) ?: ""
        }

        @JavascriptInterface
        fun onSolved() {
            handler.post { unlock() }
        }
    }
}
