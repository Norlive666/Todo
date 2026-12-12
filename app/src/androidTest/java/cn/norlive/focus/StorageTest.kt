package cn.norlive.focus

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.norlive.focus.data.*
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageTest {
    @Test fun migrateOnceAppendAndReload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FocusDatabase::class.java).build()
        try {
            val legacy = """{"settings":{"focusMinutes":40},"tasks":[{"id":"1","name":"A"}],"records":[{"taskId":"1","taskName":"A","startMillis":1000,"endMillis":61000,"durationSeconds":60}]}"""
            val repo = FocusRepository(db)
            val initial = repo.load { checkNotNull(BackupCodec.decode(legacy)) }
            assertEquals(40, initial.settings.focusMinutes)
            val next = initial.copy(tasks=initial.tasks.map { it.copy(category="开发") },
                records=initial.records + FocusRecord("1","A",62000,65000,3,
                    listOf(FocusSpan(62000,65000)),"开发",true))
            repo.save(initial,next)
            val restored = FocusRepository(db).load { error("Repeated migration") }
            assertEquals(next,restored)
            assertEquals(2,db.dao().sessions().size)
        } finally { db.close() }
    }
}
