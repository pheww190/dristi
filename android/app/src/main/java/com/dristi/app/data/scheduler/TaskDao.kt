package com.dristi.app.data.scheduler

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    // AI Scheduled Tasks
    @Query("SELECT * FROM scheduled_tasks ORDER BY enabled DESC, nextRunAt ASC")
    fun observeScheduledTasks(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE enabled = 1 ORDER BY nextRunAt ASC")
    suspend fun getEnabledScheduledTasks(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks ORDER BY nextRunAt ASC")
    suspend fun getAllScheduledTasks(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id LIMIT 1")
    suspend fun getScheduledTask(id: String): ScheduledTaskEntity?

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id LIMIT 1")
    fun observeScheduledTask(id: String): Flow<ScheduledTaskEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScheduledTask(task: ScheduledTaskEntity)

    @Update
    suspend fun updateScheduledTask(task: ScheduledTaskEntity)

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun deleteScheduledTask(id: String)

    // Offline Device Tasks
    @Query("SELECT * FROM offline_tasks ORDER BY enabled DESC, nextRunAt ASC")
    fun observeOfflineTasks(): Flow<List<OfflineTaskEntity>>

    @Query("SELECT * FROM offline_tasks WHERE enabled = 1 ORDER BY nextRunAt ASC")
    suspend fun getEnabledOfflineTasks(): List<OfflineTaskEntity>

    @Query("SELECT * FROM offline_tasks ORDER BY nextRunAt ASC")
    suspend fun getAllOfflineTasks(): List<OfflineTaskEntity>

    @Query("SELECT * FROM offline_tasks WHERE id = :id LIMIT 1")
    suspend fun getOfflineTask(id: String): OfflineTaskEntity?

    @Query("SELECT * FROM offline_tasks WHERE id = :id LIMIT 1")
    fun observeOfflineTask(id: String): Flow<OfflineTaskEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOfflineTask(task: OfflineTaskEntity)

    @Update
    suspend fun updateOfflineTask(task: OfflineTaskEntity)

    @Query("DELETE FROM offline_tasks WHERE id = :id")
    suspend fun deleteOfflineTask(id: String)

    // Run history
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: TaskRunEntity)

    @Query("SELECT * FROM task_runs WHERE taskId = :taskId ORDER BY startedAt DESC LIMIT :limit")
    fun observeRunsForTask(taskId: String, limit: Int = 20): Flow<List<TaskRunEntity>>

    @Query("DELETE FROM task_runs WHERE taskId = :taskId")
    suspend fun deleteRunsForTask(taskId: String)
}
