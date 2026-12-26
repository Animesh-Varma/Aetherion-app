package dev.animeshvarma.aetherion.ui

import androidx.lifecycle.ViewModel
import dev.animeshvarma.aetherion.plugins.PluginLogCenter
import dev.animeshvarma.aetherion.plugins.PluginLogLine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class LogsViewModel @Inject constructor(
    private val logCenter: PluginLogCenter
) : ViewModel() {
    val logs: StateFlow<List<PluginLogLine>> = logCenter.logs

    fun clear() {
        logCenter.clear()
    }
}
