package de.nyxnord.kraftlog.ui.exercises

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.nyxnord.kraftlog.KraftLogApplication
import de.nyxnord.kraftlog.data.local.entity.Exercise
import de.nyxnord.kraftlog.ui.common.Format

/**
 * Searchable exercise list in a dialog. Exercises in [excludeIds] are hidden: a routine or
 * workout holding the same exercise twice silently lost one of them.
 */
@Composable
fun ExercisePickerDialog(
    app: KraftLogApplication,
    title: String,
    excludeIds: Set<Long>,
    onPicked: (Exercise) -> Unit,
    onDismiss: () -> Unit
) {
    val vm: ExercisesViewModel = viewModel(
        key = "exercise_picker",
        factory = ExercisesViewModel.factory(app.exerciseRepository, app.workoutRepository)
    )
    val exercises by vm.exercises.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(query) { vm.searchQuery.value = query }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search…") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn {
                    items(exercises.filter { it.id !in excludeIds }, key = { it.id }) { exercise ->
                        ListItem(
                            headlineContent = { Text(exercise.name) },
                            supportingContent = {
                                Text(exercise.primaryMuscles.joinToString(", ") { Format.enumLabel(it.name) })
                            },
                            modifier = Modifier.clickable { onPicked(exercise) }
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
