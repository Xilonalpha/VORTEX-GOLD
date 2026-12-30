package com.chemscanner.omniscient.marrow.data

import androidx.room.Database
import androidx.room.RoomDatabase
import com.chemscanner.omniscient.marrow.data.dao.SystemEventDao
import com.chemscanner.omniscient.marrow.data.dao.BlockchainDao
import com.chemscanner.omniscient.marrow.data.dao.BlockchainEntry
import com.chemscanner.omniscient.marrow.repository.SystemEvent

@Database(
    entities = [SystemEvent::class, BlockchainEntry::class],
    version = 1,
    exportSchema = false
)
abstract class MarrowDatabase : RoomDatabase() {
    abstract fun systemEventDao(): SystemEventDao
    abstract fun blockchainDao(): BlockchainDao
}
