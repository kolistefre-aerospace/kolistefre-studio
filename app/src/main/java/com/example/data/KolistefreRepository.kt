package com.example.data

import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.model.AgentPhase
import com.example.model.AgentRun
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.ModelProvider
import com.example.model.ProjectFile
import com.example.model.ProviderType
import com.example.model.TargetPlatform
import com.example.model.TrainingBlueprint
import com.example.model.TrainingJobType
import com.example.model.UserProfile
import com.example.model.WorkspaceProject
import com.example.model.estimateTokens
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class KolistefreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to access your Kolistefre workspace.")

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> Flow<T>.logAndRethrow(uid: String, op: OperationType, path: String): Flow<T> =
        catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val toLog = fsError ?: (error as? Exception)
            if (toLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(toLog, op, path)
            }
            throw error
        }

    // --- USER PROFILE ---
    suspend fun ensureUserProfile(displayName: String, email: String?, darkMode: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid"
        return try {
            val docRef = userDoc(uid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val payload = mapOf(
                    "displayName" to displayName.ifBlank { "Kolistefre Developer" }.take(120),
                    "email" to email?.take(254),
                    "darkMode" to darkMode,
                    "totalEstimatedTokens" to 0L,
                    "totalRequests" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(uid: String): Flow<UserProfile?> = flow {
        val path = "users/$uid"
        emitAll(
            userDoc(uid).snapshots()
                .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .logAndRethrow(uid, OperationType.GET, path)
        )
    }

    suspend fun updateDarkModePreference(darkMode: Boolean): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            userDoc(uid).update(
                mapOf(
                    "darkMode" to darkMode,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordUsage(deltaTokens: Long): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            userDoc(uid).update(
                mapOf(
                    "totalEstimatedTokens" to FieldValue.increment(deltaTokens.coerceAtLeast(1L)),
                    "totalRequests" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- CONVERSATIONS & MESSAGES ---
    fun observeConversations(uid: String): Flow<List<Conversation>> = flow {
        val path = "users/$uid/conversations"
        emitAll(
            userDoc(uid).collection("conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Conversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    fun observeMessages(uid: String, conversationId: String): Flow<List<ChatMessage>> = flow {
        val path = "users/$uid/conversations/$conversationId/messages"
        emitAll(
            userDoc(uid).collection("conversations").document(conversationId).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun createConversation(
        title: String,
        modelId: String,
        providerType: ProviderType,
        systemPrompt: String? = null,
        projectId: String? = null
    ): Result<String> {
        var path = "users/unknown/conversations"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("conversations").document()
            path = ref.path
            val payload = mapOf(
                "title" to title.trim().ifBlank { "New Conversation" }.take(160),
                "modelId" to modelId.trim().ifBlank { "gemini-4-hydrogen" }.take(160),
                "providerType" to providerType.name,
                "systemPrompt" to systemPrompt?.trim()?.takeIf { it.isNotEmpty() }?.take(4000),
                "projectId" to projectId?.trim()?.takeIf { it.isNotEmpty() }?.take(128),
                "messageCount" to 0L,
                "estimatedTokens" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(conversationId: String): Result<Unit> {
        var path = "users/unknown/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            val convRef = userDoc(uid).collection("conversations").document(conversationId)
            path = convRef.path
            val messages = convRef.collection("messages").get().await()
            for (doc in messages.documents) {
                doc.reference.delete().await()
            }
            convRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun appendMessage(
        conversationId: String,
        role: String,
        content: String,
        modelId: String,
        providerType: ProviderType,
        attachmentName: String? = null,
        updateTitleTo: String? = null
    ): Result<Long> {
        var path = "users/unknown/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            val trimmed = content.trim().take(200_000)
            require(trimmed.isNotEmpty()) { "Message content cannot be empty." }
            val tokens = estimateTokens(trimmed)
            val convRef = userDoc(uid).collection("conversations").document(conversationId)
            val msgRef = convRef.collection("messages").document()
            path = msgRef.path

            val msgPayload = mapOf(
                "role" to if (role == "assistant") "assistant" else "user",
                "content" to trimmed,
                "modelId" to modelId.take(160),
                "providerType" to providerType.name,
                "tokenEstimate" to tokens,
                "attachmentName" to attachmentName?.take(256)?.takeIf { it.isNotBlank() },
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            msgRef.set(msgPayload).await()

            val convUpdates = mutableMapOf<String, Any>(
                "messageCount" to FieldValue.increment(1L),
                "estimatedTokens" to FieldValue.increment(tokens),
                "modelId" to modelId.take(160),
                "providerType" to providerType.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!updateTitleTo.isNullOrBlank()) {
                convUpdates["title"] = updateTitleTo.trim().take(160)
            }
            convRef.update(convUpdates).await()
            Result.success(tokens)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    // --- MODEL PROVIDERS ---
    fun observeProviders(uid: String): Flow<List<ModelProvider>> = flow {
        val path = "users/$uid/providers"
        emitAll(
            userDoc(uid).collection("providers")
                .snapshots()
                .map { snap ->
                    snap.toObjects(ModelProvider::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun addProvider(
        name: String,
        providerType: ProviderType,
        baseUrl: String?,
        modelName: String,
        contextWindow: Long,
        temperature: Double,
        systemPrompt: String?
    ): Result<String> {
        var path = "users/unknown/providers"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("providers").document()
            path = ref.path
            val payload = mapOf(
                "name" to name.trim().take(80),
                "providerType" to providerType.name,
                "baseUrl" to baseUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(512),
                "modelName" to modelName.trim().take(160),
                "contextWindow" to contextWindow.coerceIn(512L, 2_000_000L),
                "temperature" to temperature.coerceIn(0.0, 2.0),
                "systemPrompt" to systemPrompt?.trim()?.takeIf { it.isNotEmpty() }?.take(4000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProvider(providerId: String): Result<Unit> {
        var path = "users/unknown/providers/$providerId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("providers").document(providerId)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- PROJECTS & FILES ---
    fun observeProjects(uid: String): Flow<List<WorkspaceProject>> = flow {
        val path = "users/$uid/projects"
        emitAll(
            userDoc(uid).collection("projects")
                .snapshots()
                .map { snap ->
                    snap.toObjects(WorkspaceProject::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    fun observeProjectFiles(uid: String, projectId: String): Flow<List<ProjectFile>> = flow {
        val path = "users/$uid/projects/$projectId/files"
        emitAll(
            userDoc(uid).collection("projects").document(projectId).collection("files")
                .snapshots()
                .map { snap ->
                    snap.toObjects(ProjectFile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.path.lowercase() }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun createProject(
        name: String,
        description: String,
        languageStack: String,
        targetPlatform: TargetPlatform
    ): Result<String> {
        var path = "users/unknown/projects"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("projects").document()
            path = ref.path
            val payload = mapOf(
                "name" to name.trim().take(100),
                "description" to description.trim().take(1000),
                "languageStack" to languageStack.trim().ifBlank { "Kotlin / Python" }.take(120),
                "targetPlatform" to targetPlatform.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var path = "users/unknown/projects/$projectId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("projects").document(projectId)
            path = ref.path
            val files = ref.collection("files").get().await()
            for (doc in files.documents) {
                doc.reference.delete().await()
            }
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveProjectFile(
        projectId: String,
        existingFileId: String?,
        filePath: String,
        language: String,
        content: String
    ): Result<String> {
        var path = "users/unknown/projects/$projectId/files"
        return try {
            val uid = requireUserId()
            val filesCol = userDoc(uid).collection("projects").document(projectId).collection("files")
            val safePath = filePath.trim().take(300)
            val safeLang = language.trim().ifBlank { inferLanguage(safePath) }.take(40)
            val safeContent = content.take(200_000)
            if (existingFileId.isNullOrBlank()) {
                val ref = filesCol.document()
                path = ref.path
                ref.set(
                    mapOf(
                        "path" to safePath,
                        "language" to safeLang,
                        "content" to safeContent,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(ref.id)
            } else {
                val ref = filesCol.document(existingFileId)
                path = ref.path
                ref.update(
                    mapOf(
                        "path" to safePath,
                        "language" to safeLang,
                        "content" to safeContent,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(existingFileId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProjectFile(projectId: String, fileId: String): Result<Unit> {
        var path = "users/unknown/projects/$projectId/files/$fileId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("projects").document(projectId).collection("files").document(fileId)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- AGENT RUNS ---
    fun observeAgentRuns(uid: String): Flow<List<AgentRun>> = flow {
        val path = "users/$uid/agentRuns"
        emitAll(
            userDoc(uid).collection("agentRuns")
                .snapshots()
                .map { snap ->
                    snap.toObjects(AgentRun::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun createAgentRun(
        goal: String,
        projectId: String?,
        modelId: String
    ): Result<String> {
        var path = "users/unknown/agentRuns"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("agentRuns").document()
            path = ref.path
            val payload = mapOf(
                "goal" to goal.trim().take(2000),
                "projectId" to projectId?.takeIf { it.isNotBlank() }?.take(128),
                "modelId" to modelId.take(160),
                "phase" to AgentPhase.PLAN.name,
                "summary" to "Analyzing goal and constructing structured plan…",
                "planSteps" to emptyList<String>(),
                "commandsToReview" to emptyList<String>(),
                "verificationChecks" to emptyList<String>(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAgentRun(
        runId: String,
        phase: AgentPhase,
        summary: String,
        planSteps: List<String>,
        commandsToReview: List<String>,
        verificationChecks: List<String>
    ): Result<Unit> {
        var path = "users/unknown/agentRuns/$runId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("agentRuns").document(runId)
            path = ref.path
            ref.update(
                mapOf(
                    "phase" to phase.name,
                    "summary" to summary.take(10_000),
                    "planSteps" to planSteps.take(30),
                    "commandsToReview" to commandsToReview.take(30),
                    "verificationChecks" to verificationChecks.take(30),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- TRAINING BLUEPRINTS ---
    fun observeTrainingBlueprints(uid: String): Flow<List<TrainingBlueprint>> = flow {
        val path = "users/$uid/trainingConfigs"
        emitAll(
            userDoc(uid).collection("trainingConfigs")
                .snapshots()
                .map { snap ->
                    snap.toObjects(TrainingBlueprint::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun saveTrainingBlueprint(
        name: String,
        jobType: TrainingJobType,
        baseModel: String,
        datasetName: String,
        datasetNotes: String?,
        loraRank: Long,
        learningRate: String,
        epochs: Long,
        batchSize: Long,
        generatedScript: String
    ): Result<String> {
        var path = "users/unknown/trainingConfigs"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("trainingConfigs").document()
            path = ref.path
            val payload = mapOf(
                "name" to name.trim().take(120),
                "jobType" to jobType.name,
                "baseModel" to baseModel.trim().take(160),
                "datasetName" to datasetName.trim().take(160),
                "datasetNotes" to datasetNotes?.trim()?.takeIf { it.isNotEmpty() }?.take(2000),
                "loraRank" to loraRank.coerceIn(1L, 256L),
                "learningRate" to learningRate.trim().ifBlank { "2e-4" }.take(32),
                "epochs" to epochs.coerceIn(1L, 50L),
                "batchSize" to batchSize.coerceIn(1L, 256L),
                "status" to "READY_TO_EXPORT",
                "generatedScript" to generatedScript.take(120_000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteTrainingBlueprint(configId: String): Result<Unit> {
        var path = "users/unknown/trainingConfigs/$configId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("trainingConfigs").document(configId)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun inferLanguage(path: String): String = when {
        path.endsWith(".kt") || path.endsWith(".kts") -> "kotlin"
        path.endsWith(".py") -> "python"
        path.endsWith(".ts") || path.endsWith(".tsx") -> "typescript"
        path.endsWith(".js") || path.endsWith(".jsx") -> "javascript"
        path.endsWith(".json") -> "json"
        path.endsWith(".xml") -> "xml"
        path.endsWith(".yaml") || path.endsWith(".yml") -> "yaml"
        path.endsWith(".md") -> "markdown"
        path.endsWith(".sh") -> "bash"
        path.endsWith("Dockerfile", ignoreCase = true) -> "dockerfile"
        else -> "text"
    }
}
