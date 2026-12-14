package de.nyxnord.kraftlog.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import de.nyxnord.kraftlog.data.local.entity.MuscleGroup
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Simulates an app update for every released database version: builds the database file
 * exactly as that release created it (DDL + identity hash from [ReleasedSchemas]), fills
 * every table with user data, then opens it through the production builder and reads the
 * data back through the DAOs. Fails if an update would crash on open or lose a row.
 */
@RunWith(RobolectricTestRunner::class)
class UpgradeKeepsDataTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbName = "upgrade-test.db"

    @After
    fun teardown() {
        context.deleteDatabase(dbName)
    }

    @Test fun `update from v1 keeps data`() = upgradeFrom(1)
    @Test fun `update from v2 keeps data`() = upgradeFrom(2)
    @Test fun `update from v3 keeps data`() = upgradeFrom(3)
    @Test fun `update from v4 keeps data`() = upgradeFrom(4)
    @Test fun `update from v5 keeps data`() = upgradeFrom(5)

    private fun upgradeFrom(version: Int) {
        val schema = ReleasedSchemas.all.single { it.version == version }
        createReleasedDatabase(schema) { db -> insertUserData(db, version) }

        val database = KraftLogDatabase.builder(context, dbName).allowMainThreadQueries().build()
        try {
            runBlocking { assertUserData(database, version) }
        } finally {
            database.close()
        }
    }

    /** Writes the file the way Room did on first launch of that release. */
    private fun createReleasedDatabase(
        schema: ReleasedSchemas.Schema,
        fill: (SupportSQLiteDatabase) -> Unit,
    ) {
        context.deleteDatabase(dbName)
        context.getDatabasePath(dbName).parentFile?.mkdirs()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(schema.version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    schema.ddl.forEach(db::execSQL)
                    db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                    db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '${schema.identityHash}')")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                    error("fresh file expected")
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        fill(helper.writableDatabase)
        helper.close()
    }

    private fun insertUserData(db: SupportSQLiteDatabase, version: Int) {
        db.execSQL("""INSERT INTO exercises (id, name, category, primaryMuscles, secondaryMuscles, instructions, isCustom, createdAt)
            VALUES (500, 'My Press', 'STRENGTH', 'CHEST,TRICEPS', 'SHOULDERS', 'slow', 1, 111)""")
        db.execSQL("INSERT INTO routines (id, name, description, createdAt, lastUsedAt) VALUES (70, 'Push Day', 'mine', 222, 333)")
        val perSetCols = when {
            version >= 3 -> ", targetWeightsPerSet, targetRepsPerSet"
            version == 2 -> ", targetWeightsPerSet"
            else -> ""
        }
        val perSetVals = when {
            version >= 3 -> ", '60,65,70', '10,8,6'"
            version == 2 -> ", '60,65,70'"
            else -> ""
        }
        db.execSQL("""INSERT INTO routine_exercises (routineId, exerciseId, orderIndex, targetSets, targetReps, targetWeightKg, restSeconds, notes$perSetCols)
            VALUES (70, 500, 0, 3, 10, 62.5, 120, 'elbows in'$perSetVals)""")
        val typeCol = if (version >= 4) ", sessionType" else ""
        db.execSQL("INSERT INTO workout_sessions (id, routineId, name, startedAt, finishedAt, notes$typeCol) VALUES (9, 70, 'Push Day', 1000, 5000, 'good'${if (version >= 4) ", 'STRENGTH'" else ""})")
        db.execSQL("""INSERT INTO workout_sets (id, sessionId, exerciseId, exerciseName, setNumber, reps, weightKg, isBodyweight, rpe, loggedAt)
            VALUES (1, 9, 500, 'My Press', 1, 10, 60.0, 0, 8.5, 2000), (2, 9, 500, 'My Press', 2, 8, 65.0, 0, NULL, 3000)""")
        if (version >= 4) {
            db.execSQL("INSERT INTO workout_sessions (id, routineId, name, startedAt, finishedAt, notes, sessionType) VALUES (10, NULL, 'Run', 6000, 7000, '', 'RUNNING')")
            db.execSQL("INSERT INTO running_entries (id, sessionId, distanceKm, durationSeconds) VALUES (1, 10, 5.5, 1800)")
            db.execSQL("INSERT INTO workout_sessions (id, routineId, name, startedAt, finishedAt, notes, sessionType) VALUES (11, NULL, 'Boulder', 8000, 9000, '', 'BOULDERING')")
            db.execSQL("INSERT INTO bouldering_routes (id, sessionId, grade, isCompleted) VALUES (1, 11, '6A', 1), (2, 11, '6B', 0)")
        }
        if (version >= 5) {
            db.execSQL("INSERT INTO body_weight_entries (id, date, weightKg) VALUES (1, 1700000000000, 82.5), (2, 1700100000000, 82.1)")
        }
    }

    private suspend fun assertUserData(db: KraftLogDatabase, version: Int) {
        val exercise = db.exerciseDao().getExerciseById(500)
        assertNotNull("custom exercise lost", exercise)
        assertEquals("My Press", exercise!!.name)
        assertEquals(listOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS), exercise.primaryMuscles)
        assertEquals("slow", exercise.instructions)
        assertEquals(true, exercise.isCustom)

        val routine = db.routineDao().getAllRoutinesWithExerciseDetails().first().single { it.routine.id == 70L }
        assertEquals("Push Day", routine.routine.name)
        val re = routine.exerciseDetails.single().routineExercise
        assertEquals(3, re.targetSets)
        assertEquals(62.5f, re.targetWeightKg)
        assertEquals("elbows in", re.notes)
        assertEquals(if (version >= 2) "60,65,70" else "", re.targetWeightsPerSet)
        assertEquals(if (version >= 3) "10,8,6" else "", re.targetRepsPerSet)

        val sessions = db.workoutSessionDao().getFinishedSessionsList().associateBy { it.id }
        assertEquals("good", sessions.getValue(9).notes)
        assertEquals("STRENGTH", sessions.getValue(9).sessionType)
        val sets = db.workoutSessionDao().getSetsForSessionList(9).sortedBy { it.setNumber }
        assertEquals(listOf(10, 8), sets.map { it.reps })
        assertEquals(listOf(60f, 65f), sets.map { it.weightKg })
        assertEquals(8.5f, sets[0].rpe)

        if (version >= 4) {
            assertEquals("RUNNING", sessions.getValue(10).sessionType)
            assertEquals(5.5f, db.alternativeWorkoutDao().getRunningEntrySync(10)!!.distanceKm)
            assertEquals(listOf("6A", "6B"), db.alternativeWorkoutDao().getBoulderingRoutesSync(11).map { it.description }.sorted())
        }

        val weights = db.bodyWeightDao().getAll().first()
        assertEquals(if (version >= 5) listOf(82.5f, 82.1f) else emptyList<Float>(),
            weights.sortedBy { it.date }.map { it.weightKg })
        // A new row must still be insertable after the upgrade.
        db.openHelper.writableDatabase.execSQL("INSERT INTO body_weight_entries (date, weightKg) VALUES (1, 80.0)")
    }
}
