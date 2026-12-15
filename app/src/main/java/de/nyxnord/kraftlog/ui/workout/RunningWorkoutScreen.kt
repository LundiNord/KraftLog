package de.nyxnord.kraftlog.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.nyxnord.kraftlog.KraftLogApplication
import de.nyxnord.kraftlog.data.local.entity.RunningEntry
import de.nyxnord.kraftlog.data.local.entity.SessionType
import de.nyxnord.kraftlog.data.local.entity.WorkoutSession
import de.nyxnord.kraftlog.data.repository.AlternativeWorkoutRepository
import de.nyxnord.kraftlog.data.repository.WorkoutRepository
import de.nyxnord.kraftlog.ui.common.Format
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RunningUiState(
    val sessionId: Long = 0,
    val elapsedSeconds: Long = 0,
    val distanceKm: String = "",
    val manualHours: String = "",
    val manualMinutes: String = "",
    val manualSeconds: String = "",
    val isFinished: Boolean = false,
    val isDiscarded: Boolean = false,
    val isLoading: Boolean = true
)

/** Returns the manually entered duration in seconds, or null if all fields are blank. */
private fun RunningUiState.manualDurationSeconds(): Long? {
    val h = manualHours.toLongOrNull()
    val m = manualMinutes.toLongOrNull()
    val s = manualSeconds.toLongOrNull()
    if (h == null && m == null && s == null) return null
    return (h ?: 0) * 3600 + (m ?: 0) * 60 + (s ?: 0)
}

class RunningWorkoutViewModel(
    private val workoutRepo: WorkoutRepository,
    private val altRepo: AlternativeWorkoutRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(RunningUiState())
    val uiState: StateFlow<RunningUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var sessionStartMs: Long = 0L

    init {
        viewModelScope.launch {
            // Resume a run left by the back button or a killed process instead of starting
            // another one: every abandoned run used to stay unfinished in the database forever.
            // A run stores nothing before it is finished, so a stale one is just dropped.
            val session = workoutRepo.resumableSession(SessionType.RUNNING.name) { false }
                ?: WorkoutSession(name = "Running", sessionType = SessionType.RUNNING.name)
                    .let { it.copy(id = workoutRepo.insertSession(it)) }
            sessionStartMs = session.startedAt
            _uiState.update { it.copy(sessionId = session.id, isLoading = false) }
            timerJob = launch {
                while (true) {
                    delay(1_000)
                    _uiState.update { it.copy(elapsedSeconds = (System.currentTimeMillis() - sessionStartMs) / 1000L) }
                }
            }
        }
    }

    fun setDistance(value: String) {
        _uiState.update { it.copy(distanceKm = value) }
    }

    fun setManualHours(value: String) {
        _uiState.update { it.copy(manualHours = value) }
    }

    fun setManualMinutes(value: String) {
        _uiState.update { it.copy(manualMinutes = value) }
    }

    fun setManualSeconds(value: String) {
        _uiState.update { it.copy(manualSeconds = value) }
    }

    fun finishRun() {
        val state = _uiState.value
        if (state.isLoading) return
        val distKm = state.distanceKm.toFloatOrNull() ?: 0f
        val durationSecs = state.manualDurationSeconds() ?: state.elapsedSeconds
        timerJob?.cancel()
        viewModelScope.launch {
            altRepo.upsertRunningEntry(
                RunningEntry(sessionId = state.sessionId, distanceKm = distKm, durationSeconds = durationSecs)
            )
            workoutRepo.finishSession(state.sessionId)
            _uiState.update { it.copy(isFinished = true) }
        }
    }

    fun discardRun() {
        if (_uiState.value.isLoading) return
        timerJob?.cancel()
        viewModelScope.launch {
            workoutRepo.deleteSessionById(_uiState.value.sessionId)
            _uiState.update { it.copy(isDiscarded = true) }
        }
    }

    companion object {
        fun factory(workoutRepo: WorkoutRepository, altRepo: AlternativeWorkoutRepository) =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    RunningWorkoutViewModel(workoutRepo, altRepo) as T
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunningWorkoutScreen(
    app: KraftLogApplication,
    onFinished: (sessionId: Long) -> Unit,
    onDiscarded: () -> Unit
) {
    val vm: RunningWorkoutViewModel = viewModel(
        factory = RunningWorkoutViewModel.factory(app.workoutRepository, app.alternativeWorkoutRepository)
    )
    val state by vm.uiState.collectAsState()
    var showDiscardDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.isFinished) { if (state.isFinished) onFinished(state.sessionId) }
    LaunchedEffect(state.isDiscarded) { if (state.isDiscarded) onDiscarded() }

    // Effective duration: manual override if any field filled, else auto-timer
    val effectiveSecs: Long = state.manualDurationSeconds() ?: state.elapsedSeconds

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Running")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Distance input
                    OutlinedTextField(
                        value = state.distanceKm,
                        onValueChange = { vm.setDistance(Format.decimalInput(it)) },
                        label = { Text("Distance") },
                        suffix = { Text("km") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    // Duration override inputs
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Duration",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = state.manualHours,
                                onValueChange = { vm.setManualHours(Format.digitsInput(it)) },
                                label = { Text("h") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = state.manualMinutes,
                                onValueChange = { vm.setManualMinutes(Format.digitsInput(it)) },
                                label = { Text("min") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = state.manualSeconds,
                                onValueChange = { vm.setManualSeconds(Format.digitsInput(it)) },
                                label = { Text("sec") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                        if (state.manualHours.isBlank() && state.manualMinutes.isBlank() && state.manualSeconds.isBlank()) {
                            Text(
                                "Leave blank to use the auto-timer",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Live pace
                    val pace = Format.pace(state.distanceKm.toFloatOrNull(), effectiveSecs)
                    if (pace != null) {
                        Text(
                            "Pace: $pace /km",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Button(
                onClick = { vm.finishRun() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Finish Run")
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Discard run?") },
            text = { Text("This run will be permanently deleted.") },
            confirmButton = {
                TextButton(onClick = { vm.discardRun() }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text("Cancel") }
            }
        )
    }
}
