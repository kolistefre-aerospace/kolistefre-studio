package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ProjectTemplate
import com.example.model.ProjectFile
import com.example.model.TargetPlatform
import com.example.model.UiState
import com.example.model.WorkspaceProject
import com.example.ui.AiFileEditState
import com.example.ui.KolistefreViewModel
import com.example.ui.components.CodeBlockCard
import com.example.ui.components.StatusPill
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    viewModel: KolistefreViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val projectsState by viewModel.projects.collectAsStateWithLifecycle()
    val filesState by viewModel.projectFiles.collectAsStateWithLifecycle()
    val selectedProjectId by viewModel.selectedProjectId.collectAsStateWithLifecycle()
    val selectedFileId by viewModel.selectedFileId.collectAsStateWithLifecycle()
    val aiEditState by viewModel.aiFileEdit.collectAsStateWithLifecycle()

    val projects = (projectsState as? UiState.Success)?.data.orEmpty()
    val files = (filesState as? UiState.Success)?.data.orEmpty()
    val selectedProject = projects.firstOrNull { it.id == selectedProjectId }
    val selectedFile = files.firstOrNull { it.id == selectedFileId }

    var showCreateProject by remember { mutableStateOf(false) }
    var showCreateFile by remember { mutableStateOf(false) }
    var showAiEditSheet by remember { mutableStateOf(false) }
    var previewMode by remember(selectedFile?.id) { mutableStateOf(false) }
    var editorContent by remember(selectedFile?.id) { mutableStateOf(selectedFile?.content.orEmpty()) }

    LaunchedEffect(selectedFile?.id, selectedFile?.content) {
        if (selectedFile != null) {
            editorContent = selectedFile.content
        }
    }

    if (selectedFile != null && selectedProject != null) {
        val isHtml = selectedFile.path.endsWith(".html", ignoreCase = true) ||
            selectedFile.path.endsWith(".htm", ignoreCase = true) ||
            selectedFile.language.equals("html", ignoreCase = true)

        BackHandler {
            if (previewMode) previewMode = false else viewModel.selectFile(null)
        }

        FileEditorView(
            project = selectedProject,
            file = selectedFile,
            content = editorContent,
            isHtmlFile = isHtml,
            previewMode = previewMode,
            onTogglePreview = { previewMode = !previewMode },
            onContentChange = { editorContent = it },
            onBack = { viewModel.selectFile(null) },
            onAiEdit = {
                viewModel.clearAiFileEdit()
                showAiEditSheet = true
            },
            onSave = {
                viewModel.saveFile(
                    projectId = selectedProject.id,
                    fileId = selectedFile.id,
                    path = selectedFile.path,
                    language = selectedFile.language,
                    content = editorContent
                )
            },
            onCopy = { copyToClipboard(context, selectedFile.path, editorContent) },
            onShare = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "${selectedProject.name}/${selectedFile.path}")
                    putExtra(Intent.EXTRA_TEXT, editorContent)
                }
                context.startActivity(Intent.createChooser(intent, "Export ${selectedFile.path}"))
            },
            onDelete = { viewModel.deleteFile(selectedProject.id, selectedFile.id) },
            modifier = modifier
        )

        if (showAiEditSheet) {
            ModalBottomSheet(
                onDismissRequest = { showAiEditSheet = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                AiCodeEditSheetContent(
                    filePath = selectedFile.path,
                    state = aiEditState,
                    onGenerate = { instruction ->
                        viewModel.requestAiFileEdit(selectedFile, editorContent, instruction)
                    },
                    onApply = { updatedCode ->
                        editorContent = updatedCode
                        viewModel.saveFile(
                            projectId = selectedProject.id,
                            fileId = selectedFile.id,
                            path = selectedFile.path,
                            language = selectedFile.language,
                            content = updatedCode
                        )
                        viewModel.clearAiFileEdit()
                        showAiEditSheet = false
                    }
                )
            }
        }
    } else if (selectedProject != null) {
        BackHandler { viewModel.selectProject(null) }
        ProjectFilesView(
            project = selectedProject,
            files = files,
            onBack = { viewModel.selectProject(null) },
            onCreateFile = { showCreateFile = true },
            onOpenFile = { viewModel.selectFile(it.id) },
            onDeleteFile = { viewModel.deleteFile(selectedProject.id, it.id) },
            onExportProject = {
                val bundle = buildString {
                    append("# Project: ${selectedProject.name}\n")
                    append("# Stack: ${selectedProject.languageStack}\n\n")
                    files.forEach { f ->
                        append("===== FILE: ${f.path} =====\n")
                        append(f.content).append("\n\n")
                    }
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "${selectedProject.name} Export")
                    putExtra(Intent.EXTRA_TEXT, bundle)
                }
                context.startActivity(Intent.createChooser(intent, "Export Project Bundle"))
            },
            modifier = modifier
        )
    } else {
        ProjectsListView(
            projects = projects,
            onCreateProject = { showCreateProject = true },
            onOpenProject = { viewModel.selectProject(it.id) },
            onDeleteProject = { viewModel.deleteProject(it.id) },
            modifier = modifier
        )
    }

    if (showCreateProject) {
        CreateProjectDialog(
            onDismiss = { showCreateProject = false },
            onCreate = { name, desc, stack, platform, template ->
                viewModel.createProject(name, desc, stack, platform, template)
                showCreateProject = false
            }
        )
    }

    if (showCreateFile && selectedProject != null) {
        CreateFileDialog(
            onDismiss = { showCreateFile = false },
            onCreate = { path, language, initialContent ->
                viewModel.saveFile(selectedProject.id, null, path, language, initialContent)
                showCreateFile = false
            }
        )
    }
}

@Composable
private fun ProjectsListView(
    projects: List<WorkspaceProject>,
    onCreateProject: () -> Unit,
    onOpenProject: (WorkspaceProject) -> Unit,
    onDeleteProject: (WorkspaceProject) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Dev Studio",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Templates, AI code editor, and live preview",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onCreateProject,
                    modifier = Modifier.testTag("create_project_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New")
                }
            }
        }

        if (projects.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text("No projects yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Tap New to pick a starter template (Web App, FastAPI, Compose) or run the Autonomous Agent.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(projects, key = { it.id }) { proj ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenProject(proj) }
                        .testTag("project_card_${proj.id}"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = proj.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                StatusPill(label = TargetPlatform.fromRaw(proj.targetPlatform).label.uppercase())
                            }
                            if (proj.description.isNotBlank()) {
                                Text(
                                    text = proj.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = proj.languageStack,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { onDeleteProject(proj) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete project",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectFilesView(
    project: WorkspaceProject,
    files: List<ProjectFile>,
    onBack: () -> Unit,
    onCreateFile: () -> Unit,
    onOpenFile: (ProjectFile) -> Unit,
    onDeleteFile: (ProjectFile) -> Unit,
    onExportProject: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to projects")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${files.size} file(s) · ${project.languageStack}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (files.isNotEmpty()) {
                    IconButton(onClick = onExportProject) {
                        Icon(Icons.Rounded.Share, contentDescription = "Export project files")
                    }
                }
                IconButton(onClick = onCreateFile, modifier = Modifier.testTag("add_file_button")) {
                    Icon(Icons.Rounded.Add, contentDescription = "Create file", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (files.isEmpty()) {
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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Code, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(34.dp))
                            Text("Empty file tree", style = MaterialTheme.typography.titleSmall)
                            Text("Tap + to create a source file or ask the Agent to scaffold code here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                items(files, key = { it.id }) { file ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenFile(file) },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.path,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${file.language.uppercase()} · ${file.content.lines().size} lines",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteFile(file) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete file", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileEditorView(
    project: WorkspaceProject,
    file: ProjectFile,
    content: String,
    isHtmlFile: Boolean,
    previewMode: Boolean,
    onTogglePreview: () -> Unit,
    onContentChange: (String) -> Unit,
    onBack: () -> Unit,
    onAiEdit: () -> Unit,
    onSave: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lineCount = remember(content) { content.lines().size.coerceAtLeast(1) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to files")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = file.path,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${project.name} · ${if (previewMode) "LIVE PREVIEW" else file.language.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onAiEdit, modifier = Modifier.testTag("ai_edit_file_button")) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = "Edit or fix with AI", tint = MaterialTheme.colorScheme.primary)
                    }
                    if (isHtmlFile) {
                        IconButton(onClick = onTogglePreview, modifier = Modifier.testTag("toggle_preview_button")) {
                            Icon(
                                imageVector = if (previewMode) Icons.Rounded.Code else Icons.Rounded.PlayArrow,
                                contentDescription = if (previewMode) "Show code editor" else "Live HTML preview",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    IconButton(onClick = onSave, modifier = Modifier.testTag("save_file_button")) {
                        Icon(Icons.Rounded.Save, contentDescription = "Save file", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onCopy, shape = RoundedCornerShape(8.dp)) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy")
                    }
                    OutlinedButton(onClick = onShare, shape = RoundedCornerShape(8.dp)) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export")
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete file", modifier = Modifier.size(20.dp))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        if (previewMode && isHtmlFile) {
            SandboxedHtmlPreview(
                html = content,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(horizontalAlignment = Alignment.End) {
                        for (i in 1..lineCount) {
                            Text(
                                text = i.toString(),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                        }
                    }
                    BasicTextField(
                        value = content,
                        onValueChange = onContentChange,
                        textStyle = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("code_editor_input")
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SandboxedHtmlPreview(
    html: String,
    modifier: Modifier = Modifier
) {
    val consoleLogs = remember { mutableStateListOf<String>() }

    Column(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    webViewClient = WebViewClient()
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                            val prefix = msg.messageLevel().name
                            consoleLogs.add("[$prefix] ${msg.message()} (L${msg.lineNumber()})")
                            if (consoleLogs.size > 40) consoleLogs.removeAt(0)
                            return true
                        }
                    }
                }
            },
            update = { webView ->
                webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PREVIEW CONSOLE (${consoleLogs.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (consoleLogs.isNotEmpty()) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { consoleLogs.clear() }
                        )
                    }
                }
                if (consoleLogs.isEmpty()) {
                    Text(
                        text = "Console logs and JS errors appear here.",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    consoleLogs.takeLast(5).forEach { entry ->
                        Text(
                            text = entry,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (entry.startsWith("[ERROR]")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiCodeEditSheetContent(
    filePath: String,
    state: AiFileEditState,
    onGenerate: (String) -> Unit,
    onApply: (String) -> Unit
) {
    var instruction by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("AI Edit · $filePath", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = instruction,
            onValueChange = { instruction = it },
            label = { Text("Describe the change or bug fix") },
            placeholder = { Text("e.g. Add input validation and error handling") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { onGenerate(instruction) },
            enabled = instruction.isNotBlank() && !state.isWorking,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            if (state.isWorking) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Generating patch…")
            } else {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Generate Code Update")
            }
        }

        if (!state.error.isNullOrBlank()) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(8.dp)) {
                Text(state.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp))
            }
        }

        if (!state.proposedCode.isNullOrBlank()) {
            Text(state.explanation.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            CodeBlockCard(language = "updated", code = state.proposedCode)
            Button(
                onClick = { onApply(state.proposedCode) },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Apply & Save File")
            }
        }
    }
}

@Composable
private fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, String, TargetPlatform, ProjectTemplate) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var template by remember { mutableStateOf(ProjectTemplate.WEB_APP) }
    var stack by remember { mutableStateOf(ProjectTemplate.WEB_APP.defaultStack) }
    var platform by remember { mutableStateOf(ProjectTemplate.WEB_APP.platform) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Studio Project") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Starter Template", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ProjectTemplate.entries.forEach { tpl ->
                        FilterChip(
                            selected = template == tpl,
                            onClick = {
                                template = tpl
                                stack = tpl.defaultStack
                                platform = tpl.platform
                            },
                            label = { Text(tpl.label) }
                        )
                    }
                }
                Text(template.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Project Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = stack,
                    onValueChange = { stack = it },
                    label = { Text("Language / Stack") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, description, stack, platform, template) },
                enabled = name.isNotBlank()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun CreateFileDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, String) -> Unit
) {
    var path by remember { mutableStateOf("index.html") }
    var language by remember { mutableStateOf("html") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Source File") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("File Path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = language,
                    onValueChange = { language = it },
                    label = { Text("Language") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(path, language, "") },
                enabled = path.isNotBlank()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
