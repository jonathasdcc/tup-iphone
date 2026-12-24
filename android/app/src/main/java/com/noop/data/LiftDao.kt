package com.noop.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/** Reads and writes for the strength log tables in [LiftProgramRow] and friends. */
@Dao
interface LiftDao {
    @Query("SELECT * FROM liftProgram WHERE deviceId = :deviceId")
    suspend fun programs(deviceId: String): List<LiftProgramRow>

    @Query("SELECT * FROM liftProgramItem WHERE deviceId = :deviceId ORDER BY programId, ord")
    suspend fun programItems(deviceId: String): List<LiftProgramItemRow>

    @Query("SELECT * FROM liftSession WHERE deviceId = :deviceId ORDER BY startTs DESC")
    suspend fun sessions(deviceId: String): List<LiftSessionRow>

    @Query("SELECT * FROM liftSet WHERE deviceId = :deviceId ORDER BY sessionId, ord")
    suspend fun sets(deviceId: String): List<LiftSetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putProgram(row: LiftProgramRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putProgramItems(rows: List<LiftProgramItemRow>)

    @Query("DELETE FROM liftProgramItem WHERE programId = :programId")
    suspend fun clearProgramItems(programId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSession(row: LiftSessionRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSets(rows: List<LiftSetEntity>)

    @Query("DELETE FROM liftSet WHERE sessionId = :sessionId")
    suspend fun clearSets(sessionId: String)

    @Query("DELETE FROM liftSession WHERE id = :sessionId")
    suspend fun clearSession(sessionId: String)

    @Transaction
    suspend fun saveProgram(row: LiftProgramRow, items: List<LiftProgramItemRow>) {
        putProgram(row)
        clearProgramItems(row.id)
        putProgramItems(items)
    }

    @Transaction
    suspend fun saveSession(row: LiftSessionRow, sets: List<LiftSetEntity>) {
        putSession(row)
        clearSets(row.id)
        putSets(sets)
    }

    @Transaction
    suspend fun deleteSession(id: String) {
        clearSets(id)
        clearSession(id)
    }
}
