package com.mattcorrigan.snipnsave

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mattcorrigan.snipnsave.model.LlmSession
import com.mattcorrigan.snipnsave.model.LlmSessionState
import com.mattcorrigan.snipnsave.model.ModelManager
import com.mattcorrigan.snipnsave.model.ModelState
import com.mattcorrigan.snipnsave.model.PreferredBackend
import com.mattcorrigan.snipnsave.service.ScreenshotAccessibilityService
import com.mattcorrigan.snipnsave.ui.theme.SnipNSaveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* notification permission result — no action needed, proceed regardless */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SnipNSaveTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    AppScreen(
                        modifier = Modifier.padding(innerPadding),
                        onStartBackgroundCapture = { requestPermissionsAndStart() }
                    )
                }
            }
        }
    }

    private fun requestPermissionsAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow 'Display over other apps' for SnipNSave", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                    data = android.net.Uri.parse("package:$packageName")
                }
            )
            return
        }
        if (!isAccessibilityServiceEnabled()) {
            Toast.makeText(this, "Enable 'SnipNSave' under Accessibility services", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        Toast.makeText(this, "Background capture is active", Toast.LENGTH_SHORT).show()
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val flat = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val target = ComponentName(this, ScreenshotAccessibilityService::class.java).flattenToString()
        return flat.split(':').any { it.equals(target, ignoreCase = true) }
    }
}

@Composable
fun AppScreen(modifier: Modifier = Modifier, onStartBackgroundCapture: () -> Unit = {}) {
    val context = LocalContext.current
    val modelManager = remember { ModelManager(context.applicationContext) }

    DisposableEffect(Unit) {
        onDispose { modelManager.release() }
    }

    val modelState by modelManager.state.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("SnipNSave", style = MaterialTheme.typography.headlineMedium)

        Button(onClick = onStartBackgroundCapture, modifier = Modifier.fillMaxWidth()) {
            Text("Start Background Capture")
        }

        when (val state = modelState) {
            is ModelState.Checking -> {
                CircularProgressIndicator()
                Text("Checking for models...", style = MaterialTheme.typography.bodySmall)
            }

            is ModelState.NoModelsFound -> {
                NoModelsFound(directory = state.directory, onRefresh = { modelManager.checkModel() })
            }

            is ModelState.ModelsAvailable -> {
                ModelPicker(
                    models = state.models,
                    onSelect = { file, backend -> modelManager.selectModel(file.absolutePath, backend) },
                    onRefresh = { modelManager.checkModel() },
                )
            }

            is ModelState.Ready -> {
                LlmChatScreen(
                    modelPath = state.modelPath,
                    initialBackend = state.preferredBackend,
                    onChangeModel = { modelManager.deselectModel() },
                )
            }

            is ModelState.Error -> {
                Text(
                    text = state.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(onClick = { modelManager.checkModel() }) {
                    Text("Retry")
                }
            }
        }
    }
}

@Composable
private fun NoModelsFound(directory: String, onRefresh: () -> Unit) {
    Text("No models found", style = MaterialTheme.typography.titleMedium)
    Text(
        text = "Sideload one or more .litertlm model files into this directory, then tap Refresh:",
        style = MaterialTheme.typography.bodyMedium
    )
    Text(text = directory, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary)
    Text(text = "adb push model.litertlm \"$directory/\"",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary)
    Button(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
        Text("Refresh")
    }
}

@Composable
private fun BackendSelector(selected: PreferredBackend, onSelect: (PreferredBackend) -> Unit) {
    val options = PreferredBackend.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, backend ->
            SegmentedButton(
                selected = selected == backend,
                onClick = { onSelect(backend) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                label = { Text(backend.label) },
            )
        }
    }
}

@Composable
private fun ModelPicker(
    models: List<File>,
    onSelect: (File, PreferredBackend) -> Unit,
    onRefresh: () -> Unit,
) {
    var selectedBackend by remember { mutableStateOf(PreferredBackend.AUTO) }

    Text("Select a model", style = MaterialTheme.typography.titleMedium)
    BackendSelector(selected = selectedBackend, onSelect = { selectedBackend = it })
    models.forEach { file ->
        OutlinedButton(
            onClick = { onSelect(file, selectedBackend) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(file.name)
        }
    }
    HorizontalDivider()
    OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
        Text("Refresh")
    }
}

@Composable
fun LlmChatScreen(
    modelPath: String,
    initialBackend: PreferredBackend,
    onChangeModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val session = remember(modelPath) { LlmSession(context.applicationContext, modelPath, initialBackend) }

    DisposableEffect(modelPath) {
        onDispose { session.release() }
    }

    val sessionState by session.state.collectAsState()
    val response by session.response.collectAsState()
    val isGenerating by session.isGenerating.collectAsState()
    var prompt by remember { mutableStateOf("") }
    var reloadBackend by remember(modelPath) { mutableStateOf(initialBackend) }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var imageBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(selectedImageUri) {
        imageBitmap = selectedImageUri?.let { uri ->
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                }.getOrNull()
            }
        }
    }

    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> selectedImageUri = uri }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(File(modelPath).name, style = MaterialTheme.typography.titleSmall)

        when (val state = sessionState) {
            is LlmSessionState.Loading -> {
                CircularProgressIndicator()
                Text("Loading model into memory...", style = MaterialTheme.typography.bodySmall)
            }

            is LlmSessionState.Unloaded -> {
                Text("Model unloaded", style = MaterialTheme.typography.bodyMedium)
                BackendSelector(selected = reloadBackend, onSelect = { reloadBackend = it })
                Button(
                    onClick = { session.reload(reloadBackend) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Load")
                }
                OutlinedButton(onClick = onChangeModel, modifier = Modifier.fillMaxWidth()) {
                    Text("Change model")
                }
            }

            is LlmSessionState.Error -> {
                Text(
                    text = state.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(onClick = onChangeModel, modifier = Modifier.fillMaxWidth()) {
                    Text("Choose a different model")
                }
            }

            is LlmSessionState.Ready -> {
                Text(
                    text = "Backend: ${state.backend}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )

                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("Enter prompt") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isGenerating,
                    minLines = 3
                )

                if (state.backend == "GPU") {
                    if (imageBitmap != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Image(
                                bitmap = imageBitmap!!,
                                contentDescription = "Attached image",
                                modifier = Modifier.size(72.dp),
                                contentScale = ContentScale.Crop
                            )
                            OutlinedButton(onClick = { selectedImageUri = null }) {
                                Text("Remove")
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                imageLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isGenerating,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Attach Image")
                        }
                    }
                }

                Button(
                    onClick = {
                        session.sendMessage(prompt, selectedImageUri)
                        selectedImageUri = null
                    },
                    enabled = !isGenerating && prompt.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Generate")
                }

                if (isGenerating) {
                    OutlinedButton(
                        onClick = { session.stopGeneration() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Stop")
                    }
                }

                if (isGenerating || response.isNotEmpty()) {
                    Text("Response:", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = if (isGenerating && response.isEmpty()) "..." else response,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                HorizontalDivider()
                OutlinedButton(
                    onClick = { session.unload() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Unload model")
                }
                OutlinedButton(onClick = onChangeModel, modifier = Modifier.fillMaxWidth()) {
                    Text("Change model")
                }
            }
        }
    }
}
