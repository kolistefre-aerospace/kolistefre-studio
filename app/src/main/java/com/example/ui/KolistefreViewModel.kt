package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.friendlyFirestoreMessage
import com.example.data.InferenceEngine
import com.example.data.KolistefreRepository
import com.example.data.LocalPreferences
import com.example.data.ProjectTemplate
import com.example.data.TrainingScriptGenerator
import com.example.data.starterFilesFor
import com.example.model.AgentPhase
import com.example.model.AgentRun
import com.example.model.BUILT_IN_MODELS
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.EndpointProbeResult
import com.example.model.ModelProvider
import com.example.model.ProjectFile
import com.example.model.ProviderType
import com.example.model.TargetPlatform
import com.example.model.TrainingBlueprint
import com.example.model.TrainingJobType
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.model.WorkspaceProject
import com.example.model.estimateTokens
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "KolistefreVM"
private const val STOP_TIMEOUT_MS = 5_000L

data class ChatAttachment(
    val name: String,
    val content: String
)

data class StreamingState(
    val conversationId: String = "",
    val activeText: String = "",
    val activeModelId: String = "",
    val isStreaming: Boolean = false,
    val error: String? = null
)

data class AgentActionState(
    val isRunning: Boolean = false,
    val activePhase: AgentPhase = AgentPhase.PLAN,
    val statusNote: String = "",
    val error: String? = null
)

data class AiFileEditState(
    val isWorking: Boolean = false,
    val explanation: String? = null,
    val proposedCode: String? = null,
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class KolistefreViewModel(
    private val repository: KolistefreRepository,
    private val inferenceEngine: InferenceEngine,
    private val localPrefs: LocalPreferences,
    private val currentUserId: String,
    userDisplayName: String,
    userEmail: String?
) : ViewModel() {

    private val _selectedConversationId = MutableStateFlow<String?>(null)
    val selectedConversationId: StateFlow<String?> = _selectedConversationId.asStateFlow()

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    private val _selectedFileId = MutableStateFlow<String?>(null)
    val selectedFileId: StateFlow<String?> = _selectedFileId.asStateFlow()

    private val _streamingState = MutableStateFlow(StreamingState())
    val streamingState: StateFlow<StreamingState> = _streamingState.asStateFlow()

    private val _pendingAttachment = MutableStateFlow<ChatAttachment?>(null)
    val pendingAttachment: StateFlow<ChatAttachment?> = _pendingAttachment.asStateFlow()

    private val _attachedChatProjectId = MutableStateFlow<String?>(null)
    val attachedChatProjectId: StateFlow<String?> = _attachedChatProjectId.asStateFlow()

    private val _aiFileEdit = MutableStateFlow(AiFileEditState())
    val aiFileEdit: StateFlow<AiFileEditState> = _aiFileEdit.asStateFlow()

    private val _agentAction = MutableStateFlow(AgentActionState())
    val agentAction: StateFlow<AgentActionState> = _agentAction.asStateFlow()

    private val _probeResults = MutableStateFlow<Map<String, EndpointProbeResult>>(emptyMap())
    val probeResults: StateFlow<Map<String, EndpointProbeResult>> = _probeResults.asStateFlow()

    private val _probingProviderId = MutableStateFlow<String?>(null)
    val probingProviderId: StateFlow<String?> = _probingProviderId.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private var streamJob: Job? = null

    val darkMode: StateFlow<Boolean> = localPrefs.darkModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), true)

    val activeProviderId: StateFlow<String> = localPrefs.activeProviderIdFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), "builtin_hydrogen")

    val userProfile: StateFlow<UiState<UserProfile?>> =
        repository.observeUserProfile(currentUserId).toUiState("profile")

    val conversations: StateFlow<UiState<List<Conversation>>> =
        repository.observeConversations(currentUserId).toUiState("conversations")

    val messages: StateFlow<UiState<List<ChatMessage>>> =
        _selectedConversationId.flatMapLatest { convId ->
            if (convId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(currentUserId, convId).toUiStateFlow("messages")
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Success(emptyList()))

    val customProviders: StateFlow<UiState<List<ModelProvider>>> =
        repository.observeProviders(currentUserId).toUiState("providers")

    val allProviders: StateFlow<List<ModelProvider>> =
        customProviders.map { state ->
            val builtIns = BUILT_IN_MODELS.map { opt ->
                ModelProvider(
                    id = opt.id,
                    name = opt.displayName,
                    providerType = opt.providerType.name,
                    baseUrl = opt.baseUrl,
                    modelName = opt.modelName,
                    contextWindow = opt.contextWindow,
                    temperature = 0.25,
                    systemPrompt = null
                )
            }
            val extras = (state as? UiState.Success)?.data.orEmpty()
            builtIns + extras
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val activeProvider: StateFlow<ModelProvider> =
        combine(allProviders, activeProviderId) { list, activeId ->
            list.firstOrNull { it.id == activeId }
                ?: list.firstOrNull()
                ?: ModelProvider(
                    id = "builtin_hydrogen",
                    name = "Kolistefre Core (Gemini Hydrogen)",
                    providerType = ProviderType.FIREBASE_AI.name,
                    modelName = "gemini-4-hydrogen",
                    contextWindow = 1_000_000L,
                    temperature = 0.25
                )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            ModelProvider(
                id = "builtin_hydrogen",
                name = "Kolistefre Core (Gemini Hydrogen)",
                providerType = ProviderType.FIREBASE_AI.name,
                modelName = "gemini-4-hydrogen",
                contextWindow = 1_000_000L,
                temperature = 0.25
            )
        )

    val projects: StateFlow<UiState<List<WorkspaceProject>>> =
        repository.observeProjects(currentUserId).toUiState("projects")

    val projectFiles: StateFlow<UiState<List<ProjectFile>>> =
        _selectedProjectId.flatMapLatest { projId ->
            if (projId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeProjectFiles(currentUserId, projId).toUiStateFlow("project files")
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Success(emptyList()))

    val agentRuns: StateFlow<UiState<List<AgentRun>>> =
        repository.observeAgentRuns(currentUserId).toUiState("agent runs")

    val trainingBlueprints: StateFlow<UiState<List<TrainingBlueprint>>> =
        repository.observeTrainingBlueprints(currentUserId).toUiState("training blueprints")

    init {
        viewModelScope.launch {
            val isDark = localPrefs.darkModeFlow.let {
                try {
                    darkMode.value
                } catch (_: Exception) {
                    true
                }
            }
            repository.ensureUserProfile(userDisplayName, userEmail, isDark)
        }
    }

    private fun <T> Flow<T>.toUiStateFlow(label: String): Flow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing $label", root)
                emit(UiState.Error(friendlyFirestoreMessage(root)))
            }

    private fun <T> Flow<T>.toUiState(label: String): StateFlow<UiState<T>> =
        toUiStateFlow(label).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun toggleDarkMode() {
        viewModelScope.launch {
            val next = !darkMode.value
            localPrefs.setDarkMode(next)
            repository.updateDarkModePreference(next)
        }
    }

    fun selectProvider(providerId: String) {
        viewModelScope.launch {
            localPrefs.setActiveProviderId(providerId)
        }
    }

    fun setPendingAttachment(attachment: ChatAttachment?) {
        _pendingAttachment.value = attachment
    }

    fun setAttachedChatProject(projectId: String?) {
        _attachedChatProjectId.value = projectId
    }

    fun clearAiFileEdit() {
        _aiFileEdit.value = AiFileEditState()
    }

    fun startNewConversation() {
        stopGeneration()
        _selectedConversationId.value = null
        _streamingState.value = StreamingState()
    }

    fun selectConversation(conversationId: String) {
        if (_selectedConversationId.value != conversationId) {
            stopGeneration()
            _selectedConversationId.value = conversationId
            _streamingState.value = StreamingState()
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            repository.deleteConversation(conversationId)
                .onSuccess {
                    if (_selectedConversationId.value == conversationId) {
                        _selectedConversationId.value = null
                    }
                    _bannerMessage.value = "Conversation deleted."
                }
                .onFailure { _bannerMessage.value = friendlyFirestoreMessage(it) }
        }
    }

    fun sendChatMessage(rawPrompt: String, attachedProjectId: String? = _attachedChatProjectId.value) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _streamingState.value.isStreaming) return

        val provider = activeProvider.value
        val providerType = ProviderType.fromRaw(provider.providerType)
        val attachment = _pendingAttachment.value
        _pendingAttachment.value = null

        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            var convId = _selectedConversationId.value
            val isNew = convId.isNullOrBlank()
            val generatedTitle = prompt.replace(Regex("\\s+"), " ").take(48)

            if (isNew) {
                val created = repository.createConversation(
                    title = generatedTitle,
                    modelId = provider.modelName,
                    providerType = providerType,
                    systemPrompt = provider.systemPrompt,
                    projectId = attachedProjectId
                )
                convId = created.getOrElse { err ->
                    _streamingState.value = StreamingState(error = friendlyFirestoreMessage(err))
                    return@launch
                }
                _selectedConversationId.value = convId
            }

            val projectContext = if (!attachedProjectId.isNullOrBlank()) {
                try {
                    val files = repository.observeProjectFiles(currentUserId, attachedProjectId)
                        .firstOrNull().orEmpty()
                    if (files.isNotEmpty()) {
                        buildString {
                            append("[Studio Project Context]\n")
                            files.take(6).forEach { f ->
                                append("--- ${f.path} (${f.language}) ---\n")
                                append(f.content.take(2000)).append("\n\n")
                            }
                        }
                    } else null
                } catch (_: Exception) {
                    null
                }
            } else null

            val combinedContext = listOfNotNull(
                projectContext,
                attachment?.content
            ).joinToString("\n\n").takeIf { it.isNotBlank() }

            val attachmentLabel = when {
                attachment != null && projectContext != null -> "${attachment.name} + Project"
                attachment != null -> attachment.name
                projectContext != null -> "Project Context"
                else -> null
            }

            val currentMessages = (messages.value as? UiState.Success)?.data.orEmpty()
            val userSave = repository.appendMessage(
                conversationId = convId,
                role = "user",
                content = prompt,
                modelId = provider.modelName,
                providerType = providerType,
                attachmentName = attachmentLabel,
                updateTitleTo = if (isNew) generatedTitle else null
            )
            val userTokens = userSave.getOrElse { err ->
                _streamingState.value = StreamingState(conversationId = convId, error = friendlyFirestoreMessage(err))
                return@launch
            }

            streamAssistantReply(
                convId = convId,
                provider = provider,
                history = currentMessages,
                userPrompt = prompt,
                attachmentContext = combinedContext,
                userTokens = userTokens
            )
        }
    }

    fun regenerateLastReply() {
        val convId = _selectedConversationId.value ?: return
        if (_streamingState.value.isStreaming) return
        val history = (messages.value as? UiState.Success)?.data.orEmpty()
        val lastUserIdx = history.indexOfLast { it.role == "user" }
        if (lastUserIdx < 0) return
        val prompt = history[lastUserIdx].content
        val priorHistory = history.subList(0, lastUserIdx)
        val provider = activeProvider.value

        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            streamAssistantReply(
                convId = convId,
                provider = provider,
                history = priorHistory,
                userPrompt = prompt,
                attachmentContext = null,
                userTokens = 0L
            )
        }
    }

    fun stopGeneration() {
        streamJob?.cancel()
        streamJob = null
        val cur = _streamingState.value
        if (cur.isStreaming) {
            _streamingState.value = cur.copy(isStreaming = false)
        }
    }

    private suspend fun streamAssistantReply(
        convId: String,
        provider: ModelProvider,
        history: List<ChatMessage>,
        userPrompt: String,
        attachmentContext: String?,
        userTokens: Long
    ) {
        val providerType = ProviderType.fromRaw(provider.providerType)
        _streamingState.value = StreamingState(
            conversationId = convId,
            activeText = "",
            activeModelId = provider.modelName,
            isStreaming = true,
            error = null
        )
        val buffer = StringBuilder()
        try {
            inferenceEngine.streamChat(
                provider = provider,
                history = history,
                userPrompt = userPrompt,
                attachmentContext = attachmentContext
            ).collect { chunk ->
                buffer.append(chunk)
                _streamingState.value = StreamingState(
                    conversationId = convId,
                    activeText = buffer.toString(),
                    activeModelId = provider.modelName,
                    isStreaming = true,
                    error = null
                )
            }
            val finalText = buffer.toString().trim()
            if (finalText.isNotEmpty()) {
                val outTokens = repository.appendMessage(
                    conversationId = convId,
                    role = "assistant",
                    content = finalText,
                    modelId = provider.modelName,
                    providerType = providerType
                ).getOrDefault(estimateTokens(finalText))
                repository.recordUsage(userTokens + outTokens)
            }
            _streamingState.value = StreamingState(conversationId = convId, isStreaming = false)
        } catch (e: CancellationException) {
            val partial = buffer.toString().trim()
            if (partial.isNotEmpty()) {
                repository.appendMessage(
                    conversationId = convId,
                    role = "assistant",
                    content = "$partial\n\n_[Generation stopped]_",
                    modelId = provider.modelName,
                    providerType = providerType
                )
            }
            _streamingState.value = StreamingState(conversationId = convId, isStreaming = false)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Chat streaming failed", e)
            _streamingState.value = StreamingState(
                conversationId = convId,
                activeText = buffer.toString(),
                activeModelId = provider.modelName,
                isStreaming = false,
                error = e.localizedMessage ?: "Inference failed. Verify provider status and retry."
            )
        }
    }

    // --- MODEL PROVIDERS ---
    fun addCustomProvider(
        name: String,
        providerType: ProviderType,
        baseUrl: String,
        modelName: String,
        contextWindow: Long,
        temperature: Double,
        systemPrompt: String?,
        localBearerToken: String
    ) {
        viewModelScope.launch {
            if (name.isBlank() || modelName.isBlank()) {
                _bannerMessage.value = "Provider name and model identifier are required."
                return@launch
            }
            repository.addProvider(
                name = name,
                providerType = providerType,
                baseUrl = baseUrl,
                modelName = modelName,
                contextWindow = contextWindow,
                temperature = temperature,
                systemPrompt = systemPrompt
            ).onSuccess { newId ->
                if (localBearerToken.isNotBlank()) {
                    localPrefs.saveLocalProviderToken(newId, localBearerToken)
                }
                localPrefs.setActiveProviderId(newId)
                _bannerMessage.value = "Provider added (API token stays on-device only)."
            }.onFailure { err ->
                _bannerMessage.value = friendlyFirestoreMessage(err)
            }
        }
    }

    fun deleteProvider(providerId: String) {
        viewModelScope.launch {
            localPrefs.saveLocalProviderToken(providerId, "")
            repository.deleteProvider(providerId)
                .onSuccess {
                    if (activeProviderId.value == providerId) {
                        localPrefs.setActiveProviderId("builtin_hydrogen")
                    }
                    _bannerMessage.value = "Provider removed."
                }
                .onFailure { _bannerMessage.value = friendlyFirestoreMessage(it) }
        }
    }

    fun probeProvider(provider: ModelProvider) {
        viewModelScope.launch {
            _probingProviderId.value = provider.id
            val result = inferenceEngine.probeEndpoint(provider)
            _probeResults.value = _probeResults.value + (provider.id to result)
            _probingProviderId.value = null
        }
    }

    // --- PROJECTS & FILES ---
    fun selectProject(projectId: String?) {
        _selectedProjectId.value = projectId
        _selectedFileId.value = null
    }

    fun selectFile(fileId: String?) {
        _selectedFileId.value = fileId
    }

    fun createProject(
        name: String,
        description: String,
        languageStack: String,
        targetPlatform: TargetPlatform,
        template: ProjectTemplate = ProjectTemplate.EMPTY
    ) {
        viewModelScope.launch {
            if (name.isBlank()) {
                _bannerMessage.value = "Project name is required."
                return@launch
            }
            repository.createProject(name, description, languageStack, targetPlatform)
                .onSuccess { id ->
                    val starterFiles = starterFilesFor(template, name.trim())
                    for (sf in starterFiles) {
                        repository.saveProjectFile(
                            projectId = id,
                            existingFileId = null,
                            filePath = sf.path,
                            language = sf.language,
                            content = sf.content
                        )
                    }
                    _selectedProjectId.value = id
                    _bannerMessage.value = if (starterFiles.isNotEmpty()) {
                        "Project created with ${starterFiles.size} starter file(s)."
                    } else {
                        "Project created."
                    }
                }
                .onFailure { _bannerMessage.value = friendlyFirestoreMessage(it) }
        }
    }

    fun requestAiFileEdit(
        file: ProjectFile,
        currentCode: String,
        instruction: String
    ) {
        if (instruction.isBlank() || _aiFileEdit.value.isWorking) return
        viewModelScope.launch {
            val modelName = activeProvider.value.let {
                if (ProviderType.fromRaw(it.providerType) == ProviderType.FIREBASE_AI) it.modelName else "gemini-4-hydrogen"
            }
            _aiFileEdit.value = AiFileEditState(isWorking = true)
            try {
                val (explanation, updatedCode) = inferenceEngine.editOrFixCode(
                    filePath = file.path,
                    language = file.language,
                    currentCode = currentCode,
                    instruction = instruction,
                    modelName = modelName
                )
                repository.recordUsage(estimateTokens(currentCode + updatedCode))
                _aiFileEdit.value = AiFileEditState(
                    isWorking = false,
                    explanation = explanation,
                    proposedCode = updatedCode
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiFileEdit.value = AiFileEditState(
                    isWorking = false,
                    error = e.localizedMessage ?: "AI edit failed."
                )
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
                .onSuccess {
                    if (_selectedProjectId.value == projectId) {
                        _selectedProjectId.value = null
                        _selectedFileId.value = null
                    }
                    _bannerMessage.value = "Project deleted."
                }
                .onFailure { _bannerMessage.value = friendlyFirestoreMessage(it) }
        }
    }

    fun saveFile(projectId: String, fileId: String?, path: String, language: String, content: String) {
        viewModelScope.launch {
            if (path.isBlank()) {
                _bannerMessage.value = "File path is required."
                return@launch
            }
            repository.saveProjectFile(projectId, fileId, path, language, content)
                .onSuccess { id ->
                    _selectedFileId.value = id
                    _bannerMessage.value = "Saved $path"
                }
                .onFailure { _bannerMessage.value = friendlyFirestoreMessage(it) }
        }
    }

    fun deleteFile(projectId: String, fileId: String) {
        viewModelScope.launch {
            repository.deleteProjectFile(projectId, fileId)
                .onSuccess {
                    if (_selectedFileId.value == fileId) _selectedFileId.value = null
                    _bannerMessage.value = "File deleted."
                }
                .onFailure { _bannerMessage.value = friendlyFirestoreMessage(it) }
        }
    }

    // --- AUTONOMOUS AI AGENT ---
    fun runAgentPlan(goal: String, projectId: String?, errorLog: String? = null) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty() || _agentAction.value.isRunning) return

        viewModelScope.launch {
            val activeModelName = activeProvider.value.let {
                if (ProviderType.fromRaw(it.providerType) == ProviderType.FIREBASE_AI) it.modelName else "gemini-4-hydrogen"
            }
            _agentAction.value = AgentActionState(
                isRunning = true,
                activePhase = if (!errorLog.isNullOrBlank()) AgentPhase.DEBUG else AgentPhase.PLAN,
                statusNote = if (!errorLog.isNullOrBlank()) "Diagnosing error log and generating patch…" else "Planning architecture and task breakdown…"
            )

            val runId = repository.createAgentRun(
                goal = cleanGoal,
                projectId = projectId,
                modelId = activeModelName
            ).getOrElse { err ->
                _agentAction.value = AgentActionState(error = friendlyFirestoreMessage(err))
                return@launch
            }

            try {
                val contextText = if (!projectId.isNullOrBlank()) {
                    val files = repository.observeProjectFiles(currentUserId, projectId).firstOrNull().orEmpty()
                    files.take(6).joinToString("\n\n") { "File: ${it.path}\n${it.content.take(1500)}" }
                } else ""

                val draft = inferenceEngine.generateAgentPlan(
                    goal = cleanGoal,
                    projectContext = contextText,
                    modelName = activeModelName,
                    errorLog = errorLog
                )

                _agentAction.value = AgentActionState(
                    isRunning = true,
                    activePhase = AgentPhase.EXECUTE,
                    statusNote = "Writing ${draft.files.size} generated file(s) to workspace…"
                )
                repository.updateAgentRun(
                    runId = runId,
                    phase = AgentPhase.EXECUTE,
                    summary = draft.summary,
                    planSteps = draft.planSteps,
                    commandsToReview = draft.commandsToReview,
                    verificationChecks = draft.verificationChecks
                )

                // If user selected a project, actually save generated files into Firestore project workspace
                var targetProjId = projectId
                if (targetProjId.isNullOrBlank() && draft.files.isNotEmpty()) {
                    targetProjId = repository.createProject(
                        name = cleanGoal.take(40).ifBlank { "Agent Project" },
                        description = draft.summary.take(500),
                        languageStack = draft.files.firstOrNull()?.language ?: "Multi-language",
                        targetPlatform = TargetPlatform.FULL_STACK
                    ).getOrNull()
                    if (targetProjId != null) {
                        _selectedProjectId.value = targetProjId
                    }
                }

                if (!targetProjId.isNullOrBlank()) {
                    for (fileDraft in draft.files) {
                        repository.saveProjectFile(
                            projectId = targetProjId,
                            existingFileId = null,
                            filePath = fileDraft.path,
                            language = fileDraft.language,
                            content = fileDraft.content
                        )
                    }
                }

                _agentAction.value = AgentActionState(
                    isRunning = true,
                    activePhase = AgentPhase.VERIFY,
                    statusNote = "Recording verification checklist & completing run…"
                )
                repository.updateAgentRun(
                    runId = runId,
                    phase = AgentPhase.COMPLETE,
                    summary = buildString {
                        append(draft.summary)
                        if (draft.files.isNotEmpty()) {
                            append("\n\nGenerated ${draft.files.size} workspace file(s): ")
                            append(draft.files.joinToString(", ") { it.path })
                        }
                    },
                    planSteps = draft.planSteps,
                    commandsToReview = draft.commandsToReview,
                    verificationChecks = draft.verificationChecks
                )
                repository.recordUsage(estimateTokens(cleanGoal + draft.summary))
                _agentAction.value = AgentActionState(
                    isRunning = false,
                    activePhase = AgentPhase.COMPLETE,
                    statusNote = "Plan & ${draft.files.size} file(s) saved to Studio."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent run failed", e)
                repository.updateAgentRun(
                    runId = runId,
                    phase = AgentPhase.FAILED,
                    summary = e.localizedMessage ?: "Agent planning failed.",
                    planSteps = emptyList(),
                    commandsToReview = emptyList(),
                    verificationChecks = emptyList()
                )
                _agentAction.value = AgentActionState(
                    isRunning = false,
                    activePhase = AgentPhase.FAILED,
                    error = e.localizedMessage ?: "Agent planning failed."
                )
            }
        }
    }

    // --- TRAINING & RAG BLUEPRINTS ---
    fun createTrainingBlueprint(
        name: String,
        jobType: TrainingJobType,
        baseModel: String,
        datasetName: String,
        datasetNotes: String?,
        loraRank: Long,
        learningRate: String,
        epochs: Long,
        batchSize: Long
    ) {
        viewModelScope.launch {
            if (name.isBlank() || baseModel.isBlank() || datasetName.isBlank()) {
                _bannerMessage.value = "Name, base model, and dataset path are required."
                return@launch
            }
            val script = TrainingScriptGenerator.generate(
                name = name,
                jobType = jobType,
                baseModel = baseModel,
                datasetName = datasetName,
                loraRank = loraRank,
                learningRate = learningRate,
                epochs = epochs,
                batchSize = batchSize
            )
            repository.saveTrainingBlueprint(
                name = name,
                jobType = jobType,
                baseModel = baseModel,
                datasetName = datasetName,
                datasetNotes = datasetNotes,
                loraRank = loraRank,
                learningRate = learningRate,
                epochs = epochs,
                batchSize = batchSize,
                generatedScript = script
            ).onSuccess {
                _bannerMessage.value = "Blueprint saved & ready to export to GPU host."
            }.onFailure { err ->
                _bannerMessage.value = friendlyFirestoreMessage(err)
            }
        }
    }

    fun deleteTrainingBlueprint(configId: String) {
        viewModelScope.launch {
            repository.deleteTrainingBlueprint(configId)
                .onSuccess { _bannerMessage.value = "Blueprint removed." }
                .onFailure { _bannerMessage.value = friendlyFirestoreMessage(it) }
        }
    }
}
