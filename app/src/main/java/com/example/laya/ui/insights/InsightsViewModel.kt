package com.example.laya.ui.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.laya.data.repository.ComprehensiveInsights
import com.example.laya.data.repository.DayHourHeatmap
import com.example.laya.data.repository.InsightsRange
import com.example.laya.data.repository.InsightsRepository
import com.example.laya.domain.model.PlayEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class InsightsViewModel @Inject constructor(
    private val insightsRepository: InsightsRepository
) : ViewModel() {

    val selectedRange = MutableStateFlow(InsightsRange.MONTH)
    val historySearchQuery = MutableStateFlow("")

    val fullHistory: StateFlow<List<PlayEvent>> = insightsRepository.getAllHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _insights = MutableStateFlow<ComprehensiveInsights?>(null)
    val insights: StateFlow<ComprehensiveInsights?> = _insights.asStateFlow()

    init {
        loadInsights()
    }

    fun setRange(range: InsightsRange) {
        selectedRange.value = range
        loadInsights()
    }

    fun loadInsights() {
        viewModelScope.launch {
            _insights.value = insightsRepository.computeInsights(selectedRange.value)
        }
    }
}
