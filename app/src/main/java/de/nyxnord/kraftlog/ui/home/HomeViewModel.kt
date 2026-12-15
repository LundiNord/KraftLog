package de.nyxnord.kraftlog.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.nyxnord.kraftlog.data.local.entity.WorkoutSession
import de.nyxnord.kraftlog.data.repository.RoutineRepository
import de.nyxnord.kraftlog.data.repository.WorkoutRepository
import de.nyxnord.kraftlog.data.local.relation.RoutineWithExerciseDetails
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import de.nyxnord.kraftlog.ui.common.periodStartMillis
import java.util.Calendar

data class HomeUiState(
    val routines: List<RoutineWithExerciseDetails> = emptyList(),
    val weeklySessions: Int = 0,
    val monthlySessions: Int = 0,
    val yearlySessions: Int = 0,
    /** Unfinished sessions, newest first, so any of them can be resumed. */
    val activeSessions: List<WorkoutSession> = emptyList()
)

class HomeViewModel(
    routineRepo: RoutineRepository,
    workoutRepo: WorkoutRepository
) : ViewModel() {

    val uiState: StateFlow<HomeUiState> = combine(
        routineRepo.getAllRoutinesWithExerciseDetails(),
        workoutRepo.getAllSessions(),
        workoutRepo.getUnfinishedSessions()
    ) { routines, allSessions, unfinished ->
        val finished = allSessions.filter { it.finishedAt != null }
        val weekStart = periodStartMillis(Calendar.DAY_OF_WEEK)
        val monthStart = periodStartMillis(Calendar.DAY_OF_MONTH)
        val yearStart = periodStartMillis(Calendar.DAY_OF_YEAR)
        HomeUiState(
            routines = routines,
            weeklySessions = finished.count { it.startedAt >= weekStart },
            monthlySessions = finished.count { it.startedAt >= monthStart },
            yearlySessions = finished.count { it.startedAt >= yearStart },
            activeSessions = unfinished
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    companion object {
        fun factory(routineRepo: RoutineRepository, workoutRepo: WorkoutRepository) =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    HomeViewModel(routineRepo, workoutRepo) as T
            }
    }
}
