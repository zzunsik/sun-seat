package com.sunseat.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sunseat.app.data.settings.Settings
import com.sunseat.app.data.settings.SettingsRepository
import com.sunseat.app.data.update.UpdateCheckResult
import com.sunseat.app.data.update.UpdateChecker
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 설정의 "새 버전 확인" 상태(#219, UPD-02, UPD-06). 자동 확인과 달리 결과를 모두 알린다. */
sealed interface UpdateCheckUi {
    data object Idle : UpdateCheckUi
    data object Checking : UpdateCheckUi
    data object UpToDate : UpdateCheckUi
    data object Failed : UpdateCheckUi
    /** 새 버전이 있다. [dialog]가 true면 받으러 갈지 묻는 대화상자를 연다. */
    data class Available(val version: String, val dialog: Boolean = true) : UpdateCheckUi
}

/** @param updateChecker "새 버전 확인"에 쓴다. 없으면 눌러도 확인하지 않는다(미리보기·화면 테스트). */
class SettingsViewModel(private val repository: SettingsRepository, private val updateChecker: UpdateChecker? = null) : ViewModel() {
    val settings = repository.settings
    private val failed = MutableStateFlow(false)
    val saveError = failed.asStateFlow()
    private val update = MutableStateFlow<UpdateCheckUi>(UpdateCheckUi.Idle)
    val updateCheck = update.asStateFlow()
    fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch {
            try { repository.update(transform); failed.value = false }
            catch (_: IOException) { failed.value = true }
        }
    }

    /** 자동 확인 설정과 상관없이 바로 확인한다. 확인 중에 다시 누르면 무시한다. */
    fun checkUpdate() {
        val checker = updateChecker ?: return
        if (update.value == UpdateCheckUi.Checking) return
        update.value = UpdateCheckUi.Checking
        viewModelScope.launch {
            update.value = when (val result = checker.checkNow()) {
                is UpdateCheckResult.Available -> UpdateCheckUi.Available(result.version.name)
                UpdateCheckResult.UpToDate -> UpdateCheckUi.UpToDate
                UpdateCheckResult.Failed -> UpdateCheckUi.Failed
            }
        }
    }

    /** 새 버전 대화상자를 닫는다. 결과 줄은 남는다. */
    fun dismissUpdateDialog() {
        val current = update.value
        if (current is UpdateCheckUi.Available) update.value = current.copy(dialog = false)
    }
}
