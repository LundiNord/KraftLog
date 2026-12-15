package de.nyxnord.kraftlog.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.nyxnord.kraftlog.KraftLogApplication
import de.nyxnord.kraftlog.data.local.entity.WorkoutSet
import de.nyxnord.kraftlog.ui.common.Format
import de.nyxnord.kraftlog.ui.exercises.ExercisePickerDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveWorkoutScreen(
    routineId: Long,
    app: KraftLogApplication,
    onFinished: (sessionId: Long) -> Unit,
    onDiscarded: () -> Unit
) {
    val vm: ActiveWorkoutViewModel = viewModel(
        key = "active_workout_$routineId",
        factory = ActiveWorkoutViewModel.factory(
            routineId,
            app.routineRepository,
            app.workoutRepository
        )
    )
    val state by vm.uiState.collectAsState()
    var showExercisePicker by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    val collapsedExercises = remember { mutableStateMapOf<Long, Boolean>() }
    val restSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(state.isFinished) {
        if (state.isFinished) onFinished(state.sessionId)
    }
    LaunchedEffect(state.isDiscarded) {
        if (state.isDiscarded) onDiscarded()
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.sessionName)
                        Text(
                            Format.clock(state.elapsedSeconds),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showDiscardDialog = true }) {
                        Icon(Icons.Default.Close, "Discard")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(state.exercises) { exIdx, exercise ->
                val isCollapsed = collapsedExercises[exercise.exerciseId] ?: false
                ExerciseWorkoutCard(
                    exercise = exercise,
                    collapsed = isCollapsed,
                    onToggleCollapse = { collapsedExercises[exercise.exerciseId] = !isCollapsed },
                    onSetRepsChange = { setIdx, value ->
                        vm.updateSetField(exIdx, setIdx, reps = value)
                    },
                    onSetWeightChange = { setIdx, value ->
                        vm.updateSetField(exIdx, setIdx, weight = value)
                    },
                    onLogSet = { setIdx -> vm.logSet(exIdx, setIdx) },
                    onUnlogSet = { setIdx -> vm.unlogSet(exIdx, setIdx) },
                    onAddSet = { vm.addSet(exIdx) }
                )
            }

            item {
                OutlinedButton(
                    onClick = { showExercisePicker = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, null)
                    Text("Add Exercise", modifier = Modifier.padding(start = 8.dp))
                }
            }

            item {
                Button(
                    onClick = { vm.finishWorkout() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text("Finish Workout")
                }
            }

            item { Spacer(Modifier.height(32.dp)) }
        }
    }

    if (state.restTimerSeconds != null && state.restTimerDismissed) {
        Surface(
            onClick = { vm.expandRestTimer() },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = 16.dp),
            shape = MaterialTheme.shapes.large,
            tonalElevation = 8.dp,
            shadowElevation = 4.dp
        ) {
            Text(
                "Rest  ${Format.clock(state.restTimerSeconds!!.toLong())}",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }

    } // end Box

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Discard workout?") },
            text = { Text("This workout will be permanently deleted.") },
            confirmButton = {
                TextButton(onClick = { vm.discardWorkout() }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text("Cancel") }
            }
        )
    }

    state.conflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = { vm.cancelConflict() },
            title = { Text("Unfinished workout") },
            text = {
                Text(
                    "\"${conflict.unfinishedName}\" is still in progress. Resume it, or discard it " +
                        "and start \"${conflict.requestedName}\"?"
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.resumeUnfinished() }) { Text("Resume") }
            },
            dismissButton = {
                TextButton(onClick = { vm.discardUnfinishedAndStart() }) { Text("Discard and start new") }
            }
        )
    }

    if (showExercisePicker) {
        ExercisePickerDialog(
            app = app,
            title = "Add Exercise",
            excludeIds = state.exercises.map { it.exerciseId }.toSet(),
            onPicked = { exercise ->
                vm.addExercise(exercise.id, exercise.name)
                showExercisePicker = false
            },
            onDismiss = { showExercisePicker = false }
        )
    }

    if (state.restTimerSeconds != null && !state.restTimerDismissed) {
        ModalBottomSheet(
            onDismissRequest = { vm.minimizeRestTimer() },
            sheetState = restSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 48.dp, top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Rest", style = MaterialTheme.typography.titleMedium)
                Text(
                    Format.clock(state.restTimerSeconds!!.toLong()),
                    style = MaterialTheme.typography.displayLarge
                )
                OutlinedButton(onClick = { vm.dismissRestTimer() }) {
                    Text("Skip")
                }
            }
        }
    }
}

@Composable
private fun ExerciseWorkoutCard(
    exercise: LiveExercise,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onSetRepsChange: (Int, String) -> Unit,
    onSetWeightChange: (Int, String) -> Unit,
    onLogSet: (Int) -> Unit,
    onUnlogSet: (Int) -> Unit,
    onAddSet: () -> Unit
) {
    val allLogged = exercise.sets.isNotEmpty() && exercise.sets.all { it.isLogged }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    exercise.exerciseName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    color = if (collapsed && allLogged) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface
                )
                if (collapsed && allLogged) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "Done",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onToggleCollapse) {
                    Icon(
                        if (collapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                        contentDescription = if (collapsed) "Expand" else "Collapse"
                    )
                }
            }

            if (!collapsed) {
                Spacer(Modifier.height(8.dp))

                Row(modifier = Modifier.fillMaxWidth()) {
                    Text("Set", modifier = Modifier.weight(0.5f),
                        style = MaterialTheme.typography.labelSmall)
                    Text("kg", modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall)
                    Text("Reps", modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.weight(0.6f))
                }

                if (exercise.lastSets.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Previous",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    exercise.lastSets.forEach { prevSet ->
                        PreviousSetRow(prevSet)
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                }

                exercise.sets.forEachIndexed { setIdx, set ->
                    SetInputRow(
                        set = set,
                        onRepsChange = { onSetRepsChange(setIdx, it) },
                        onWeightChange = { onSetWeightChange(setIdx, it) },
                        onLog = { onLogSet(setIdx) },
                        onUnlog = { onUnlogSet(setIdx) }
                    )
                }

                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onAddSet,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, null)
                    Text("Add Set", modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun PreviousSetRow(set: WorkoutSet) {
    val weightText = if (set.isBodyweight) "BW" else Format.weight(set.weightKg)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${set.setNumber}",
            modifier = Modifier.weight(0.5f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            weightText,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "${set.reps}",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.weight(0.6f))
    }
}

@Composable
private fun SetInputRow(
    set: LiveSet,
    onRepsChange: (String) -> Unit,
    onWeightChange: (String) -> Unit,
    onLog: () -> Unit,
    onUnlog: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${set.setNumber}",
            modifier = Modifier.weight(0.5f),
            style = MaterialTheme.typography.bodyMedium
        )
        OutlinedTextField(
            value = set.weight,
            onValueChange = { onWeightChange(Format.decimalInput(it)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
            singleLine = true,
            enabled = !set.isLogged
        )
        OutlinedTextField(
            value = set.reps,
            onValueChange = { onRepsChange(Format.digitsInput(it)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
            singleLine = true,
            enabled = !set.isLogged
        )
        IconButton(
            onClick = if (set.isLogged) onUnlog else onLog,
            modifier = Modifier.weight(0.6f)
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = if (set.isLogged) "Edit set" else "Log set",
                tint = if (set.isLogged) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
