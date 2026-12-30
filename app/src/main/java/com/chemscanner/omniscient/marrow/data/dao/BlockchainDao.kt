package com.chemscanner.omniscient.marrow.data.dao

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "blockchain_ledger")
data class BlockchainEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionHash: String,
    val payload: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface BlockchainDao {
    @Query("SELECT * FROM blockchain_ledger ORDER BY timestamp DESC")
    fun getLedger(): Flow<List<BlockchainEntry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: BlockchainEntry)
}
