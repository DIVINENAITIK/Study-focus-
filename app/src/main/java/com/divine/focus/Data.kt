package com.divine.focus

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

val Context.prefs by preferencesDataStore("settings")
fun Preferences.value(name: String, fallback: String = "") = this[stringPreferencesKey(name)] ?: fallback
fun Preferences.yes(name: String) = value(name) == "true"
fun Preferences.list(name: String, fallback: String = "") =
    value(name,fallback).split(',').map { it.trim() }.filter { it.isNotBlank() }.distinct()
fun tick() = SystemClock.elapsedRealtime()
fun Context.boot() = Settings.Global.getInt(contentResolver,Settings.Global.BOOT_COUNT,-1)

@Entity
data class Entry(@PrimaryKey val id: Long, val subject: String, val end: Long,
                 val ms: Long, val complete: Boolean, val attempts: Int)
@Entity
data class Plan(@PrimaryKey val id: Int, val subject: String, val time: String,
                val days: String, val minutes: Int, val rest: Int, val profile: String,
                val lead: Int, val enabled: Boolean = true) : java.io.Serializable

@Entity
data class Active(@PrimaryKey val key: Int = 1, @Embedded val session: Session)

@Dao
interface Records {
    @Query("SELECT * FROM Entry ORDER BY end DESC") fun history(): Flow<List<Entry>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun log(entry: Entry)
    @Query("SELECT * FROM Plan ORDER BY time") fun plans(): Flow<List<Plan>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(plan: Plan)
    @Delete suspend fun remove(plan: Plan)
    @Query("SELECT * FROM Active LIMIT 1") fun active(): Flow<Active?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun set(active: Active)
    @Query("DELETE FROM Active") suspend fun clear()
}

@Database(entities = [Entry::class, Plan::class, Active::class],version = 1,exportSchema = false)
abstract class Journal : RoomDatabase() {
    abstract fun records(): Records
    companion object {
        private var instance: Journal? = null
        @Synchronized fun db(c: Context) = instance ?: Room.databaseBuilder(
            c.applicationContext,Journal::class.java,"journal.db").build().also { instance = it }
    }
}

class StudyModel(app: Application) : AndroidViewModel(app) {
    private val records = Journal.db(app).records()
    val preferences = app.prefs.data.stateIn(viewModelScope,SharingStarted.Eagerly,null)
    val history = records.history().stateIn(viewModelScope,SharingStarted.Eagerly,emptyList())
    val plans = records.plans().stateIn(viewModelScope,SharingStarted.Eagerly,emptyList())
    val active = records.active().map { it?.session }.stateIn(viewModelScope,SharingStarted.Eagerly,null)
    fun put(name: String, value: String) {
        viewModelScope.launch { getApplication<Application>().prefs.edit { it[stringPreferencesKey(name)] = value } }
    }
    fun save(plan: Plan, delete: Boolean = false) {
        viewModelScope.launch {
            if (delete) records.remove(plan) else records.save(plan)
            schedule(getApplication(),plan.copy(enabled = !delete && plan.enabled))
        }
    }
    fun start(subject: String, minutes: Int, rest: Int, mode: String, profile: String, rounds: Int) {
        val c = getApplication<Application>()
        val p = preferences.value ?: return
        val session = Session(System.currentTimeMillis(), c.boot(), subject,
            if (mode == "Stopwatch") 0L else minutes * 60000L,
            if (mode == "Stopwatch") 0L else rest * 60000L,
            mode, profile, tick(), rounds = if (mode == "Pomodoro") rounds else 1,
            strict = p.yes("strict"), dnd = p.yes("dnd"), calls = p.yes("calls"), voip = p.yes("voip"))
        command(c,"start",session)
    }
}
