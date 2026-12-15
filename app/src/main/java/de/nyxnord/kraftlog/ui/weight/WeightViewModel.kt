package de.nyxnord.kraftlog.ui.weight

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.nyxnord.kraftlog.data.local.entity.BodyWeightEntry
import de.nyxnord.kraftlog.data.repository.BodyWeightRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.abs

class WeightViewModel(private val repo: BodyWeightRepository) : ViewModel() {

    val entries: StateFlow<List<BodyWeightEntry>> = repo.entries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addEntry(weightKg: Float, dateMs: Long) {
        viewModelScope.launch {
            repo.add(BodyWeightEntry(date = dateMs, weightKg = weightKg))
        }
    }

    fun deleteEntry(entry: BodyWeightEntry) {
        viewModelScope.launch { repo.delete(entry) }
    }

    /** Reads the current entries from the database, not the possibly not-yet-collected UI state. */
    suspend fun exportJson(): String = WeightExport.toJson(repo.entries.first())

    suspend fun exportCsv(): String = WeightExport.toCsv(repo.entries.first())

    companion object {
        fun factory(repo: BodyWeightRepository) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                WeightViewModel(repo) as T
        }
    }
}

/**
 * Weight change of the newest entry against the entry closest to [periodMs] before [now].
 * Only an entry within half a period of that point counts: with nothing near it (say the
 * only other entry is a year old) the "7 days" card used to show the whole year's change.
 * [entries] must be sorted newest first. Returns null when no entry qualifies.
 */
internal fun weightChangeOver(entries: List<BodyWeightEntry>, now: Long, periodMs: Long): Float? {
    val latest = entries.firstOrNull() ?: return null
    val target = now - periodMs
    return entries.drop(1)
        .filter { abs(it.date - target) <= periodMs / 2 }
        .minByOrNull { abs(it.date - target) }
        ?.let { latest.weightKg - it.weightKg }
}
