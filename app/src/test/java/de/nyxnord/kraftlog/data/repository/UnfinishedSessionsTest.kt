package de.nyxnord.kraftlog.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.nyxnord.kraftlog.data.local.KraftLogDatabase
import de.nyxnord.kraftlog.data.local.entity.SessionType
import de.nyxnord.kraftlog.data.local.entity.WorkoutSession
import de.nyxnord.kraftlog.data.local.entity.WorkoutSet
import de.nyxnord.kraftlog.ui.routines.RoutinesViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UnfinishedSessionsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, KraftLogDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val workoutRepo = WorkoutRepository(db.workoutSessionDao())
    private val hour = 3_600_000L

    @After
    fun teardown() = db.close()

    private suspend fun insertUnfinished(type: SessionType, startedAt: Long) =
        workoutRepo.insertSession(
            WorkoutSession(name = type.name, sessionType = type.name, startedAt = startedAt)
        )

    @Test
    fun `a leftover run does not hide the unfinished strength workout`() = runBlocking {
        val strengthId = insertUnfinished(SessionType.STRENGTH, System.currentTimeMillis() - hour)
        insertUnfinished(SessionType.RUNNING, System.currentTimeMillis())

        // Before, "the newest unfinished session" was the run, so the strength workout was
        // never resumed and a second one was started.
        val resumed = workoutRepo.resumableSession(SessionType.STRENGTH.name) { true }
        assertEquals(strengthId, resumed?.id)
    }

    @Test
    fun `a stale empty session is deleted instead of resumed`() = runBlocking {
        val staleId = insertUnfinished(SessionType.RUNNING, System.currentTimeMillis() - 48 * hour)

        assertNull(workoutRepo.resumableSession(SessionType.RUNNING.name) { false })
        assertTrue(workoutRepo.getUnfinishedSessions().first().none { it.id == staleId })
    }

    @Test
    fun `a stale session with data is kept and resumed`() = runBlocking {
        val staleId = insertUnfinished(SessionType.BOULDERING, System.currentTimeMillis() - 48 * hour)

        assertEquals(staleId, workoutRepo.resumableSession(SessionType.BOULDERING.name) { true }?.id)
    }

    @Test
    fun `lifetime sets leave out the workout in progress`() = runBlocking {
        val exerciseId = db.exerciseDao().insertExercise(
            de.nyxnord.kraftlog.data.local.entity.Exercise(
                name = "Press",
                category = de.nyxnord.kraftlog.data.local.entity.ExerciseCategory.STRENGTH,
                primaryMuscles = emptyList()
            )
        )
        val finished = workoutRepo.insertSession(
            WorkoutSession(name = "Done", startedAt = 1, finishedAt = 2)
        )
        val inProgress = insertUnfinished(SessionType.STRENGTH, System.currentTimeMillis())
        for (session in listOf(finished, inProgress)) {
            workoutRepo.insertSet(
                WorkoutSet(sessionId = session, exerciseId = exerciseId, exerciseName = "Press",
                    setNumber = 1, reps = 5, weightKg = 100f)
            )
        }

        assertEquals(listOf(finished), workoutRepo.getFinishedSets().first().map { it.sessionId })
    }

    @Test
    fun `a malformed routine file imports nothing`() = runBlocking {
        val routineRepo = RoutineRepository(db.routineDao())
        val exerciseRepo = ExerciseRepository(db.exerciseDao())
        val vm = RoutinesViewModel(routineRepo)
        // The second exercise has no name: the routine used to be created anyway, empty.
        val json = """{"name":"Push","exercises":[{"exerciseName":"Press"},{"targetSets":3}]}"""

        assertFalse(vm.importRoutineFromJson(json, exerciseRepo))
        assertTrue(routineRepo.getAllRoutinesWithExerciseDetails().first().isEmpty())
    }

    @Test
    fun `an exercise listed twice in a routine file is imported once`() = runBlocking {
        val routineRepo = RoutineRepository(db.routineDao())
        val exerciseRepo = ExerciseRepository(db.exerciseDao())
        val vm = RoutinesViewModel(routineRepo)
        val json = """{"name":"Push","exercises":[
            {"exerciseName":"Press","targetSets":3},
            {"exerciseName":"Fly"},
            {"exerciseName":"press","targetSets":5}]}"""

        assertTrue(vm.importRoutineFromJson(json, exerciseRepo))
        val routine = routineRepo.getAllRoutinesWithExerciseDetails().first().single()
        assertEquals(listOf("Press", "Fly"), routine.exerciseDetails.map { it.exercise.name })
        assertEquals(3, routine.exerciseDetails.first().routineExercise.targetSets)
    }
}
