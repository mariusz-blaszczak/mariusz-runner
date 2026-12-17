package pl.mariusz.runner

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import pl.mariusz.runner.core.Status
import pl.mariusz.runner.core.Workout
import java.io.Reader
import java.io.Writer

/** Punkt trasy z zegarem ściennym. [cadence] to kroki na minutę, null bez czujnika. */
class TrackPoint(
    val time: Long,
    val lat: Double,
    val lon: Double,
    val acc: Float,
    val speed: Float?,
    val cadence: Int?,
    val paused: Boolean,
)

/** Historia w SQLite. Metody blokują, wołaj je z [RunnerApp.io]. */
class WorkoutStore(context: Context) : SQLiteOpenHelper(context, "runner.db", null, 2) {
    /** Zmienia się po każdej zmianie listy treningów. */
    val revision = MutableStateFlow(0)

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE workouts(id INTEGER PRIMARY KEY AUTOINCREMENT, started_at INTEGER NOT NULL UNIQUE,
            target_min INTEGER NOT NULL, active_ms INTEGER NOT NULL, distance_m REAL NOT NULL,
            status TEXT NOT NULL, gps_weak INTEGER NOT NULL)""",
        )
        db.execSQL(
            """CREATE TABLE points(workout_id INTEGER NOT NULL REFERENCES workouts(id) ON DELETE CASCADE,
            time INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, acc REAL NOT NULL, speed REAL,
            cadence INTEGER, paused INTEGER NOT NULL DEFAULT 0)""",
        )
        db.execSQL("CREATE INDEX points_workout ON points(workout_id, time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) {
            db.execSQL("ALTER TABLE points ADD COLUMN cadence INTEGER")
            db.execSQL("ALTER TABLE points ADD COLUMN paused INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun insert(w: Workout): Long = writableDatabase.insertOrThrow("workouts", null, values(w))

    fun save(w: Workout, points: List<TrackPoint>) {
        transaction { db ->
            db.update("workouts", values(w), "id=?", arrayOf("${w.id}"))
            addPoints(db, w.id, points)
        }
        if (w.status != Status.ACTIVE) changed()
    }

    fun delete(id: Long) {
        writableDatabase.delete("workouts", "id=?", arrayOf("$id"))
        changed()
    }

    fun closeOrphans() {
        val db = writableDatabase
        db.delete("workouts", "status='ACTIVE' AND active_ms=0", null)
        db.execSQL("UPDATE workouts SET status='INTERRUPTED' WHERE status='ACTIVE'")
        changed()
    }

    /** Zakończone treningi od najnowszego. */
    fun all(): List<Workout> = buildList {
        readableDatabase.rawQuery(
            "SELECT id, started_at, target_min, active_ms, distance_m, status, gps_weak FROM workouts " +
                "WHERE status<>'ACTIVE' ORDER BY started_at DESC", null,
        ).use {
            while (it.moveToNext()) add(
                Workout(
                    it.getLong(0), it.getLong(1), it.getInt(2), it.getLong(3), it.getDouble(4),
                    Status.valueOf(it.getString(5)), it.getInt(6) == 1,
                ),
            )
        }
    }

    fun export(out: Writer) {
        val j = JsonWriter(out)
        j.beginObject().name("version").value(2L).name("workouts").beginArray()
        for (w in all()) {
            j.beginObject()
                .name("startedAt").value(w.startedAt)
                .name("targetMin").value(w.targetMin.toLong())
                .name("activeMs").value(w.activeMs)
                .name("distanceM").value(w.distanceM)
                .name("status").value(w.status.name)
                .name("gpsWeak").value(w.gpsWeak)
                .name("points").beginArray()
            readableDatabase.rawQuery(
                "SELECT time, lat, lon, acc, speed, cadence, paused FROM points WHERE workout_id=? ORDER BY time",
                arrayOf("${w.id}"),
            ).use {
                while (it.moveToNext()) {
                    j.beginArray().value(it.getLong(0)).value(it.getDouble(1)).value(it.getDouble(2))
                        .value(it.getDouble(3))
                    if (it.isNull(4)) j.nullValue() else j.value(it.getDouble(4))
                    if (it.isNull(5)) j.nullValue() else j.value(it.getLong(5))
                    j.value(it.getInt(6) == 1)
                    j.endArray()
                }
            }
            j.endArray().endObject()
        }
        j.endArray().endObject()
        j.flush()
    }

    /** Dokłada brakujące treningi i zwraca ich liczbę. Uszkodzony plik niczego nie zmienia. */
    fun importFrom(input: Reader): Int {
        var added = 0
        transaction { db ->
            val j = JsonReader(input)
            var found = false
            j.beginObject()
            while (j.hasNext()) when (j.nextName()) {
                "version" -> require(j.nextInt() in 1..2) { "Nieznana wersja pliku" }
                "workouts" -> {
                    found = true
                    j.beginArray()
                    while (j.hasNext()) if (importOne(db, j)) added++
                    j.endArray()
                }
                else -> j.skipValue()
            }
            j.endObject()
            require(found) { "To nie jest plik historii" }
        }
        changed()
        return added
    }

    private fun importOne(db: SQLiteDatabase, j: JsonReader): Boolean {
        var w = Workout(0, 0, 0, 0, 0.0, Status.INTERRUPTED, false)
        val points = mutableListOf<TrackPoint>()
        j.beginObject()
        while (j.hasNext()) when (j.nextName()) {
            "startedAt" -> w = w.copy(startedAt = j.nextLong())
            "targetMin" -> w = w.copy(targetMin = j.nextInt())
            "activeMs" -> w = w.copy(activeMs = j.nextLong())
            "distanceM" -> w = w.copy(distanceM = j.nextDouble())
            "status" -> w = w.copy(status = Status.valueOf(j.nextString()))
            "gpsWeak" -> w = w.copy(gpsWeak = j.nextBoolean())
            "points" -> {
                j.beginArray()
                while (j.hasNext()) points += readPoint(j)
                j.endArray()
            }
            else -> j.skipValue()
        }
        j.endObject()
        require(w.startedAt > 0 && w.targetMin > 0 && w.status != Status.ACTIVE) { "Niepełny wpis treningu" }
        val id = db.insertWithOnConflict("workouts", null, values(w), SQLiteDatabase.CONFLICT_IGNORE)
        if (id == -1L) return false
        addPoints(db, id, points)
        return true
    }

    private fun readPoint(j: JsonReader): TrackPoint {
        j.beginArray()
        val time = j.nextLong()
        val lat = j.nextDouble()
        val lon = j.nextDouble()
        val acc = j.nextDouble().toFloat()
        val speed = j.nullable { nextDouble().toFloat() }
        // Wersja 1 pliku kończy punkt na prędkości.
        val cadence = if (j.hasNext()) j.nullable { nextInt() } else null
        val paused = j.hasNext() && j.nextBoolean()
        j.endArray()
        return TrackPoint(time, lat, lon, acc, speed, cadence, paused)
    }

    private fun <T> JsonReader.nullable(read: JsonReader.() -> T): T? =
        if (peek() == JsonToken.NULL) {
            nextNull()
            null
        } else {
            read()
        }

    private fun addPoints(db: SQLiteDatabase, id: Long, points: List<TrackPoint>) {
        for (p in points) db.insertOrThrow(
            "points", null,
            ContentValues().apply {
                put("workout_id", id)
                put("time", p.time)
                put("lat", p.lat)
                put("lon", p.lon)
                put("acc", p.acc)
                put("speed", p.speed)
                put("cadence", p.cadence)
                put("paused", if (p.paused) 1 else 0)
            },
        )
    }

    private fun values(w: Workout) = ContentValues().apply {
        put("started_at", w.startedAt)
        put("target_min", w.targetMin)
        put("active_ms", w.activeMs)
        put("distance_m", w.distanceM)
        put("status", w.status.name)
        put("gps_weak", if (w.gpsWeak) 1 else 0)
    }

    private fun transaction(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun changed() = revision.update { it + 1 }
}
