package de.nyxnord.kraftlog

import android.app.Application
import android.util.Log
import androidx.glance.appwidget.updateAll
import de.nyxnord.kraftlog.data.local.KraftLogDatabase
import de.nyxnord.kraftlog.data.preferences.AppPreferences
import de.nyxnord.kraftlog.data.preferences.ReminderPreferences
import de.nyxnord.kraftlog.data.repository.AlternativeWorkoutRepository
import de.nyxnord.kraftlog.data.repository.BodyWeightRepository
import de.nyxnord.kraftlog.data.repository.ExerciseRepository
import de.nyxnord.kraftlog.data.repository.RoutineRepository
import de.nyxnord.kraftlog.data.repository.WorkoutRepository
import de.nyxnord.kraftlog.notification.ReminderScheduler
import de.nyxnord.kraftlog.widget.KraftLogWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class KraftLogApplication : Application() {

    val database by lazy { KraftLogDatabase.getInstance(this) }

    val exerciseRepository by lazy { ExerciseRepository(database.exerciseDao()) }
    val routineRepository by lazy { RoutineRepository(database.routineDao()) }
    val workoutRepository by lazy { WorkoutRepository(database.workoutSessionDao()) }
    val alternativeWorkoutRepository by lazy { AlternativeWorkoutRepository(database.alternativeWorkoutDao()) }
    val bodyWeightRepository by lazy { BodyWeightRepository(database.bodyWeightDao()) }
    val reminderPreferences by lazy { ReminderPreferences(this) }
    val appPreferences by lazy { AppPreferences(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        if (reminderPreferences.enabled && !appPreferences.weightOnlyMode.value) {
            ReminderScheduler.schedule(this)
        }
        keepWidgetInSync()
    }

    /**
     * The widget shows counts and the last finished session. Refresh it whenever the set of
     * finished sessions changes (a workout of any type finished, a session deleted, history
     * imported), instead of every screen having to remember to do it.
     */
    private fun keepWidgetInSync() {
        appScope.launch {
            workoutRepository.getAllSessions()
                .map { sessions -> sessions.filter { it.finishedAt != null }.map { it.id to it.finishedAt } }
                .distinctUntilChanged()
                .collect {
                    // A failed widget refresh must never take the app down.
                    try {
                        KraftLogWidget().updateAll(this@KraftLogApplication)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("KraftLog", "Widget refresh failed", e)
                    }
                }
        }
    }

    /**
     * Switches weight-only mode. Workout reminders are paused while it is on and
     * restored (if the user had them enabled) when it is turned off again.
     */
    fun setWeightOnlyMode(enabled: Boolean) {
        appPreferences.setWeightOnlyMode(enabled)
        if (enabled) {
            ReminderScheduler.cancel(this)
        } else if (reminderPreferences.enabled) {
            ReminderScheduler.schedule(this)
        }
    }
}
