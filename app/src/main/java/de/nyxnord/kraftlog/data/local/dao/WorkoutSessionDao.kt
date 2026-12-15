package de.nyxnord.kraftlog.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import de.nyxnord.kraftlog.data.local.entity.WorkoutSession
import de.nyxnord.kraftlog.data.local.entity.WorkoutSet
import de.nyxnord.kraftlog.data.local.relation.WorkoutSessionWithSets
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutSessionDao {

    @Query("SELECT * FROM workout_sessions ORDER BY startedAt DESC")
    fun getAllSessions(): Flow<List<WorkoutSession>>

    /** Sessions started but not yet finished or discarded, newest first. */
    @Query("SELECT * FROM workout_sessions WHERE finishedAt IS NULL ORDER BY startedAt DESC")
    fun getUnfinishedSessions(): Flow<List<WorkoutSession>>

    /** The newest unfinished session of [sessionType], to resume instead of starting another. */
    @Query("SELECT * FROM workout_sessions WHERE finishedAt IS NULL AND sessionType = :sessionType ORDER BY startedAt DESC LIMIT 1")
    suspend fun getUnfinishedSessionOfType(sessionType: String): WorkoutSession?

    @Query("SELECT * FROM workout_sets WHERE sessionId = :sessionId ORDER BY exerciseName, setNumber")
    suspend fun getSetsForSessionList(sessionId: Long): List<WorkoutSet>

    @Transaction
    @Query("SELECT * FROM workout_sessions WHERE id = :id")
    fun getSessionWithSets(id: Long): Flow<WorkoutSessionWithSets?>

    @Query("SELECT * FROM workout_sessions WHERE finishedAt IS NOT NULL ORDER BY finishedAt DESC LIMIT 1")
    suspend fun getLastFinishedSession(): WorkoutSession?

    @Query("SELECT * FROM workout_sessions WHERE finishedAt IS NOT NULL ORDER BY finishedAt DESC")
    suspend fun getFinishedSessionsList(): List<WorkoutSession>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: WorkoutSession): Long

    @Query("UPDATE workout_sessions SET finishedAt = :finishedAt WHERE id = :id")
    suspend fun finishSession(id: Long, finishedAt: Long)

    @Delete
    suspend fun deleteSession(session: WorkoutSession)

    @Query("DELETE FROM workout_sessions WHERE id = :id")
    suspend fun deleteSessionById(id: Long)

    // WorkoutSet operations

    @Query("SELECT * FROM workout_sets WHERE exerciseId = :exerciseId ORDER BY loggedAt DESC")
    fun getSetsForExercise(exerciseId: Long): Flow<List<WorkoutSet>>

    @Query("""
        SELECT ws.* FROM workout_sets ws
        WHERE ws.exerciseId = :exerciseId
        AND ws.sessionId = (
            SELECT ws2.sessionId FROM workout_sets ws2
            INNER JOIN workout_sessions s ON ws2.sessionId = s.id
            WHERE ws2.exerciseId = :exerciseId
            AND ws2.sessionId != :excludeSessionId
            AND s.finishedAt IS NOT NULL
            ORDER BY ws2.loggedAt DESC
            LIMIT 1
        )
        ORDER BY ws.setNumber ASC
    """)
    suspend fun getLastSessionSetsForExercise(exerciseId: Long, excludeSessionId: Long): List<WorkoutSet>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSet(workoutSet: WorkoutSet): Long

    @Query("DELETE FROM workout_sets WHERE id = :id")
    suspend fun deleteSetById(id: Long)

    /** Sets of finished sessions only: an in-progress workout is not history yet. */
    @Query("""
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_sessions s ON ws.sessionId = s.id
        WHERE s.finishedAt IS NOT NULL
    """)
    fun getFinishedSets(): Flow<List<WorkoutSet>>
}
