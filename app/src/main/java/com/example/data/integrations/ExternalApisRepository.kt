package com.example.data.integrations

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.data.ai.ChatHistoryTurn
import com.example.data.ai.ImageAspectOption
import com.example.data.ai.ProcessedAttachment
import com.example.data.model.CitationSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

data class ExternalAiResult(
    val text: String,
    val citations: List<CitationSource>,
    val modelUsed: String
)

class CustomGeminiKeyRejectedException(message: String) : IllegalStateException(message)

class ExternalApisRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun callPerplexitySonar(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String
    ): ExternalAiResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) {
            "Configura tu API Key de Perplexity en Ajustes -> APIs Externas."
        }
        val payload = JSONObject().apply {
            put("model", modelId.ifBlank { "sonar-pro" })
            put("messages", JSONArray().apply {
                if (systemPrompt.isNotBlank()) {
                    put(JSONObject().apply {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt)
                })
            })
            put("return_citations", true)
        }.toString()

        val req = Request.Builder()
            .url("https://api.perplexity.ai/chat/completions")
            .header("Authorization", "Bearer $cleanKey")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Perplexity API HTTP ${resp.code}: ${extractApiError(raw)}")
            }
            val root = JSONObject(raw)
            val content = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
            val citationsArr = root.optJSONArray("citations")
            val citations = mutableListOf<CitationSource>()
            if (citationsArr != null) {
                for (i in 0 until citationsArr.length()) {
                    val url = citationsArr.optString(i).trim()
                    if (url.startsWith("http")) {
                        val domain = runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()
                            ?: "Fuente ${i + 1}"
                        citations.add(CitationSource(index = i + 1, title = domain, url = url))
                    }
                }
            }
            ExternalAiResult(
                text = content.ifBlank { throw IllegalStateException("Perplexity devolvió una respuesta vacía.") },
                citations = citations,
                modelUsed = "perplexity/$modelId"
            )
        }
    }

    suspend fun callOpenAi(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String
    ): ExternalAiResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) {
            "Configura tu API Key de OpenAI (GPT) en Ajustes -> APIs Externas."
        }
        val payload = JSONObject().apply {
            put("model", modelId.ifBlank { "gpt-4.1" })
            put("messages", JSONArray().apply {
                if (systemPrompt.isNotBlank()) {
                    put(JSONObject().apply {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt)
                })
            })
        }.toString()

        val req = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .header("Authorization", "Bearer $cleanKey")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("OpenAI API HTTP ${resp.code}: ${extractApiError(raw)}")
            }
            val root = JSONObject(raw)
            val content = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
            ExternalAiResult(
                text = content.ifBlank { throw IllegalStateException("OpenAI devolvió una respuesta vacía.") },
                citations = emptyList(),
                modelUsed = "openai/$modelId"
            )
        }
    }

    suspend fun callAnthropicClaude(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String
    ): ExternalAiResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) {
            "Configura tu API Key de Anthropic (Claude) en Ajustes -> APIs Externas."
        }
        val payload = JSONObject().apply {
            put("model", modelId.ifBlank { "claude-sonnet-4-20250514" })
            put("max_tokens", 8192)
            if (systemPrompt.isNotBlank()) put("system", systemPrompt)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt)
                })
            })
        }.toString()

        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", cleanKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Anthropic API HTTP ${resp.code}: ${extractApiError(raw)}")
            }
            val root = JSONObject(raw)
            val arr = root.optJSONArray("content")
            val text = buildString {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val block = arr.optJSONObject(i)
                        if (block?.optString("type") == "text") {
                            append(block.optString("text"))
                        }
                    }
                }
            }
            ExternalAiResult(
                text = text.ifBlank { throw IllegalStateException("Claude devolvió una respuesta vacía.") },
                citations = emptyList(),
                modelUsed = "anthropic/$modelId"
            )
        }
    }

    suspend fun testSupabaseConnection(url: String, anonKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = url.trim().trimEnd('/')
            val cleanKey = anonKey.trim()
            require(cleanUrl.startsWith("https://")) { "La URL de Supabase debe empezar por https://" }
            require(cleanKey.isNotBlank()) { "Introduce la Anon/Publishable Key de Supabase." }
            val req = Request.Builder()
                .url("$cleanUrl/rest/v1/")
                .header("apikey", cleanKey)
                .header("Authorization", "Bearer $cleanKey")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 200 || resp.code == 404) {
                    "Supabase conectado (HTTP ${resp.code})"
                } else {
                    throw IllegalStateException("Supabase respondió HTTP ${resp.code}")
                }
            }
        }
    }

    suspend fun testStripeKey(secretOrPublishableKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = secretOrPublishableKey.trim()
            require(clean.isNotBlank()) { "Introduce tu clave de Stripe (pk_... o sk_...)." }
            if (clean.startsWith("pk_")) {
                return@runCatching "Clave pública Stripe guardada (${clean.take(12)}...)"
            }
            val req = Request.Builder()
                .url("https://api.stripe.com/v1/balance")
                .header("Authorization", "Bearer $clean")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    "Stripe API verificada correctamente (HTTP 200)"
                } else {
                    throw IllegalStateException("Stripe respondió HTTP ${resp.code}")
                }
            }
        }
    }

    suspend fun callCustomGemini(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        historyTurns: List<ChatHistoryTurn> = emptyList(),
        attachments: List<ProcessedAttachment> = emptyList(),
        enableGoogleSearch: Boolean = false,
        sourceLabel: String = "Key propia"
    ): ExternalAiResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "API Key personalizada de Gemini vacía." }
        val primaryModel = when (modelId.trim()) {
            "", "gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.8-flash-thinking" -> "gemini-2.5-flash"
            "gemini-4-argon" -> "gemini-2.5-pro"
            "gemini-3.5-flash-lite" -> "gemini-2.5-flash-lite"
            else -> modelId.trim()
        }
        val candidateModels = listOf(primaryModel, "gemini-2.5-flash", "gemini-2.5-flash-lite")
            .distinct()

        val contentsArray = JSONArray().apply {
            historyTurns.takeLast(8).filter { it.text.isNotBlank() }.forEach { turn ->
                put(JSONObject().apply {
                    put("role", if (turn.isUser) "user" else "model")
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", turn.text.take(3500)) })
                    })
                })
            }
            val userParts = JSONArray().apply {
                put(JSONObject().apply { put("text", userPrompt) })
                attachments.forEach { att ->
                    val bmp = att.bitmap
                    if (bmp != null) {
                        val b64 = encodeBitmapBase64(bmp, maxDim = 1024, quality = 82)
                        put(JSONObject().apply {
                            put("inline_data", JSONObject().apply {
                                put("mime_type", "image/jpeg")
                                put("data", b64)
                            })
                        })
                    } else if (att.textContent != null) {
                        put(JSONObject().apply {
                            put("text", "\n[Archivo adjunto: ${att.displayName}]\n${att.textContent.take(15_000)}")
                        })
                    }
                }
            }
            put(JSONObject().apply {
                put("role", "user")
                put("parts", userParts)
            })
        }

        val payload = JSONObject().apply {
            if (systemPrompt.isNotBlank()) {
                put("system_instruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", systemPrompt) })
                    })
                })
            }
            put("contents", contentsArray)
            if (enableGoogleSearch) {
                put("tools", JSONArray().apply {
                    put(JSONObject().apply { put("google_search", JSONObject()) })
                })
            }
        }.toString()

        var lastError: IllegalStateException? = null
        for ((idx, targetModel) in candidateModels.withIndex()) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$targetModel:generateContent?key=$cleanKey"
            val req = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody(jsonMedia))
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errDetail = extractApiError(raw)
                    val isKeyRejected = resp.code == 400 && errDetail.contains("API_KEY", ignoreCase = true) ||
                        resp.code == 401 ||
                        (resp.code == 403 && !errDetail.contains("quota", ignoreCase = true))
                    if (isKeyRejected) {
                        throw CustomGeminiKeyRejectedException(
                            "Tu clave de $sourceLabel fue rechazada ($errDetail). Verifica la clave en Ajustes -> API Keys."
                        )
                    }
                    val err = IllegalStateException("$sourceLabel HTTP ${resp.code}: $errDetail")
                    lastError = err
                    val retryNext = idx < candidateModels.lastIndex && (resp.code == 404 || resp.code == 429 || resp.code >= 500)
                    if (!retryNext) throw err
                    return@use
                }
                val root = JSONObject(raw)
                val candidate0 = root.optJSONArray("candidates")?.optJSONObject(0)
                val parts = candidate0?.optJSONObject("content")?.optJSONArray("parts")
                val text = buildString {
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            append(parts.optJSONObject(i)?.optString("text").orEmpty())
                        }
                    }
                }
                val citations = mutableListOf<CitationSource>()
                val chunks = candidate0?.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
                if (chunks != null) {
                    for (i in 0 until chunks.length()) {
                        val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                        val uri = web.optString("uri").trim()
                        if (uri.startsWith("http")) {
                            citations.add(
                                CitationSource(
                                    index = citations.size + 1,
                                    title = web.optString("title").ifBlank { uri },
                                    url = uri
                                )
                            )
                        }
                    }
                }
                return@withContext ExternalAiResult(
                    text = text.ifBlank { throw IllegalStateException("Gemini devolvió una respuesta vacía.") },
                    citations = citations,
                    modelUsed = "$targetModel ($sourceLabel)"
                )
            }
        }
        throw (lastError ?: IllegalStateException("No se pudo conectar con tu clave de $sourceLabel."))
    }

    suspend fun fetchLiveWebContext(query: String): Pair<String, List<CitationSource>> = withContext(Dispatchers.IO) {
        val cleaned = cleanWebQuery(query).ifBlank { query.trim().take(90) }
        if (cleaned.isBlank()) return@withContext "" to emptyList()

        val englishAlt = cleaned
            .replace(Regex("(?i)\\b(ultimo|último|ultima|última|nuevo|nueva|actual)\\b"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { cleaned }

        val results = coroutineScope {
            val enTask = async { runCatching { queryWikipedia("en", englishAlt) }.getOrDefault(emptyList()) }
            val esTask = async { runCatching { queryWikipedia("es", cleaned) }.getOrDefault(emptyList()) }
            val ddgTask = async { runCatching { queryDuckDuckGo(englishAlt) }.getOrNull() }
            Triple(enTask.await(), esTask.await(), ddgTask.await())
        }

        val sources = mutableListOf<CitationSource>()
        val snippets = mutableListOf<String>()
        val seen = HashSet<String>()

        fun addHit(title: String, url: String, extract: String) {
            if (url.isBlank() || extract.isBlank() || !seen.add(url)) return
            val idx = sources.size + 1
            sources.add(CitationSource(index = idx, title = title.ifBlank { url }, url = url))
            snippets.add("[$idx] $title ($url):\n$extract")
        }

        results.first.forEach { (t, u, e) -> addHit(t, u, e) }
        results.second.forEach { (t, u, e) -> addHit(t, u, e) }
        results.third?.let { (t, u, e) -> addHit(t, u, e) }

        val topSnippets = snippets.take(4).joinToString("\n\n")
        topSnippets to sources.take(4)
    }

    suspend fun callKeylessFallbackAi(
        systemPrompt: String,
        userPrompt: String,
        historyTurns: List<ChatHistoryTurn> = emptyList(),
        attachments: List<ProcessedAttachment> = emptyList(),
        enableWebSearch: Boolean = false,
        preferCodeModel: Boolean = false,
        spaceInstructions: String? = null
    ): ExternalAiResult = withContext(Dispatchers.IO) {
        // Only fetch live web context when the user explicitly enabled Búsqueda + Citas
        val (webSummary, webCitations) = if (enableWebSearch) {
            fetchLiveWebContext(userPrompt)
        } else {
            "" to emptyList()
        }

        val todayStr = SimpleDateFormat("d 'de' MMMM 'de' yyyy", Locale("es", "ES")).format(Date())
        val finalSystem = buildString {
            if (preferCodeModel) {
                appendLine(systemPrompt.take(1800))
            } else {
                appendLine("Eres un asistente de IA conversacional útil, claro y cercano. Responde en el idioma del usuario con naturalidad.")
                if (!spaceInstructions.isNullOrBlank()) {
                    appendLine("Instrucciones del espacio: ${spaceInstructions.take(600)}")
                }
            }
            if (webSummary.isNotBlank()) {
                appendLine("Fecha actual: $todayStr. Utiliza estas fuentes web recientes y añade citas [1], [2]...:\n$webSummary")
            }
        }.trim()

        val hasImage = attachments.any { it.bitmap != null }

        // 1. If image attached, try vision-capable keyless model on LLM7 first (with compact 384px thumbnail)
        if (hasImage) {
            val visionResult = runCatching {
                callLlm7Chat(
                    model = "minimax-m3",
                    systemPrompt = finalSystem,
                    userPrompt = userPrompt,
                    historyTurns = historyTurns,
                    attachments = attachments,
                    includeVision = true,
                    citations = webCitations
                )
            }.getOrNull()
            if (visionResult != null) return@withContext visionResult
        }

        // 2. Pollinations ChatGPT public endpoint (openai-fast)
        val effectiveUserPrompt = if (hasImage) {
            "$userPrompt\n(Nota: se adjuntó una imagen; si necesitas análisis visual avanzado puedes añadir tu clave gratuita de Google AI Studio o Gemini en Ajustes.)"
        } else {
            userPrompt
        }

        var maxChars = 9500
        for (attempt in 0 until 2) {
            val messages = buildCompactOpenAiMessages(
                systemPrompt = finalSystem,
                userPrompt = effectiveUserPrompt,
                historyTurns = if (attempt > 0) emptyList() else historyTurns,
                attachments = attachments,
                includeVision = false,
                maxTotalChars = maxChars
            )
            val payload = JSONObject().apply {
                put("model", "openai-fast")
                put("messages", messages)
                put("temperature", 0.7)
            }.toString()

            val req = Request.Builder()
                .url("https://text.pollinations.ai/openai")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody(jsonMedia))
                .build()

            val respResult = runCatching {
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    Triple(resp.isSuccessful, resp.code, raw)
                }
            }.getOrNull()

            if (respResult != null && respResult.first) {
                val content = extractOpenAiContent(respResult.third)
                if (content.isNotBlank()) {
                    return@withContext ExternalAiResult(
                        text = content,
                        citations = webCitations,
                        modelUsed = if (webCitations.isNotEmpty()) "ChatGPT + Web (Sin Key)" else "ChatGPT Público (Sin Key)"
                    )
                }
            }

            val errMsg = respResult?.third?.let { extractApiError(it) }.orEmpty()
            if (attempt == 0 && (errMsg.contains("too long", true) || errMsg.contains("16,000") || errMsg.contains("length", true))) {
                maxChars = 4200
                continue
            }

            // 3. LLM7 backup models
            val backupModels = if (preferCodeModel) {
                listOf("codestral-latest", "gpt-oss:20b", "mistral-Nemo-Instruct-2407")
            } else {
                listOf("gpt-oss:20b", "mistral-Nemo-Instruct-2407", "codestral-latest")
            }
            for (m in backupModels) {
                val backup = runCatching {
                    callLlm7Chat(
                        model = m,
                        systemPrompt = finalSystem,
                        userPrompt = effectiveUserPrompt,
                        historyTurns = historyTurns,
                        attachments = attachments,
                        includeVision = false,
                        citations = webCitations
                    )
                }.getOrNull()
                if (backup != null) return@withContext backup
            }

            val code = respResult?.second ?: 500
            val waitMatch = Regex("retry after\\s+(\\d+)\\s*s", RegexOption.IGNORE_CASE).find(errMsg)
            val waitSec = waitMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            if (attempt == 0 && (code == 402 || code == 429) && waitSec in 1..15) {
                delay((waitSec + 1) * 1000L)
                continue
            }

            if (code == 402 || code == 429 || errMsg.contains("limit", true) || errMsg.contains("quota", true)) {
                throw IllegalStateException(
                    "El servidor público Sin Key alcanzó su límite temporal para esta IP. Añade tu clave gratuita de Google AI Studio o Gemini en Ajustes (se guarda en tu cuenta de Google) o reintenta en unos minutos."
                )
            }
            if (errMsg.isNotBlank()) {
                throw IllegalStateException(errMsg)
            }
        }
        throw IllegalStateException("No se pudo conectar con el motor público en este momento. Pulsa Reintentar.")
    }

    suspend fun callCustomGeminiImage(
        apiKey: String,
        prompt: String,
        sourceBitmap: Bitmap? = null,
        sourceLabel: String = "Google AI Studio"
    ): Bitmap = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "API Key de $sourceLabel vacía." }

        val parts = JSONArray().apply {
            if (sourceBitmap != null) {
                val b64 = encodeBitmapBase64(sourceBitmap, maxDim = 1024, quality = 85)
                put(JSONObject().apply {
                    put("inline_data", JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", b64)
                    })
                })
            }
            put(JSONObject().apply { put("text", prompt.trim().ifBlank { "Create a detailed high quality image" }) })
        }

        val payload = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", parts)
                })
            })
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().apply {
                    put("TEXT")
                    put("IMAGE")
                })
            })
        }.toString()

        val imageModels = listOf(
            "gemini-2.5-flash-image",
            "gemini-2.0-flash-exp-image-generation"
        )
        var lastErr: Exception? = null
        for (modelId in imageModels) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$cleanKey"
            val req = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody(jsonMedia))
                .build()
            val decoded = runCatching {
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val detail = extractApiError(raw)
                        throw IllegalStateException("$sourceLabel HTTP ${resp.code}: $detail")
                    }
                    val root = JSONObject(raw)
                    val respParts = root.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                    var foundBmp: Bitmap? = null
                    if (respParts != null) {
                        for (i in 0 until respParts.length()) {
                            val p = respParts.optJSONObject(i) ?: continue
                            val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                            val b64Data = inline.optString("data").trim()
                            if (b64Data.isNotEmpty()) {
                                val bytes = Base64.decode(b64Data, Base64.DEFAULT)
                                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                if (bmp != null) {
                                    foundBmp = bmp
                                    break
                                }
                            }
                        }
                    }
                    foundBmp ?: throw IllegalStateException("El modelo $modelId no devolvió imagen.")
                }
            }
            decoded.getOrNull()?.let { return@withContext it }
            lastErr = decoded.exceptionOrNull() as? Exception
        }
        throw (lastErr ?: IllegalStateException("No se pudo generar la imagen con tu clave de $sourceLabel."))
    }

    suspend fun generateKeylessImageBitmap(
        prompt: String,
        aspectOption: ImageAspectOption
    ): Bitmap = withContext(Dispatchers.IO) {
        val (w, h) = when (aspectOption) {
            ImageAspectOption.LANDSCAPE -> 1024 to 576
            ImageAspectOption.PORTRAIT -> 576 to 1024
            ImageAspectOption.CLASSIC -> 1024 to 768
            ImageAspectOption.SQUARE -> 1024 to 1024
        }
        val cleanPrompt = prompt.trim()
            .replace(Regex("(?i)^(hazlo con chatgpt la imagen y ya est[aá]|genera(me)? una imagen( de)?|crea(me)? una imagen( de)?|haz(me)? una imagen( de)?|dibuja(me)?)\\s*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { prompt.replace(Regex("\\s+"), " ").trim().ifBlank { "modern futuristic minimalist artwork" } }
        val encoded = URLEncoder.encode(cleanPrompt.take(320), "UTF-8").replace("+", "%20")
        val seed = Random.nextInt(1, 999999)
        val urls = listOf(
            "https://image.pollinations.ai/prompt/$encoded?width=$w&height=$h&nologo=true&seed=$seed",
            "https://image.pollinations.ai/prompt/$encoded?model=flux&width=$w&height=$h&nologo=true&seed=${seed + 1}",
            "https://image.pollinations.ai/prompt/$encoded?model=flux&width=768&height=768&nologo=true&seed=${seed + 2}",
            "https://image.pollinations.ai/prompt/$encoded?model=turbo&width=768&height=768&nologo=true&seed=${seed + 3}",
            "https://image.pollinations.ai/prompt/$encoded?width=768&height=768&nologo=true&seed=${seed + 4}"
        )
        for (url in urls) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "NexusAI-Android/1.0")
                .header("Accept", "image/*")
                .get()
                .build()
            val bmp = runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    if (!ct.startsWith("image/")) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    if (bytes.isEmpty()) return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull()
            if (bmp != null) return@withContext bmp
        }
        throw IllegalStateException("No se pudo generar la imagen en el servidor gratuito. Pulsa Reintentar en unos segundos.")
    }

    private fun callLlm7Chat(
        model: String,
        systemPrompt: String,
        userPrompt: String,
        historyTurns: List<ChatHistoryTurn>,
        attachments: List<ProcessedAttachment>,
        includeVision: Boolean,
        citations: List<CitationSource>
    ): ExternalAiResult? {
        val messages = buildCompactOpenAiMessages(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            historyTurns = historyTurns,
            attachments = attachments,
            includeVision = includeVision,
            maxTotalChars = 11_000
        )
        val payload = JSONObject().apply {
            put("model", model)
            put("messages", messages)
            put("temperature", 0.7)
        }.toString()

        val req = Request.Builder()
            .url("https://api.llm7.io/v1/chat/completions")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string().orEmpty()
            val content = extractOpenAiContent(raw)
            if (content.isBlank()) return null
            return ExternalAiResult(
                text = content,
                citations = citations,
                modelUsed = "$model (Sin Key)"
            )
        }
    }

    private fun buildCompactOpenAiMessages(
        systemPrompt: String,
        userPrompt: String,
        historyTurns: List<ChatHistoryTurn>,
        attachments: List<ProcessedAttachment>,
        includeVision: Boolean,
        maxTotalChars: Int
    ): JSONArray {
        val result = JSONArray()
        result.put(JSONObject().apply {
            put("role", "system")
            put("content", systemPrompt)
        })

        val userTextBuilder = StringBuilder(userPrompt)
        val imageDataUrls = mutableListOf<String>()

        attachments.forEach { att ->
            when {
                att.bitmap != null -> {
                    if (includeVision) {
                        val b64 = encodeBitmapBase64(att.bitmap, maxDim = 384, quality = 55)
                        imageDataUrls.add("data:image/jpeg;base64,$b64")
                    } else {
                        userTextBuilder.append("\n[Imagen adjunta: ${att.displayName} (${att.bitmap.width}x${att.bitmap.height}px)]")
                    }
                }
                att.textContent != null -> {
                    userTextBuilder.append("\n\n[Archivo adjunto: ${att.displayName}]\n${att.textContent.take(4000)}")
                }
            }
        }
        val finalUserText = userTextBuilder.toString()

        var budget = (maxTotalChars - systemPrompt.length - finalUserText.length).coerceAtLeast(1200)
        val keptHistory = ArrayDeque<ChatHistoryTurn>()
        for (turn in historyTurns.takeLast(6).reversed()) {
            val trimmed = turn.text.take(1200)
            if (trimmed.length + 32 > budget) break
            budget -= trimmed.length + 32
            keptHistory.addFirst(turn.copy(text = trimmed))
        }

        keptHistory.forEach { turn ->
            result.put(JSONObject().apply {
                put("role", if (turn.isUser) "user" else "assistant")
                put("content", turn.text)
            })
        }

        if (imageDataUrls.isNotEmpty()) {
            val contentArr = JSONArray().apply {
                put(JSONObject().apply {
                    put("type", "text")
                    put("text", finalUserText)
                })
                imageDataUrls.take(2).forEach { dataUrl ->
                    put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().apply { put("url", dataUrl) })
                    })
                }
            }
            result.put(JSONObject().apply {
                put("role", "user")
                put("content", contentArr)
            })
        } else {
            result.put(JSONObject().apply {
                put("role", "user")
                put("content", finalUserText)
            })
        }
        return result
    }

    private fun extractOpenAiContent(rawJson: String): String {
        return runCatching {
            val root = JSONObject(rawJson)
            root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
                .orEmpty()
        }.getOrDefault("")
    }

    private fun queryWikipedia(lang: String, query: String): List<Triple<String, String, String>> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=$enc&gsrlimit=3&prop=extracts|info&exintro=1&explaintext=1&exchars=700&inprop=url&format=json"
        val req = Request.Builder().url(url).header("User-Agent", "NexusAI-Android/1.0").get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val pages = JSONObject(resp.body?.string().orEmpty()).optJSONObject("query")?.optJSONObject("pages")
                ?: return emptyList()
            val list = mutableListOf<Triple<String, String, String>>()
            val keys = pages.keys()
            while (keys.hasNext()) {
                val p = pages.optJSONObject(keys.next()) ?: continue
                val title = p.optString("title")
                val fullUrl = p.optString("fullurl")
                val extract = p.optString("extract").replace(Regex("\\s+"), " ").trim().take(650)
                if (title.isNotBlank() && fullUrl.isNotBlank() && extract.isNotBlank()) {
                    list.add(Triple(title, fullUrl, extract))
                }
            }
            return list
        }
    }

    private fun queryDuckDuckGo(query: String): Triple<String, String, String>? {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://api.duckduckgo.com/?q=$enc&format=json&no_html=1&skip_disambig=1"
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val obj = JSONObject(resp.body?.string().orEmpty())
            val abs = obj.optString("AbstractText").trim()
            val absUrl = obj.optString("AbstractURL").trim()
            val heading = obj.optString("Heading").trim().ifBlank { query }
            return if (abs.isNotBlank() && absUrl.isNotBlank()) Triple(heading, absUrl, abs) else null
        }
    }

    private fun isWebSearchIntent(prompt: String): Boolean =
        Regex("(?i)(\\bbusca(r|me)?\\b|\\bsearch\\b|\\binvestiga\\b|\\búltim[oa]s?\\b|\\bultim[oa]s?\\b|\\bactualidad\\b|\\bnoticias\\b|\\bprecio\\b|\\blanzamiento\\b|\\bhoy\\b|\\b2025\\b|\\b2026\\b|\\bcuál es el\\b|\\bcual es el\\b)").containsMatchIn(prompt)

    private fun cleanWebQuery(prompt: String): String =
        prompt
            .replace(Regex("[¿?¡!\"]"), " ")
            .replace(Regex("(?i)\\b(por favor|me puedes|puedes|podrías|podrias|buscar|busca|dime|dame|cuéntame|cuentame|cual es el|cuál es el|cual es la|cuál es la|que es|qué es|sobre|acerca de|en internet|en la web)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(100)

    private fun encodeBitmapBase64(bitmap: Bitmap, maxDim: Int, quality: Int): String {
        val scale = min(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
        val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = if (scale < 0.99f) Bitmap.createScaledBitmap(bitmap, targetW, targetH, true) else bitmap
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        if (scaled !== bitmap) scaled.recycle()
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    private fun extractApiError(raw: String): String {
        return runCatching {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")
                ?: obj.optString("message")
                ?: raw.take(200)
        }.getOrDefault(raw.take(200))
    }
}
