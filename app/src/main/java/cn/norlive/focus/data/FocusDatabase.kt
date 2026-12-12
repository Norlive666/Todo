package cn.norlive.focus.data

import android.content.Context
import androidx.room.*
import org.json.JSONArray

@Entity(tableName = "tasks")
data class TaskRow(@PrimaryKey val id: String, val name: String, val category: String,
                   val estimate: Int, val done: Boolean, val position: Int)

@Entity(tableName = "sessions", indices = [Index("endMs"), Index("taskId")])
data class SessionRow(@PrimaryKey(autoGenerate = true) val rowId: Long = 0,
                      val taskId: String?, val label: String, val startMs: Long,
                      val endMs: Long, val seconds: Int, val intervals: String,
                      val category: String, val stopwatch: Boolean)

@Entity(tableName = "checkpoint")
data class Checkpoint(@PrimaryKey val id: Int = 1, val json: String)

@Dao
interface FocusDao {
    @Query("SELECT * FROM checkpoint WHERE id = 1") fun checkpoint(): Checkpoint?
    @Query("SELECT * FROM tasks ORDER BY position") fun tasks(): List<TaskRow>
    @Query("SELECT * FROM sessions ORDER BY endMs, rowId") fun sessions(): List<SessionRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun checkpoint(value: Checkpoint)
    @Insert fun insertTasks(rows: List<TaskRow>)
    @Insert fun insertSessions(rows: List<SessionRow>)
    @Query("DELETE FROM tasks") fun clearTasks()
    @Query("DELETE FROM sessions") fun clearSessions()
}

@Database(entities = [TaskRow::class, SessionRow::class, Checkpoint::class], version = 1, exportSchema = false)
abstract class FocusDatabase : RoomDatabase() {
    abstract fun dao(): FocusDao
}

/** Called only on the store's serial worker. Never fall back to a destructive migration. */
internal class FocusRepository(private val db: FocusDatabase) {
    constructor(context: Context) : this(
        Room.databaseBuilder(context, FocusDatabase::class.java, "focus-3.db").build()
    )
    private val dao = db.dao()

    fun load(legacy: () -> AppState): AppState {
        val checkpoint = dao.checkpoint()
        if (checkpoint == null) {
            val old = legacy()
            save(null, old)
            return old
        }
        val base = checkNotNull(BackupCodec.decode(checkpoint.json))
        return base.copy(
            tasks = dao.tasks().map { FocusTask(it.id, it.name, it.estimate, it.done, it.category) },
            records = dao.sessions().map {
                FocusRecord(it.taskId, it.label, it.startMs, it.endMs, it.seconds,
                    BackupCodec.readSpans(JSONArray(it.intervals)), it.category, it.stopwatch)
            }
        )
    }

    fun save(previous: AppState?, next: AppState) {
        db.runInTransaction(Runnable {
            if (previous?.tasks !== next.tasks) {
                dao.clearTasks()
                dao.insertTasks(next.tasks.mapIndexed { i, t ->
                    TaskRow(t.id, t.name, t.category, t.estimatedPomodoros, t.done, i)
                })
            }
            if (previous?.records !== next.records) {
                val append = previous != null && next.records.size == previous.records.size + 1 &&
                    next.records.subList(0, previous.records.size) == previous.records
                if (!append) dao.clearSessions()
                val batch = if (append) next.records.takeLast(1) else next.records
                dao.insertSessions(batch.map {
                    SessionRow(taskId = it.taskId, label = it.taskName, startMs = it.startMillis,
                        endMs = it.endMillis, seconds = it.durationSeconds,
                        intervals = BackupCodec.encodeSpans(it.spans).toString(),
                        category = it.category, stopwatch = it.stopwatch)
                })
            }
            val meta = next.copy(tasks = emptyList(), records = emptyList())
            dao.checkpoint(Checkpoint(json = BackupCodec.encode(meta, false).toString()))
        })
    }
}
