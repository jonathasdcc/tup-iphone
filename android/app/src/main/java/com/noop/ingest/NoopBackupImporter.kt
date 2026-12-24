package com.noop.ingest

import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement
import com.noop.data.BackupSettingsCodec
import com.noop.data.DataBackup
import com.noop.data.WhoopDatabase
import com.noop.ui.ProfileStore
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.BitSet
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the history of a NOOP backup (`.noopbak`, from an iPhone or an Android) into this store.
 *
 * Unlike [DataBackup.importFrom] nothing is replaced: a day, a night, a workout or an answer that is already
 * here stays exactly as it is, and only what is missing is added, all in one transaction. The file may come
 * from a newer NOOP than this app was built from, so every table is read by the columns both sides have.
 *
 * What the strap gave NOOP is filed as imported history ("my-whoop"), like a WHOOP export: recomputing never
 * deletes it, and its nights do not count towards the calibration of Recovery.
 */
object NoopBackupImporter {

    enum class Problem { UNREADABLE, NOT_NOOP, DAMAGED, TOO_LARGE, UNKNOWN_LAYOUT, EMPTY }

    /**
     * What a file holds, shown before anything is written. [stranger]: on the nights both know, the sleep does
     * not match, so the file is probably somebody else's.
     */
    data class Contents(
        val firstDay: String?, val lastDay: String?, val days: Int, val nights: Int, val workouts: Int, val stranger: Boolean = false,
    )

    /** What was added, and how many days of the file were left out because they are already here. */
    data class Added(val days: Int, val nights: Int, val workouts: Int, val answers: Int, val samples: Int, val daysKept: Int) {
        val nothing: Boolean get() = days + nights + workouts + answers + samples == 0
    }

    sealed interface Opened {
        data class Ready(val contents: Contents) : Opened
        data class Failed(val problem: Problem) : Opened
    }

    private const val STRAP = "my-whoop"
    private const val COMPUTED = "-noop"
    private const val MAIN_NIGHT = 3 * 3_600L
    private const val ALIKE = 45 * 60L
    private const val OLDEST = 1_262_304_000L // 2010-01-01

    /** Whether [uri] is a backup rather than, say, a WHOOP export. Reads only the names inside the archive. */
    fun isBackup(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)?.buffered()?.use { input ->
            input.mark(16)
            val head = ByteArray(16)
            val got = input.read(head)
            input.reset()
            if (got >= 15 && String(head, 0, 15, Charsets.US_ASCII) == "SQLite format 3") return@use true
            java.util.zip.ZipInputStream(input).use { zip ->
                generateSequence { zip.nextEntry }.any { it.name.substringAfterLast('/') == "noop-backup.sqlite" }
            }
        } == true
    }.getOrDefault(false)

    /** Copies the backup into the cache and checks it. Call [merge] or [discard] afterwards. */
    fun open(context: Context, uri: Uri): Opened {
        discard(context)
        val db = staged(context)
        val result = try {
            val head = ByteArray(16)
            val got = context.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: -1
            if (got < 4) Opened.Failed(Problem.UNREADABLE)
            else when (DataBackup.stageBackupSqlite(context.contentResolver.openInputStream(uri), head, db, settings(context))) {
                DataBackup.StageResult.OK -> if (DataBackup.isValidSqliteHeader(db)) inspect(context, db) else Opened.Failed(Problem.DAMAGED)
                DataBackup.StageResult.CANNOT_OPEN -> Opened.Failed(Problem.UNREADABLE)
                DataBackup.StageResult.ENTRY_TOO_LARGE -> Opened.Failed(Problem.TOO_LARGE)
                DataBackup.StageResult.NO_DB_IN_ZIP, DataBackup.StageResult.NOT_A_BACKUP -> Opened.Failed(Problem.NOT_NOOP)
            }
        } catch (e: Exception) {
            Opened.Failed(if (db.exists()) Problem.DAMAGED else Problem.UNREADABLE)
        }
        if (result is Opened.Failed) discard(context)
        return result
    }

    fun discard(context: Context) {
        staged(context).let { SQLiteDatabase.deleteDatabase(it) }
        settings(context).delete()
    }

    private fun staged(context: Context) = File(context.cacheDir, "noop-history.sqlite")
    private fun settings(context: Context) = File(context.cacheDir, "noop-history.json")

    // The default handler deletes a file it finds damaged; this one only closes it.
    private fun openStaged(file: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE, DatabaseErrorHandler { runCatching { it.close() } })

    private fun inspect(context: Context, file: File): Opened = openStaged(file).use { db ->
        val verdict = db.rawQuery("PRAGMA quick_check(1)", null).use { c -> if (c.moveToFirst()) c.getString(0) else null }
        if (verdict != "ok") return Opened.Failed(Problem.DAMAGED)
        val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c -> c.map { getString(0) } }.toSet()
        if (DataBackup.backupOriginOf(tables) == DataBackup.BackupOrigin.UNKNOWN) return Opened.Failed(Problem.NOT_NOOP)
        if ("dailyMetric" !in tables && "hrSample" !in tables) return Opened.Failed(Problem.NOT_NOOP)
        for ((table, needed) in NEEDED) {
            if (table !in tables || !Source(db).columns(table).containsAll(needed)) return Opened.Failed(Problem.UNKNOWN_LAYOUT)
        }
        val source = Source(db)
        val today = LocalDate.now().toString()
        val days = source.rows("dailyMetric").filter { source.isStrap(it) && hasContent(it) }
            .mapNotNull { day(it, today) }.distinct().sorted().toList()
        val nights = nights(source)
        val workouts = db.count("workout")
        if (days.isEmpty() && nights.isEmpty() && workouts == 0 && db.count("hrSample") == 0 && db.count("journal") == 0) {
            return Opened.Failed(Problem.EMPTY)
        }
        Opened.Ready(Contents(days.firstOrNull(), days.lastOrNull(), days.size, nights.size, workouts, stranger(nights, WhoopDatabase.get(context).openHelper.readableDatabase)))
    }

    /**
     * Two apps on the same wrist find about the same bedtime and waking time. Main nights that end on the same
     * day are compared; with enough of them and fewer than half alike, they are two people's.
     */
    private fun stranger(theirs: List<Row>, db: SupportSQLiteDatabase): Boolean {
        fun main(rows: List<Row>) = rows.mapNotNull { it.span() }.filter { it.last - it.first >= MAIN_NIGHT }
            .groupBy { Instant.ofEpochSecond(it.last).atZone(ZoneId.systemDefault()).toLocalDate() }
        val mine = main(db.query("SELECT * FROM sleepSession WHERE deviceId LIKE '%whoop%'").use { c -> c.map { row() } })
        val both = main(theirs).filterKeys { it in mine }
        val alike = both.count { (day, spans) ->
            spans.any { a -> mine.getValue(day).any { b -> abs(a.first - b.first) <= ALIKE && abs(a.last - b.last) <= ALIKE } }
        }
        return both.size >= 4 && alike * 2 < both.size
    }

    /** Adds what is missing from the file [open] left ready. Throws, with nothing written, if it cannot. */
    fun merge(context: Context, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Added = try {
        val added = openStaged(staged(context)).use { file ->
            val room = WhoopDatabase.get(context)
            var out: Added? = null
            room.runInTransaction { out = Merge(Source(file), room.openHelper.writableDatabase, now, zone).run() }
            out!!
        }
        runCatching { fillProfile(context) }
        added
    } finally {
        discard(context)
    }

    /** Age, weight and the like, only where the person has not told this app yet. */
    private fun fillProfile(context: Context) {
        val file = settings(context).takeIf { it.exists() } ?: return
        val profile = ProfileStore.from(context)
        val known = profile.backupSnapshot().keys
        profile.applyBackup(BackupSettingsCodec.decode(file.readText()).filterKeys { it.startsWith("profile.") && it !in known })
    }

    // MARK: - Reading

    private val NEEDED = mapOf(
        "dailyMetric" to setOf("deviceId", "day", "totalSleepMin", "recovery", "strain", "avgHrv"),
        "sleepSession" to setOf("deviceId", "startTs", "endTs"),
        "workout" to setOf("deviceId", "startTs", "endTs", "sport", "source"),
        "journal" to setOf("deviceId", "day", "question", "answeredYes"),
        "hrSample" to setOf("deviceId", "ts", "bpm"),
    )

    private class Source(val db: SQLiteDatabase) {
        /** The straps of this file. Their history is one person's, whatever name each was filed under. */
        val straps: Set<String> = buildSet {
            add(STRAP)
            if (columns("pairedDevice").containsAll(setOf("id", "brand"))) {
                db.rawQuery("SELECT id FROM pairedDevice WHERE lower(brand) = 'whoop'", null).use { c -> addAll(c.map { getString(0) }) }
            }
        }

        fun columns(table: String): Set<String> =
            db.rawQuery("PRAGMA table_info(`$table`)", null).use { c -> c.map { getString(1) } }.toSet()

        fun rows(table: String): Sequence<Row> =
            if (columns(table).isEmpty()) emptySequence()
            else sequence { db.rawQuery("SELECT * FROM `$table`", null).use { c -> while (c.moveToNext()) yield(c.row()) } }

        fun isStrap(row: Row) = (row["deviceId"] as? String)?.removeSuffix(COMPUTED) in straps
    }

    /** One night per stretch of sleep: what was imported or corrected first, then what NOOP worked out. */
    private fun nights(source: Source): List<Row> {
        val taken = ArrayList<LongRange>()
        return source.rows("sleepSession").filter { source.isStrap(it) && it.span() != null }
            .sortedBy { (it["deviceId"] as String).endsWith(COMPUTED) }
            .filter { row -> row.span()!!.let { s -> taken.none { it.meets(s) }.also { free -> if (free) taken += s } } }
            .toList()
    }

    private fun hasContent(row: Row) = listOf("totalSleepMin", "recovery", "strain", "avgHrv").any { row[it] != null }

    /** The day of a row, when it is a real one and not in the future. */
    private fun day(row: Row, today: String): String? =
        (row["day"] as? String)?.takeIf { it <= today && it > "2010" && runCatching { LocalDate.parse(it) }.isSuccess }

    // MARK: - Writing

    private class Merge(val source: Source, val db: SupportSQLiteDatabase, now: Instant, val zone: ZoneId) {
        val today: String = now.atZone(zone).toLocalDate().toString()
        val nowSec = now.epochSecond
        val here: Set<String> = buildSet {
            add(STRAP)
            db.query("SELECT id FROM pairedDevice WHERE lower(brand) = 'whoop'").use { c -> addAll(c.map { getString(0) }) }
        }
        val writers = HashMap<String, Writer>()

        fun writer(table: String) = writers.getOrPut(table) { Writer(db, table, source.columns(table)) }
        fun isHere(id: Any?) = (id as? String)?.removeSuffix(COMPUTED) in here

        fun run(): Added = try {
            // Days first: they say which nights and series may come along.
            val mine = rowsHere("dailyMetric").filter { isHere(it["deviceId"]) }
            val full = mine.filter(::hasContent).map { it["day"] as String }.toSet()
            val slept = mine.filter { it["totalSleepMin"] != null }.map { it["day"] as String }.toSet()
            val bare = mine.filter { it["deviceId"] == STRAP }.associateBy { it["day"] as String }
            val byDay = source.rows("dailyMetric").filter { source.isStrap(it) && hasContent(it) && day(it, today) != null }
                .groupBy { it["day"] as String }
            var days = 0
            val fresh = HashSet<String>()
            for ((day, rows) in byDay) {
                // Today is still being lived: an imported day would hide what the strap measures from here on.
                if (day in full || day >= today) continue
                val order = rows.sortedBy { (it["deviceId"] as String).endsWith(COMPUTED) }
                val row = (listOfNotNull(bare[day]) + order).reduce { a, b -> b + a.filterValues { it != null } }
                if (writer("dailyMetric").put(row + ("deviceId" to STRAP), replace = day in bare)) { days++; fresh += day }
            }
            val kept = byDay.keys.count { it in full }

            val gone = spans("dismissedSleep")
            val asleep = spans("sleepSession") + gone
            var nights = 0
            for (row in nights(source)) {
                val span = row.span()!!
                val day = Instant.ofEpochSecond(span.last).atZone(zone).toLocalDate().toString()
                if (day >= today || day in slept || asleep.any { it.meets(span) }) continue
                if (writer("sleepSession").put(row + mapOf("deviceId" to STRAP, "stagesJSON" to stages(row["stagesJSON"] as? String)))) nights++
            }

            val done = rowsHere("workout").mapNotNull { it.span() } + spans("dismissedWorkout")
            val mineToo = ArrayList<LongRange>()
            var workouts = 0
            for (row in source.rows("workout").sortedBy { (it["source"] as? String).orEmpty().endsWith(COMPUTED) }) {
                val span = row.span() ?: continue
                if (span.first > nowSec) continue
                val strap = source.isStrap(row)
                val found = (row["source"] as? String).orEmpty().endsWith(COMPUTED)
                if (done.any { it.sameAs(span) } || found && mineToo.any { it.sameAs(span) }) continue
                val to = if (strap) mapOf("deviceId" to STRAP, "source" to if (row["source"] == "whoop") STRAP else row["source"]) else emptyMap()
                if (writer("workout").put(row + to)) { workouts++; mineToo += span }
            }

            var answers = 0
            for (row in source.rows("journal")) {
                if (day(row, today) != null && writer("journal").put(filed(row))) answers++
            }
            series(fresh)
            plain()
            Added(days, nights, workouts, answers, samples(), kept)
        } finally {
            writers.values.forEach { it.close() }
        }

        fun rowsHere(table: String): List<Row> = db.query("SELECT * FROM `$table`").use { c -> c.map { row() } }
        fun spans(table: String) = rowsHere(table).filter { isHere(it["deviceId"]) }.mapNotNull { it.span() }
        fun filed(row: Row): Row = if (source.isStrap(row)) row + ("deviceId" to STRAP) else row

        /** The sleep figures of the days that came in, and every series that is not from the strap. */
        fun series(fresh: Set<String>) {
            for (row in source.rows("metricSeries").sortedBy { (it["deviceId"] as? String).orEmpty().endsWith(COMPUTED) }) {
                val day = day(row, today) ?: continue
                when {
                    !source.isStrap(row) -> if (row["deviceId"] != "noop-weight") writer("metricSeries").put(row)
                    day !in fresh -> Unit
                    row["key"] in SLEEP_KEYS -> writer("metricSeries").put(filed(row))
                    row["key"] == "steps_est" -> writer("metricSeries").put(row + ("deviceId" to STRAP + COMPUTED))
                }
            }
        }

        /** Tables whose rows stand on their own: one that is already here is left alone. */
        fun plain() {
            for (table in PLAIN) for (row in source.rows(table)) {
                val at = row["ts"] ?: row["startTs"]
                if (at is Long && at !in OLDEST..nowSec) continue
                val id = row["deviceId"] as? String
                val parent = PARENT[table]
                if (parent != null && !exists(parent.first, row[parent.second])) continue
                // What was deleted in NOOP is remembered under the same kind of name it had there.
                val to = if (table.startsWith("dismissed") && source.isStrap(row)) STRAP + (if (id!!.endsWith(COMPUTED)) COMPUTED else "") else filed(row)["deviceId"]
                writer(table).put(if (id == null) row else row + ("deviceId" to to))
            }
        }

        fun exists(table: String, id: Any?) = id != null && db.query("SELECT 1 FROM `$table` WHERE id = ?", arrayOf(id)).use { it.moveToFirst() }

        /**
         * What the strap recorded second by second. A minute already recorded here is left alone, so the same
         * beats kept by both apps, with slightly different times, are never counted twice.
         */
        fun samples(): Int {
            var added = 0
            for (table in SAMPLES) {
                if (!source.columns(table).containsAll(setOf("deviceId", "ts"))) continue
                val taken = BitSet()
                val base = OLDEST / 60
                val ids = here.joinToString(",") { "'${it.replace("'", "''")}'" }
                db.query("SELECT DISTINCT ts / 60 FROM `$table` WHERE deviceId IN ($ids) AND ts BETWEEN $OLDEST AND $nowSec")
                    .use { c -> while (c.moveToNext()) taken.set((c.getLong(0) - base).toInt()) }
                for (row in source.rows(table)) {
                    val ts = row["ts"] as? Long ?: continue
                    if (!source.isStrap(row) || ts !in OLDEST..nowSec || taken[(ts / 60 - base).toInt()]) continue
                    if (writer(table).put(filed(row)) && table == "hrSample") added++
                }
            }
            return added
        }
    }

    private val SLEEP_KEYS = setOf("sleep_performance", "sleep_consistency", "sleep_need_min", "sleep_debt_min")
    private val PLAIN = listOf(
        "dismissedWorkout", "dismissedSleep", "appleDaily", "appleStepHour", "labMarker", "liveSession",
        "liftExercise", "liftProgram", "liftProgramItem", "liftSession", "liftSet",
    )
    private val PARENT = mapOf("liftProgramItem" to ("liftProgram" to "programId"), "liftSet" to ("liftSession" to "sessionId"))
    private val SAMPLES = listOf(
        "hrSample", "rrInterval", "event", "battery", "spo2Sample", "skinTempSample", "stepSample",
        "sleepStateSample", "respSample", "gravitySample", "ppgHrSample",
    )

    /** Fills the columns [table] has on both sides. A required column the file lacks gets an empty value. */
    private class Writer(private val db: SupportSQLiteDatabase, private val table: String, theirs: Set<String>) {
        private class Column(val name: String, val filler: Any?)

        private val columns = db.query("PRAGMA table_info(`$table`)").use { c ->
            c.map {
                val name = getString(1)
                val required = getInt(3) != 0 && isNull(4)
                Column(name, if (!required || getInt(5) != 0) null else if (getString(2) == "TEXT") "" else 0L) to (name in theirs || required)
            }
        }.filter { it.second }.map { it.first }
        private val statements = arrayOfNulls<SupportSQLiteStatement>(2)

        fun put(row: Row, replace: Boolean = false): Boolean {
            val i = if (replace) 1 else 0
            val statement = statements[i] ?: db.compileStatement(
                "INSERT OR ${if (replace) "REPLACE" else "IGNORE"} INTO `$table` (${columns.joinToString { "`${it.name}`" }}) " +
                    "VALUES (${columns.joinToString { "?" }})",
            ).also { statements[i] = it }
            columns.forEachIndexed { n, column ->
                when (val v = row[column.name] ?: column.filler) {
                    null -> statement.bindNull(n + 1)
                    is Long -> statement.bindLong(n + 1, v)
                    is Double -> statement.bindDouble(n + 1, v)
                    is ByteArray -> statement.bindBlob(n + 1, v)
                    else -> statement.bindString(n + 1, v.toString())
                }
            }
            return statement.executeInsert() != -1L
        }

        fun close() = statements.forEach { it?.close() }
    }

    /** The iPhone writes `{"light": 271, …}` for an imported night; the screens here draw `[{stage, min}]`. */
    private fun stages(json: String?): String? {
        if (json == null || !json.trimStart().startsWith("{")) return json
        val from = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val out = JSONArray()
        for (stage in listOf("light", "deep", "rem", "awake")) {
            if (from.has(stage)) out.put(JSONObject().put("stage", stage).put("min", from.optDouble(stage, 0.0)))
        }
        return if (out.length() == 0) null else out.toString()
    }
}

private typealias Row = Map<String, Any?>

private inline fun <T> Cursor.map(read: Cursor.() -> T): List<T> = buildList { while (moveToNext()) add(read()) }

private fun Cursor.row(): Row = LinkedHashMap<String, Any?>(columnCount).also { row ->
    for (i in 0 until columnCount) row[getColumnName(i)] = when (getType(i)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(i)
        Cursor.FIELD_TYPE_FLOAT -> getDouble(i)
        Cursor.FIELD_TYPE_BLOB -> getBlob(i)
        else -> getString(i)
    }
}

private fun SQLiteDatabase.count(table: String): Int =
    rawQuery("SELECT COUNT(*) FROM `$table`", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

/** Start and end in seconds, with a corrected start first. */
private fun Row.span(): LongRange? {
    val start = this["startTsAdjusted"] as? Long ?: this["startTs"] as? Long ?: return null
    val end = this["endTs"] as? Long ?: return null
    return if (start >= 1_262_304_000L && end >= start) start..end else null
}

private fun LongRange.meets(other: LongRange) = first < other.last && other.first < last

/** The same workout seen by two apps: they share at least half of the shorter one, or start together. */
private fun LongRange.sameAs(other: LongRange): Boolean {
    val shared = minOf(last, other.last) - maxOf(first, other.first)
    return first == other.first || shared > 0 && shared * 2 >= minOf(last - first, other.last - other.first)
}
