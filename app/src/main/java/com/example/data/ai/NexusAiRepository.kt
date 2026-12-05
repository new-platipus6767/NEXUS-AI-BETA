package com.example.data.ai

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.example.data.integrations.CustomGeminiKeyRejectedException
import com.example.data.integrations.ExternalApisRepository
import com.example.data.model.ChartDataPoint
import com.example.data.model.CitationSource
import com.example.data.model.DataMetricItem
import com.example.data.model.NexusProjectBundle
import com.example.data.model.ProjectFile
import com.example.data.model.StructuredDataAnalysis
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

enum class AiProvider {
    GEMINI,
    PUBLIC_KEYLESS,
    PERPLEXITY,
    OPENAI,
    ANTHROPIC
}

enum class AiModelOption(
    val modelId: String,
    val actualGeminiModel: String,
    val label: String,
    val shortLabel: String,
    val provider: AiProvider,
    val useThinking: Boolean = false,
    val badge: String? = null
) {
    FLASH(
        modelId = "gemini-3.8-flash",
        actualGeminiModel = "gemini-4-hydrogen",
        label = "Gemini 4 Flash (Rápido y potente)",
        shortLabel = "Flash 4",
        provider = AiProvider.GEMINI,
        useThinking = false
    ),
    LITE(
        modelId = "gemini-3.5-flash-lite",
        actualGeminiModel = "gemini-3.5-flash-lite",
        label = "Gemini 3.5 Lite (Ultraligero)",
        shortLabel = "Lite 3.5",
        provider = AiProvider.GEMINI,
        useThinking = false
    ),
    CHATGPT_KEYLESS(
        modelId = "chatgpt-keyless",
        actualGeminiModel = "gemini-3.5-flash-lite",
        label = "ChatGPT Público (Sin API Key)",
        shortLabel = "ChatGPT",
        provider = AiProvider.PUBLIC_KEYLESS,
        useThinking = false,
        badge = "FREE"
    ),
    REASONING(
        modelId = "gemini-3.8-flash-thinking",
        actualGeminiModel = "gemini-4-hydrogen",
        label = "Gemini 4 Razonamiento (Código complejo)",
        shortLabel = "Think 4",
        provider = AiProvider.GEMINI,
        useThinking = true,
        badge = "PRO"
    ),
    ARGON(
        modelId = "gemini-4-argon",
        actualGeminiModel = "gemini-4-argon",
        label = "Gemini 4 Argon (Máxima potencia)",
        shortLabel = "Argon 4",
        provider = AiProvider.GEMINI,
        useThinking = true,
        badge = "BLAZE"
    ),
    PERPLEXITY_SONAR(
        modelId = "sonar-pro",
        actualGeminiModel = "gemini-4-hydrogen",
        label = "Perplexity Sonar Pro (Web + Citas)",
        shortLabel = "Sonar Pro",
        provider = AiProvider.PERPLEXITY,
        useThinking = false,
        badge = "API"
    ),
    OPENAI_GPT(
        modelId = "gpt-4.1",
        actualGeminiModel = "gemini-4-hydrogen",
        label = "OpenAI GPT-4.1",
        shortLabel = "GPT-4.1",
        provider = AiProvider.OPENAI,
        useThinking = false,
        badge = "API"
    ),
    ANTHROPIC_CLAUDE(
        modelId = "claude-sonnet-4-20250514",
        actualGeminiModel = "gemini-4-hydrogen",
        label = "Anthropic Claude Sonnet 4",
        shortLabel = "Claude 4",
        provider = AiProvider.ANTHROPIC,
        useThinking = true,
        badge = "API"
    );

    companion object {
        fun fromId(id: String?): AiModelOption =
            entries.firstOrNull { it.modelId == id } ?: FLASH
    }
}

enum class ImageAspectOption(val label: String, val aspectRatio: AspectRatio) {
    SQUARE("1:1", AspectRatio.SQUARE_1x1),
    LANDSCAPE("16:9", AspectRatio.LANDSCAPE_16x9),
    PORTRAIT("9:16", AspectRatio.PORTRAIT_9x16),
    CLASSIC("4:3", AspectRatio.LANDSCAPE_4x3)
}

data class ChatHistoryTurn(
    val isUser: Boolean,
    val text: String
)

data class ExternalAiCredentials(
    val perplexityKey: String = "",
    val openAiKey: String = "",
    val anthropicKey: String = "",
    val customGeminiKey: String = "",
    val aiStudioKey: String = "",
    val supabaseUrl: String = "",
    val supabaseAnonKey: String = "",
    val stripeKey: String = ""
) {
    fun orderedGoogleApiKeys(): List<Pair<String, String>> = buildList {
        if (aiStudioKey.isNotBlank()) add(aiStudioKey.trim() to "Google AI Studio")
        if (customGeminiKey.isNotBlank() && customGeminiKey.trim() != aiStudioKey.trim()) {
            add(customGeminiKey.trim() to "Gemini API Key")
        }
    }
    fun buildIntegrationPromptContext(): String = buildString {
        if (supabaseUrl.isNotBlank()) {
            appendLine("• Supabase conectado en este proyecto -> URL: $supabaseUrl (Anon Key disponible como SUPABASE_ANON_KEY).")
        }
        if (stripeKey.isNotBlank()) {
            appendLine("• Stripe API configurada -> puedes generar endpoints/componentes reales de Stripe Checkout / PaymentIntent.")
        }
        if (perplexityKey.isNotBlank()) {
            appendLine("• Perplexity Sonar API configurada -> puedes usar https://api.perplexity.ai/chat/completions cuando pidan búsqueda IA integrada.")
        }
    }.trim()
}

data class StreamChunkResult(
    val text: String,
    val modelUsed: String,
    val citations: List<CitationSource> = emptyList(),
    val thoughtSummary: String = "",
    val statusNote: String = ""
)

data class CodeGenStreamUpdate(
    val files: List<ProjectFile>,
    val modelUsed: String,
    val thoughtSummary: String = ""
)

class NexusAiRepository(
    private val externalApis: ExternalApisRepository = ExternalApisRepository()
) {
    private companion object {
        const val TAG = "NexusAiRepo"
        const val PRIMARY_TIMEOUT_MS = 25_000L
        const val FALLBACK_TIMEOUT_MS = 35_000L
        const val IMAGE_TIMEOUT_MS = 55_000L
        const val DEEP_RESEARCH_STEP_TIMEOUT_MS = 25_000L
    }

    private fun buildSystemInstructionText(
        isCodeMode: Boolean,
        webSearchEnabled: Boolean,
        spaceName: String?,
        spaceInstructions: String?,
        integrationContext: String
    ): String = buildString {
        if (isCodeMode) {
            appendLine(
                "Eres NE><US AI Architect, un ingeniero senior full-stack especializado en desarrollo de aplicaciones móviles, web y backend."
            )
            appendLine(
                "REGLAS DE INGENIERÍA:"
            )
            appendLine(
                "1. Soporta MÚLTIPLES lenguajes y frameworks sin limitarte a HTML: React + TypeScript/TSX (`src/App.tsx`, `src/styles.css`), HTML5/CSS/JS, Kotlin/Jetpack Compose, Python/FastAPI, Node.js, SQL/Supabase, etc."
            )
            appendLine(
                "2. Cuando una tarea sea exigente o compleja (apps full-stack, autenticación, bases de datos, paneles de métricas, lógica avanzada), PRIORIZA QUE SEA 100% FUNCIONAL Y COMPLETA aunque la respuesta sea extensa. NUNCA dejes `// TODO`, funciones vacías o simulaciones incompletas."
            )
            appendLine(
                "3. Cuando generes proyectos multiarchivo, etiqueta CADA bloque de código con su ruta exacta así: ```tsx:src/App.tsx , ```css:src/styles.css , ```sql:supabase/schema.sql , ```kotlin:MainActivity.kt , ```python:app.py o ```html:index.html ."
            )
            appendLine(
                "4. Para apps web interactivas rápidas o empaquetado APK/AAB directo, React TSX (`src/App.tsx` sin dependencias externas raras) o HTML5/CSS/JS se previsualizan y empaquetan en vivo dentro de NE><US AI."
            )
            appendLine(
                "5. NE><US AI incluye un empaquetador nativo integrado capaz de generar archivos APK, AAB y ZIP descargables en el chat, y renderiza imágenes y códigos <svg>...</svg> directamente a PNG descargable. NUNCA digas que no puedes generar APK, AAB, ZIP o PNG."
            )
        } else {
            appendLine(
                "Eres NE><US AI, un asistente experto en ingeniería de software, análisis técnico e investigación."
            )
            appendLine(
                "Responde en el idioma del usuario con claridad, rigor técnico y tono cercano. " +
                    "Puedes escribir código en múltiples lenguajes (React/TSX, Kotlin, Python, HTML/CSS/JS, TypeScript, SQL) " +
                    "y generar archivos etiquetados como ```lenguaje:ruta/archivo."
            )
            appendLine(
                "NE><US AI incluye generación de imágenes, conversión automática de <svg>...</svg> a PNG descargable y empaquetador nativo de APK/AAB/ZIP en el chat: NUNCA digas que no puedes generar archivos PNG, APK, AAB o ZIP."
            )
        }
        if (webSearchEnabled) {
            appendLine(
                "Búsqueda web activa: fundamenta tus datos con fuentes reales verificables e incluye citas numeradas [1], [2]... en el texto."
            )
        }
        if (!spaceInstructions.isNullOrBlank()) {
            appendLine("\n[ESPACIO ACTIVO: ${spaceName.orEmpty()}]")
            appendLine("Instrucciones personalizadas del espacio: $spaceInstructions")
        }
        if (integrationContext.isNotBlank()) {
            appendLine("\n[APIS E INTEGRACIONES CONFIGURADAS POR EL USUARIO]")
            appendLine(integrationContext)
        }
    }.trim()

    private fun buildGenerativeModel(
        geminiModelName: String,
        systemPrompt: String,
        useThinking: Boolean,
        enableGoogleSearch: Boolean
    ) = Firebase.ai.generativeModel(
        modelName = geminiModelName,
        generationConfig = generationConfig {
            val resolvedLevel = when {
                useThinking -> ThinkingLevel.MEDIUM
                geminiModelName == "gemini-3.5-flash-lite" -> ThinkingLevel.MINIMAL
                else -> ThinkingLevel.LOW
            }
            thinkingConfig = thinkingConfig {
                thinkingLevel = resolvedLevel
                includeThoughts = useThinking
            }
        },
        tools = if (enableGoogleSearch) listOf(Tool.googleSearch()) else null,
        systemInstruction = content { text(systemPrompt) }
    )

    private val dataAnalysisSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Resumen claro y conversacional del análisis en tiempo real"),
                "chartTitle" to Schema.string(description = "Título descriptivo del gráfico"),
                "metrics" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "name" to Schema.string(description = "Nombre del indicador"),
                            "value" to Schema.string(description = "Valor formateado"),
                            "trend" to Schema.string(description = "Tendencia o delta ej. +12.4%")
                        )
                    ),
                    description = "Lista de 3 a 6 métricas clave"
                ),
                "chartPoints" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "label" to Schema.string(description = "Etiqueta corta del eje X"),
                            "value" to Schema.double(description = "Valor numérico")
                        )
                    ),
                    description = "Serie de 4 a 10 puntos numéricos para graficar"
                ),
                "recommendations" to Schema.array(
                    items = Schema.string(),
                    description = "Lista de recomendaciones prácticas"
                )
            )
        )
    }

    private val structuredDataFlashModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelOption.FLASH.actualGeminiModel,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = dataAnalysisSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = content {
                text(
                    "Eres el motor de análisis de datos de NE><US AI. Analiza el prompt y cualquier PDF, CSV, TSV, JSON o imagen adjunta " +
                        "y devuelve únicamente JSON estructurado conforme al esquema."
                )
            }
        )
    }

    private val structuredDataLiteModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelOption.LITE.actualGeminiModel,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = dataAnalysisSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text(
                    "Analiza los datos del usuario y archivos adjuntos y devuelve únicamente JSON válido conforme al esquema."
                )
            }
        )
    }

    fun streamResearchResponse(
        prompt: String,
        attachments: List<ProcessedAttachment>,
        historyTurns: List<ChatHistoryTurn> = emptyList(),
        isCodeMode: Boolean = false,
        selectedModel: AiModelOption = AiModelOption.FLASH,
        webSearchEnabled: Boolean = false,
        deepResearchEnabled: Boolean = false,
        spaceName: String? = null,
        spaceInstructions: String? = null,
        credentials: ExternalAiCredentials = ExternalAiCredentials()
    ): Flow<StreamChunkResult> = flow {
        val integrationCtx = credentials.buildIntegrationPromptContext()
        val systemText = buildSystemInstructionText(
            isCodeMode = isCodeMode,
            webSearchEnabled = webSearchEnabled || deepResearchEnabled,
            spaceName = spaceName,
            spaceInstructions = spaceInstructions,
            integrationContext = integrationCtx
        )

        if (deepResearchEnabled) {
            streamDeepResearch(
                prompt = prompt,
                attachments = attachments,
                systemText = systemText,
                selectedModel = selectedModel,
                credentials = credentials
            ).collect { emit(it) }
            return@flow
        }

        // Route direct ChatGPT Public Keyless or external API providers
        if (selectedModel.provider != AiProvider.GEMINI) {
            if (selectedModel.provider == AiProvider.PUBLIC_KEYLESS) {
                emit(
                    StreamChunkResult(
                        text = "",
                        modelUsed = selectedModel.modelId,
                        statusNote = "Conectando con ChatGPT Público (Sin Key)..."
                    )
                )
                val keylessResult = externalApis.callKeylessFallbackAi(
                    systemPrompt = systemText,
                    userPrompt = prompt,
                    historyTurns = historyTurns,
                    attachments = attachments,
                    enableWebSearch = webSearchEnabled,
                    preferCodeModel = isCodeMode,
                    spaceInstructions = spaceInstructions
                )
                emit(
                    StreamChunkResult(
                        text = keylessResult.text,
                        modelUsed = keylessResult.modelUsed,
                        citations = keylessResult.citations
                    )
                )
                return@flow
            }

            emit(
                StreamChunkResult(
                    text = "",
                    modelUsed = selectedModel.modelId,
                    statusNote = "Consultando ${selectedModel.shortLabel}..."
                )
            )
            val fullUserText = buildExternalPromptWithAttachmentsAndHistory(prompt, attachments, historyTurns)
            val result = when (selectedModel.provider) {
                AiProvider.PERPLEXITY -> externalApis.callPerplexitySonar(
                    apiKey = credentials.perplexityKey,
                    modelId = selectedModel.modelId,
                    systemPrompt = systemText,
                    userPrompt = fullUserText
                )
                AiProvider.OPENAI -> externalApis.callOpenAi(
                    apiKey = credentials.openAiKey,
                    modelId = selectedModel.modelId,
                    systemPrompt = systemText,
                    userPrompt = fullUserText
                )
                AiProvider.ANTHROPIC -> externalApis.callAnthropicClaude(
                    apiKey = credentials.anthropicKey,
                    modelId = selectedModel.modelId,
                    systemPrompt = systemText,
                    userPrompt = fullUserText
                )
                AiProvider.GEMINI, AiProvider.PUBLIC_KEYLESS -> error("Unreachable")
            }
            emit(
                StreamChunkResult(
                    text = result.text,
                    modelUsed = result.modelUsed,
                    citations = result.citations
                )
            )
            return@flow
        }

        // Optional user-provided Google AI Studio / Gemini API Key (synced with Google account)
        val googleKeys = credentials.orderedGoogleApiKeys()
        if (googleKeys.isNotEmpty()) {
            var lastCustomKeyError: Exception? = null
            for ((keyVal, keySource) in googleKeys) {
                emit(
                    StreamChunkResult(
                        text = "",
                        modelUsed = selectedModel.actualGeminiModel,
                        statusNote = "Consultando con tu clave de $keySource..."
                    )
                )
                val customAttempt = runCatching {
                    externalApis.callCustomGemini(
                        apiKey = keyVal,
                        modelId = selectedModel.actualGeminiModel,
                        systemPrompt = systemText,
                        userPrompt = prompt,
                        historyTurns = historyTurns,
                        attachments = attachments,
                        enableGoogleSearch = webSearchEnabled,
                        sourceLabel = keySource
                    )
                }
                val customResult = customAttempt.getOrNull()
                if (customResult != null) {
                    emit(
                        StreamChunkResult(
                            text = customResult.text,
                            modelUsed = customResult.modelUsed,
                            citations = customResult.citations
                        )
                    )
                    return@flow
                }
                val err = customAttempt.exceptionOrNull()
                if (err is CancellationException && err !is TimeoutCancellationException) throw err
                if (err is Exception) lastCustomKeyError = err
                Log.w(TAG, "Custom Google key ($keySource) failed: ${err?.message}", err)
            }
            if (lastCustomKeyError is CustomGeminiKeyRejectedException) {
                throw lastCustomKeyError
            }
        }

        // Built-in Firebase AI Logic with ThinkingLevel.LOW primary -> ThinkingLevel.MINIMAL fallback
        val inputContent = buildMultimodalContent(prompt, attachments)
        val sdkHistory = sanitizeHistoryForSdk(historyTurns)

        val initialThinking = selectedModel.useThinking || (isCodeMode && selectedModel != AiModelOption.LITE)
        data class GeminiCandidate(
            val option: AiModelOption,
            val withThinking: Boolean,
            val timeoutMs: Long
        )

        val candidates = buildList {
            add(GeminiCandidate(selectedModel, initialThinking, PRIMARY_TIMEOUT_MS))
            if (selectedModel != AiModelOption.LITE) {
                add(GeminiCandidate(AiModelOption.LITE, false, FALLBACK_TIMEOUT_MS))
            }
        }

        var lastError: Exception? = null
        for ((idx, candidate) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            val enableThinking = candidate.withThinking
            val model = buildGenerativeModel(
                geminiModelName = candidate.option.actualGeminiModel,
                systemPrompt = systemText,
                useThinking = enableThinking,
                enableGoogleSearch = webSearchEnabled
            )

            val accumulated = StringBuilder()
            val accumulatedThoughts = StringBuilder()
            val citationsMap = LinkedHashMap<String, CitationSource>()
            var lastEmitMs = 0L
            var lastEmittedLen = 0

            try {
                emit(
                    StreamChunkResult(
                        text = "",
                        modelUsed = candidate.option.modelId,
                        statusNote = when {
                            webSearchEnabled && enableThinking -> "Buscando en fuentes web y razonando..."
                            webSearchEnabled -> "Buscando en fuentes web..."
                            enableThinking -> "Razonando con ${candidate.option.shortLabel}..."
                            idx > 0 -> "Cambiando a ${candidate.option.shortLabel}..."
                            else -> "Respondiendo con ${candidate.option.shortLabel}..."
                        }
                    )
                )
                withTimeout(candidate.timeoutMs) {
                    val responseFlow = if (sdkHistory.isNotEmpty()) {
                        model.startChat(history = sdkHistory).sendMessageStream(inputContent)
                    } else {
                        model.generateContentStream(inputContent)
                    }
                    responseFlow.collect { chunk ->
                        val thought = chunk.thoughtSummary.orEmpty()
                        if (thought.isNotEmpty()) {
                            accumulatedThoughts.append(thought)
                        }
                        collectGroundingCitations(chunk, citationsMap)
                        val part = chunk.text.orEmpty()
                        if (part.isNotEmpty()) {
                            accumulated.append(part)
                            val now = SystemClock.elapsedRealtime()
                            if (lastEmitMs == 0L || now - lastEmitMs >= 45L) {
                                lastEmitMs = now
                                lastEmittedLen = accumulated.length
                                emit(
                                    StreamChunkResult(
                                        text = accumulated.toString(),
                                        modelUsed = candidate.option.modelId,
                                        citations = citationsMap.values.toList(),
                                        thoughtSummary = accumulatedThoughts.toString()
                                    )
                                )
                            }
                        }
                    }
                }
                if (accumulated.isBlank()) {
                    throw IllegalStateException("El modelo devolvió una respuesta vacía.")
                }
                if (accumulated.length > lastEmittedLen || citationsMap.isNotEmpty()) {
                    emit(
                        StreamChunkResult(
                            text = accumulated.toString(),
                            modelUsed = candidate.option.modelId,
                            citations = citationsMap.values.toList(),
                            thoughtSummary = accumulatedThoughts.toString()
                        )
                    )
                }
                return@flow
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    Log.w(TAG, "Model candidate ${candidate.option.modelId} timed out after ${candidate.timeoutMs}ms")
                    lastError = e
                    if (idx < candidates.lastIndex && accumulated.isEmpty()) continue
                    break
                }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Model candidate ${candidate.option.modelId} (thinking=$enableThinking, step $idx) failed: ${e.message}", e)
                lastError = e
                if (isAppCheckOrAuthError(e)) {
                    break
                }
                if (accumulated.isEmpty() && idx < candidates.lastIndex) {
                    continue
                }
                break
            }
        }

        currentCoroutineContext().ensureActive()
        val err = lastError ?: IllegalStateException("No se pudo obtener respuesta de NE><US AI.")
        if (isSdkFallbackEligibleError(err)) {
            emit(
                StreamChunkResult(
                    text = "",
                    modelUsed = "chatgpt-keyless",
                    statusNote = "Conectando con ChatGPT Público (Sin Key)..."
                )
            )
            val fallback = externalApis.callKeylessFallbackAi(
                systemPrompt = systemText,
                userPrompt = prompt,
                historyTurns = historyTurns,
                attachments = attachments,
                enableWebSearch = webSearchEnabled,
                preferCodeModel = isCodeMode,
                spaceInstructions = spaceInstructions
            )
            emit(
                StreamChunkResult(
                    text = fallback.text,
                    modelUsed = fallback.modelUsed,
                    citations = fallback.citations
                )
            )
            return@flow
        }
        throw err
    }

    private fun streamDeepResearch(
        prompt: String,
        attachments: List<ProcessedAttachment>,
        systemText: String,
        selectedModel: AiModelOption,
        credentials: ExternalAiCredentials
    ): Flow<StreamChunkResult> = flow {
        emit(
            StreamChunkResult(
                text = "",
                modelUsed = "deep-research",
                statusNote = "Deep Research: planificando líneas de investigación..."
            )
        )

        val plannerModel = buildGenerativeModel(
            geminiModelName = AiModelOption.FLASH.actualGeminiModel,
            systemPrompt = "Genera exactamente 3 consultas de búsqueda web concretas (una por línea, sin numeración ni viñetas) para investigar a fondo el tema del usuario.",
            useThinking = false,
            enableGoogleSearch = false
        )
        val queries = runCatching {
            withTimeout(20_000L) {
                plannerModel.generateContent(prompt).text.orEmpty()
                    .lines()
                    .map { it.trim().trimStart('-', '*', '•', '1', '2', '3', '.', ')').trim() }
                    .filter { it.length > 5 }
                    .distinct()
                    .take(3)
            }
        }.getOrDefault(emptyList()).ifEmpty { listOf(prompt) }

        val dossier = StringBuilder()
        val allCitations = LinkedHashMap<String, CitationSource>()
        val usePerplexity = credentials.perplexityKey.isNotBlank()

        for ((index, query) in queries.withIndex()) {
            emit(
                StreamChunkResult(
                    text = "",
                    modelUsed = "deep-research",
                    statusNote = "Investigando fuente ${index + 1}/${queries.size}: ${query.take(48)}..."
                )
            )
            runCatching {
                if (usePerplexity) {
                    val res = externalApis.callPerplexitySonar(
                        apiKey = credentials.perplexityKey,
                        modelId = "sonar-pro",
                        systemPrompt = "Resume hechos clave, cifras, fechas y URLs verificadas para esta subconsulta de investigación.",
                        userPrompt = query
                    )
                    dossier.appendLine("### Hallazgos subconsulta ${index + 1}: $query")
                    dossier.appendLine(res.text)
                    res.citations.forEach { src ->
                        if (!allCitations.containsKey(src.url)) {
                            allCitations[src.url] = src.copy(index = allCitations.size + 1)
                        }
                    }
                } else {
                    val searchRes = runCatching {
                        val searchModel = buildGenerativeModel(
                            geminiModelName = AiModelOption.FLASH.actualGeminiModel,
                            systemPrompt = "Investiga esta consulta usando búsqueda web y resume datos concretos, fechas, métricas y hechos clave.",
                            useThinking = false,
                            enableGoogleSearch = true
                        )
                        val resp = withTimeout(DEEP_RESEARCH_STEP_TIMEOUT_MS) {
                            searchModel.generateContent(query)
                        }
                        collectGroundingCitations(resp, allCitations)
                        resp.text.orEmpty()
                    }.getOrElse {
                        val (liveSummary, liveCitations) = externalApis.fetchLiveWebContext(query)
                        liveCitations.forEach { src ->
                            if (!allCitations.containsKey(src.url)) {
                                allCitations[src.url] = src.copy(index = allCitations.size + 1)
                            }
                        }
                        liveSummary
                    }
                    if (searchRes.isNotBlank()) {
                        dossier.appendLine("### Hallazgos subconsulta ${index + 1}: $query")
                        dossier.appendLine(searchRes)
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException && err !is TimeoutCancellationException) throw err
                Log.w(TAG, "Deep research sub-query failed: $query", err)
            }
        }

        val sourcesIndexText = if (allCitations.isNotEmpty()) {
            allCitations.values.joinToString("\n") { "[${it.index}] ${it.title} — ${it.url}" }
        } else {
            "(Sin URLs externas devueltas)"
        }

        val synthesisPrompt = buildString {
            appendLine("Redacta un informe estructurado, exhaustivo y claro de Investigación Profunda (Deep Research) para la petición:")
            appendLine("\"$prompt\"")
            appendLine("\nUsa exclusivamente hechos verificados del dossier y referencia las fuentes mediante citas numeradas [1], [2], etc.:")
            appendLine("\n--- DOSSIER DE INVESTIGACIÓN ---")
            appendLine(dossier.toString().take(28_000))
            appendLine("\n--- ÍNDICE DE FUENTES ---")
            appendLine(sourcesIndexText)
        }

        emit(
            StreamChunkResult(
                text = "",
                modelUsed = selectedModel.modelId,
                citations = allCitations.values.toList(),
                statusNote = "Sintetizando informe con ${allCitations.size} fuentes..."
            )
        )

        val synthesisModel = buildGenerativeModel(
            geminiModelName = AiModelOption.FLASH.actualGeminiModel,
            systemPrompt = systemText,
            useThinking = false,
            enableGoogleSearch = false
        )
        val input = buildMultimodalContent(synthesisPrompt, attachments)
        val finalAnswer = StringBuilder()
        val thoughts = StringBuilder()
        var lastEmit = 0L

        val synthErr = runCatching {
            withTimeout(FALLBACK_TIMEOUT_MS) {
                synthesisModel.generateContentStream(input).collect { chunk ->
                    thoughts.append(chunk.thoughtSummary.orEmpty())
                    collectGroundingCitations(chunk, allCitations)
                    val part = chunk.text.orEmpty()
                    if (part.isNotEmpty()) {
                        finalAnswer.append(part)
                        val now = SystemClock.elapsedRealtime()
                        if (lastEmit == 0L || now - lastEmit >= 45L) {
                            lastEmit = now
                            emit(
                                StreamChunkResult(
                                    text = finalAnswer.toString(),
                                    modelUsed = "${selectedModel.shortLabel} · Deep",
                                    citations = allCitations.values.toList(),
                                    thoughtSummary = thoughts.toString()
                                )
                            )
                        }
                    }
                }
            }
        }.exceptionOrNull()

        if (synthErr != null) {
            if (synthErr is CancellationException && synthErr !is TimeoutCancellationException) throw synthErr
            if (isSdkFallbackEligibleError(synthErr) || finalAnswer.isBlank()) {
                val fallback = externalApis.callKeylessFallbackAi(
                    systemPrompt = systemText,
                    userPrompt = synthesisPrompt,
                    attachments = attachments,
                    enableWebSearch = true
                )
                val mergedCitations = LinkedHashMap(allCitations)
                fallback.citations.forEach { src ->
                    if (!mergedCitations.containsKey(src.url)) {
                        mergedCitations[src.url] = src.copy(index = mergedCitations.size + 1)
                    }
                }
                emit(
                    StreamChunkResult(
                        text = fallback.text,
                        modelUsed = "${fallback.modelUsed} · Deep",
                        citations = mergedCitations.values.toList()
                    )
                )
                return@flow
            }
            throw synthErr
        }

        if (finalAnswer.isBlank()) {
            throw IllegalStateException("Deep Research no generó contenido final.")
        }
        emit(
            StreamChunkResult(
                text = finalAnswer.toString(),
                modelUsed = "${selectedModel.shortLabel} · Deep",
                citations = allCitations.values.toList(),
                thoughtSummary = thoughts.toString()
            )
        )
    }

    suspend fun analyzeDataStructured(
        prompt: String,
        attachments: List<ProcessedAttachment>
    ): StructuredDataAnalysis {
        val inputContent = buildMultimodalContent(
            "Realiza un análisis profundo y extrae métricas, serie numérica para gráfico y recomendaciones para: $prompt",
            attachments
        )
        val cascade = listOf(
            structuredDataFlashModel to PRIMARY_TIMEOUT_MS,
            structuredDataLiteModel to FALLBACK_TIMEOUT_MS
        )
        var lastError: Exception? = null
        for ((idx, entry) in cascade.withIndex()) {
            currentCoroutineContext().ensureActive()
            val (model, attemptTimeoutMs) = entry
            try {
                val rawJsonBuilder = StringBuilder()
                withTimeout(attemptTimeoutMs) {
                    model.generateContentStream(inputContent).collect { chunk ->
                        rawJsonBuilder.append(chunk.text.orEmpty())
                    }
                }
                val rawJson = rawJsonBuilder.toString().ifBlank {
                    throw IllegalStateException("No se recibió análisis JSON.")
                }
                return parseStructuredAnalysis(stripMarkdownCodeFencesIfPresent(rawJson))
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    lastError = e
                    if (idx < cascade.lastIndex) continue
                    break
                }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Structured data step $idx failed: ${e.message}", e)
                lastError = e
                if (isAppCheckOrAuthError(e)) break
                if (idx == cascade.lastIndex || !isRetryableDemandOrQuotaError(e)) break
            }
        }
        currentCoroutineContext().ensureActive()
        val err = lastError ?: IllegalStateException("No se pudo completar el análisis de datos.")
        if (isSdkFallbackEligibleError(err)) {
            val jsonSystem = """
                Eres el motor de análisis de datos de NE><US AI.
                Devuelve ÚNICAMENTE un JSON válido (sin texto ni markdown extra) con este esquema exacto:
                {"summary":"...","chartTitle":"...","metrics":[{"name":"...","value":"...","trend":"..."}],"chartPoints":[{"label":"...","value":10.5}],"recommendations":["..."]}
            """.trimIndent()
            val fallback = externalApis.callKeylessFallbackAi(
                systemPrompt = jsonSystem,
                userPrompt = "Analiza y devuelve JSON estructurado para: $prompt",
                attachments = attachments,
                preferCodeModel = true
            )
            return parseStructuredAnalysis(stripMarkdownCodeFencesIfPresent(fallback.text))
        }
        throw err
    }

    fun streamGenerateOrEditCode(
        instruction: String,
        files: List<ProjectFile>,
        activeFilePath: String,
        primaryLanguage: String,
        attachments: List<ProcessedAttachment>,
        selectedVisualElement: String? = null,
        selectedModel: AiModelOption = AiModelOption.REASONING,
        credentials: ExternalAiCredentials = ExternalAiCredentials()
    ): Flow<CodeGenStreamUpdate> = flow {
        val integrationCtx = credentials.buildIntegrationPromptContext()
        val systemPrompt = buildString {
            appendLine(
                "Eres NE><US AI Full-Stack Code Architect. Construyes aplicaciones completas, modernas y listas para producción en cualquier stack (React + TSX, HTML/CSS/JS, Kotlin, Python, TypeScript, SQL/Supabase, Stripe)."
            )
            appendLine("REGLAS CRÍTICAS:")
            appendLine("1. Si la tarea es exigente, PRIORIZA LA FUNCIONALIDAD COMPLETA sobre la brevedad. Cero marcadores TODO o funciones stub.")
            appendLine(
                "2. Si estás creando o actualizando una aplicación multiarchivo (ej. React `src/App.tsx` + `src/styles.css` + `supabase/schema.sql`, o HTML + CSS + JS, o backend Python/Node), devuelve CADA archivo completo dentro de bloques markdown etiquetados así:\n```tsx:src/App.tsx\n...\n```"
            )
            appendLine(
                "3. Si estás editando únicamente el archivo activo `$activeFilePath` sin crear otros archivos, devuelve ```$primaryLanguage:$activeFilePath con el archivo completo actualizado."
            )
            appendLine(
                "4. En React TSX (`src/App.tsx`), define un componente principal `App` usando React hooks (`useState`, `useEffect`, etc.) sin depender de librerías npm externas salvo Tailwind/estilos CSS en `src/styles.css`, para que se ejecute instantáneamente en el motor React en vivo integrado."
            )
            if (integrationCtx.isNotBlank()) {
                appendLine("\nIntegraciones activas del usuario:\n$integrationCtx")
            }
        }.trim()

        val fullPrompt = buildString {
            appendLine("Archivo activo: $activeFilePath (lenguaje principal: $primaryLanguage)")
            if (!selectedVisualElement.isNullOrBlank()) {
                appendLine("ELEMENTO VISUAL SELECCIONADO POR EL USUARIO EN LA VISTA PREVIA: $selectedVisualElement")
                appendLine("Aplica el cambio solicitado específicamente sobre ese elemento o componente manteniendo el resto de la app intacto.")
            }
            appendLine("Instrucción del usuario: $instruction")
            if (files.isNotEmpty()) {
                appendLine("\nArchivos actuales del proyecto:")
                files.forEach { f ->
                    appendLine("--- ${f.path} (${f.language}) ---")
                    appendLine(f.content.take(24_000))
                }
            }
        }

        // Route Public Keyless or external model if selected
        if (selectedModel.provider != AiProvider.GEMINI) {
            if (selectedModel.provider == AiProvider.PUBLIC_KEYLESS) {
                val fallback = externalApis.callKeylessFallbackAi(
                    systemPrompt = systemPrompt,
                    userPrompt = fullPrompt,
                    attachments = attachments,
                    preferCodeModel = true
                )
                val parsed = parseCodeGenOutputToFiles(fallback.text, files, activeFilePath, primaryLanguage)
                emit(CodeGenStreamUpdate(files = parsed, modelUsed = fallback.modelUsed))
                return@flow
            }
            val res = when (selectedModel.provider) {
                AiProvider.PERPLEXITY -> externalApis.callPerplexitySonar(
                    apiKey = credentials.perplexityKey,
                    modelId = selectedModel.modelId,
                    systemPrompt = systemPrompt,
                    userPrompt = fullPrompt
                )
                AiProvider.OPENAI -> externalApis.callOpenAi(
                    apiKey = credentials.openAiKey,
                    modelId = selectedModel.modelId,
                    systemPrompt = systemPrompt,
                    userPrompt = fullPrompt
                )
                AiProvider.ANTHROPIC -> externalApis.callAnthropicClaude(
                    apiKey = credentials.anthropicKey,
                    modelId = selectedModel.modelId,
                    systemPrompt = systemPrompt,
                    userPrompt = fullPrompt
                )
                AiProvider.GEMINI, AiProvider.PUBLIC_KEYLESS -> error("Unreachable")
            }
            val parsed = parseCodeGenOutputToFiles(res.text, files, activeFilePath, primaryLanguage)
            emit(CodeGenStreamUpdate(files = parsed, modelUsed = res.modelUsed))
            return@flow
        }

        val googleKeys = credentials.orderedGoogleApiKeys()
        if (googleKeys.isNotEmpty()) {
            var lastCustomError: Exception? = null
            for ((keyVal, keySource) in googleKeys) {
                val attempt = runCatching {
                    externalApis.callCustomGemini(
                        apiKey = keyVal,
                        modelId = selectedModel.actualGeminiModel,
                        systemPrompt = systemPrompt,
                        userPrompt = fullPrompt,
                        attachments = attachments,
                        enableGoogleSearch = false,
                        sourceLabel = keySource
                    )
                }
                val customRes = attempt.getOrNull()
                if (customRes != null) {
                    val parsed = parseCodeGenOutputToFiles(customRes.text, files, activeFilePath, primaryLanguage)
                    emit(CodeGenStreamUpdate(files = parsed, modelUsed = customRes.modelUsed))
                    return@flow
                }
                val err = attempt.exceptionOrNull()
                if (err is CancellationException && err !is TimeoutCancellationException) throw err
                if (err is Exception) lastCustomError = err
            }
            if (lastCustomError is CustomGeminiKeyRejectedException) {
                throw lastCustomError
            }
        }

        val input = buildMultimodalContent(fullPrompt, attachments)
        val cascade = buildList {
            add(Triple(selectedModel, false, PRIMARY_TIMEOUT_MS))
            if (selectedModel != AiModelOption.LITE) {
                add(Triple(AiModelOption.LITE, false, FALLBACK_TIMEOUT_MS))
            }
        }
        var lastError: Exception? = null
        for ((idx, entry) in cascade.withIndex()) {
            currentCoroutineContext().ensureActive()
            val (option, withThinking, attemptTimeoutMs) = entry
            val model = buildGenerativeModel(
                geminiModelName = option.actualGeminiModel,
                systemPrompt = systemPrompt,
                useThinking = withThinking,
                enableGoogleSearch = false
            )
            val accumulated = StringBuilder()
            val thoughts = StringBuilder()
            var lastEmitMs = 0L
            var lastEmittedLen = 0
            try {
                withTimeout(attemptTimeoutMs) {
                    model.generateContentStream(input).collect { chunk ->
                        thoughts.append(chunk.thoughtSummary.orEmpty())
                        val part = chunk.text.orEmpty()
                        if (part.isNotEmpty()) {
                            accumulated.append(part)
                            val now = SystemClock.elapsedRealtime()
                            if (lastEmitMs == 0L || now - lastEmitMs >= 90L) {
                                lastEmitMs = now
                                lastEmittedLen = accumulated.length
                                val parsed = parseCodeGenOutputToFiles(
                                    raw = accumulated.toString(),
                                    existingFiles = files,
                                    activeFilePath = activeFilePath,
                                    fallbackLanguage = primaryLanguage
                                )
                                emit(
                                    CodeGenStreamUpdate(
                                        files = parsed,
                                        modelUsed = option.modelId,
                                        thoughtSummary = thoughts.toString()
                                    )
                                )
                            }
                        }
                    }
                }
                if (accumulated.isBlank()) {
                    throw IllegalStateException("El generador de código no devolvió salida.")
                }
                if (accumulated.length > lastEmittedLen || lastEmittedLen == 0) {
                    val parsed = parseCodeGenOutputToFiles(
                        raw = accumulated.toString(),
                        existingFiles = files,
                        activeFilePath = activeFilePath,
                        fallbackLanguage = primaryLanguage
                    )
                    emit(
                        CodeGenStreamUpdate(
                            files = parsed,
                            modelUsed = option.modelId,
                            thoughtSummary = thoughts.toString()
                        )
                    )
                }
                return@flow
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    lastError = e
                    if (idx < cascade.lastIndex && accumulated.isEmpty()) continue
                    break
                }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Stream code gen step $idx failed: ${e.message}", e)
                lastError = e
                if (isAppCheckOrAuthError(e)) break
                val canRetryNext = idx < cascade.lastIndex && accumulated.isEmpty()
                if (!canRetryNext) break
            }
        }
        currentCoroutineContext().ensureActive()
        val err = lastError ?: IllegalStateException("No se pudo generar el código.")
        if (isSdkFallbackEligibleError(err)) {
            val fallback = externalApis.callKeylessFallbackAi(
                systemPrompt = systemPrompt,
                userPrompt = fullPrompt,
                attachments = attachments,
                preferCodeModel = true
            )
            val parsed = parseCodeGenOutputToFiles(fallback.text, files, activeFilePath, primaryLanguage)
            emit(CodeGenStreamUpdate(files = parsed, modelUsed = fallback.modelUsed))
            return@flow
        }
        throw err
    }

    suspend fun generateOrEditImage(
        prompt: String,
        aspectOption: ImageAspectOption,
        sourceBitmap: Bitmap? = null,
        selectedModel: AiModelOption = AiModelOption.FLASH,
        credentials: ExternalAiCredentials = ExternalAiCredentials()
    ): Bitmap {
        // 1. Direct keyless image generation when user selected ChatGPT (Sin API Key)
        if (selectedModel.provider == AiProvider.PUBLIC_KEYLESS) {
            return externalApis.generateKeylessImageBitmap(prompt, aspectOption)
        }

        // 2. User-provided Google AI Studio / Gemini API Key (if configured)
        val googleKeys = credentials.orderedGoogleApiKeys()
        for ((keyVal, keyLabel) in googleKeys) {
            val customImg = runCatching {
                externalApis.callCustomGeminiImage(
                    apiKey = keyVal,
                    prompt = prompt,
                    sourceBitmap = sourceBitmap,
                    sourceLabel = keyLabel
                )
            }.getOrNull()
            if (customImg != null) return customImg
        }

        // 3. Built-in Firebase AI Logic Nano Banana image models
        val candidates = listOf(
            "gemini-nano-banana-2.1" to 40_000L,
            "gemini-3-pro-image" to 45_000L
        )
        var lastError: Exception? = null
        for ((idx, entry) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            val (modelName, timeoutMs) = entry
            val config = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(aspectOption.aspectRatio)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
            val imageModel = Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = config
            )
            try {
                val response = withTimeout(timeoutMs) {
                    if (sourceBitmap != null) {
                        imageModel.generateContent(
                            content {
                                image(sourceBitmap)
                                text(prompt)
                            }
                        )
                    } else {
                        imageModel.generateContent(prompt)
                    }
                }
                val imagePart = response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()

                if (imagePart?.image != null) {
                    return imagePart.image
                }
                throw IllegalStateException("No se generó ninguna imagen en la respuesta del modelo.")
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    lastError = e
                    if (idx < candidates.lastIndex) continue
                    break
                }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Image model $modelName (step $idx) failed: ${e.message}", e)
                lastError = e
                if (isAppCheckOrAuthError(e)) break
                if (idx == candidates.lastIndex || !isRetryableDemandOrQuotaError(e)) {
                    break
                }
            }
        }
        currentCoroutineContext().ensureActive()
        val err = lastError ?: IllegalStateException("No se pudo generar la imagen.")
        val (_, msg) = extractErrorMetadata(err)
        if (isSdkFallbackEligibleError(err) ||
            msg.contains("billing") ||
            msg.contains("blaze") ||
            msg.contains("not found") ||
            msg.contains("unsupported") ||
            msg.contains("400") ||
            msg.contains("404")
        ) {
            return externalApis.generateKeylessImageBitmap(prompt, aspectOption)
        }
        throw err
    }

    private fun parseCodeGenOutputToFiles(
        raw: String,
        existingFiles: List<ProjectFile>,
        activeFilePath: String,
        fallbackLanguage: String
    ): List<ProjectFile> {
        val extracted = NexusProjectBundle.extractFilesFromMarkdown(raw)
        if (extracted.isNotEmpty()) {
            if (extracted.size == 1 && !raw.contains(":")) {
                // Single untagged code fence -> update active file cleanly
                val target = extracted.first().copy(
                    path = activeFilePath,
                    language = extracted.first().language.ifBlank { fallbackLanguage }
                )
                return mergeFiles(existingFiles, listOf(target))
            }
            return mergeFiles(existingFiles, extracted)
        }
        val clean = stripMarkdownCodeFencesIfPresent(raw)
        val updatedActive = ProjectFile(
            path = activeFilePath,
            language = fallbackLanguage,
            content = clean
        )
        return mergeFiles(existingFiles, listOf(updatedActive))
    }

    private fun mergeFiles(
        existing: List<ProjectFile>,
        incoming: List<ProjectFile>
    ): List<ProjectFile> {
        if (existing.isEmpty()) return incoming
        val map = LinkedHashMap<String, ProjectFile>()
        existing.forEach { map[it.path] = it }
        incoming.forEach { map[it.path] = it }
        return map.values.toList()
    }

    private fun collectGroundingCitations(
        response: GenerateContentResponse,
        target: LinkedHashMap<String, CitationSource>
    ) {
        val chunks = response.candidates.firstOrNull()?.groundingMetadata?.groundingChunks ?: return
        for (chunk in chunks) {
            val web = chunk.web ?: continue
            val url = web.uri?.trim().orEmpty()
            if (url.startsWith("http") && !target.containsKey(url)) {
                val title = web.title?.takeIf { it.isNotBlank() } ?: "Fuente ${target.size + 1}"
                target[url] = CitationSource(
                    index = target.size + 1,
                    title = title,
                    url = url
                )
            }
        }
    }

    private fun buildExternalPromptWithAttachmentsAndHistory(
        prompt: String,
        attachments: List<ProcessedAttachment>,
        historyTurns: List<ChatHistoryTurn>
    ): String = buildString {
        if (historyTurns.isNotEmpty()) {
            appendLine("[Contexto reciente]")
            historyTurns.takeLast(6).forEach { turn ->
                appendLine("${if (turn.isUser) "Usuario" else "Asistente"}: ${turn.text.take(2000)}")
            }
            appendLine()
        }
        appendLine(prompt)
        attachments.forEach { att ->
            when {
                att.textContent != null -> {
                    appendLine("\n[Archivo adjunto: ${att.displayName} (${att.mimeType})]")
                    appendLine(att.textContent.take(24_000))
                }
                else -> {
                    appendLine("\n[Adjunto binario/imagen: ${att.displayName} (${att.mimeType})]")
                }
            }
        }
    }

    private fun sanitizeHistoryForSdk(turns: List<ChatHistoryTurn>): List<Content> {
        val recent = turns
            .filter { it.text.isNotBlank() }
            .takeLast(8)
        val alternating = mutableListOf<ChatHistoryTurn>()
        for (turn in recent) {
            if (alternating.isEmpty() && !turn.isUser) continue
            val last = alternating.lastOrNull()
            if (last != null && last.isUser == turn.isUser) {
                alternating[alternating.lastIndex] = last.copy(
                    text = "${last.text}\n${turn.text}".take(3_500)
                )
            } else {
                alternating.add(turn.copy(text = turn.text.take(3_500)))
            }
        }
        if (alternating.lastOrNull()?.isUser == true) {
            alternating.removeAt(alternating.lastIndex)
        }
        return alternating.map { turn ->
            content(role = if (turn.isUser) "user" else "model") {
                text(turn.text)
            }
        }
    }

    private fun extractErrorMetadata(error: Throwable): Pair<String, String> {
        val causeChain = generateSequence(error) { it.cause }.toList()
        val classNames = causeChain.joinToString(" ") { it::class.java.simpleName.lowercase() }
        val messages = causeChain.mapNotNull { it.message }.joinToString(" ").lowercase()
        return classNames to messages
    }

    private fun isHighDemandError(error: Throwable): Boolean {
        val (classes, msg) = extractErrorMetadata(error)
        return classes.contains("serviceunavailable") ||
            msg.contains("service unavailable") ||
            msg.contains("503") ||
            msg.contains("overload") ||
            msg.contains("saturad") ||
            msg.contains("high demand") ||
            msg.contains("mucha demanda") ||
            msg.contains("temporarily unavailable")
    }

    private fun isQuotaOrBillingError(error: Throwable): Boolean {
        if (error is QuotaExceededException) return true
        val (_, msg) = extractErrorMetadata(error)
        return msg.contains("quota") ||
            msg.contains("limit: 0") ||
            msg.contains("free_tier") ||
            msg.contains("429") ||
            msg.contains("too many") ||
            msg.contains("rate") ||
            msg.contains("resource_exhausted") ||
            msg.contains("billing")
    }

    private fun isAppCheckOrAuthError(error: Throwable): Boolean {
        val (classes, msg) = extractErrorMetadata(error)
        return classes.contains("appcheck") ||
            msg.contains("app check") ||
            msg.contains("appcheck") ||
            msg.contains("403") ||
            msg.contains("401") ||
            msg.contains("permission_denied") ||
            msg.contains("unauthenticated") ||
            msg.contains("unauthorized") ||
            msg.contains("too many attempts") ||
            msg.contains("attestation")
    }

    private fun isRetryableDemandOrQuotaError(error: Throwable): Boolean {
        return isHighDemandError(error) || isQuotaOrBillingError(error)
    }

    private fun isSdkFallbackEligibleError(error: Throwable): Boolean {
        if (error is CustomGeminiKeyRejectedException) return false
        val (classes, msg) = extractErrorMetadata(error)
        return isAppCheckOrAuthError(error) ||
            isRetryableDemandOrQuotaError(error) ||
            error is TimeoutCancellationException ||
            classes.contains("firebase") ||
            classes.contains("unknown") ||
            classes.contains("server") ||
            classes.contains("serialization") ||
            classes.contains("ioexception") ||
            msg.contains("something unexpected") ||
            msg.contains("unexpected") ||
            msg.contains("not found") ||
            msg.contains("unsupported") ||
            msg.contains("billing") ||
            msg.contains("400") ||
            msg.contains("404") ||
            msg.contains("500") ||
            msg.contains("502") ||
            msg.contains("504") ||
            msg.contains("socket") ||
            msg.contains("connect")
    }

    private fun buildMultimodalContent(
        prompt: String,
        attachments: List<ProcessedAttachment>
    ) = content {
        text(prompt)
        attachments.forEach { attachment ->
            when {
                attachment.bitmap != null -> {
                    text("\n[Imagen adjunta: ${attachment.displayName}]")
                    image(attachment.bitmap)
                }
                attachment.textContent != null -> {
                    text("\n[Archivo adjunto: ${attachment.displayName} (${attachment.mimeType})]\n${attachment.textContent}")
                }
                attachment.inlineBytes != null -> {
                    text("\n[Documento binario adjunto: ${attachment.displayName} (${attachment.mimeType})]")
                    inlineData(attachment.inlineBytes, attachment.mimeType)
                }
            }
        }
    }

    private fun parseStructuredAnalysis(jsonString: String): StructuredDataAnalysis {
        val obj = JSONObject(jsonString)
        val summary = obj.optString("summary", "")
        val chartTitle = obj.optString("chartTitle", "Tendencia en tiempo real")

        val metrics = mutableListOf<DataMetricItem>()
        val metricsArr = obj.optJSONArray("metrics")
        if (metricsArr != null) {
            for (i in 0 until metricsArr.length()) {
                val item = metricsArr.optJSONObject(i) ?: continue
                metrics.add(
                    DataMetricItem(
                        name = item.optString("name", "Métrica ${i + 1}"),
                        value = item.optString("value", "—"),
                        trend = item.optString("trend", "0%")
                    )
                )
            }
        }

        val chartPoints = mutableListOf<ChartDataPoint>()
        val pointsArr = obj.optJSONArray("chartPoints")
        if (pointsArr != null) {
            for (i in 0 until pointsArr.length()) {
                val item = pointsArr.optJSONObject(i) ?: continue
                chartPoints.add(
                    ChartDataPoint(
                        label = item.optString("label", "${i + 1}"),
                        value = item.optDouble("value", 0.0)
                    )
                )
            }
        }

        val recs = mutableListOf<String>()
        val recsArr = obj.optJSONArray("recommendations")
        if (recsArr != null) {
            for (i in 0 until recsArr.length()) {
                val rec = recsArr.optString(i, "")
                if (rec.isNotBlank()) recs.add(rec)
            }
        }

        return StructuredDataAnalysis(
            summary = summary,
            metrics = metrics,
            chartTitle = chartTitle,
            chartPoints = chartPoints,
            recommendations = recs
        )
    }

    private fun stripMarkdownCodeFencesIfPresent(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val lines = trimmed.lines()
        val body = lines.drop(1).let { rest ->
            if (rest.lastOrNull()?.trim() == "```") rest.dropLast(1) else rest
        }
        return body.joinToString("\n").trim()
    }

    fun formatFriendlyError(e: Exception): String {
        if (e is CancellationException && e !is TimeoutCancellationException) throw e
        Log.e(TAG, "AI call error", e)
        if (e is CustomGeminiKeyRejectedException) {
            return e.message ?: "Tu clave de Google AI Studio / Gemini fue rechazada. Revísala en Ajustes."
        }
        val (classes, msg) = extractErrorMetadata(e)
        return when {
            e is TimeoutCancellationException ->
                "La respuesta tardó demasiado. Pulsa Reintentar o selecciona ChatGPT (Sin Key)."
            msg.contains("app check") || msg.contains("appcheck") || msg.contains("403") || msg.contains("permission_denied") ->
                "Verificación de seguridad App Check (403). Conéctate a Internet o selecciona ChatGPT (Sin Key) / añade tu clave gratuita de Google AI Studio en Ajustes."
            isQuotaOrBillingError(e) ->
                "Se alcanzó el límite temporal de cuota. Puedes usar ChatGPT (Sin Key) o añadir tu clave gratuita de Google AI Studio en Ajustes."
            isHighDemandError(e) ->
                "Los servidores tienen mucha demanda en este momento. Pulsa Reintentar en unos segundos."
            msg.contains("something unexpected") || classes.contains("firebaseai") || classes.contains("unknownexception") ->
                "El motor de IA tuvo un fallo temporal inesperado. Pulsa Reintentar o selecciona ChatGPT (Sin Key)."
            else -> e.localizedMessage ?: "No se pudo completar tu consulta en este momento."
        }
    }
}
