package com.example.puzzlegate

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import com.github.luben.zstd.ZstdInputStream
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/** Downloads the public-domain Lichess puzzle export and keeps the first 20,000 rows locally. */
object PuzzleDatabase {
    const val PUZZLE_COUNT = 20_000
    private const val SOURCE_URL = "https://database.lichess.org/lichess_db_puzzle.csv.zst"
    private const val CHESS_URL = "https://cdnjs.cloudflare.com/ajax/libs/chess.js/0.10.3/chess.min.js"
    private const val DATA_FILE = "lichess_puzzles_20000.json"

    fun isInstalled(context: Context): Boolean {
        val f = File(context.filesDir, DATA_FILE)
        val chess = File(context.filesDir, "chess.min.js")
        return f.isFile && f.length() > 100_000L && chess.isFile && chess.length() > 10_000L
    }

    fun readJson(context: Context): String? {
        val f = File(context.filesDir, DATA_FILE)
        return if (f.isFile) f.readText(Charsets.UTF_8) else null
    }

    fun readChessJs(context: Context): String? {
        val f = File(context.filesDir, "chess.min.js")
        return if (f.isFile) f.readText(Charsets.UTF_8) else null
    }

    fun download(
        context: Context,
        onProgress: (String) -> Unit,
        onComplete: (Result<Int>) -> Unit
    ) {
        Thread {
            val archive = File(context.cacheDir, "lichess_db_puzzle.csv.zst.part")
            val output = File(context.filesDir, "$DATA_FILE.part")
            val chessTemp = File(context.filesDir, "chess.min.js.part")
            var connection: HttpURLConnection? = null
            try {
                onProgress("Connecting to the official Lichess database…")
                connection = (URL(SOURCE_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 25_000
                    readTimeout = 120_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "PuzzleGate-Android/1.1")
                    instanceFollowRedirects = true
                }
                connection.connect()
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("Lichess download returned HTTP ${connection.responseCode}")
                }
                val total = connection.contentLengthLong
                BufferedInputStream(connection.inputStream).use { input ->
                    FileOutputStream(archive).use { fileOut ->
                        val buffer = ByteArray(128 * 1024)
                        var copied = 0L
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            fileOut.write(buffer, 0, n)
                            copied += n
                            if (copied - lastReport >= 2L * 1024 * 1024) {
                                lastReport = copied
                                val pct = if (total > 0) (copied * 100 / total).toInt().coerceIn(0, 99) else -1
                                onProgress(if (pct >= 0) "Downloading Lichess database… $pct%" else "Downloaded ${(copied / 1_048_576)} MB…")
                            }
                        }
                        fileOut.fd.sync()
                    }
                }
                onProgress("Extracting and indexing 20,000 puzzles…")
                var count = 0
                ZstdInputStream(BufferedInputStream(FileInputStream(archive))).use { zstd ->
                    BufferedReader(InputStreamReader(zstd, Charsets.UTF_8), 256 * 1024).use { reader ->
                        val header = reader.readLine() ?: throw IllegalStateException("Puzzle CSV is empty")
                        val columns = parseCsvLine(header).withIndex().associate { it.value to it.index }
                        val idCol = columns["PuzzleId"] ?: 0
                        val fenCol = columns["FEN"] ?: 1
                        val movesCol = columns["Moves"] ?: 2
                        val ratingCol = columns["Rating"] ?: 3
                        val themesCol = columns["Themes"] ?: 7
                        BufferedWriter(OutputStreamWriter(FileOutputStream(output), Charsets.UTF_8), 256 * 1024).use { writer ->
                            writer.write("[")
                            while (count < PUZZLE_COUNT) {
                                val line = reader.readLine() ?: break
                                val row = parseCsvLine(line)
                                val fen = row.getOrNull(fenCol).orEmpty()
                                val moves = row.getOrNull(movesCol).orEmpty().split(' ').filter { it.length in 4..5 }
                                val rating = row.getOrNull(ratingCol)?.toIntOrNull() ?: continue
                                if (fen.isBlank() || moves.size < 2) continue
                                val item = JSONObject()
                                    .put("id", row.getOrNull(idCol).orEmpty())
                                    .put("fen", fen)
                                    .put("moves", JSONArray(moves))
                                    .put("rating", rating)
                                    .put("themes", row.getOrNull(themesCol).orEmpty())
                                if (count > 0) writer.write(",")
                                writer.write(item.toString())
                                count++
                                if (count % 500 == 0) onProgress("Indexed $count / $PUZZLE_COUNT puzzles…")
                            }
                            writer.write("]")
                            writer.flush()
                        }
                    }
                }
                if (count != PUZZLE_COUNT) throw IllegalStateException("Expected $PUZZLE_COUNT puzzles, but imported $count. The source download may be incomplete.")
                onProgress("Downloading the local chess rules engine…")
                val chessConnection = (URL(CHESS_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "PuzzleGate-Android/1.1")
                }
                try {
                    if (chessConnection.responseCode !in 200..299) throw IllegalStateException("Chess engine download returned HTTP ${chessConnection.responseCode}")
                    chessConnection.inputStream.use { input -> FileOutputStream(chessTemp).use { out -> input.copyTo(out) } }
                } finally { chessConnection.disconnect() }
                if (!chessTemp.isFile || chessTemp.length() < 10_000L) throw IllegalStateException("Downloaded chess engine is incomplete")
                if (!output.renameTo(File(context.filesDir, DATA_FILE))) {
                    File(context.filesDir, DATA_FILE).writeBytes(output.readBytes())
                    output.delete()
                }
                if (!chessTemp.renameTo(File(context.filesDir, "chess.min.js"))) {
                    File(context.filesDir, "chess.min.js").writeBytes(chessTemp.readBytes())
                    chessTemp.delete()
                }
                archive.delete()
                onComplete(Result.success(count))
            } catch (t: Throwable) {
                archive.delete()
                output.delete()
                chessTemp.delete()
                onComplete(Result.failure(t))
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    /** CSV parser that respects quoted fields and escaped double quotes. */
    private fun parseCsvLine(line: String): List<String> {
        val fields = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> {
                    field.append('"'); i++
                }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> {
                    fields.add(field.toString()); field.setLength(0)
                }
                else -> field.append(c)
            }
            i++
        }
        fields.add(field.toString())
        return fields
    }
}
