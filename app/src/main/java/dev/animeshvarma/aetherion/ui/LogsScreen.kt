package dev.animeshvarma.aetherion.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.animeshvarma.aetherion.plugins.PluginLogDisplayItem
import dev.animeshvarma.aetherion.plugins.PluginLogDisplayPolicy
import dev.animeshvarma.aetherion.plugins.PluginLogLine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(viewModel: LogsViewModel = hiltViewModel()) {
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val displayItems = remember(logs) {
        PluginLogDisplayPolicy.group(
            items = logs.reversed(),
            isWarmup = { it.isWarmup },
            keyOf = { it.id.toString() },
            warmupActionOf = { it.warmupAction }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = { Text("Plugin Logs (${logs.size})") },
                actions = {
                    TextButton(onClick = {
                        val history = viewModel.exportNoteHistory()
                        if (history.isBlank() || history.trim() == "[]") {
                            Toast.makeText(context, "No note history yet", Toast.LENGTH_SHORT).show()
                        } else {
                            clipboardManager.setText(AnnotatedString(history))
                            Toast.makeText(context, "Copied note history", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text("Copy notes")
                    }
                    TextButton(onClick = {
                        val logText = logs.reversed().joinToString(separator = "\n\n") { entry ->
                            val time = timeFormat.format(Date(entry.timestamp))
                            "[${entry.plugin}] $time\n${entry.message}"
                        }
                        clipboardManager.setText(AnnotatedString(logText))
                        Toast.makeText(context, "Copied ${logs.size} logs", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Copy")
                    }
                    IconButton(onClick = viewModel::clear) {
                        Icon(Icons.Default.Delete, contentDescription = "Clear logs")
                    }
                }
            )
        }
    ) { padding ->
        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No plugin activity yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = displayItems,
                    key = { item -> item.key }
                ) { item ->
                    when (item) {
                        is PluginLogDisplayItem.Single ->
                            PluginLogItem(entry = item.value, timeFormat = timeFormat)
                        is PluginLogDisplayItem.WarmupGroup ->
                            AetherionWarmupGroup(
                                groupKey = item.key,
                                count = item.values.size,
                                action = item.action
                            ) {
                                item.values.forEach { entry ->
                                    WarmupLogText(
                                        timestamp = timeFormat.format(Date(entry.timestamp)),
                                        plugin = entry.plugin,
                                        message = entry.message
                                    )
                                }
                            }
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginLogItem(entry: PluginLogLine, timeFormat: SimpleDateFormat) {
    val timeString = timeFormat.format(Date(entry.timestamp))
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "plugin-log:${entry.plugin}" },
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.plugin,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = timeString,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = entry.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
