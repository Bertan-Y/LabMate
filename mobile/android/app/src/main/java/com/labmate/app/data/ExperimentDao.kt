package com.labmate.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ExperimentDao {
    @Query("SELECT * FROM experiments ORDER BY date DESC")
    suspend fun getAll(): List<ExperimentEntity>

    @Query("SELECT * FROM experiments WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ExperimentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ExperimentEntity)

    @Query("DELETE FROM experiments WHERE id = :id")
    suspend fun deleteById(id: String)
}
