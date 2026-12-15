package de.nyxnord.kraftlog.ui.workout

import de.nyxnord.kraftlog.data.local.entity.WorkoutSet

/**
 * Pure helpers behind the set prefill shown in the active workout.
 *
 * Extracted from [ActiveWorkoutViewModel], where the same three blocks of parsing and
 * formatting used to be pasted at every place a LiveSet was built — the new-session
 * path, the restore path and the add-exercise path could drift apart silently.
 */
object SetPrefill {

    /**
     * Splits a comma-separated per-set list ("60,65,70") into trimmed parts, one per set.
     * Positions are kept: the routine editor stores a blank slot for a set without a target
     * ("60,,70"), and dropping it moved set 3's target onto set 2. A list with no value at
     * all yields an empty list.
     */
    fun parsePerSetList(raw: String): List<String> {
        val parts = raw.split(",").map { it.trim() }
        return if (parts.all { it.isEmpty() }) emptyList() else parts
    }

    /**
     * The value to prefill for set [setNumber] (1-based): the previous session's logged
     * value for that exact set number when there is one, otherwise the routine's per-set
     * target at that index, otherwise the single target for all sets.
     */
    fun <T> prefill(
        setNumber: Int,
        lastSets: List<WorkoutSet>,
        pick: (WorkoutSet) -> T,
        perSetList: List<String>,
        parse: (String) -> T?,
        singleTarget: T?,
    ): T? {
        lastSets.find { it.setNumber == setNumber }?.let { return pick(it) }
        return perSetList.getOrNull(setNumber - 1)?.let(parse) ?: singleTarget
    }

    /**
     * Whether a log attempt carries usable values. An empty or malformed field is not a
     * measurement; logging it as zero wrote fake rows into history and poisoned the
     * next workout's prefill. Bodyweight sets carry no weight by definition.
     */
    fun isValidLog(repsText: String, weightText: String, isBodyweight: Boolean): Boolean {
        val reps = repsText.toIntOrNull() ?: return false
        if (reps <= 0) return false
        if (isBodyweight) return true
        val weight = weightText.toFloatOrNull() ?: return false
        return weight >= 0f
    }
}
