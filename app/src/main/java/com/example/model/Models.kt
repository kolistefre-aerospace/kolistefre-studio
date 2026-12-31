package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ProviderType(val label: String) {
    FIREBASE_AI("Firebase AI Logic"),
    OLLAMA("Ollama (Self-Hosted)"),
    OPENAI_COMPATIBLE("OpenAI-Compatible Endpoint");

    companion object {
        fun fromRaw(raw: String?): ProviderType =
            entries.firstOrNull { it.name == raw } ?: FIREBASE_AI
    }
}

enum class TargetPlatform(val label: String) {
    ANDROID("Android"),
    WEB("Web"),
    BACKEND("Backend"),
    PYTHON_AI("Python AI"),
    FULL_STACK("Full Stack");

    companion object {
        fun fromRaw(raw: String?): TargetPlatform =
            entries.firstOrNull { it.name == raw } ?: FULL_STACK
    }
}

enum class AgentPhase(val label: String) {
    PLAN("PLAN"),
    EXECUTE("EXECUTE"),
    OBSERVE("OBSERVE"),
    DEBUG("DEBUG"),
    VERIFY("VERIFY"),
    COMPLETE("COMPLETE"),
    FAILED("FAILED");

    companion object {
        fun fromRaw(raw: String?): AgentPhase =
            entries.firstOrNull { it.name == raw } ?: PLAN
    }
}

enum class TrainingJobType(val label: String) {
    QLORA_FINETUNE("QLoRA Fine-Tune"),
    LORA_FINETUNE("LoRA Fine-Tune"),
    RAG_INGESTION("RAG Ingestion");

    companion object {
        fun fromRaw(raw: String?): TrainingJobType =
            entries.firstOrNull { it.name == raw } ?: QLORA_FINETUNE
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val displayName: String = "",
    val email: String? = null,
    val preferredProviderId: String? = null,
    val darkMode: Boolean = true,
    val totalEstimatedTokens: Long = 0L,
    val totalRequests: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val title: String = "",
    val modelId: String = "gemini-4-hydrogen",
    val providerType: String = ProviderType.FIREBASE_AI.name,
    val systemPrompt: String? = null,
    val projectId: String? = null,
    val messageCount: Long = 0L,
    val estimatedTokens: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val role: String = "user",
    val content: String = "",
    val modelId: String = "gemini-4-hydrogen",
    val providerType: String = ProviderType.FIREBASE_AI.name,
    val tokenEstimate: Long = 0L,
    val attachmentName: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ModelProvider(
    @DocumentId val id: String = "",
    val name: String = "",
    val providerType: String = ProviderType.FIREBASE_AI.name,
    val baseUrl: String? = null,
    val modelName: String = "gemini-4-hydrogen",
    val contextWindow: Long = 32768L,
    val temperature: Double = 0.25,
    val systemPrompt: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WorkspaceProject(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val languageStack: String = "Kotlin / Jetpack Compose",
    val targetPlatform: String = TargetPlatform.ANDROID.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ProjectFile(
    @DocumentId val id: String = "",
    val path: String = "",
    val language: String = "kotlin",
    val content: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AgentRun(
    @DocumentId val id: String = "",
    val goal: String = "",
    val projectId: String? = null,
    val modelId: String = "gemini-4-hydrogen",
    val phase: String = AgentPhase.PLAN.name,
    val summary: String = "",
    val planSteps: List<String> = emptyList(),
    val commandsToReview: List<String> = emptyList(),
    val verificationChecks: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TrainingBlueprint(
    @DocumentId val id: String = "",
    val name: String = "",
    val jobType: String = TrainingJobType.QLORA_FINETUNE.name,
    val baseModel: String = "Qwen/Qwen2.5-Coder-7B-Instruct",
    val datasetName: String = "",
    val datasetNotes: String? = null,
    val loraRank: Long = 16L,
    val learningRate: String = "2e-4",
    val epochs: Long = 3L,
    val batchSize: Long = 4L,
    val status: String = "BLUEPRINT",
    val generatedScript: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class BuiltInModelOption(
    val id: String,
    val displayName: String,
    val providerType: ProviderType,
    val modelName: String,
    val contextWindow: Long,
    val summary: String,
    val baseUrl: String? = null
)

val BUILT_IN_MODELS: List<BuiltInModelOption> = listOf(
    BuiltInModelOption(
        id = "builtin_hydrogen",
        displayName = "Kolistefre Core (Gemini Hydrogen)",
        providerType = ProviderType.FIREBASE_AI,
        modelName = "gemini-4-hydrogen",
        contextWindow = 1000000L,
        summary = "Default coding & architecture model with low-latency thinking and automatic fallback."
    ),
    BuiltInModelOption(
        id = "builtin_flash_lite",
        displayName = "Kolistefre Fast (Flash-Lite)",
        providerType = ProviderType.FIREBASE_AI,
        modelName = "gemini-3.5-flash-lite",
        contextWindow = 1000000L,
        summary = "Ultra-fast responses for quick edits, summaries, and interactive debugging."
    ),
    BuiltInModelOption(
        id = "builtin_flash_38",
        displayName = "Kolistefre Deep (Gemini 3.8 Flash)",
        providerType = ProviderType.FIREBASE_AI,
        modelName = "gemini-3.8-flash",
        contextWindow = 1000000L,
        summary = "Alternative general-purpose model for complex code generation and analysis."
    )
)

data class AgentPlanDraft(
    val summary: String,
    val planSteps: List<String>,
    val files: List<GeneratedFileDraft>,
    val commandsToReview: List<String>,
    val verificationChecks: List<String>
)

data class GeneratedFileDraft(
    val path: String,
    val language: String,
    val content: String
)

data class EndpointProbeResult(
    val reachable: Boolean,
    val latencyMs: Long,
    val statusCode: Int,
    val discoveredModels: List<String>,
    val message: String
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

fun estimateTokens(text: String): Long = ((text.length + 3) / 4).coerceAtLeast(1).toLong()
