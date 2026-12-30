package com.chemscanner.omniscient.marrow.data.dao

import androidx.room.*
import com.chemscanner.omniscient.marrow.repository.SystemEvent
import kotlinx.coroutines.flow.Flow

@Dao
interface SystemEventDao {
    @Query("SELECT * FROM system_events ORDER BY timestamp DESC")
    fun getAllEvents(): Flow<List<SystemEvent>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: SystemEvent)

    @Query("DELETE FROM system_events")
    suspend fun deleteAll()

    @Query("SELECT * FROM system_events WHERE importance >= :minImportance ORDER BY timestamp DESC LIMIT 50")
    fun getHighImportanceEvents(minImportance: Int): Flow<List<SystemEvent>>
}
