package com.tomato.clock.domain.sleep

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.repository.SleepRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SleepViewModel(
    private val sleepRepository: SleepRepository,
    private val now: () -> Long
) : ViewModel() {

    private val _isSleeping = MutableStateFlow(false)
    val isSleeping: StateFlow<Boolean> = _isSleeping

    val recentLogs: StateFlow<List<com.tomato.clock.data.db.SleepLogEntity>> =
        sleepRepository.observeRecent(30)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            _isSleeping.value = sleepRepository.getOpenLog() != null
        }
    }

    /** 入睡打卡：创建打开记录；已在睡眠中时无效果 */
    fun punchSleep() {
        if (_isSleeping.value) return
        viewModelScope.launch {
            sleepRepository.punchSleep(now())
            _isSleeping.value = true
        }
    }

    /** 起床打卡：闭合当前打开记录（质量默认 3）；无打开记录时无效果 */
    fun punchWake(quality: Int = 3) {
        if (!_isSleeping.value) return
        viewModelScope.launch {
            val ok = sleepRepository.punchWake(now(), quality.coerceIn(1, 5))
            if (ok) _isSleeping.value = false
        }
    }
}
