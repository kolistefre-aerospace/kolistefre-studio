package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.BUILT_IN_MODELS
import com.example.model.EndpointProbeResult
import com.example.model.ModelProvider
import com.example.model.ProviderType
import com.example.model.TrainingBlueprint
import com.example.model.TrainingJobType
import com.example.model.UiState
import com.example.ui.KolistefreViewModel
import com.example.ui.components.CodeBlockCard
import com.example.ui.components.StatusPill
import com.example.ui.components.copyToClipboard

@Composable
fun ModelsScreen(
    viewModel: KolistefreViewModel,
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val tabs = listOf("Providers", "Training")

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Models & Training",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                        modifier = Modifier.testTag("models_tab_${label.lowercase()}")
                    ) {
                        Text(label)
                    }
                }
            }
        }

        if (selectedTab == 0) {
            ProvidersTab(viewModel = viewModel, modifier = Modifier.weight(1f))
        } else {
            TrainingTab(viewModel = viewModel, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ProvidersTab(
    viewModel: KolistefreViewModel,
    modifier: Modifier = Modifier
) {
    val allProviders by viewModel.allProviders.collectAsStateWithLifecycle()
    val activeProviderId by viewModel.activeProviderId.collectAsStateWithLifecycle()
    val probeResults by viewModel.probeResults.collectAsStateWithLifecycle()
    val probingId by viewModel.probingProviderId.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }

    val builtInIds = remember { BUILT_IN_MODELS.map { it.id }.toSet() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Inference Endpoints",
                    style = MaterialTheme.typography.titleMedium
                )
                Button(
                    onClick = { showAddDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("add_provider_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Server")
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Connect self-hosted Ollama (e.g. Qwen Coder, LLaMA) or OpenAI-compatible vLLM/Hugging Face servers. Bearer tokens stay on this device only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(allProviders, key = { it.id }) { provider ->
            ProviderCard(
                provider = provider,
                isActive = provider.id == activeProviderId,
                isBuiltIn = provider.id in builtInIds,
                isProbing = probingId == provider.id,
                probeResult = probeResults[provider.id],
                onSelect = { viewModel.selectProvider(provider.id) },
                onProbe = { viewModel.probeProvider(provider) },
                onDelete = { viewModel.deleteProvider(provider.id) }
            )
        }
    }

    if (showAddDialog) {
        AddProviderDialog(
            onDismiss = { showAddDialog = false },
            onSave = { name, type, baseUrl, modelName, ctx, temp, sys, token ->
                viewModel.addCustomProvider(name, type, baseUrl, modelName, ctx, temp, sys, token)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun ProviderCard(
    provider: ModelProvider,
    isActive: Boolean,
    isBuiltIn: Boolean,
    isProbing: Boolean,
    probeResult: EndpointProbeResult?,
    onSelect: () -> Unit,
    onProbe: () -> Unit,
    onDelete: () -> Unit
) {
    val type = ProviderType.fromRaw(provider.providerType)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onSelect() },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = provider.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = provider.modelName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (isActive) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Active provider",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(label = type.label.uppercase())
                StatusPill(
                    label = "CTX ${provider.contextWindow / 1000}K",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            }

            if (!provider.baseUrl.isNullOrBlank()) {
                Text(
                    text = provider.baseUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (probeResult != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (probeResult.reachable) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(
                            text = probeResult.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (probeResult.reachable) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onErrorContainer
                        )
                        if (probeResult.discoveredModels.isNotEmpty()) {
                            Text(
                                text = "Models: ${probeResult.discoveredModels.take(4).joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onProbe,
                    enabled = !isProbing,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("probe_endpoint_button")
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Probe")
                }
                Spacer(modifier = Modifier.weight(1f))
                if (!isBuiltIn) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete provider", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrainingTab(
    viewModel: KolistefreViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.trainingBlueprints.collectAsStateWithLifecycle()
    val blueprints = (state as? UiState.Success)?.data.orEmpty()
    var showBuilder by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Training Blueprints", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = { showBuilder = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("new_training_blueprint_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New")
                }
            }
        }

        // Honest Fine-Tuning vs RAG Separation Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Fine-Tuning vs. RAG Distinction",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "LoRA/QLoRA modifies adapter weights on an external CUDA GPU host. RAG Ingestion only builds a FAISS vector index for retrieval. No GPU training runs on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (blueprints.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("No training blueprints yet", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Generate real PyTorch + PEFT QLoRA or FAISS RAG scripts ready to run on your GPU server.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(blueprints, key = { it.id }) { bp ->
                BlueprintCard(
                    blueprint = bp,
                    onCopy = { copyToClipboard(context, bp.name, bp.generatedScript) },
                    onShare = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "${bp.name}.py")
                            putExtra(Intent.EXTRA_TEXT, bp.generatedScript)
                        }
                        context.startActivity(Intent.createChooser(intent, "Export Training Script"))
                    },
                    onDelete = { viewModel.deleteTrainingBlueprint(bp.id) }
                )
            }
        }
    }

    if (showBuilder) {
        CreateBlueprintDialog(
            onDismiss = { showBuilder = false },
            onSave = { name, type, baseModel, dataset, notes, rank, lr, epochs, batch ->
                viewModel.createTrainingBlueprint(name, type, baseModel, dataset, notes, rank, lr, epochs, batch)
                showBuilder = false
            }
        )
    }
}

@Composable
private fun BlueprintCard(
    blueprint: TrainingBlueprint,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val jobType = TrainingJobType.fromRaw(blueprint.jobType)
    var expanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(label = jobType.label.uppercase())
                    StatusPill(
                        label = "EXPORTABLE BLUEPRINT",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete blueprint", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(blueprint.name, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Base: ${blueprint.baseModel}\nDataset: ${blueprint.datasetName}\nLoRA r=${blueprint.loraRank} · LR ${blueprint.learningRate} · Epochs ${blueprint.epochs} · Batch ${blueprint.batchSize}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { expanded = !expanded }, shape = RoundedCornerShape(8.dp)) {
                    Text(if (expanded) "Hide Script" else "View Script")
                }
                OutlinedButton(onClick = onCopy, shape = RoundedCornerShape(8.dp)) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Copy")
                }
                IconButton(onClick = onShare) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share Python script")
                }
            }

            if (expanded) {
                CodeBlockCard(language = "python", code = blueprint.generatedScript)
            }
        }
    }
}

@Composable
private fun AddProviderDialog(
    onDismiss: () -> Unit,
    onSave: (String, ProviderType, String, String, Long, Double, String?, String) -> Unit
) {
    var name by remember { mutableStateOf("Local Ollama Qwen") }
    var type by remember { mutableStateOf(ProviderType.OLLAMA) }
    var baseUrl by remember { mutableStateOf("http://10.0.2.2:11434") }
    var modelName by remember { mutableStateOf("qwen2.5-coder:7b") }
    var contextWindow by remember { mutableStateOf("32768") }
    var temperature by remember { mutableStateOf("0.2") }
    var systemPrompt by remember { mutableStateOf("") }
    var localToken by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Model Endpoint") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == ProviderType.OLLAMA,
                        onClick = {
                            type = ProviderType.OLLAMA
                            baseUrl = "http://10.0.2.2:11434"
                            modelName = "qwen2.5-coder:7b"
                        },
                        label = { Text("Ollama") }
                    )
                    FilterChip(
                        selected = type == ProviderType.OPENAI_COMPATIBLE,
                        onClick = {
                            type = ProviderType.OPENAI_COMPATIBLE
                            baseUrl = "https://your-server.example/v1"
                            modelName = "meta-llama/Llama-3.1-8B-Instruct"
                        },
                        label = { Text("OpenAI-Compat") }
                    )
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = modelName, onValueChange = { modelName = it }, label = { Text("Model ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = contextWindow, onValueChange = { contextWindow = it }, label = { Text("Context") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = temperature, onValueChange = { temperature = it }, label = { Text("Temp") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = localToken,
                    onValueChange = { localToken = it },
                    label = { Text("Bearer Token (Device-only)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        name,
                        type,
                        baseUrl,
                        modelName,
                        contextWindow.toLongOrNull() ?: 32768L,
                        temperature.toDoubleOrNull() ?: 0.2,
                        systemPrompt.takeIf { it.isNotBlank() },
                        localToken
                    )
                },
                enabled = name.isNotBlank() && modelName.isNotBlank() && baseUrl.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun CreateBlueprintDialog(
    onDismiss: () -> Unit,
    onSave: (String, TrainingJobType, String, String, String?, Long, String, Long, Long) -> Unit
) {
    var name by remember { mutableStateOf("Kolistefre Coder v1") }
    var jobType by remember { mutableStateOf(TrainingJobType.QLORA_FINETUNE) }
    var baseModel by remember { mutableStateOf("Qwen/Qwen2.5-Coder-7B-Instruct") }
    var datasetName by remember { mutableStateOf("datasets/kolistefre_code.jsonl") }
    var loraRank by remember { mutableStateOf("16") }
    var learningRate by remember { mutableStateOf("2e-4") }
    var epochs by remember { mutableStateOf("3") }
    var batchSize by remember { mutableStateOf("4") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Training Blueprint") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TrainingJobType.entries.forEach { jt ->
                        FilterChip(
                            selected = jobType == jt,
                            onClick = { jobType = jt },
                            label = { Text(jt.label) }
                        )
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Blueprint Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = baseModel, onValueChange = { baseModel = it }, label = { Text("Base Model") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = datasetName, onValueChange = { datasetName = it }, label = { Text("Dataset Path / HF ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (jobType != TrainingJobType.RAG_INGESTION) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = loraRank, onValueChange = { loraRank = it }, label = { Text("LoRA r") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = learningRate, onValueChange = { learningRate = it }, label = { Text("LR") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = epochs, onValueChange = { epochs = it }, label = { Text("Epochs") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = batchSize, onValueChange = { batchSize = it }, label = { Text("Batch") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        name,
                        jobType,
                        baseModel,
                        datasetName,
                        null,
                        loraRank.toLongOrNull() ?: 16L,
                        learningRate,
                        epochs.toLongOrNull() ?: 3L,
                        batchSize.toLongOrNull() ?: 4L
                    )
                },
                enabled = name.isNotBlank() && baseModel.isNotBlank() && datasetName.isNotBlank()
            ) {
                Text("Generate")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
