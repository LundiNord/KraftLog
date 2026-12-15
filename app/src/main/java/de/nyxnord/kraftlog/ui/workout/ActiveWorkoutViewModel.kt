package de.nyxnord.kraftlog.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.nyxnord.kraftlog.data.local.entity.RoutineExercise
import de.nyxnord.kraftlog.data.local.entity.SessionType
import de.nyxnord.kraftlog.data.local.entity.WorkoutSession
import de.nyxnord.kraftlog.data.local.entity.WorkoutSet
import de.nyxnord.kraftlog.data.local.relation.RoutineExerciseWithExercise
import de.nyxnord.kraftlog.data.repository.RoutineRepository
import de.nyxnord.kraftlog.data.repository.WorkoutRepository
import de.nyxnord.kraftlog.ui.common.Format
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class LiveSet(
    val id: Long = 0,
    val setNumber: Int,
    val reps: String = "",
    val weight: String = "",
    val isBodyweight: Boolean = false,
    val isLogged: Boolean = false
)

data class LiveExercise(
    val exerciseId: Long,
    val exerciseName: String,
    val sets: List<LiveSet> = emptyList(),
    val restSeconds: Int = 60,
    val lastSets: List<WorkoutSet> = emptyList()
)

/**
 * A different routine was started while a strength workout is still unfinished. The user
 * decides whether to resume [unfinishedName] or discard it and start [requestedName].
 */
data class WorkoutConflict(val unfinishedName: String, val requestedName: String)

data class ActiveWorkoutUiState(
    val sessionId: Long = 0,
    val sessionName: String = "",
    val elapsedSeconds: Long = 0,
    val exercises: List<LiveExercise> = emptyList(),
    val isFinished: Boolean = false,
    val isDiscarded: Boolean = false,
    val isLoading: Boolean = true,
    val conflict: WorkoutConflict? = null,
    val restTimerSeconds: Int? = null,
    val restTimerDismissed: Boolean = false
)

class ActiveWorkoutViewModel(
    private val routineId: Long,
    private val routineRepo: RoutineRepository,
    private val workoutRepo: WorkoutRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ActiveWorkoutUiState())
    val uiState: StateFlow<ActiveWorkoutUiState> = _uiState.asStateFlow()

    private var restTimerJob: Job? = null

    // Serialises set inserts/deletes so a quick log → unlog → log sequence always sees
    // the row id written by the previous step (no orphaned or duplicate rows).
    private val setWriteMutex = Mutex()
    private var sessionStartMs: Long = System.currentTimeMillis()

    /** The unfinished session waiting on the user's [WorkoutConflict] decision. */
    private var conflictingSession: WorkoutSession? = null

    init {
        viewModelScope.launch {
            launch { runTimer() }
            initSession()
        }
    }

    private suspend fun initSession() {
        val existing = workoutRepo.resumableSession(SessionType.STRENGTH.name) {
            workoutRepo.getSetsForSessionList(it.id).isNotEmpty()
        }
        when {
            existing == null -> startNewSession()
            // Same routine, or no specific routine asked for (quick workout, resume banner)
            routineId == -1L || existing.routineId == routineId -> restoreSession(existing)
            else -> {
                // Starting routine B used to silently reopen routine A's workout.
                conflictingSession = existing
                val requestedName = routineRepo.getRoutineById(routineId)?.name ?: "Workout"
                _uiState.update {
                    it.copy(conflict = WorkoutConflict(existing.name, requestedName))
                }
            }
        }
    }

    /** Resolves a [WorkoutConflict] by continuing the unfinished workout. */
    fun resumeUnfinished() {
        val existing = conflictingSession ?: return
        conflictingSession = null
        _uiState.update { it.copy(conflict = null) }
        viewModelScope.launch { restoreSession(existing) }
    }

    /** Resolves a [WorkoutConflict] by deleting the unfinished workout and starting the requested one. */
    fun discardUnfinishedAndStart() {
        val existing = conflictingSession ?: return
        conflictingSession = null
        _uiState.update { it.copy(conflict = null) }
        viewModelScope.launch {
            workoutRepo.deleteSessionById(existing.id)
            startNewSession()
        }
    }

    private suspend fun loadRoutineExercises(id: Long): List<RoutineExerciseWithExercise>? =
        routineRepo.getRoutineWithExerciseDetails(id).first()?.exerciseDetails

    private suspend fun startNewSession() {
        val sessionName: String
        val routineExercises: List<RoutineExerciseWithExercise>?

        if (routineId != -1L) {
            sessionName = routineRepo.getRoutineById(routineId)?.name ?: "Workout"
            routineExercises = loadRoutineExercises(routineId)
            routineRepo.markRoutineUsed(routineId)
        } else {
            sessionName = "Ad-hoc Workout"
            routineExercises = null
        }

        sessionStartMs = System.currentTimeMillis()
        val sessionId = workoutRepo.insertSession(
            WorkoutSession(
                routineId = if (routineId == -1L) null else routineId,
                name = sessionName,
                startedAt = sessionStartMs,
                sessionType = SessionType.STRENGTH.name
            )
        )

        val exercises = routineExercises.orEmpty().map { item ->
            val lastSets = workoutRepo.getLastSessionSetsForExercise(item.exercise.id, sessionId)
            val re = item.routineExercise
            val totalSets = maxOf(re.targetSets, lastSets.maxOfOrNull { it.setNumber } ?: 0)
            LiveExercise(
                exerciseId = item.exercise.id,
                exerciseName = item.exercise.name,
                restSeconds = re.restSeconds,
                sets = (1..totalSets).map { templateSet(it, re, lastSets) },
                lastSets = lastSets
            )
        }

        _uiState.update {
            it.copy(
                sessionId = sessionId,
                sessionName = sessionName,
                exercises = exercises,
                isLoading = false
            )
        }
    }

    /**
     * An unlogged set slot, prefilled from the previous session's same set number, else the
     * routine's per-set target, else its single target.
     */
    private fun templateSet(setNumber: Int, re: RoutineExercise, lastSets: List<WorkoutSet>): LiveSet {
        val perSetWeights = SetPrefill.parsePerSetList(re.targetWeightsPerSet)
        val perSetReps = SetPrefill.parsePerSetList(re.targetRepsPerSet)
        return LiveSet(
            setNumber = setNumber,
            reps = SetPrefill.prefill(
                setNumber = setNumber,
                lastSets = lastSets,
                pick = { it.reps.toString() },
                perSetList = perSetReps,
                parse = { it.toIntOrNull()?.toString() },
                singleTarget = re.targetReps.toString(),
            ) ?: "",
            weight = SetPrefill.prefill(
                setNumber = setNumber,
                lastSets = lastSets,
                pick = { if (it.isBodyweight) "" else Format.weight(it.weightKg) },
                perSetList = perSetWeights,
                parse = { it.toFloatOrNull()?.let(Format::weight) },
                singleTarget = re.targetWeightKg?.let(Format::weight),
            ) ?: "",
            isBodyweight = lastSets.find { it.setNumber == setNumber }?.isBodyweight ?: false
        )
    }

    private suspend fun restoreSession(session: WorkoutSession) {
        sessionStartMs = session.startedAt
        val sets = workoutRepo.getSetsForSessionList(session.id)
        val loggedByExercise = sets.groupBy { it.exerciseId }

        // Load the routine template so all exercises and unlogged sets can be restored
        val routineExercises = session.routineId?.let { loadRoutineExercises(it) }.orEmpty()
        val routineExerciseIds = routineExercises.map { it.exercise.id }.toSet()

        val exercises = mutableListOf<LiveExercise>()

        // Routine exercises first (in order), including those with no logged sets yet
        for (routineItem in routineExercises) {
            val exerciseId = routineItem.exercise.id
            val re = routineItem.routineExercise
            val lastSets = workoutRepo.getLastSessionSetsForExercise(exerciseId, session.id)
            val loggedByNumber = loggedByExercise[exerciseId].orEmpty().associateBy { it.setNumber }
            val totalSets = maxOf(
                re.targetSets,
                lastSets.maxOfOrNull { it.setNumber } ?: 0,
                loggedByNumber.keys.maxOrNull() ?: 0
            )
            // Rebuild every set slot: logged sets from the DB, the rest from the template,
            // so a skipped set between two logged ones isn't lost on resume.
            exercises.add(
                LiveExercise(
                    exerciseId = exerciseId,
                    exerciseName = routineItem.exercise.name,
                    sets = (1..totalSets).map { setNum ->
                        loggedByNumber[setNum]?.let(::loggedLiveSet) ?: templateSet(setNum, re, lastSets)
                    },
                    restSeconds = re.restSeconds,
                    lastSets = lastSets
                )
            )
        }

        // Exercises added ad-hoc during the workout (logged but not in the routine),
        // in the order they were first logged. The DAO query sorts by name.
        val adHocExercises = loggedByExercise.entries
            .filter { it.key !in routineExerciseIds }
            .sortedBy { entry -> entry.value.minOf { it.loggedAt } }
        for ((exerciseId, exerciseSets) in adHocExercises) {
            exercises.add(
                LiveExercise(
                    exerciseId = exerciseId,
                    exerciseName = exerciseSets.first().exerciseName,
                    sets = exerciseSets.sortedBy { it.setNumber }.map(::loggedLiveSet),
                    lastSets = workoutRepo.getLastSessionSetsForExercise(exerciseId, session.id)
                )
            )
        }

        _uiState.update {
            it.copy(
                sessionId = session.id,
                sessionName = session.name,
                exercises = exercises,
                isLoading = false
            )
        }
    }

    private suspend fun runTimer() {
        while (true) {
            delay(1_000)
            _uiState.update { it.copy(elapsedSeconds = (System.currentTimeMillis() - sessionStartMs) / 1000L) }
        }
    }

    fun logSet(exerciseIndex: Int, setIndex: Int) {
        val state = _uiState.value
        val ex = state.exercises.getOrNull(exerciseIndex) ?: return
        val set = ex.sets.getOrNull(setIndex) ?: return
        // An empty or malformed field is not a measurement. Logging it as 0 wrote a fake
        // set into history, inflated the summary with zero-volume rows and poisoned the
        // "last session" prefill for the next workout — so refuse instead.
        if (!SetPrefill.isValidLog(set.reps, set.weight, set.isBodyweight)) return
        val reps = set.reps.toIntOrNull() ?: return
        val weight = when {
            set.isBodyweight -> 0f
            else -> set.weight.toFloatOrNull() ?: return
        }

        // Immediately mark as logged in the UI
        val updatedExercises = state.exercises.toMutableList()
        val updatedSets = ex.sets.toMutableList()
        updatedSets[setIndex] = set.copy(isLogged = true)
        updatedExercises[exerciseIndex] = ex.copy(sets = updatedSets)
        _uiState.update { it.copy(exercises = updatedExercises) }

        // Persist and store the returned row ID so a later unlog can delete the record.
        // The current id is read inside the lock, so an unlog that ran just before is respected.
        viewModelScope.launch {
            setWriteMutex.withLock {
                val currentId = _uiState.value.exercises
                    .getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex)?.id ?: set.id
                val insertedId = workoutRepo.insertSet(
                    WorkoutSet(
                        id = currentId,
                        sessionId = state.sessionId,
                        exerciseId = ex.exerciseId,
                        exerciseName = ex.exerciseName,
                        setNumber = set.setNumber,
                        reps = reps,
                        weightKg = weight,
                        isBodyweight = set.isBodyweight
                    )
                )
                updateSetId(exerciseIndex, setIndex, insertedId)
            }
        }

        val restSecs = ex.restSeconds
        val restStartMs = System.currentTimeMillis()
        restTimerJob?.cancel()
        restTimerJob = viewModelScope.launch {
            _uiState.update { it.copy(restTimerDismissed = false) }
            while (true) {
                val remaining = (restSecs - (System.currentTimeMillis() - restStartMs) / 1000L)
                    .coerceAtLeast(0L).toInt()
                _uiState.update { it.copy(restTimerSeconds = remaining) }
                if (remaining <= 0) break
                delay(1_000)
            }
            _uiState.update { it.copy(restTimerSeconds = null, restTimerDismissed = false) }
        }
    }

    fun unlogSet(exerciseIndex: Int, setIndex: Int) {
        val set = _uiState.value.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex)
            ?: return
        // UI first, matching logSet: the row disappears from the workout immediately.
        _uiState.update { state ->
            val exList = state.exercises.toMutableList()
            val ex = exList[exerciseIndex]
            val setList = ex.sets.toMutableList()
            setList[setIndex] = setList[setIndex].copy(isLogged = false)
            exList[exerciseIndex] = ex.copy(sets = setList)
            state.copy(exercises = exList)
        }
        // Remove the saved row too, otherwise an unlogged set still ends up in history and stats.
        viewModelScope.launch {
            setWriteMutex.withLock {
                val id = _uiState.value.exercises
                    .getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex)?.id ?: 0L
                if (id != 0L) {
                    workoutRepo.deleteSetById(id)
                    updateSetId(exerciseIndex, setIndex, 0L)
                }
            }
        }
    }

    private fun updateSetId(exerciseIndex: Int, setIndex: Int, id: Long) {
        _uiState.update { s ->
            val exList = s.exercises.toMutableList()
            val exItem = exList.getOrNull(exerciseIndex) ?: return@update s
            val setList = exItem.sets.toMutableList()
            if (setIndex !in setList.indices) return@update s
            setList[setIndex] = setList[setIndex].copy(id = id)
            exList[exerciseIndex] = exItem.copy(sets = setList)
            s.copy(exercises = exList)
        }
    }

    private fun loggedLiveSet(set: WorkoutSet) = LiveSet(
        id = set.id,
        setNumber = set.setNumber,
        reps = set.reps.toString(),
        weight = if (set.isBodyweight) "" else Format.weight(set.weightKg),
        isBodyweight = set.isBodyweight,
        isLogged = true
    )

    fun minimizeRestTimer() {
        _uiState.update { it.copy(restTimerDismissed = true) }
    }

    fun expandRestTimer() {
        _uiState.update { it.copy(restTimerDismissed = false) }
    }

    fun dismissRestTimer() {
        restTimerJob?.cancel()
        _uiState.update { it.copy(restTimerSeconds = null, restTimerDismissed = false) }
    }

    fun updateSetField(exerciseIndex: Int, setIndex: Int, reps: String? = null, weight: String? = null) {
        val state = _uiState.value
        val updatedExercises = state.exercises.toMutableList()
        val ex = updatedExercises[exerciseIndex]
        val updatedSets = ex.sets.toMutableList()
        val set = updatedSets[setIndex]
        updatedSets[setIndex] = set.copy(
            reps = reps ?: set.reps,
            weight = weight ?: set.weight
        )
        updatedExercises[exerciseIndex] = ex.copy(sets = updatedSets)
        _uiState.update { it.copy(exercises = updatedExercises) }
    }

    fun addSet(exerciseIndex: Int) {
        val state = _uiState.value
        val updatedExercises = state.exercises.toMutableList()
        val ex = updatedExercises[exerciseIndex]
        val nextSetNum = (ex.sets.lastOrNull()?.setNumber ?: 0) + 1
        val updatedSets = ex.sets.toMutableList()
        updatedSets.add(LiveSet(setNumber = nextSetNum))
        updatedExercises[exerciseIndex] = ex.copy(sets = updatedSets)
        _uiState.update { it.copy(exercises = updatedExercises) }
    }

    fun addExercise(exerciseId: Long, exerciseName: String) {
        // The same exercise twice shares set numbers, and on resume one card hid the other.
        if (_uiState.value.exercises.any { it.exerciseId == exerciseId }) return
        viewModelScope.launch {
            val lastSets = workoutRepo.getLastSessionSetsForExercise(exerciseId, _uiState.value.sessionId)
            val firstLastSet = lastSets.find { it.setNumber == 1 }
            val newExercise = LiveExercise(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                sets = listOf(
                    firstLastSet?.let { loggedLiveSet(it).copy(id = 0, setNumber = 1, isLogged = false) }
                        ?: LiveSet(setNumber = 1)
                ),
                lastSets = lastSets
            )
            _uiState.update { state ->
                if (state.exercises.any { it.exerciseId == exerciseId }) state
                else state.copy(exercises = state.exercises + newExercise)
            }
        }
    }

    fun finishWorkout() {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            workoutRepo.finishSession(_uiState.value.sessionId)
            _uiState.update { it.copy(isFinished = true) }
        }
    }

    fun discardWorkout() {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            workoutRepo.deleteSessionById(_uiState.value.sessionId)
            _uiState.update { it.copy(isDiscarded = true) }
        }
    }

    /** Leaves the conflict prompt without choosing: nothing is changed. */
    fun cancelConflict() {
        conflictingSession = null
        _uiState.update { it.copy(conflict = null, isDiscarded = true) }
    }

    companion object {
        fun factory(
            routineId: Long,
            routineRepo: RoutineRepository,
            workoutRepo: WorkoutRepository
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ActiveWorkoutViewModel(routineId, routineRepo, workoutRepo) as T
        }
    }
}
