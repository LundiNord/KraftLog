package de.nyxnord.kraftlog.ui.routines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.nyxnord.kraftlog.data.local.entity.Exercise
import de.nyxnord.kraftlog.data.local.entity.ExerciseCategory
import de.nyxnord.kraftlog.data.local.entity.Routine
import de.nyxnord.kraftlog.data.local.entity.RoutineExercise
import de.nyxnord.kraftlog.data.local.relation.RoutineWithExerciseDetails
import de.nyxnord.kraftlog.data.repository.ExerciseRepository
import de.nyxnord.kraftlog.data.repository.RoutineRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class RoutinesViewModel(private val routineRepo: RoutineRepository) : ViewModel() {

    val routines: StateFlow<List<RoutineWithExerciseDetails>> =
        routineRepo.getAllRoutinesWithExerciseDetails()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Cached per id: a fresh flow on every recomposition restarted from null, so the detail
    // screen flickered between "Loading…" and its content and leaked a collector each time.
    private val routineDetailCache = HashMap<Long, StateFlow<RoutineWithExerciseDetails?>>()
    fun getRoutineDetail(id: Long): StateFlow<RoutineWithExerciseDetails?> =
        routineDetailCache.getOrPut(id) {
            routineRepo.getRoutineWithExerciseDetails(id)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
        }

    suspend fun loadRoutineForEdit(id: Long): RoutineWithExerciseDetails? =
        routineRepo.getRoutineWithExerciseDetails(id).first()

    fun deleteRoutine(routine: Routine) {
        viewModelScope.launch { routineRepo.deleteRoutine(routine) }
    }

    suspend fun saveRoutine(
        routineId: Long,
        name: String,
        description: String,
        exercises: List<RoutineExercise>
    ): Long {
        return if (routineId == -1L) {
            val newId = routineRepo.insertRoutine(Routine(name = name, description = description))
            routineRepo.replaceRoutineExercises(newId, exercises.map { it.copy(routineId = newId) })
            newId
        } else {
            val existing = routineRepo.getRoutineById(routineId)
                ?: return saveRoutine(-1L, name, description, exercises)  // deleted meanwhile
            routineRepo.updateRoutine(existing.copy(name = name, description = description))
            routineRepo.replaceRoutineExercises(routineId, exercises)
            routineId
        }
    }

    suspend fun exportRoutineJson(id: Long): String {
        val detail = routineRepo.getRoutineWithExerciseDetails(id).first() ?: return ""
        val exercises = JSONArray()
        detail.exerciseDetails.forEach { item ->
            val re = item.routineExercise
            exercises.put(JSONObject().apply {
                put("exerciseName", item.exercise.name)
                put("orderIndex", re.orderIndex)
                put("targetSets", re.targetSets)
                put("targetReps", re.targetReps)
                if (re.targetWeightKg != null) put("targetWeightKg", re.targetWeightKg.toDouble())
                else put("targetWeightKg", JSONObject.NULL)
                put("targetWeightsPerSet", re.targetWeightsPerSet)
                put("targetRepsPerSet", re.targetRepsPerSet)
                put("restSeconds", re.restSeconds)
                put("notes", re.notes)
            })
        }
        return JSONObject().apply {
            put("version", 1)
            put("name", detail.routine.name)
            put("description", detail.routine.description)
            put("exercises", exercises)
        }.toString(2)
    }

    /** One exercise entry of an imported routine, before the exercise is looked up by name. */
    private class ImportedExercise(val exerciseName: String, val template: RoutineExercise)

    /**
     * Imports a routine file. The whole file is parsed before anything is written, so a
     * malformed file no longer leaves an empty routine behind. Exercises are matched by name
     * (ids differ between installs); an exercise listed twice is kept once, because a routine
     * holds each exercise only once.
     */
    suspend fun importRoutineFromJson(json: String, exerciseRepo: ExerciseRepository): Boolean {
        val name: String
        val description: String
        val imported: List<ImportedExercise>
        try {
            val obj = JSONObject(json)
            name = obj.getString("name")
            description = obj.optString("description", "")
            val exArray = obj.getJSONArray("exercises")
            imported = (0 until exArray.length()).map { i ->
                val ex = exArray.getJSONObject(i)
                ImportedExercise(
                    exerciseName = ex.getString("exerciseName"),
                    template = RoutineExercise(
                        routineId = 0,
                        exerciseId = 0,
                        orderIndex = ex.optInt("orderIndex", i),
                        targetSets = ex.optInt("targetSets", 3),
                        targetReps = ex.optInt("targetReps", 10),
                        targetWeightKg = if (ex.isNull("targetWeightKg")) null
                                         else ex.optDouble("targetWeightKg", 0.0).toFloat().takeIf { !it.isNaN() },
                        targetWeightsPerSet = ex.optString("targetWeightsPerSet", ""),
                        targetRepsPerSet = ex.optString("targetRepsPerSet", ""),
                        restSeconds = ex.optInt("restSeconds", 90),
                        notes = ex.optString("notes", "")
                    )
                )
            }
        } catch (e: Exception) {
            return false
        }

        var newRoutineId: Long? = null
        return try {
            val routineId = routineRepo.insertRoutine(Routine(name = name, description = description))
            newRoutineId = routineId
            val routineExercises = imported.map { item ->
                val exercise = exerciseRepo.getByName(item.exerciseName) ?: run {
                    val newId = exerciseRepo.insertExercise(
                        Exercise(
                            name = item.exerciseName,
                            category = ExerciseCategory.STRENGTH,
                            primaryMuscles = emptyList(),
                            isCustom = true
                        )
                    )
                    exerciseRepo.getExerciseById(newId) ?: error("Could not create exercise ${item.exerciseName}")
                }
                item.template.copy(routineId = routineId, exerciseId = exercise.id)
            }.distinctBy { it.exerciseId }
            routineRepo.replaceRoutineExercises(routineId, routineExercises)
            true
        } catch (e: Exception) {
            // Exercises go with the routine (ON DELETE CASCADE)
            newRoutineId?.let { id -> routineRepo.getRoutineById(id)?.let { routineRepo.deleteRoutine(it) } }
            false
        }
    }

    companion object {
        fun factory(routineRepo: RoutineRepository) =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    RoutinesViewModel(routineRepo) as T
            }
    }
}
