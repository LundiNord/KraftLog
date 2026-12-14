package de.nyxnord.kraftlog.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.nyxnord.kraftlog.KraftLogApplication
import de.nyxnord.kraftlog.data.local.entity.SessionType
import de.nyxnord.kraftlog.data.local.entity.WorkoutSession
import de.nyxnord.kraftlog.data.local.entity.WorkoutSet
import de.nyxnord.kraftlog.data.repository.ExerciseRepository
import de.nyxnord.kraftlog.data.repository.RoutineRepository
import de.nyxnord.kraftlog.data.repository.WorkoutRepository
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
    val lastSets: List<de.nyxnord.kraftlog.data.local.entity.WorkoutSet> = emptyList()
)

data class ActiveWorkoutUiState(
    val sessionId: Long = 0,
    val sessionName: String = "",
    val elapsedSeconds: Long = 0,
    val exercises: List<LiveExercise> = emptyList(),
    val isFinished: Boolean = false,
    val isDiscarded: Boolean = false,
    val isLoading: Boolean = true,
    val restTimerSeconds: Int? = null,
    val restTimerDismissed: Boolean = false
)

class ActiveWorkoutViewModel(
    private val routineId: Long,
    private val routineRepo: RoutineRepository,
    private val workoutRepo: WorkoutRepository,
    private val exerciseRepo: ExerciseRepository,
    /** Nullable so tests can construct the view model without an Application. */
    private val app: KraftLogApplication? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(ActiveWorkoutUiState())
    val uiState: StateFlow<ActiveWorkoutUiState> = _uiState.asStateFlow()

    private var restTimerJob: Job? = null

    // Serialises set inserts/deletes so a quick log → unlog → log sequence always sees
    // the row id written by the previous step (no orphaned or duplicate rows).
    private val setWriteMutex = Mutex()
    private var sessionStartMs: Long = System.currentTimeMillis()

    init {
        viewModelScope.launch {
            launch { runTimer() }
            initSession()
        }
    }

    private suspend fun initSession() {
        // Restore an existing unfinished strength session if one exists
        val existingSession = workoutRepo.getActiveSessionSync()
        if (existingSession != null && existingSession.sessionType == SessionType.STRENGTH.name) {
            restoreSession(existingSession)
            return
        }

        // No existing session — start a new one
        val sessionName: String
        val rawExerciseDetails: List<de.nyxnord.kraftlog.data.local.relation.RoutineExerciseWithExercise>?

        if (routineId != -1L) {
            val detail = routineRepo.getRoutineWithExerciseDetails(routineId).first()
            sessionName = detail?.routine?.name ?: "Workout"
            rawExerciseDetails = detail?.exerciseDetails?.sortedBy { it.routineExercise.orderIndex }
        } else {
            sessionName = "Ad-hoc Workout"
            rawExerciseDetails = null
        }

        if (routineId != -1L) routineRepo.markRoutineUsed(routineId)

        sessionStartMs = System.currentTimeMillis()
        val sessionId = workoutRepo.insertSession(
            WorkoutSession(
                routineId = if (routineId == -1L) null else routineId,
                name = sessionName,
                sessionType = SessionType.STRENGTH.name
            )
        )

        val exercises = rawExerciseDetails?.map { item ->
            val lastSets = workoutRepo.getLastSessionSetsForExercise(item.exercise.id, sessionId)
            val re = item.routineExercise
            val perSetWeights = SetPrefill.parsePerSetList(re.targetWeightsPerSet)
            val perSetReps = SetPrefill.parsePerSetList(re.targetRepsPerSet)
            LiveExercise(
                exerciseId = item.exercise.id,
                exerciseName = item.exercise.name,
                restSeconds = re.restSeconds,
                sets = (1..maxOf(re.targetSets, lastSets.maxOfOrNull { it.setNumber } ?: 0)).map { setNum ->
                    LiveSet(
                        setNumber = setNum,
                        reps = SetPrefill.prefill(
                            setNumber = setNum,
                            lastSets = lastSets,
                            pick = { it.reps.toString() },
                            perSetList = perSetReps,
                            parse = { it.toIntOrNull() },
                            singleTarget = re.targetReps,
                        )?.toString() ?: "",
                        weight = SetPrefill.prefill(
                            setNumber = setNum,
                            lastSets = lastSets,
                            pick = { if (it.isBodyweight) "" else SetPrefill.formatWeight(it.weightKg) },
                            perSetList = perSetWeights,
                            parse = { it.toFloatOrNull()?.let(SetPrefill::formatWeight) },
                            singleTarget = re.targetWeightKg?.let(SetPrefill::formatWeight),
                        ) ?: "",
                        isBodyweight = lastSets.find { it.setNumber == setNum }?.isBodyweight ?: false
                    )
                },
                lastSets = lastSets
            )
        } ?: emptyList()

        _uiState.update {
            it.copy(
                sessionId = sessionId,
                sessionName = sessionName,
                exercises = exercises,
                isLoading = false
            )
        }
    }

    private suspend fun restoreSession(session: WorkoutSession) {
        sessionStartMs = session.startedAt
        val sets = workoutRepo.getSetsForSessionList(session.id)
        val exerciseMap = LinkedHashMap<Long, MutableList<WorkoutSet>>()
        for (set in sets) {
            exerciseMap.getOrPut(set.exerciseId) { mutableListOf() }.add(set)
        }

        // Load routine template so all exercises and unlogged sets can be restored
        val routineExerciseDetails: List<de.nyxnord.kraftlog.data.local.relation.RoutineExerciseWithExercise>? =
            if (session.routineId != null) {
                val detail = routineRepo.getRoutineWithExerciseDetails(session.routineId).first()
                detail?.exerciseDetails?.sortedBy { it.routineExercise.orderIndex }
            } else null
        val routineExerciseMap = routineExerciseDetails?.associateBy { it.exercise.id } ?: emptyMap()

        val exercises = mutableListOf<LiveExercise>()

        // Routine exercises first (in order), including those with no logged sets yet
        if (routineExerciseDetails != null) {
            for (routineItem in routineExerciseDetails) {
                val exerciseId = routineItem.exercise.id
                val re = routineItem.routineExercise
                val perSetWeights = SetPrefill.parsePerSetList(re.targetWeightsPerSet)
                val perSetReps = SetPrefill.parsePerSetList(re.targetRepsPerSet)
                val lastSets = workoutRepo.getLastSessionSetsForExercise(exerciseId, session.id)

                val loggedByNumber = exerciseMap[exerciseId]
                    ?.associateBy { it.setNumber }
                    ?: emptyMap()
                val totalSets = maxOf(
                    re.targetSets,
                    lastSets.maxOfOrNull { it.setNumber } ?: 0,
                    loggedByNumber.keys.maxOrNull() ?: 0
                )
                // Rebuild every set slot: logged sets from the DB, the rest from the template,
                // so a skipped set between two logged ones isn't lost on resume.
                val allSets = (1..totalSets).map { setNum ->
                    loggedByNumber[setNum]?.let { loggedLiveSet(it) } ?: LiveSet(
                        setNumber = setNum,
                        reps = SetPrefill.prefill(
                            setNumber = setNum,
                            lastSets = lastSets,
                            pick = { it.reps.toString() },
                            perSetList = perSetReps,
                            parse = { it.toIntOrNull() },
                            singleTarget = re.targetReps,
                        )?.toString() ?: "",
                        weight = SetPrefill.prefill(
                            setNumber = setNum,
                            lastSets = lastSets,
                            pick = { if (it.isBodyweight) "" else SetPrefill.formatWeight(it.weightKg) },
                            perSetList = perSetWeights,
                            parse = { it.toFloatOrNull()?.let(SetPrefill::formatWeight) },
                            singleTarget = re.targetWeightKg?.let(SetPrefill::formatWeight),
                        ) ?: "",
                        isBodyweight = lastSets.find { it.setNumber == setNum }?.isBodyweight ?: false
                    )
                }

                exercises.add(
                    LiveExercise(
                        exerciseId = exerciseId,
                        exerciseName = routineItem.exercise.name,
                        sets = allSets,
                        restSeconds = re.restSeconds,
                        lastSets = lastSets
                    )
                )
            }
        }

        // Exercises added ad-hoc during the workout (logged but not in the routine),
        // in the order they were first logged. The DAO query sorts by name.
        val adHocExercises = exerciseMap.entries
            .filter { !routineExerciseMap.containsKey(it.key) }
            .sortedBy { entry -> entry.value.minOf { it.loggedAt } }
        for ((exerciseId, exerciseSets) in adHocExercises) {
            val lastSets = workoutRepo.getLastSessionSetsForExercise(exerciseId, session.id)
            exercises.add(
                LiveExercise(
                    exerciseId = exerciseId,
                    exerciseName = exerciseSets.first().exerciseName,
                    sets = exerciseSets.sortedBy { it.setNumber }.map { loggedLiveSet(it) },
                    lastSets = lastSets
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

    private fun formatWeight(set: WorkoutSet): String =
        if (set.isBodyweight) ""
        else if (set.weightKg == set.weightKg.toLong().toFloat()) set.weightKg.toLong().toString()
        else set.weightKg.toString()

    private fun loggedLiveSet(set: WorkoutSet) = LiveSet(
        id = set.id,
        setNumber = set.setNumber,
        reps = set.reps.toString(),
        weight = formatWeight(set),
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
        viewModelScope.launch {
            val lastSets = workoutRepo.getLastSessionSetsForExercise(exerciseId, _uiState.value.sessionId)
            val state = _uiState.value
            val updatedExercises = state.exercises.toMutableList()
            val firstLastSet = lastSets.find { it.setNumber == 1 }
            updatedExercises.add(
                LiveExercise(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    sets = listOf(LiveSet(
                        setNumber = 1,
                        reps = firstLastSet?.reps?.toString() ?: "",
                        weight = if (firstLastSet?.isBodyweight == true) ""
                        else firstLastSet?.let { SetPrefill.formatWeight(it.weightKg) } ?: "",
                        isBodyweight = firstLastSet?.isBodyweight ?: false
                    )),
                    lastSets = lastSets
                )
            )
            _uiState.update { it.copy(exercises = updatedExercises) }
        }
    }

    fun finishWorkout() {
        viewModelScope.launch {
            workoutRepo.finishSession(_uiState.value.sessionId)
            _uiState.update { it.copy(isFinished = true) }
            // The widget reads finished sessions; without this its week/month counts and
            // "last workout" line stay frozen at whatever the process last happened to see.
            app?.updateWidget()
        }
    }

    fun discardWorkout() {
        viewModelScope.launch {
            workoutRepo.deleteSessionById(_uiState.value.sessionId)
            _uiState.update { it.copy(isDiscarded = true) }
        }
    }

    companion object {
        fun factory(
            routineId: Long,
            routineRepo: RoutineRepository,
            workoutRepo: WorkoutRepository,
            exerciseRepo: ExerciseRepository,
            app: KraftLogApplication? = null
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ActiveWorkoutViewModel(routineId, routineRepo, workoutRepo, exerciseRepo, app) as T
        }
    }
}
