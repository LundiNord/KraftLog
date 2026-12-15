package de.nyxnord.kraftlog.data.repository

import de.nyxnord.kraftlog.data.local.dao.WorkoutSessionDao
import de.nyxnord.kraftlog.data.local.entity.WorkoutSession
import de.nyxnord.kraftlog.data.local.entity.WorkoutSet
import de.nyxnord.kraftlog.data.local.relation.WorkoutSessionWithSets
import kotlinx.coroutines.flow.Flow

class WorkoutRepository(private val dao: WorkoutSessionDao) {

    fun getAllSessions(): Flow<List<WorkoutSession>> = dao.getAllSessions()

    fun getUnfinishedSessions(): Flow<List<WorkoutSession>> = dao.getUnfinishedSessions()

    /**
     * The unfinished session of [sessionType] to resume, or null to start a new one.
     * A stale session (older than [STALE_AFTER_MS]) with nothing recorded is deleted rather
     * than resumed: earlier versions left one behind every time a run or bouldering screen
     * was closed with the back button, and resuming those would show a days-long timer.
     */
    suspend fun resumableSession(
        sessionType: String,
        hasData: suspend (WorkoutSession) -> Boolean
    ): WorkoutSession? {
        val session = dao.getUnfinishedSessionOfType(sessionType) ?: return null
        val stale = System.currentTimeMillis() - session.startedAt > STALE_AFTER_MS
        if (stale && !hasData(session)) {
            dao.deleteSessionById(session.id)
            return resumableSession(sessionType, hasData)
        }
        return session
    }

    fun getSessionWithSets(id: Long): Flow<WorkoutSessionWithSets?> = dao.getSessionWithSets(id)

    fun getFinishedSets(): Flow<List<WorkoutSet>> = dao.getFinishedSets()

    suspend fun getFinishedSessionsList(): List<WorkoutSession> = dao.getFinishedSessionsList()

    suspend fun getSetsForSessionList(sessionId: Long): List<WorkoutSet> = dao.getSetsForSessionList(sessionId)

    fun getSetsForExercise(exerciseId: Long): Flow<List<WorkoutSet>> = dao.getSetsForExercise(exerciseId)

    suspend fun insertSession(session: WorkoutSession): Long = dao.insertSession(session)

    suspend fun finishSession(id: Long) = dao.finishSession(id, System.currentTimeMillis())

    suspend fun deleteSession(session: WorkoutSession) = dao.deleteSession(session)

    suspend fun deleteSessionById(id: Long) = dao.deleteSessionById(id)

    suspend fun getLastSessionSetsForExercise(exerciseId: Long, excludeSessionId: Long): List<WorkoutSet> =
        dao.getLastSessionSetsForExercise(exerciseId, excludeSessionId)

    suspend fun insertSet(workoutSet: WorkoutSet): Long = dao.insertSet(workoutSet)

    suspend fun deleteSetById(id: Long) = dao.deleteSetById(id)

    private companion object {
        const val STALE_AFTER_MS = 12L * 60 * 60 * 1000
    }
}
