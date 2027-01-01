package com.dailypaper.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dailypaper.app.data.DailyPaperRepository
import com.dailypaper.app.data.TodayUiLoadResult
import com.dailypaper.app.data.local.AssignmentStatus
import com.dailypaper.app.data.local.AssignmentWithPaper
import com.dailypaper.app.data.local.DailyAssignmentEntity
import com.dailypaper.app.data.local.PaperEntity
import com.dailypaper.app.data.local.SettingsRepository
import com.dailypaper.app.data.local.StreakStateEntity
import com.dailypaper.app.data.local.UserPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

sealed interface TodayScreenState {
    data object Loading : TodayScreenState
    data class Ready(
        val item: AssignmentWithPaper,
        val canReroll: Boolean,
        val isRerolling: Boolean = false
    ) : TodayScreenState
    data class OfflineOrError(val message: String) : TodayScreenState
}

data class ReaderTarget(
    val paper: PaperEntity,
    val dayKey: LocalDate,
    val pdfFile: File?,
    val isLoading: Boolean,
    val error: String? = null
)

class MainViewModel(
    private val repository: DailyPaperRepository,
    private val settings: SettingsRepository,
    private val onRescheduleBackground: () -> Unit
) : ViewModel() {

    private val _isLoadingToday = MutableStateFlow(true)
    private val _isRerolling = MutableStateFlow(false)
    private val _errorMessage = MutableStateFlow<String?>(null)

    private val _readerTarget = MutableStateFlow<ReaderTarget?>(null)
    val readerTarget: StateFlow<ReaderTarget?> = _readerTarget.asStateFlow()

    val preferences: StateFlow<UserPreferences> = settings.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val streakState: StateFlow<StreakStateEntity?> = repository.observeStreakState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val readHistory: StateFlow<List<AssignmentWithPaper>> = repository.observeReadHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val missedHistory: StateFlow<List<AssignmentWithPaper>> = repository.observeMissedHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allAssignments: StateFlow<List<DailyAssignmentEntity>> = repository.observeAllAssignments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val todayState: StateFlow<TodayScreenState> = combine(
        repository.observeTodayAssignment(),
        _isLoadingToday,
        _isRerolling,
        _errorMessage
    ) { assignmentWithPaper, loading, rerolling, error ->
        when {
            loading && assignmentWithPaper?.paper == null -> TodayScreenState.Loading
            assignmentWithPaper?.paper != null -> {
                val a = assignmentWithPaper.assignment
                val canReroll = a.status == AssignmentStatus.PENDING.name && a.rerolledCount < 1
                TodayScreenState.Ready(
                    item = assignmentWithPaper,
                    canReroll = canReroll,
                    isRerolling = rerolling
                )
            }
            error != null -> TodayScreenState.OfflineOrError(error)
            else -> TodayScreenState.OfflineOrError("Offline — tap Retry when connected.")
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayScreenState.Loading)

    init {
        syncToday()
    }

    fun syncToday() {
        viewModelScope.launch {
            _isLoadingToday.value = true
            _errorMessage.value = null
            when (val res = repository.syncAndEnsureTodayPaper()) {
                is TodayUiLoadResult.Ready -> {
                    _errorMessage.value = null
                }
                is TodayUiLoadResult.OfflineOrError -> {
                    _errorMessage.value = res.message
                }
            }
            _isLoadingToday.value = false
            onRescheduleBackground()
        }
    }

    fun rerollToday() {
        viewModelScope.launch {
            _isRerolling.value = true
            when (val res = repository.rerollToday()) {
                is TodayUiLoadResult.Ready -> _errorMessage.value = null
                is TodayUiLoadResult.OfflineOrError -> _errorMessage.value = res.message
            }
            _isRerolling.value = false
        }
    }

    fun markAsRead(dayKey: LocalDate, takeaway: String?) {
        viewModelScope.launch {
            repository.markAsRead(dayKey, takeaway)
            onRescheduleBackground()
        }
    }

    fun openReader(paper: PaperEntity, dayKey: LocalDate) {
        viewModelScope.launch {
            _readerTarget.value = ReaderTarget(
                paper = paper,
                dayKey = dayKey,
                pdfFile = null,
                isLoading = true
            )
            val file = repository.ensurePdfDownloadedForReader(paper)
            _readerTarget.value = if (file != null) {
                ReaderTarget(paper = paper, dayKey = dayKey, pdfFile = file, isLoading = false)
            } else {
                ReaderTarget(
                    paper = paper,
                    dayKey = dayKey,
                    pdfFile = null,
                    isLoading = false,
                    error = "Could not load PDF. Check your internet connection."
                )
            }
        }
    }

    fun closeReader() {
        _readerTarget.value = null
    }

    fun saveReaderPosition(arxivId: String, pageIndex: Int, scrollOffset: Int) {
        viewModelScope.launch {
            repository.saveReaderPosition(arxivId, pageIndex, scrollOffset)
        }
    }

    fun setDarkReaderMode(enabled: Boolean) {
        viewModelScope.launch {
            settings.setDarkReaderMode(enabled)
        }
    }

    fun dismissDarkReaderPrompt(enableDarkMode: Boolean) {
        viewModelScope.launch {
            if (enableDarkMode) {
                settings.setDarkReaderMode(true)
            } else {
                settings.markDarkReaderPromptShown()
            }
        }
    }

    fun simulateNextDay() {
        viewModelScope.launch {
            _isLoadingToday.value = true
            _errorMessage.value = null
            when (val res = repository.simulateNextDay()) {
                is TodayUiLoadResult.Ready -> _errorMessage.value = null
                is TodayUiLoadResult.OfflineOrError -> _errorMessage.value = res.message
            }
            _isLoadingToday.value = false
            onRescheduleBackground()
        }
    }

    fun setDeliveryTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            settings.setDeliveryTime(hour, minute)
            onRescheduleBackground()
        }
    }

    fun setReminderTime(index: Int, hour: Int, minute: Int) {
        viewModelScope.launch {
            settings.setReminderTime(index, hour, minute)
            onRescheduleBackground()
        }
    }

    fun toggleCategory(category: String) {
        viewModelScope.launch {
            settings.toggleCategory(category)
        }
    }

    fun setMinCitations(minCitations: Int) {
        viewModelScope.launch {
            settings.setMinCitations(minCitations)
        }
    }

    fun setOpenAlexApiKey(key: String) {
        viewModelScope.launch {
            settings.setOpenAlexApiKey(key)
        }
    }

    class Factory(
        private val repository: DailyPaperRepository,
        private val settings: SettingsRepository,
        private val onRescheduleBackground: () -> Unit
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, settings, onRescheduleBackground) as T
        }
    }
}
