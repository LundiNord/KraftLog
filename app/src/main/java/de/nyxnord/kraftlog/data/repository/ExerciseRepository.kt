package de.nyxnord.kraftlog.data.repository

import de.nyxnord.kraftlog.data.local.dao.ExerciseDao
import de.nyxnord.kraftlog.data.local.entity.Exercise
import kotlinx.coroutines.flow.Flow

class ExerciseRepository(private val dao: ExerciseDao) {

    fun getAllExercises(): Flow<List<Exercise>> = dao.getAllExercises()

    suspend fun getExerciseById(id: Long): Exercise? = dao.getExerciseById(id)

    suspend fun getByName(name: String): Exercise? = dao.getByName(name)

    suspend fun insertExercise(exercise: Exercise): Long = dao.insertExercise(exercise)
}
