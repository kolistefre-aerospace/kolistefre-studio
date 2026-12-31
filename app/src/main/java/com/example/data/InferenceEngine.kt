package com.example.data

import android.util.Log
import com.example.model.AgentPlanDraft
import com.example.model.ChatMessage
import com.example.model.EndpointProbeResult
import com.example.model.GeneratedFileDraft
import com.example.model.ModelProvider
import com.example.model.ProviderType
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "InferenceEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private val DEFAULT_CODER_SYSTEM_PROMPT = """
    You are Kolistefre Coder, the independent software engineering AI of Kolistefre Industries Private Limited.
    Be concise, accurate, and production-oriented. Prefer clean modular code, explicit error handling, and secure defaults.
    When showing code, use fenced markdown code blocks with the language name (e.g. ```kotlin, ```python, ```typescript).
    Never claim that training jobs, Docker containers, or shell commands executed unless they actually ran.
""".trimIndent()

class InferenceEngine(
    private val localPrefs: LocalPreferences
) {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun thinkingLevelFor(modelName: String): ThinkingLevel =
        when (modelName) {
            "gemini-3.5-flash-lite" -> ThinkingLevel.MINIMAL
            else -> ThinkingLevel.LOW
        }

    private fun createFirebaseModel(
        modelName: String,
        systemPrompt: String?,
        temperature: Double?,
        responseSchema: Schema? = null,
        maxOutputTokens: Int? = null
    ): GenerativeModel {
        val sysText = systemPrompt?.takeIf { it.isNotBlank() } ?: DEFAULT_CODER_SYSTEM_PROMPT
        val config = generationConfig {
            if (temperature != null) {
                this.temperature = temperature.toFloat().coerceIn(0f, 2f)
            }
            if (responseSchema != null) {
                this.responseMimeType = "application/json"
                this.responseSchema = responseSchema
            }
            if (maxOutputTokens != null) {
                this.maxOutputTokens = maxOutputTokens
            }
            thinkingConfig = thinkingConfig {
                thinkingLevel = thinkingLevelFor(modelName)
            }
        }
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = config,
            systemInstruction = content { text(sysText) }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    fun streamChat(
        provider: ModelProvider,
        history: List<ChatMessage>,
        userPrompt: String,
        attachmentContext: String? = null
    ): Flow<String> {
        val finalPrompt = buildString {
            if (!attachmentContext.isNullOrBlank()) {
                append("[Attached Context]\n")
                append(attachmentContext.take(16_000))
                append("\n\n")
            }
            append(userPrompt)
        }

        return when (ProviderType.fromRaw(provider.providerType)) {
            ProviderType.FIREBASE_AI -> streamFirebaseAi(provider, history, finalPrompt)
            ProviderType.OLLAMA -> streamOllama(provider, history, finalPrompt)
            ProviderType.OPENAI_COMPATIBLE -> streamOpenAiCompatible(provider, history, finalPrompt)
        }
    }

    private fun streamFirebaseAi(
        provider: ModelProvider,
        history: List<ChatMessage>,
        finalPrompt: String
    ): Flow<String> = flow {
        val primaryName = provider.modelName.ifBlank { "gemini-4-hydrogen" }
        val fallbackName = "gemini-3.5-flash-lite"
        val primary = createFirebaseModel(
            modelName = primaryName,
            systemPrompt = provider.systemPrompt,
            temperature = provider.temperature
        )
        val fallback = createFirebaseModel(
            modelName = fallbackName,
            systemPrompt = provider.systemPrompt,
            temperature = provider.temperature
        )
        val sdkHistory: List<Content> = history.takeLast(20).map { msg ->
            val role = if (msg.role == "user") "user" else "model"
            content(role) { text(msg.content) }
        }

        val emittedAny = mutableListOf<String>()
        try {
            runWithFallback(primary, fallback) { model ->
                emittedAny.clear()
                val chat = model.startChat(history = sdkHistory)
                chat.sendMessageStream(finalPrompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        emittedAny.add(delta)
                        emit(delta)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        }
        if (emittedAny.isEmpty()) {
            throw IllegalStateException("Model returned an empty response.")
        }
    }

    private fun streamOllama(
        provider: ModelProvider,
        history: List<ChatMessage>,
        finalPrompt: String
    ): Flow<String> = flow {
        val rawBase = provider.baseUrl?.trim()?.trimEnd('/')
            ?: throw IllegalArgumentException("Ollama base URL is required (e.g. http://10.0.2.2:11434).")
        val url = "$rawBase/api/chat"
        val token = localPrefs.getLocalProviderToken(provider.id)

        val messagesJson = JSONArray().apply {
            val sys = provider.systemPrompt?.takeIf { it.isNotBlank() } ?: DEFAULT_CODER_SYSTEM_PROMPT
            put(JSONObject().put("role", "system").put("content", sys))
            history.takeLast(20).forEach { msg ->
                put(JSONObject().put("role", msg.role).put("content", msg.content))
            }
            put(JSONObject().put("role", "user").put("content", finalPrompt))
        }

        val bodyJson = JSONObject().apply {
            put("model", provider.modelName)
            put("messages", messagesJson)
            put("stream", true)
            put(
                "options",
                JSONObject()
                    .put("temperature", provider.temperature)
                    .put("num_ctx", provider.contextWindow.coerceAtMost(131072L))
            )
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
        if (!token.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $token")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string()?.take(400).orEmpty()
                throw IllegalStateException("Ollama HTTP ${response.code}: ${errBody.ifBlank { response.message }}")
            }
            val source = response.body?.charStream()?.buffered()
                ?: throw IllegalStateException("Ollama returned an empty body.")
            var emitted = false
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = source.readLine() ?: break
                if (line.isBlank()) continue
                val json = JSONObject(line)
                val delta = json.optJSONObject("message")?.optString("content").orEmpty()
                if (delta.isNotEmpty()) {
                    emitted = true
                    emit(delta)
                }
                if (json.optBoolean("done", false)) break
            }
            if (!emitted) {
                throw IllegalStateException("Ollama completed without emitting text.")
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun streamOpenAiCompatible(
        provider: ModelProvider,
        history: List<ChatMessage>,
        finalPrompt: String
    ): Flow<String> = flow {
        val rawBase = provider.baseUrl?.trim()?.trimEnd('/')
            ?: throw IllegalArgumentException("Endpoint base URL is required (e.g. https://your-host/v1).")
        val url = if (rawBase.endsWith("/chat/completions")) rawBase else "$rawBase/chat/completions"
        val token = localPrefs.getLocalProviderToken(provider.id)

        val messagesJson = JSONArray().apply {
            val sys = provider.systemPrompt?.takeIf { it.isNotBlank() } ?: DEFAULT_CODER_SYSTEM_PROMPT
            put(JSONObject().put("role", "system").put("content", sys))
            history.takeLast(20).forEach { msg ->
                put(JSONObject().put("role", msg.role).put("content", msg.content))
            }
            put(JSONObject().put("role", "user").put("content", finalPrompt))
        }

        val bodyJson = JSONObject().apply {
            put("model", provider.modelName)
            put("messages", messagesJson)
            put("temperature", provider.temperature)
            put("stream", true)
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
        if (!token.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $token")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string()?.take(400).orEmpty()
                throw IllegalStateException("Endpoint HTTP ${response.code}: ${errBody.ifBlank { response.message }}")
            }
            val source = response.body?.charStream()?.buffered()
                ?: throw IllegalStateException("Endpoint returned an empty stream.")
            var emitted = false
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = source.readLine() ?: break
                if (!line.startsWith("data:")) continue
                val payload = line.removePrefix("data:").trim()
                if (payload == "[DONE]") break
                if (payload.isEmpty()) continue
                val json = JSONObject(payload)
                val choices = json.optJSONArray("choices") ?: continue
                if (choices.length() == 0) continue
                val delta = choices.getJSONObject(0)
                    .optJSONObject("delta")
                    ?.optString("content")
                    .orEmpty()
                if (delta.isNotEmpty()) {
                    emitted = true
                    emit(delta)
                }
            }
            if (!emitted) {
                throw IllegalStateException("Endpoint stream completed without text.")
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun generateAgentPlan(
        goal: String,
        projectContext: String,
        modelName: String,
        errorLog: String? = null
    ): AgentPlanDraft {
        val fileSchema = Schema.obj(
            properties = mapOf(
                "path" to Schema.string(description = "Relative file path, e.g. app/main.py"),
                "language" to Schema.string(description = "Language identifier, e.g. python, kotlin, typescript, html, css, javascript"),
                "content" to Schema.string(description = "Complete production-ready source file content")
            )
        )
        val agentSchema = Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Concise engineering summary of the plan and architecture"),
                "planSteps" to Schema.array(
                    items = Schema.string(),
                    description = "Ordered steps following PLAN, EXECUTE, OBSERVE, DEBUG, VERIFY"
                ),
                "files" to Schema.array(
                    items = fileSchema,
                    description = "1 to 4 concrete starter or patch source files to create in the workspace"
                ),
                "commandsToReview" to Schema.array(
                    items = Schema.string(),
                    description = "Shell or Docker commands the engineer should review before running externally"
                ),
                "verificationChecks" to Schema.array(
                    items = Schema.string(),
                    description = "Concrete automated tests and security checks to verify completion"
                )
            )
        )

        val systemText = """
            You are Kolistefre AI Agent running the PLAN -> EXECUTE -> OBSERVE -> DEBUG -> VERIFY loop.
            Return structured JSON matching the response schema.
            Generate clean, real, runnable source code files with no placeholders.
            Never claim that shell commands or Docker containers were actually executed on this phone.
        """.trimIndent()

        val primaryModelName = modelName.ifBlank { "gemini-4-hydrogen" }
        val primary = createFirebaseModel(
            modelName = primaryModelName,
            systemPrompt = systemText,
            temperature = 0.2,
            responseSchema = agentSchema,
            maxOutputTokens = 8192
        )
        val fallback = createFirebaseModel(
            modelName = "gemini-3.5-flash-lite",
            systemPrompt = systemText,
            temperature = 0.2,
            responseSchema = agentSchema,
            maxOutputTokens = 8192
        )

        val prompt = buildString {
            append("Goal: ").append(goal.trim()).append("\n\n")
            if (!errorLog.isNullOrBlank()) {
                append("Observed Error Log / Stack Trace to Debug & Fix:\n")
                append(errorLog.trim().take(6000)).append("\n\n")
            }
            if (projectContext.isNotBlank()) {
                append("Existing Workspace Context:\n").append(projectContext.take(8000)).append("\n\n")
            }
            append("Generate a structured implementation or repair plan, 1 to 4 complete source files, reviewable commands, and verification checks.")
        }

        val rawJson = runWithFallback(primary, fallback) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Agent model returned empty JSON.")
        }

        val obj = JSONObject(rawJson)
        val stepsArr = obj.optJSONArray("planSteps") ?: JSONArray()
        val filesArr = obj.optJSONArray("files") ?: JSONArray()
        val cmdsArr = obj.optJSONArray("commandsToReview") ?: JSONArray()
        val checksArr = obj.optJSONArray("verificationChecks") ?: JSONArray()

        val steps = (0 until stepsArr.length()).mapNotNull { stepsArr.optString(it).takeIf { s -> s.isNotBlank() } }
        val commands = (0 until cmdsArr.length()).mapNotNull { cmdsArr.optString(it).takeIf { s -> s.isNotBlank() } }
        val checks = (0 until checksArr.length()).mapNotNull { checksArr.optString(it).takeIf { s -> s.isNotBlank() } }
        val files = (0 until filesArr.length()).mapNotNull { i ->
            val f = filesArr.optJSONObject(i) ?: return@mapNotNull null
            val path = f.optString("path").trim()
            if (path.isBlank()) return@mapNotNull null
            GeneratedFileDraft(
                path = path,
                language = f.optString("language", "text").ifBlank { "text" },
                content = f.optString("content", "")
            )
        }

        return AgentPlanDraft(
            summary = obj.optString("summary", "Generated structured engineering plan."),
            planSteps = steps,
            files = files,
            commandsToReview = commands,
            verificationChecks = checks
        )
    }

    suspend fun editOrFixCode(
        filePath: String,
        language: String,
        currentCode: String,
        instruction: String,
        modelName: String
    ): Pair<String, String> {
        val editSchema = Schema.obj(
            properties = mapOf(
                "explanation" to Schema.string(description = "Brief summary of changes made"),
                "updatedCode" to Schema.string(description = "Complete updated source file with no markdown fences")
            )
        )
        val systemText = """
            You are Kolistefre Coder, editing an existing source file.
            Return raw structured JSON matching the schema with the complete updated file content and a brief explanation.
            Preserve working functionality and apply only clean, safe, idiomatic changes.
        """.trimIndent()

        val primary = createFirebaseModel(
            modelName = modelName.ifBlank { "gemini-4-hydrogen" },
            systemPrompt = systemText,
            temperature = 0.15,
            responseSchema = editSchema,
            maxOutputTokens = 8192
        )
        val fallback = createFirebaseModel(
            modelName = "gemini-3.5-flash-lite",
            systemPrompt = systemText,
            temperature = 0.15,
            responseSchema = editSchema,
            maxOutputTokens = 8192
        )

        val prompt = buildString {
            append("File: ").append(filePath).append(" (").append(language).append(")\n")
            append("Instruction: ").append(instruction.trim()).append("\n\n")
            append("Current Code:\n").append(currentCode.take(24_000))
        }

        val rawJson = runWithFallback(primary, fallback) { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buf.append(chunk.text.orEmpty())
            }
            buf.toString()
        }
        if (rawJson.isBlank()) {
            throw IllegalStateException("Code editor model returned empty response.")
        }
        val obj = JSONObject(rawJson)
        val updated = obj.optString("updatedCode", "")
        if (updated.isBlank()) {
            throw IllegalStateException("Model returned empty updated code.")
        }
        val explanation = obj.optString("explanation", "Applied requested changes.")
        return explanation to updated
    }

    suspend fun probeEndpoint(provider: ModelProvider): EndpointProbeResult = withContext(Dispatchers.IO) {
        val type = ProviderType.fromRaw(provider.providerType)
        if (type == ProviderType.FIREBASE_AI) {
            return@withContext EndpointProbeResult(
                reachable = true,
                latencyMs = 0L,
                statusCode = 200,
                discoveredModels = listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.8-flash"),
                message = "Firebase AI Logic uses App Check attestation (no API key required)."
            )
        }

        val rawBase = provider.baseUrl?.trim()?.trimEnd('/')
            ?: return@withContext EndpointProbeResult(
                reachable = false,
                latencyMs = 0L,
                statusCode = 0,
                discoveredModels = emptyList(),
                message = "No endpoint URL configured."
            )

        val probeUrl = when (type) {
            ProviderType.OLLAMA -> "$rawBase/api/tags"
            ProviderType.OPENAI_COMPATIBLE -> if (rawBase.endsWith("/models")) rawBase else "$rawBase/models"
            ProviderType.FIREBASE_AI -> rawBase
        }

        val token = localPrefs.getLocalProviderToken(provider.id)
        val reqBuilder = Request.Builder().url(probeUrl).get()
        if (!token.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $token")
        }

        val startMs = System.currentTimeMillis()
        try {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val latency = System.currentTimeMillis() - startMs
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext EndpointProbeResult(
                        reachable = false,
                        latencyMs = latency,
                        statusCode = resp.code,
                        discoveredModels = emptyList(),
                        message = "Endpoint responded HTTP ${resp.code}: ${resp.message}"
                    )
                }
                val models = parseDiscoveredModels(type, body)
                EndpointProbeResult(
                    reachable = true,
                    latencyMs = latency,
                    statusCode = resp.code,
                    discoveredModels = models,
                    message = if (models.isNotEmpty()) {
                        "Connected (${latency}ms) · ${models.size} model(s) discovered."
                    } else {
                        "Connected (${latency}ms)."
                    }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - startMs
            EndpointProbeResult(
                reachable = false,
                latencyMs = latency,
                statusCode = 0,
                discoveredModels = emptyList(),
                message = "Unreachable: ${e.localizedMessage ?: e.javaClass.simpleName}"
            )
        }
    }

    private fun parseDiscoveredModels(type: ProviderType, body: String): List<String> = try {
        val json = JSONObject(body)
        when (type) {
            ProviderType.OLLAMA -> {
                val arr = json.optJSONArray("models") ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
            }
            ProviderType.OPENAI_COMPATIBLE -> {
                val arr = json.optJSONArray("data") ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf { n -> n.isNotBlank() } }
            }
            ProviderType.FIREBASE_AI -> emptyList()
        }
    } catch (_: Exception) {
        emptyList()
    }
}
