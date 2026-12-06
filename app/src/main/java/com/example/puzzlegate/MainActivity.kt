package com.example.puzzlegate

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView

class MainActivity : Activity() {

    companion object {
        val BOARD_IDS = listOf("classic", "ocean", "green", "midnight", "wood")
        val BOARD_NAMES = listOf("Classic", "Ocean", "Green", "Midnight", "Wood")
        val PIECE_IDS = listOf("classic", "flat", "neon")
        val PIECE_NAMES = listOf("Classic", "Flat", "Neon")
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var status: TextView
    private lateinit var databaseStatus: TextView
    private lateinit var minutes: EditText
    private lateinit var boardSpinner: Spinner
    private lateinit var pieceSpinner: Spinner
    private lateinit var appList: ListView
    private var apps: List<Pair<String, String>> = emptyList() // label to package name
    private var downloadingPuzzles = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("pg", MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
        }

        root.addView(label("Puzzle Gate", 24f))
        status = label("", 14f)
        root.addView(status)

        databaseStatus = label("Puzzle library: ${if (PuzzleDatabase.isInstalled(this)) "20,000 puzzles installed" else "not downloaded"}", 13f)
        root.addView(databaseStatus)
        root.addView(button("Download 20,000 Lichess puzzles") {
            if (downloadingPuzzles) {
                databaseStatus.text = "Puzzle download is already running."
            } else if (PuzzleDatabase.isInstalled(this)) {
                databaseStatus.text = "Puzzle library: 20,000 puzzles ready for offline use."
            } else {
                downloadingPuzzles = true
                databaseStatus.text = "Starting download… The compressed source is about 300 MB."
                PuzzleDatabase.download(this, onProgress = { message ->
                    runOnUiThread { databaseStatus.text = message }
                }, onComplete = { result ->
                    runOnUiThread {
                        downloadingPuzzles = false
                        databaseStatus.text = result.fold(
                            { count -> "Puzzle library ready: $count Lichess puzzles installed." },
                            { error -> "Download failed: ${error.message ?: "unknown error"}" }
                        )
                    }
                })
            }
        })

        root.addView(button("1. Allow usage access") {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        })
        root.addView(button("2. Allow display over other apps") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        })

        root.addView(label("Lock after (minutes of use)", 14f))
        minutes = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.getInt("minutes", 10).toString())
        }
        root.addView(minutes)

        root.addView(label("Board style", 14f))
        boardSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, BOARD_NAMES)
            setSelection(BOARD_IDS.indexOf(prefs.getString("board", "classic")).coerceAtLeast(0))
        }
        root.addView(boardSpinner)

        root.addView(label("Piece style", 14f))
        pieceSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, PIECE_NAMES)
            setSelection(PIECE_IDS.indexOf(prefs.getString("pieces", "classic")).coerceAtLeast(0))
        }
        root.addView(pieceSpinner)

        root.addView(label("Apps to lock", 14f))
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .filter { it.second != packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }

        appList = ListView(this).apply {
            choiceMode = ListView.CHOICE_MODE_MULTIPLE
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_list_item_multiple_choice,
                apps.map { it.first }
            )
        }
        val chosen = prefs.getStringSet("apps", emptySet()) ?: emptySet()
        apps.forEachIndexed { i, app -> appList.setItemChecked(i, app.second in chosen) }
        root.addView(appList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(button("Start lock") { start() })

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        status.text = when {
            !hasUsageAccess() -> "Usage access is off. Tap step 1."
            !Settings.canDrawOverlays(this) -> "Display over other apps is off. Tap step 2."
            else -> "Ready. Pick apps, then tap Start lock."
        }
    }

    private fun start() {
        if (!PuzzleDatabase.isInstalled(this)) { status.text = "Download the 20,000-puzzle Lichess library first."; return }
        if (!hasUsageAccess()) { status.text = "Turn on usage access first."; return }
        if (!Settings.canDrawOverlays(this)) { status.text = "Turn on display over other apps first."; return }

        val mins = minutes.text.toString().toIntOrNull()?.coerceIn(1, 60) ?: 10
        val picked = apps.indices.filter { appList.isItemChecked(it) }.map { apps[it].second }.toSet()
        if (picked.isEmpty()) { status.text = "Pick at least one app to lock."; return }

        prefs.edit()
            .putInt("minutes", mins)
            .putString("board", BOARD_IDS[boardSpinner.selectedItemPosition])
            .putString("pieces", PIECE_IDS[pieceSpinner.selectedItemPosition])
            .putStringSet("apps", picked)
            .apply()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        startForegroundService(Intent(this, LockService::class.java))
        status.text = "Running. Locks after $mins min of use in the picked apps."
    }

    @Suppress("DEPRECATION")
    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun label(text: String, size: Float) = TextView(this).apply {
        this.text = text
        textSize = size
        setPadding(0, 16, 0, 8)
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
    }
}
