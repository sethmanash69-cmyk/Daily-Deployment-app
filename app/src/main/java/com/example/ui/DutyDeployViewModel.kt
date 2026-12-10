package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BulkParseResult
import com.example.data.DateRosterSummary
import com.example.data.DeploymentDateUtils
import com.example.data.DeploymentDraft
import com.example.data.DeploymentEntry
import com.example.data.DeploymentRepository
import com.example.data.RosterCsvParser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class MainTab {
    TODAY_BOARD,
    UPLOAD_ROSTER,
    ALL_DATES
}

data class BoardFilterState(
    val selectedDate: String = DeploymentDateUtils.todayIso(),
    val searchQuery: String = "",
    val selectedShift: String? = null
)

data class BoardSnapshot(
    val todayIso: String,
    val selectedDate: String,
    val allEntriesForDate: List<DeploymentEntry>,
    val filteredEntries: List<DeploymentEntry>,
    val availableShifts: List<String>,
    val uniqueLocationsCount: Int,
    val dateSummaries: List<DateRosterSummary>,
    val existingCountsByDate: Map<String, Int>
)

class DutyDeployViewModel(
    private val repository: DeploymentRepository,
    private val currentUserId: String
) : ViewModel() {

    private val _activeTab = MutableStateFlow(MainTab.TODAY_BOARD)
    val activeTab: StateFlow<MainTab> = _activeTab.asStateFlow()

    private val _filterState = MutableStateFlow(BoardFilterState())
    val filterState: StateFlow<BoardFilterState> = _filterState.asStateFlow()

    private val _uploadInputText = MutableStateFlow("")
    val uploadInputText: StateFlow<String> = _uploadInputText.asStateFlow()

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _editingEntry = MutableStateFlow<DeploymentEntry?>(null)
    val editingEntry: StateFlow<DeploymentEntry?> = _editingEntry.asStateFlow()

    private val _isEditorOpen = MutableStateFlow(false)
    val isEditorOpen: StateFlow<Boolean> = _isEditorOpen.asStateFlow()

    val deploymentsState: StateFlow<UiState<List<DeploymentEntry>>> =
        repository.observeAllDeployments(currentUserId)
            .map<List<DeploymentEntry>, UiState<List<DeploymentEntry>>> { list ->
                UiState.Success(
                    list.sortedWith(
                        compareBy<DeploymentEntry> { it.date }
                            .thenBy { shiftSortWeight(it.shift) }
                            .thenBy { it.name.lowercase() }
                    )
                )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing deployments", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "Failed to load deployments"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val boardState: StateFlow<UiState<BoardSnapshot>> =
        combine(deploymentsState, _filterState) { state, filter ->
            when (state) {
                is UiState.Loading -> UiState.Loading
                is UiState.Error -> state
                is UiState.Success -> {
                    val allEntries = state.data
                    val todayIso = DeploymentDateUtils.todayIso()
                    val forDate = allEntries.filter { it.date == filter.selectedDate }
                    val shifts = forDate.map { it.shift }.distinct()
                    val activeShift = filter.selectedShift?.takeIf { it in shifts }
                    val query = filter.searchQuery.trim().lowercase()

                    val filtered = forDate.filter { entry ->
                        val matchesShift = activeShift == null || entry.shift.equals(activeShift, ignoreCase = true)
                        val matchesQuery = query.isEmpty() ||
                            entry.name.lowercase().contains(query) ||
                            entry.duty.lowercase().contains(query) ||
                            entry.location.lowercase().contains(query) ||
                            entry.shift.lowercase().contains(query) ||
                            (entry.notes?.lowercase()?.contains(query) == true)
                        matchesShift && matchesQuery
                    }

                    val groupedByDate = allEntries.groupBy { it.date }
                    val summaries = groupedByDate.entries
                        .sortedByDescending { it.key }
                        .map { (date, entries) ->
                            DateRosterSummary(
                                date = date,
                                totalCount = entries.size,
                                shiftCounts = entries.groupingBy { it.shift }.eachCount(),
                                uniqueLocationsCount = entries.map { it.location.lowercase() }.distinct().size
                            )
                        }

                    UiState.Success(
                        BoardSnapshot(
                            todayIso = todayIso,
                            selectedDate = filter.selectedDate,
                            allEntriesForDate = forDate,
                            filteredEntries = filtered,
                            availableShifts = shifts,
                            uniqueLocationsCount = forDate.map { it.location.lowercase() }.distinct().size,
                            dateSummaries = summaries,
                            existingCountsByDate = groupedByDate.mapValues { it.value.size }
                        )
                    )
                }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val parsedUploadPreview: StateFlow<BulkParseResult> =
        _uploadInputText
            .map { RosterCsvParser.parse(it) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = BulkParseResult(emptyList(), emptyList(), emptyList())
            )

    fun selectTab(tab: MainTab) {
        _activeTab.value = tab
    }

    fun selectDate(isoDate: String) {
        if (DeploymentDateUtils.isValidIsoDate(isoDate)) {
            _filterState.value = _filterState.value.copy(
                selectedDate = isoDate,
                selectedShift = null
            )
        }
    }

    fun jumpToToday() {
        selectDate(DeploymentDateUtils.todayIso())
    }

    fun stepDate(deltaDays: Int) {
        val next = DeploymentDateUtils.shiftDays(_filterState.value.selectedDate, deltaDays)
        selectDate(next)
    }

    fun openDateOnBoard(isoDate: String) {
        selectDate(isoDate)
        _activeTab.value = MainTab.TODAY_BOARD
    }

    fun updateSearchQuery(query: String) {
        _filterState.value = _filterState.value.copy(searchQuery = query)
    }

    fun selectShiftFilter(shift: String?) {
        _filterState.value = _filterState.value.copy(selectedShift = shift)
    }

    fun updateUploadInputText(text: String) {
        _uploadInputText.value = text
    }

    fun loadSampleUploadTemplate() {
        _uploadInputText.value = RosterCsvParser.sampleTemplate(_filterState.value.selectedDate)
    }

    fun openNewEntryEditor() {
        _editingEntry.value = null
        _isEditorOpen.value = true
    }

    fun openEditEntryEditor(entry: DeploymentEntry) {
        _editingEntry.value = entry
        _isEditorOpen.value = true
    }

    fun dismissEditor() {
        _isEditorOpen.value = false
        _editingEntry.value = null
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun postMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun saveEntry(draft: DeploymentDraft) {
        val existing = _editingEntry.value
        viewModelScope.launch {
            _isMutating.value = true
            val result = if (existing == null) {
                repository.addDeployment(draft)
            } else {
                repository.updateDeployment(existing.id, draft)
            }
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    _isEditorOpen.value = false
                    _editingEntry.value = null
                    selectDate(draft.normalized().date)
                    _snackbarMessage.value = if (existing == null) {
                        "Added ${draft.normalized().name} to ${draft.normalized().date}"
                    } else {
                        "Updated ${draft.normalized().name}"
                    }
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Could not save deployment"
                }
            )
        }
    }

    fun deleteEntry(entry: DeploymentEntry) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.deleteDeployment(entry.id)
            _isMutating.value = false
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = "Removed ${entry.name}"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to delete entry"
                }
            )
        }
    }

    fun uploadParsedRoster() {
        val parsed = RosterCsvParser.parse(_uploadInputText.value)
        if (parsed.rows.isEmpty()) {
            _snackbarMessage.value = "No valid rows found to upload"
            return
        }
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.uploadAndReplaceByDates(parsed.rows)
            _isMutating.value = false
            result.fold(
                onSuccess = { summary ->
                    _uploadInputText.value = ""
                    val targetDate = summary.affectedDates.firstOrNull()
                    if (targetDate != null) {
                        selectDate(targetDate)
                    }
                    _activeTab.value = MainTab.TODAY_BOARD
                    val replacedPart = if (summary.replacedCount > 0) {
                        " (replaced ${summary.replacedCount} previous)"
                    } else {
                        ""
                    }
                    _snackbarMessage.value =
                        "Upload complete: ${summary.uploadedCount} rows$replacedPart"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Upload failed"
                }
            )
        }
    }

    fun clearDateRoster(date: String) {
        viewModelScope.launch {
            _isMutating.value = true
            val result = repository.deleteDeploymentsForDate(date)
            _isMutating.value = false
            result.fold(
                onSuccess = { deleted ->
                    _snackbarMessage.value = "Cleared $deleted entries for $date"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to clear date"
                }
            )
        }
    }

    private fun shiftSortWeight(shift: String): Int {
        val lower = shift.lowercase()
        return when {
            lower.contains("morning") || lower == "a" || lower.contains("shift a") || lower.contains("1") -> 0
            lower.contains("general") || lower.contains("day") -> 1
            lower.contains("afternoon") || lower == "b" || lower.contains("shift b") || lower.contains("2") -> 2
            lower.contains("evening") -> 3
            lower.contains("night") || lower == "c" || lower.contains("shift c") || lower.contains("3") -> 4
            else -> 5
        }
    }

    private companion object {
        const val TAG = "DutyDeployVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
