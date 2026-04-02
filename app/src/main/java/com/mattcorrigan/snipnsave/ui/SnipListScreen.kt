package com.mattcorrigan.snipnsave.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mattcorrigan.snipnsave.db.EmbeddingGenerator
import com.mattcorrigan.snipnsave.db.SnipEntry
import com.mattcorrigan.snipnsave.db.SnipRepository
import com.mattcorrigan.snipnsave.service.McpServerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SIMILARITY_THRESHOLD = 0.3f

@Composable
fun SnipListScreen(
    onStartCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var allSnips by remember { mutableStateOf<List<SnipEntry>>(emptyList()) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<Pair<SnipEntry, Float>>?>(null) }
    var searchDurationMs by remember { mutableLongStateOf(-1L) }
    var mcpRunning by remember { mutableStateOf(McpServerService.isRunning) }

    LaunchedEffect(refreshKey) {
        allSnips = withContext(Dispatchers.IO) { SnipRepository(context).getAll() }
    }

    // Live similarity search with 300ms debounce; timing excludes the debounce wait
    LaunchedEffect(query) {
        if (query.isBlank()) {
            searchResults = null
            searchDurationMs = -1L
            return@LaunchedEffect
        }
        delay(50)
        val t0 = System.currentTimeMillis()
        searchResults = withContext(Dispatchers.IO) {
            val embedding = EmbeddingGenerator.generate(context, query) ?: return@withContext null
            SnipRepository(context).findSimilar(embedding)
                .filter { (_, score) -> score >= SIMILARITY_THRESHOLD }
        }
        searchDurationMs = System.currentTimeMillis() - t0
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ── Header row ──────────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("SnipNSave", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = { refreshKey++ }) { Text("Refresh") }
        }

        // ── MCP server toggle ────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("MCP Server", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = if (mcpRunning) "Port ${McpServerService.PORT}  •  adb forward tcp:${McpServerService.PORT} tcp:${McpServerService.PORT}"
                           else "Off",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = mcpRunning,
                onCheckedChange = { on ->
                    if (on) McpServerService.start(context) else McpServerService.stop(context)
                    mcpRunning = on
                },
            )
        }

        Button(onClick = onStartCapture, modifier = Modifier.fillMaxWidth()) {
            Text("Start Background Capture")
        }

        // ── Search bar ───────────────────────────────────────────────────────
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search snips…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
        )

        if (query.isNotBlank() && searchDurationMs >= 0) {
            Text(
                text = "${searchDurationMs}ms",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }

        // ── Results ──────────────────────────────────────────────────────────
        val isSearching = query.isNotBlank()
        val displayItems: List<Pair<SnipEntry, Float?>> = when {
            isSearching && searchResults != null -> searchResults!!.map { (e, s) -> e to s }
            isSearching -> emptyList()
            else -> allSnips.map { it to null }
        }

        when {
            isSearching && searchResults != null && displayItems.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No similar snips found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            !isSearching && allSnips.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No snips yet. Tap the bubble to capture one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(displayItems, key = { (entry, _) -> entry.id }) { (entry, score) ->
                        SnipCard(entry = entry, similarityScore = score)
                    }
                }
            }
        }
    }
}
