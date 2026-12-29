package app.mctoolha.crp.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

data class PinEntity(
    val id: Long = 0,
    val seed: Long,
    val dim: Int,
    val name: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val category: String = "point",
    val createdAt: Long = System.currentTimeMillis()
)

class PinDao(private val dbHelper: AppDatabase) {
    private val lock = Any()
    private var loaded = false
    private val allPinsFlow = MutableStateFlow<List<PinEntity>>(emptyList())

    fun ensureLoaded() {
        synchronized(lock) {
            if (!loaded) {
                refreshLocked()
                loaded = true
            }
        }
    }

    private fun refreshLocked() {
        val list = mutableListOf<PinEntity>()
        val db = dbHelper.readableDatabase
        db.query(
            "pins",
            null,
            null,
            null,
            null,
            null,
            "created_at DESC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    PinEntity(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        seed = c.getLong(c.getColumnIndexOrThrow("seed")),
                        dim = c.getInt(c.getColumnIndexOrThrow("dim")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        x = c.getInt(c.getColumnIndexOrThrow("x")),
                        y = c.getInt(c.getColumnIndexOrThrow("y")),
                        z = c.getInt(c.getColumnIndexOrThrow("z")),
                        category = c.getString(c.getColumnIndexOrThrow("category")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        allPinsFlow.value = list
    }

    fun observePins(seed: Long, dim: Int): Flow<List<PinEntity>> =
        allPinsFlow.map { list -> list.filter { it.seed == seed && it.dim == dim } }

    fun observeAllPins(): Flow<List<PinEntity>> = allPinsFlow

    fun insertPin(pin: PinEntity): Long = synchronized(lock) {
        val cv = ContentValues().apply {
            put("seed", pin.seed)
            put("dim", pin.dim)
            put("name", pin.name)
            put("x", pin.x)
            put("y", pin.y)
            put("z", pin.z)
            put("category", pin.category)
            put("created_at", pin.createdAt)
        }
        val id = dbHelper.writableDatabase.insert("pins", null, cv)
        refreshLocked()
        loaded = true
        id
    }

    fun deletePin(pin: PinEntity) = deletePinById(pin.id)

    fun deletePinById(id: Long) = synchronized(lock) {
        dbHelper.writableDatabase.delete("pins", "id = ?", arrayOf(id.toString()))
        refreshLocked()
        loaded = true
    }

    fun deletePinAt(seed: Long, dim: Int, x: Int, z: Int) = synchronized(lock) {
        dbHelper.writableDatabase.delete(
            "pins",
            "seed = ? AND dim = ? AND x = ? AND z = ?",
            arrayOf(seed.toString(), dim.toString(), x.toString(), z.toString())
        )
        refreshLocked()
        loaded = true
    }

    fun renamePin(id: Long, newName: String) = synchronized(lock) {
        val cv = ContentValues().apply { put("name", newName) }
        dbHelper.writableDatabase.update("pins", cv, "id = ?", arrayOf(id.toString()))
        refreshLocked()
        loaded = true
    }
}

class AppDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "mcastra_offline.db", null, 1) {

    private val dao: PinDao by lazy { PinDao(this) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS pins (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                seed INTEGER NOT NULL,
                dim INTEGER NOT NULL,
                name TEXT NOT NULL,
                x INTEGER NOT NULL,
                y INTEGER NOT NULL,
                z INTEGER NOT NULL,
                category TEXT NOT NULL DEFAULT 'point',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun pinDao(): PinDao = dao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppDatabase(context).also { INSTANCE = it }
            }
    }
}
