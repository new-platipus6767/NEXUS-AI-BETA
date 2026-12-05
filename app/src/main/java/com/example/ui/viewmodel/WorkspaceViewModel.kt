package com.example.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.ai.AiModelOption
import com.example.data.ai.AiProvider
import com.example.data.ai.AttachmentProcessor
import com.example.data.ai.ChatHistoryTurn
import com.example.data.ai.ExternalAiCredentials
import com.example.data.ai.ImageAspectOption
import com.example.data.ai.NexusAiRepository
import com.example.data.ai.ProcessedAttachment
import com.example.data.ai.SvgRasterConverter
import com.example.data.integrations.ArtifactFormat
import com.example.data.integrations.ChatArtifactMeta
import com.example.data.integrations.NetworkMonitor
import com.example.data.integrations.PackageArtifactBuilder
import com.example.data.local.AppDatabase
import com.example.data.local.CachedMessageEntity
import com.example.data.local.CachedThreadEntity
import com.example.data.local.EssentialKnowledgeEntity
import com.example.data.local.LocalVaultPrefs
import com.example.data.local.OfflineDao
import com.example.data.local.SpaceEntity
import com.example.data.model.AiThread
import com.example.data.model.ChartDataPoint
import com.example.data.model.CitationSource
import com.example.data.model.DataMetricItem
import com.example.data.model.NexusProjectBundle
import com.example.data.model.ProjectFile
import com.example.data.model.StructuredDataAnalysis
import com.example.data.model.ThreadMessage
import com.example.data.model.WorkspaceMode
import com.example.data.remote.NexusFirestoreRepository
import com.example.security.CryptoManager
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import javax.crypto.SecretKey

sealed interface StreamUiState {
    data object Idle : StreamUiState
    data object Loading : StreamUiState
    data class Streaming(val text: String) : StreamUiState
    data class Error(val message: String) : StreamUiState
}

sealed interface ImageStudioUiState {
    data object Idle : ImageStudioUiState
    data object Loading : ImageStudioUiState
    data class Success(val bitmap: Bitmap, val prompt: String) : ImageStudioUiState
    data class Error(val message: String) : ImageStudioUiState
}

data class DecryptedThread(
    val id: String,
    val title: String,
    val mode: WorkspaceMode,
    val modelName: String,
    val preview: String,
    val messageCount: Long,
    val e2eeProtected: Boolean,
    val updatedAtMillis: Long,
    val spaceId: String? = null
)

data class DecryptedMessage(
    val id: String,
    val role: String,
    val content: String,
    val analysis: StructuredDataAnalysis?,
    val artifact: ChatArtifactMeta? = null,
    val citations: List<CitationSource> = emptyList(),
    val attachmentNames: List<String>,
    val modelUsed: String?,
    val e2eeProtected: Boolean,
    val createdAtMillis: Long
)

data class GeneratedImageEntry(
    val id: String,
    val prompt: String,
    val bitmap: Bitmap,
    val aspectLabel: String
)

data class CodeSnippetEvent(
    val eventId: String,
    val code: String,
    val language: String,
    val files: List<ProjectFile> = emptyList()
)

data class WorkspaceUiState(
    val mode: WorkspaceMode = WorkspaceMode.RESEARCH,
    val imageAspect: ImageAspectOption = ImageAspectOption.SQUARE,
    val isOnline: Boolean = true,
    val selectedModel: AiModelOption = AiModelOption.FLASH,
    val webSearchEnabled: Boolean = false,
    val deepResearchEnabled: Boolean = false,
    val streamStatusNote: String = "",
    val spaces: List<SpaceEntity> = emptyList(),
    val activeSpaceId: String? = null,
    val threads: List<DecryptedThread> = emptyList(),
    val activeThreadId: String? = null,
    val messages: List<DecryptedMessage> = emptyList(),
    val attachments: List<ProcessedAttachment> = emptyList(),
    val streamState: StreamUiState = StreamUiState.Idle,
    val imageState: ImageStudioUiState = ImageStudioUiState.Idle,
    val imageHistory: List<GeneratedImageEntry> = emptyList(),
    val editingBitmap: Bitmap? = null,
    val essentialKnowledge: List<EssentialKnowledgeEntity> = emptyList(),
    val latestCodeSnippet: CodeSnippetEvent? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class WorkspaceViewModel(
    private val appContext: Context,
    private val currentUserId: String,
    private val isCloudAuthenticated: Boolean,
    private val firestoreRepo: NexusFirestoreRepository,
    private val offlineDao: OfflineDao,
    private val localPrefs: LocalVaultPrefs,
    private val aiRepo: NexusAiRepository,
    private val vaultKeyFlow: StateFlow<SecretKey?>
) : ViewModel() {

    private val _mode = MutableStateFlow(WorkspaceMode.RESEARCH)
    private val _imageAspect = MutableStateFlow(ImageAspectOption.SQUARE)
    private val _activeThreadId = MutableStateFlow<String?>(null)
    private val _activeSpaceId = MutableStateFlow<String?>(null)
    private val _streamStatusNote = MutableStateFlow("")
    private val _attachments = MutableStateFlow<List<ProcessedAttachment>>(emptyList())
    private val _streamState = MutableStateFlow<StreamUiState>(StreamUiState.Idle)
    private val _imageState = MutableStateFlow<ImageStudioUiState>(ImageStudioUiState.Idle)
    private val _imageHistory = MutableStateFlow<List<GeneratedImageEntry>>(emptyList())
    private val _editingBitmap = MutableStateFlow<Bitmap?>(null)
    private val _latestCodeSnippet = MutableStateFlow<CodeSnippetEvent?>(null)
    private var lastFailedPrompt: String? = null

    private val localPrefsSnapshotFlow = localPrefs.observeSnapshot(currentUserId)

    private val isOnlineFlow = combine(
        NetworkMonitor.observeOnlineStatus(appContext),
        localPrefsSnapshotFlow
    ) { hasNetwork, local ->
        hasNetwork && !local.forcedOfflineMode
    }

    private val cloudThreadsFlow = if (isCloudAuthenticated) {
        firestoreRepo.observeThreads()
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                Log.w(TAG, "Cloud threads fallback to Room cache", fsErr ?: error)
                emit(emptyList())
            }
    } else {
        flowOf(emptyList())
    }

    private val combinedThreadsFlow = combine(
        cloudThreadsFlow,
        offlineDao.observeThreads(currentUserId),
        vaultKeyFlow
    ) { cloudList, cachedList, key ->
        val cachedSpaceMap = cachedList.associate { it.id to it.spaceId }
        if (cloudList.isNotEmpty()) {
            val decrypted = cloudList.map { t ->
                DecryptedThread(
                    id = t.id,
                    title = CryptoManager.decrypt(t.title, key),
                    mode = WorkspaceMode.entries.firstOrNull { it.name == t.mode } ?: WorkspaceMode.RESEARCH,
                    modelName = t.modelName,
                    preview = CryptoManager.decrypt(t.encryptedPreview.orEmpty(), key),
                    messageCount = t.messageCount,
                    e2eeProtected = t.e2eeProtected,
                    updatedAtMillis = t.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                    spaceId = cachedSpaceMap[t.id]
                )
            }
            if (key != null || decrypted.none { it.e2eeProtected }) {
                offlineDao.upsertThreads(
                    decrypted.map {
                        CachedThreadEntity(
                            id = it.id,
                            userId = currentUserId,
                            title = it.title,
                            mode = it.mode.name,
                            modelName = it.modelName,
                            preview = it.preview,
                            messageCount = it.messageCount.toInt(),
                            updatedAtMillis = it.updatedAtMillis,
                            syncedToCloud = true,
                            spaceId = it.spaceId
                        )
                    }
                )
            }
            decrypted
        } else {
            cachedList.map { c ->
                DecryptedThread(
                    id = c.id,
                    title = c.title,
                    mode = WorkspaceMode.entries.firstOrNull { it.name == c.mode } ?: WorkspaceMode.RESEARCH,
                    modelName = c.modelName,
                    preview = c.preview,
                    messageCount = c.messageCount.toLong(),
                    e2eeProtected = false,
                    updatedAtMillis = c.updatedAtMillis,
                    spaceId = c.spaceId
                )
            }
        }
    }

    private val activeMessagesFlow = _activeThreadId.flatMapLatest { threadId ->
        if (threadId == null) {
            flowOf(emptyList())
        } else {
            val cloudMsgs = if (isCloudAuthenticated) {
                firestoreRepo.observeMessages(threadId)
                    .catch { error ->
                        val fsErr = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (fsErr == null && error is CancellationException) throw error
                        Log.w(TAG, "Cloud messages fallback to Room cache", fsErr ?: error)
                        emit(emptyList())
                    }
            } else {
                flowOf(emptyList())
            }
            combine(cloudMsgs, offlineDao.observeMessages(threadId), vaultKeyFlow) { cloudList, cachedList, key ->
                if (cloudList.isNotEmpty()) {
                    val decrypted = cloudList.map { m ->
                        val plainContent = CryptoManager.decrypt(m.encryptedContent, key)
                        val plainMeta = m.encryptedMetricsJson?.let { CryptoManager.decrypt(it, key) }
                        DecryptedMessage(
                            id = m.id,
                            role = m.role,
                            content = plainContent,
                            analysis = plainMeta?.let { decodeAnalysisJson(it) },
                            artifact = plainMeta?.let { decodeArtifactJson(it) },
                            citations = plainMeta?.let { decodeCitationsJson(it) }.orEmpty(),
                            attachmentNames = m.attachmentNames.orEmpty(),
                            modelUsed = m.modelUsed,
                            e2eeProtected = m.e2eeProtected,
                            createdAtMillis = m.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                        )
                    }
                    if (key != null || decrypted.none { it.e2eeProtected }) {
                        offlineDao.upsertMessages(
                            decrypted.map {
                                val rebuiltMeta = when {
                                    it.artifact != null -> encodeArtifactJson(it.artifact, it.citations)
                                    it.citations.isNotEmpty() -> encodeCitationsJson(it.citations)
                                    it.analysis != null -> encodeAnalysisJson(it.analysis)
                                    else -> null
                                }
                                CachedMessageEntity(
                                    id = it.id,
                                    threadId = threadId,
                                    userId = currentUserId,
                                    role = it.role,
                                    content = it.content,
                                    metricsJson = rebuiltMeta,
                                    attachmentNamesCsv = it.attachmentNames.joinToString("|"),
                                    modelUsed = it.modelUsed,
                                    createdAtMillis = it.createdAtMillis
                                )
                            }
                        )
                    }
                    decrypted
                } else {
                    cachedList.map { c ->
                        DecryptedMessage(
                            id = c.id,
                            role = c.role,
                            content = c.content,
                            analysis = c.metricsJson?.let { decodeAnalysisJson(it) },
                            artifact = c.metricsJson?.let { decodeArtifactJson(it) },
                            citations = c.metricsJson?.let { decodeCitationsJson(it) }.orEmpty(),
                            attachmentNames = c.attachmentNamesCsv.split("|").filter { it.isNotBlank() },
                            modelUsed = c.modelUsed,
                            e2eeProtected = false,
                            createdAtMillis = c.createdAtMillis
                        )
                    }
                }
            }
        }
    }

    val uiState: StateFlow<WorkspaceUiState> = combine(
        _mode,
        _imageAspect,
        isOnlineFlow,
        localPrefsSnapshotFlow,
        _streamStatusNote,
        offlineDao.observeSpaces(currentUserId),
        _activeSpaceId,
        combinedThreadsFlow,
        _activeThreadId,
        activeMessagesFlow,
        _attachments,
        _streamState,
        _imageState,
        _imageHistory,
        _editingBitmap,
        offlineDao.observeEssentialKnowledge(),
        _latestCodeSnippet
    ) { values ->
        val prefs = values[3] as com.example.data.local.LocalSecurityPrefsSnapshot
        @Suppress("UNCHECKED_CAST")
        WorkspaceUiState(
            mode = values[0] as WorkspaceMode,
            imageAspect = values[1] as ImageAspectOption,
            isOnline = values[2] as Boolean,
            selectedModel = AiModelOption.fromId(prefs.selectedModelId),
            webSearchEnabled = prefs.webSearchEnabled,
            deepResearchEnabled = prefs.deepResearchEnabled,
            streamStatusNote = values[4] as String,
            spaces = values[5] as List<SpaceEntity>,
            activeSpaceId = values[6] as String?,
            threads = values[7] as List<DecryptedThread>,
            activeThreadId = values[8] as String?,
            messages = values[9] as List<DecryptedMessage>,
            attachments = values[10] as List<ProcessedAttachment>,
            streamState = values[11] as StreamUiState,
            imageState = values[12] as ImageStudioUiState,
            imageHistory = values[13] as List<GeneratedImageEntry>,
            editingBitmap = values[14] as Bitmap?,
            essentialKnowledge = values[15] as List<EssentialKnowledgeEntity>,
            latestCodeSnippet = values[16] as CodeSnippetEvent?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = WorkspaceUiState()
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            AppDatabase.ensureSeededEssentialKnowledge(offlineDao)
        }
    }

    fun setMode(mode: WorkspaceMode) {
        _mode.value = mode
    }

    fun setImageAspect(aspect: ImageAspectOption) {
        _imageAspect.value = aspect
    }

    fun setSelectedModel(option: AiModelOption) {
        viewModelScope.launch { localPrefs.setSelectedModelId(option.modelId) }
    }

    fun setWebSearchEnabled(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setWebSearchEnabled(enabled)
            if (!enabled) localPrefs.setDeepResearchEnabled(false)
        }
    }

    fun setDeepResearchEnabled(enabled: Boolean) {
        viewModelScope.launch { localPrefs.setDeepResearchEnabled(enabled) }
    }

    fun selectSpace(spaceId: String?) {
        _activeSpaceId.value = spaceId
    }

    fun createSpace(name: String, customInstructions: String) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val space = SpaceEntity(
                id = "space_${UUID.randomUUID().toString().take(10)}",
                userId = currentUserId,
                name = cleanName.take(60),
                description = "",
                customInstructions = customInstructions.trim().take(2000),
                createdAtMillis = now,
                updatedAtMillis = now
            )
            offlineDao.upsertSpace(space)
            _activeSpaceId.value = space.id
        }
    }

    fun deleteSpace(spaceId: String) {
        viewModelScope.launch {
            offlineDao.deleteSpace(spaceId)
            if (_activeSpaceId.value == spaceId) {
                _activeSpaceId.value = null
            }
        }
    }

    fun selectThread(threadId: String?) {
        _activeThreadId.value = threadId
        _streamState.value = StreamUiState.Idle
        _streamStatusNote.value = ""
    }

    fun startNewThread() {
        _activeThreadId.value = null
        _streamState.value = StreamUiState.Idle
        _streamStatusNote.value = ""
    }

    fun addAttachmentsFromUris(uris: List<Uri>, onProcessed: () -> Unit = {}) {
        if (uris.isEmpty()) {
            onProcessed()
            return
        }
        viewModelScope.launch {
            try {
                val processed = AttachmentProcessor.processUris(appContext, uris)
                if (processed.isNotEmpty()) {
                    _attachments.value = _attachments.value + processed
                    if (_mode.value == WorkspaceMode.IMAGE && _editingBitmap.value == null) {
                        processed.firstOrNull { it.bitmap != null }?.bitmap?.let {
                            _editingBitmap.value = it
                        }
                    }
                }
            } finally {
                onProcessed()
            }
        }
    }

    fun addBitmapAttachment(bitmap: Bitmap, name: String = "foto_${System.currentTimeMillis()}.png") {
        val processed = AttachmentProcessor.fromBitmap(bitmap, name)
        _attachments.value = _attachments.value + processed
        if (_mode.value == WorkspaceMode.IMAGE && _editingBitmap.value == null) {
            _editingBitmap.value = processed.bitmap
        }
    }

    fun buildActiveThreadMarkdown(): String {
        val msgs = uiState.value.messages
        val activeTitle = uiState.value.threads.firstOrNull { it.id == _activeThreadId.value }?.title
            ?: "Conversación NE><US AI"
        return buildString {
            appendLine("# $activeTitle")
            appendLine()
            msgs.forEach { msg ->
                val who = if (msg.role == "USER") "Usuario" else "NE><US AI"
                appendLine("## $who")
                if (msg.attachmentNames.isNotEmpty()) {
                    appendLine("_Adjuntos: ${msg.attachmentNames.joinToString(", ")}_")
                    appendLine()
                }
                appendLine(msg.content)
                if (msg.citations.isNotEmpty()) {
                    appendLine()
                    appendLine("**Fuentes:**")
                    msg.citations.forEach { c -> appendLine("- [${c.index}] ${c.title}: ${c.url}") }
                }
                appendLine()
                appendLine("---")
                appendLine()
            }
        }
    }

    fun removeAttachment(id: String) {
        _attachments.value = _attachments.value.filterNot { it.id == id }
    }

    fun clearAttachments() {
        _attachments.value = emptyList()
    }

    fun setEditingBitmap(bitmap: Bitmap?) {
        _editingBitmap.value = bitmap
    }

    fun deleteThread(threadId: String) {
        viewModelScope.launch {
            if (isCloudAuthenticated) {
                firestoreRepo.deleteThread(threadId)
            }
            offlineDao.deleteThread(threadId)
            if (_activeThreadId.value == threadId) {
                _activeThreadId.value = null
            }
        }
    }

    fun attachGeneratedArtifact(artifact: ChatArtifactMeta) {
        viewModelScope.launch {
            val attachment = AttachmentProcessor.processLocalFile(
                file = java.io.File(artifact.filePath),
                mimeType = artifact.format.mimeType
            )
            if (attachment != null) {
                _attachments.value = _attachments.value + attachment
            }
        }
    }

    fun createAndInsertArtifactInChat(
        format: ArtifactFormat,
        projectName: String,
        language: String,
        version: Long,
        code: String,
        extraFiles: Map<String, String> = emptyMap()
    ) {
        viewModelScope.launch {
            val key = vaultKeyFlow.value
            val isE2ee = key != null
            val online = uiState.value.isOnline
            val activeSpaceId = _activeSpaceId.value
            val isNewThread = _activeThreadId.value == null
            val threadId = _activeThreadId.value ?: UUID.randomUUID().toString().also {
                _activeThreadId.value = it
            }

            val artifact = PackageArtifactBuilder.buildAndSaveArtifact(
                context = appContext,
                projectName = projectName,
                language = language,
                version = version,
                code = code,
                format = format,
                extraFiles = extraFiles
            )

            val summaryText = "Paquete **${artifact.fileName}** (${artifact.format.label}) generado e insertado en el chat."
            val artifactJson = encodeArtifactJson(artifact)

            if (isNewThread) {
                val rawTitle = "Paquete ${artifact.fileName}"
                offlineDao.upsertThread(
                    CachedThreadEntity(
                        id = threadId,
                        userId = currentUserId,
                        title = rawTitle,
                        mode = _mode.value.name,
                        modelName = "packager",
                        preview = summaryText.take(160),
                        messageCount = 1,
                        updatedAtMillis = System.currentTimeMillis(),
                        syncedToCloud = online && isCloudAuthenticated,
                        spaceId = activeSpaceId
                    )
                )
                if (online && isCloudAuthenticated) {
                    runCatching {
                        firestoreRepo.createThread(
                            threadId = threadId,
                            title = if (key != null) CryptoManager.encrypt(rawTitle, key) else rawTitle,
                            mode = _mode.value.name,
                            modelName = "packager",
                            preview = if (key != null) CryptoManager.encrypt(summaryText.take(160), key) else summaryText.take(160),
                            e2eeProtected = isE2ee
                        )
                    }
                }
            }

            saveAssistantMessage(
                threadId = threadId,
                content = summaryText,
                analysis = null,
                metricsJson = artifactJson,
                modelId = "nexus-packager",
                key = key
            )
        }
    }

    fun submitPrompt(
        rawPrompt: String,
        studioCode: String = "",
        studioLanguage: String = "html",
        studioProjectName: String = "nexus-app",
        studioVersion: Long = 1L,
        studioFiles: List<ProjectFile> = emptyList(),
        overrideModel: AiModelOption? = null
    ) {
        val prompt = rawPrompt.trim()
        val currentAttachments = _attachments.value
        if (prompt.isBlank() && currentAttachments.isEmpty()) return

        if (_mode.value == WorkspaceMode.IMAGE) {
            generateImage(prompt.ifBlank { "Edita y mejora esta imagen con estética minimalista" })
            return
        }

        viewModelScope.launch {
            val key = vaultKeyFlow.value
            val isE2ee = key != null
            val activeMode = _mode.value
            val prefsSnap = localPrefsSnapshotFlow.first()
            val activeModel = overrideModel ?: AiModelOption.fromId(prefsSnap.selectedModelId)
            val webSearch = prefsSnap.webSearchEnabled
            val deepResearch = prefsSnap.deepResearchEnabled
            val activeSpace = uiState.value.spaces.firstOrNull { it.id == _activeSpaceId.value }

            val credentials = ExternalAiCredentials(
                perplexityKey = localPrefs.getExternalAiKey(currentUserId, "perplexity"),
                openAiKey = localPrefs.getExternalAiKey(currentUserId, "openai"),
                anthropicKey = localPrefs.getExternalAiKey(currentUserId, "anthropic"),
                customGeminiKey = localPrefs.getExternalAiKey(currentUserId, "gemini_custom"),
                aiStudioKey = localPrefs.getExternalAiKey(currentUserId, "ai_studio"),
                supabaseUrl = prefsSnap.supabaseUrl,
                supabaseAnonKey = localPrefs.getSupabaseAnonKey(currentUserId),
                stripeKey = localPrefs.getExternalAiKey(currentUserId, "stripe")
            )

            val requestedArtifactFormat = detectRequestedArtifactFormat(prompt)
            val effectivePrompt = prompt.ifBlank {
                "Analiza detalladamente los ${currentAttachments.size} archivos adjuntos."
            }
            val isNewThread = _activeThreadId.value == null
            val threadId = _activeThreadId.value ?: UUID.randomUUID().toString().also { newId ->
                _activeThreadId.value = newId
            }

            val userMsgId = UUID.randomUUID().toString()
            val attachmentNames = currentAttachments.map { it.displayName }
            val online = !prefsSnap.forcedOfflineMode && NetworkMonitor.isCurrentlyOnline(appContext)
            val historyMessagesSnapshot = uiState.value.messages
            val shouldConvertSvgToPng = detectSvgToPngRequest(effectivePrompt, currentAttachments)
            val shouldGenerateImageInChat = !shouldConvertSvgToPng &&
                activeMode == WorkspaceMode.RESEARCH &&
                requestedArtifactFormat == null &&
                detectChatImageGenerationIntent(effectivePrompt, historyMessagesSnapshot)

            val historyTurns = historyMessagesSnapshot
                .filter { it.id != userMsgId && (it.role == "USER" || it.role == "ASSISTANT") }
                .map { ChatHistoryTurn(isUser = it.role == "USER", text = it.content) }

            _attachments.value = emptyList()
            if (shouldConvertSvgToPng) {
                _streamStatusNote.value = "Convirtiendo SVG a imagen PNG..."
                _streamState.value = StreamUiState.Loading
            } else if (online) {
                _streamStatusNote.value = when {
                    shouldGenerateImageInChat && activeModel.provider == AiProvider.PUBLIC_KEYLESS ->
                        "Generando imagen con ChatGPT / Pollinations..."
                    shouldGenerateImageInChat ->
                        "Generando imagen con ${activeModel.shortLabel}..."
                    deepResearch -> "Iniciando Deep Research..."
                    webSearch -> "Consultando fuentes web..."
                    else -> "Conectando con ${activeModel.shortLabel}..."
                }
                _streamState.value = StreamUiState.Loading
                lastFailedPrompt = effectivePrompt
            }

            val persistUserJob = viewModelScope.launch(Dispatchers.IO) {
                if (isNewThread) {
                    val rawTitle = effectivePrompt.take(72)
                    val encTitle = if (key != null) CryptoManager.encrypt(rawTitle, key) else rawTitle
                    val encPreview = if (key != null) CryptoManager.encrypt(effectivePrompt.take(160), key) else effectivePrompt.take(160)
                    offlineDao.upsertThread(
                        CachedThreadEntity(
                            id = threadId,
                            userId = currentUserId,
                            title = rawTitle,
                            mode = activeMode.name,
                            modelName = activeModel.modelId,
                            preview = effectivePrompt.take(160),
                            messageCount = 1,
                            updatedAtMillis = System.currentTimeMillis(),
                            syncedToCloud = online && isCloudAuthenticated,
                            spaceId = activeSpace?.id
                        )
                    )
                    if (online && isCloudAuthenticated) {
                        firestoreRepo.createThread(
                            threadId = threadId,
                            title = encTitle,
                            mode = activeMode.name,
                            modelName = activeModel.modelId,
                            preview = encPreview,
                            e2eeProtected = isE2ee
                        )
                    }
                }

                val encUserContent = if (key != null) CryptoManager.encrypt(effectivePrompt, key) else effectivePrompt
                offlineDao.upsertMessage(
                    CachedMessageEntity(
                        id = userMsgId,
                        threadId = threadId,
                        userId = currentUserId,
                        role = "USER",
                        content = effectivePrompt,
                        metricsJson = null,
                        attachmentNamesCsv = attachmentNames.joinToString("|"),
                        modelUsed = null,
                        createdAtMillis = System.currentTimeMillis()
                    )
                )
                if (online && isCloudAuthenticated) {
                    firestoreRepo.addMessage(
                        threadId = threadId,
                        messageId = userMsgId,
                        role = "USER",
                        encryptedContent = encUserContent,
                        encryptedMetricsJson = null,
                        attachmentNames = attachmentNames.ifEmpty { null },
                        modelUsed = null,
                        e2eeProtected = isE2ee
                    )
                }
            }

            if (shouldConvertSvgToPng) {
                val svgBitmap = resolveSvgBitmapForConversion(
                    prompt = effectivePrompt,
                    attachments = currentAttachments,
                    historyMessages = historyMessagesSnapshot
                )
                if (svgBitmap != null) {
                    val pngArtifact = PackageArtifactBuilder.savePngArtifact(
                        context = appContext,
                        namePrefix = "svg_png",
                        bitmap = svgBitmap,
                        summaryText = "SVG convertido a PNG (${svgBitmap.width}×${svgBitmap.height}px)"
                    )
                    _imageHistory.value = listOf(
                        GeneratedImageEntry(
                            id = UUID.randomUUID().toString(),
                            prompt = effectivePrompt,
                            bitmap = svgBitmap,
                            aspectLabel = "${svgBitmap.width}×${svgBitmap.height}"
                        )
                    ) + _imageHistory.value
                    persistUserJob.join()
                    saveAssistantMessage(
                        threadId = threadId,
                        content = "SVG convertido a **${pngArtifact.fileName}** (${svgBitmap.width}×${svgBitmap.height}px PNG). Puedes guardarlo, compartirlo o editarlo abajo.",
                        analysis = null,
                        metricsJson = encodeArtifactJson(pngArtifact),
                        modelId = "nexus-svg-png",
                        key = key
                    )
                    lastFailedPrompt = null
                    _streamStatusNote.value = ""
                    _streamState.value = StreamUiState.Idle
                    return@launch
                }
            }

            if (!online) {
                persistUserJob.join()
                handleOfflineResponse(
                    threadId = threadId,
                    query = effectivePrompt,
                    key = key,
                    requestedArtifactFormat = requestedArtifactFormat,
                    studioCode = studioCode,
                    studioLanguage = studioLanguage,
                    studioProjectName = studioProjectName,
                    studioVersion = studioVersion
                )
                return@launch
            }

            try {
                if (shouldGenerateImageInChat) {
                    val lastPngMsg = historyMessagesSnapshot.lastOrNull { it.role == "ASSISTANT" }
                        ?.takeIf { it.artifact?.format == ArtifactFormat.PNG }
                    val sourceImg = currentAttachments.firstOrNull { it.bitmap != null }?.bitmap
                        ?: lastPngMsg?.artifact?.filePath?.let { path ->
                            runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                        }
                    val imagePrompt = enrichImagePromptFromHistory(effectivePrompt, historyMessagesSnapshot)
                    val generatedBitmap = aiRepo.generateOrEditImage(
                        prompt = imagePrompt,
                        aspectOption = _imageAspect.value,
                        sourceBitmap = sourceImg,
                        selectedModel = activeModel,
                        credentials = credentials
                    )
                    val pngArtifact = PackageArtifactBuilder.savePngArtifact(
                        context = appContext,
                        namePrefix = "nexus_img",
                        bitmap = generatedBitmap,
                        summaryText = "Imagen PNG generada (${generatedBitmap.width}×${generatedBitmap.height}px)"
                    )
                    _imageHistory.value = listOf(
                        GeneratedImageEntry(
                            id = UUID.randomUUID().toString(),
                            prompt = imagePrompt,
                            bitmap = generatedBitmap,
                            aspectLabel = _imageAspect.value.label
                        )
                    ) + _imageHistory.value

                    val imageSummary = "Imagen generada para «${imagePrompt.take(220)}»."
                    val usedImageModel = if (activeModel.provider == AiProvider.PUBLIC_KEYLESS) {
                        "ChatGPT Image (Sin Key)"
                    } else {
                        activeModel.shortLabel
                    }
                    persistUserJob.join()
                    saveAssistantMessage(
                        threadId = threadId,
                        content = imageSummary,
                        analysis = null,
                        metricsJson = encodeArtifactJson(pngArtifact),
                        modelId = usedImageModel,
                        key = key
                    )
                    lastFailedPrompt = null
                    _streamStatusNote.value = ""
                    _streamState.value = StreamUiState.Idle
                } else if (activeMode == WorkspaceMode.DATA) {
                    val analysis = aiRepo.analyzeDataStructured(effectivePrompt, currentAttachments)
                    val metricsJson = encodeAnalysisJson(analysis)
                    val summaryMarkdown = buildString {
                        appendLine(analysis.summary)
                        if (analysis.recommendations.isNotEmpty()) {
                            appendLine("\n**Recomendaciones clave:**")
                            analysis.recommendations.forEach { appendLine("• $it") }
                        }
                    }.trim()

                    persistUserJob.join()
                    saveAssistantMessage(
                        threadId = threadId,
                        content = summaryMarkdown,
                        analysis = analysis,
                        metricsJson = metricsJson,
                        modelId = activeModel.modelId,
                        key = key
                    )
                    lastFailedPrompt = null
                    _streamStatusNote.value = ""
                    _streamState.value = StreamUiState.Idle
                } else {
                    val finalBuffer = StringBuilder()
                    var usedModelId = activeModel.modelId
                    var collectedCitations: List<CitationSource> = emptyList()
                    val modelPrompt = if (requestedArtifactFormat != null) {
                        "$effectivePrompt\n\n[INSTRUCCIÓN INTERNA DE NE><US AI: El empaquetador nativo generará automáticamente el archivo .${requestedArtifactFormat.extension} a partir de tu respuesta. NUNCA digas que no puedes compilar o crear archivos ${requestedArtifactFormat.label}. Responde brevemente confirmando el paquete y entrega SIEMPRE los archivos completos dentro de bloques ```lenguaje:ruta (ej. ```html:index.html o ```tsx:src/App.tsx).]"
                    } else {
                        effectivePrompt
                    }
                    aiRepo.streamResearchResponse(
                        prompt = modelPrompt,
                        attachments = currentAttachments,
                        historyTurns = historyTurns,
                        isCodeMode = (activeMode == WorkspaceMode.CODE || requestedArtifactFormat != null),
                        selectedModel = activeModel,
                        webSearchEnabled = webSearch,
                        deepResearchEnabled = deepResearch,
                        spaceName = activeSpace?.name,
                        spaceInstructions = activeSpace?.customInstructions,
                        credentials = credentials
                    ).collect { chunk ->
                        if (chunk.statusNote.isNotBlank()) {
                            _streamStatusNote.value = chunk.statusNote
                        }
                        if (chunk.citations.isNotEmpty()) {
                            collectedCitations = chunk.citations
                        }
                        usedModelId = chunk.modelUsed
                        if (chunk.text.isNotEmpty()) {
                            finalBuffer.clear()
                            finalBuffer.append(chunk.text)
                            _streamState.value = StreamUiState.Streaming(chunk.text)
                        }
                    }
                    val fullAnswer = finalBuffer.toString()
                    val extractedFiles = NexusProjectBundle.extractFilesFromMarkdown(fullAnswer)
                    val primaryFile = extractedFiles.firstOrNull {
                        it.language == "html" || it.language in setOf("tsx", "jsx")
                    } ?: extractedFiles.maxByOrNull { it.content.length }

                    if (extractedFiles.isNotEmpty() && primaryFile != null) {
                        _latestCodeSnippet.value = CodeSnippetEvent(
                            eventId = UUID.randomUUID().toString(),
                            code = primaryFile.content,
                            language = primaryFile.language,
                            files = extractedFiles
                        )
                    }

                    val packagedArtifact = if (requestedArtifactFormat != null) {
                        val filesToPack = when {
                            extractedFiles.isNotEmpty() -> extractedFiles
                            studioFiles.isNotEmpty() -> studioFiles
                            studioCode.isNotBlank() -> listOf(ProjectFile(NexusProjectBundle.defaultFilePathForLanguage(studioLanguage), studioLanguage, studioCode))
                            else -> emptyList()
                        }
                        if (filesToPack.isNotEmpty()) {
                            val runnablePreview = NexusProjectBundle.buildRunnableWebPreview(
                                files = filesToPack,
                                appTitle = studioProjectName
                            )
                            val primaryLang = filesToPack.first().language
                            runCatching {
                                PackageArtifactBuilder.buildAndSaveArtifact(
                                    context = appContext,
                                    projectName = studioProjectName,
                                    language = if (filesToPack.any { it.language in setOf("html", "tsx", "jsx") }) "html" else primaryLang,
                                    version = studioVersion,
                                    code = runnablePreview,
                                    format = requestedArtifactFormat,
                                    extraFiles = filesToPack.associate { it.path to it.content }
                                )
                            }.onFailure { err ->
                                Log.e(TAG, "Artifact packaging failed", err)
                            }.getOrNull()
                        } else null
                    } else null

                    val autoSvgPngArtifact = if (packagedArtifact == null && requestedArtifactFormat == null) {
                        val inlineSvg = extractSvgMarkup(fullAnswer)
                        if (inlineSvg != null) {
                            runCatching {
                                val bmp = SvgRasterConverter.rasterizeSvg(appContext, inlineSvg)
                                if (bmp != null) {
                                    PackageArtifactBuilder.savePngArtifact(
                                        context = appContext,
                                        namePrefix = "svg_render",
                                        bitmap = bmp,
                                        summaryText = "Vista PNG generada automáticamente desde el SVG (${bmp.width}×${bmp.height}px)"
                                    ).also {
                                        _imageHistory.value = listOf(
                                            GeneratedImageEntry(
                                                id = UUID.randomUUID().toString(),
                                                prompt = effectivePrompt,
                                                bitmap = bmp,
                                                aspectLabel = "${bmp.width}×${bmp.height}"
                                            )
                                        ) + _imageHistory.value
                                    }
                                } else null
                            }.getOrNull()
                        } else null
                    } else null

                    val builtArtifact = packagedArtifact ?: autoSvgPngArtifact

                    val metaJson = when {
                        builtArtifact != null -> encodeArtifactJson(builtArtifact, collectedCitations)
                        collectedCitations.isNotEmpty() -> encodeCitationsJson(collectedCitations)
                        else -> null
                    }

                    persistUserJob.join()
                    saveAssistantMessage(
                        threadId = threadId,
                        content = fullAnswer,
                        analysis = null,
                        metricsJson = metaJson,
                        modelId = usedModelId,
                        key = key
                    )
                    lastFailedPrompt = null
                    _streamStatusNote.value = ""
                    _streamState.value = StreamUiState.Idle
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _streamStatusNote.value = ""
                _streamState.value = StreamUiState.Error(aiRepo.formatFriendlyError(e))
            }
        }
    }

    fun retryWithFlash() {
        val prompt = lastFailedPrompt
            ?: uiState.value.messages.lastOrNull { it.role == "USER" }?.content
        if (!prompt.isNullOrBlank()) {
            _streamState.value = StreamUiState.Idle
            val retryModel = if (uiState.value.selectedModel == AiModelOption.CHATGPT_KEYLESS) {
                AiModelOption.CHATGPT_KEYLESS
            } else {
                AiModelOption.FLASH
            }
            submitPrompt(prompt, overrideModel = retryModel)
        }
    }

    fun generateImage(prompt: String) {
        if (prompt.isBlank()) return
        viewModelScope.launch {
            _imageState.value = ImageStudioUiState.Loading
            val currentAttachments = _attachments.value
            val source = _editingBitmap.value ?: currentAttachments.firstOrNull { it.bitmap != null }?.bitmap

            val svgBitmap = if (detectSvgToPngRequest(prompt, currentAttachments)) {
                resolveSvgBitmapForConversion(
                    prompt = prompt,
                    attachments = currentAttachments,
                    historyMessages = uiState.value.messages
                )
            } else {
                extractSvgMarkup(prompt)?.let { svg ->
                    SvgRasterConverter.rasterizeSvg(appContext, svg)
                }
            }

            if (svgBitmap != null) {
                val entry = GeneratedImageEntry(
                    id = UUID.randomUUID().toString(),
                    prompt = prompt,
                    bitmap = svgBitmap,
                    aspectLabel = "${svgBitmap.width}×${svgBitmap.height}"
                )
                _imageHistory.value = listOf(entry) + _imageHistory.value
                _imageState.value = ImageStudioUiState.Success(svgBitmap, prompt)
                _editingBitmap.value = null
                _attachments.value = emptyList()
                return@launch
            }

            if (!uiState.value.isOnline) {
                _imageState.value = ImageStudioUiState.Error("La generación de imágenes requiere conexión a internet.")
                return@launch
            }

            try {
                val prefsSnap = localPrefsSnapshotFlow.first()
                val activeModel = AiModelOption.fromId(prefsSnap.selectedModelId)
                val credentials = ExternalAiCredentials(
                    perplexityKey = localPrefs.getExternalAiKey(currentUserId, "perplexity"),
                    openAiKey = localPrefs.getExternalAiKey(currentUserId, "openai"),
                    anthropicKey = localPrefs.getExternalAiKey(currentUserId, "anthropic"),
                    customGeminiKey = localPrefs.getExternalAiKey(currentUserId, "gemini_custom"),
                    aiStudioKey = localPrefs.getExternalAiKey(currentUserId, "ai_studio"),
                    supabaseUrl = prefsSnap.supabaseUrl,
                    supabaseAnonKey = localPrefs.getSupabaseAnonKey(currentUserId),
                    stripeKey = localPrefs.getExternalAiKey(currentUserId, "stripe")
                )
                val bitmap = aiRepo.generateOrEditImage(
                    prompt = prompt,
                    aspectOption = _imageAspect.value,
                    sourceBitmap = source,
                    selectedModel = activeModel,
                    credentials = credentials
                )
                val entry = GeneratedImageEntry(
                    id = UUID.randomUUID().toString(),
                    prompt = prompt,
                    bitmap = bitmap,
                    aspectLabel = _imageAspect.value.label
                )
                _imageHistory.value = listOf(entry) + _imageHistory.value
                _imageState.value = ImageStudioUiState.Success(bitmap, prompt)
                _editingBitmap.value = null
                _attachments.value = emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _imageState.value = ImageStudioUiState.Error(aiRepo.formatFriendlyError(e))
            }
        }
    }

    private suspend fun saveAssistantMessage(
        threadId: String,
        content: String,
        analysis: StructuredDataAnalysis?,
        metricsJson: String?,
        modelId: String,
        key: SecretKey?
    ) {
        val msgId = UUID.randomUUID().toString()
        val isE2ee = key != null
        val encContent = if (key != null) CryptoManager.encrypt(content, key) else content
        val encMetrics = if (metricsJson != null && key != null) {
            CryptoManager.encrypt(metricsJson, key)
        } else {
            metricsJson
        }
        val encPreview = if (key != null) CryptoManager.encrypt(content.take(160), key) else content.take(160)

        offlineDao.upsertMessage(
            CachedMessageEntity(
                id = msgId,
                threadId = threadId,
                userId = currentUserId,
                role = "ASSISTANT",
                content = content,
                metricsJson = metricsJson,
                attachmentNamesCsv = "",
                modelUsed = modelId,
                createdAtMillis = System.currentTimeMillis()
            )
        )
        if (uiState.value.isOnline && isCloudAuthenticated) {
            firestoreRepo.addMessage(
                threadId = threadId,
                messageId = msgId,
                role = "ASSISTANT",
                encryptedContent = encContent,
                encryptedMetricsJson = encMetrics,
                attachmentNames = null,
                modelUsed = modelId,
                e2eeProtected = isE2ee
            )
            firestoreRepo.updateThreadMeta(
                threadId = threadId,
                preview = encPreview,
                incrementMessages = true
            )
        }
    }

    private suspend fun handleOfflineResponse(
        threadId: String,
        query: String,
        key: SecretKey?,
        requestedArtifactFormat: ArtifactFormat? = null,
        studioCode: String = "",
        studioLanguage: String = "html",
        studioProjectName: String = "nexus-app",
        studioVersion: Long = 1L
    ) {
        if (requestedArtifactFormat != null) {
            val previousChatBlock = uiState.value.messages
                .asReversed()
                .firstNotNullOfOrNull { extractPrimaryCodeBlock(it.content) }
            val codeToPack = previousChatBlock?.second ?: studioCode
            val langToPack = previousChatBlock?.first ?: studioLanguage
            if (codeToPack.isNotBlank()) {
                val artifact = runCatching {
                    PackageArtifactBuilder.buildAndSaveArtifact(
                        context = appContext,
                        projectName = studioProjectName,
                        language = langToPack,
                        version = studioVersion,
                        code = codeToPack,
                        format = requestedArtifactFormat
                    )
                }.getOrNull()
                if (artifact != null) {
                    val summary = "**[Modo Sin Conexión Activo]** — Paquete **${artifact.fileName}** (${artifact.format.label}) empaquetado localmente con el código actual del proyecto."
                    saveAssistantMessage(
                        threadId = threadId,
                        content = summary,
                        analysis = null,
                        metricsJson = encodeArtifactJson(artifact),
                        modelId = "offline-packager",
                        key = key
                    )
                    _streamState.value = StreamUiState.Idle
                    return
                }
            }
        }

        val knowledge = uiState.value.essentialKnowledge
        val terms = query.lowercase().split(" ").filter { it.length > 2 }
        val matches = knowledge.filter { item ->
            val hay = "${item.title} ${item.summary} ${item.tags}".lowercase()
            terms.any { hay.contains(it) }
        }.ifEmpty { knowledge.take(2) }

        val offlineAnswer = buildString {
            appendLine("**[Modo Sin Conexión Activo]** — Respuesta desde la bóveda local cifrada Room:")
            appendLine()
            matches.forEach { item ->
                appendLine("### ${item.title} (${item.category})")
                appendLine(item.summary)
                if (item.codeSnippet.isNotBlank()) {
                    appendLine("```")
                    appendLine(item.codeSnippet)
                    appendLine("```")
                }
                appendLine()
            }
            appendLine("_Tu consulta ha quedado guardada localmente. Cuando recuperes conexión podrás consultarla con NE><US AI._")
        }

        offlineDao.upsertMessage(
            CachedMessageEntity(
                id = UUID.randomUUID().toString(),
                threadId = threadId,
                userId = currentUserId,
                role = "ASSISTANT",
                content = offlineAnswer,
                metricsJson = null,
                attachmentNamesCsv = "",
                modelUsed = "offline-vault",
                createdAtMillis = System.currentTimeMillis()
            )
        )
        _streamState.value = StreamUiState.Idle
    }

    private fun encodeAnalysisJson(analysis: StructuredDataAnalysis): String {
        val root = JSONObject()
        root.put("summary", analysis.summary)
        root.put("chartTitle", analysis.chartTitle)
        root.put("metrics", JSONArray().apply {
            analysis.metrics.forEach { m ->
                put(JSONObject().apply {
                    put("name", m.name)
                    put("value", m.value)
                    put("trend", m.trend)
                })
            }
        })
        root.put("chartPoints", JSONArray().apply {
            analysis.chartPoints.forEach { p ->
                put(JSONObject().apply {
                    put("label", p.label)
                    put("value", p.value)
                })
            }
        })
        root.put("recommendations", JSONArray(analysis.recommendations))
        return root.toString()
    }

    private fun decodeAnalysisJson(raw: String): StructuredDataAnalysis? {
        return runCatching {
            val obj = JSONObject(raw)
            val kind = obj.optString("kind")
            if (kind == "artifact" || kind == "citations") return null
            val metrics = mutableListOf<DataMetricItem>()
            val mArr = obj.optJSONArray("metrics")
            if (mArr != null) {
                for (i in 0 until mArr.length()) {
                    val item = mArr.optJSONObject(i) ?: continue
                    metrics.add(
                        DataMetricItem(
                            item.optString("name"),
                            item.optString("value"),
                            item.optString("trend")
                        )
                    )
                }
            }
            val points = mutableListOf<ChartDataPoint>()
            val pArr = obj.optJSONArray("chartPoints")
            if (pArr != null) {
                for (i in 0 until pArr.length()) {
                    val item = pArr.optJSONObject(i) ?: continue
                    points.add(ChartDataPoint(item.optString("label"), item.optDouble("value")))
                }
            }
            val recs = mutableListOf<String>()
            val rArr = obj.optJSONArray("recommendations")
            if (rArr != null) {
                for (i in 0 until rArr.length()) {
                    recs.add(rArr.optString(i))
                }
            }
            StructuredDataAnalysis(
                summary = obj.optString("summary"),
                metrics = metrics,
                chartTitle = obj.optString("chartTitle"),
                chartPoints = points,
                recommendations = recs
            )
        }.getOrNull()
    }

    private fun encodeCitationsArray(citations: List<CitationSource>): JSONArray = JSONArray().apply {
        citations.forEach { c ->
            put(
                JSONObject().apply {
                    put("index", c.index)
                    put("title", c.title)
                    put("url", c.url)
                }
            )
        }
    }

    private fun encodeCitationsJson(citations: List<CitationSource>): String {
        return JSONObject().apply {
            put("kind", "citations")
            put("citations", encodeCitationsArray(citations))
        }.toString()
    }

    private fun decodeCitationsJson(raw: String): List<CitationSource> {
        return runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("citations") ?: return@runCatching emptyList()
            val list = mutableListOf<CitationSource>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val url = item.optString("url")
                if (url.startsWith("http")) {
                    list.add(
                        CitationSource(
                            index = item.optInt("index", i + 1),
                            title = item.optString("title", "Fuente ${i + 1}"),
                            url = url
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun encodeArtifactJson(
        artifact: ChatArtifactMeta,
        citations: List<CitationSource> = emptyList()
    ): String {
        return JSONObject().apply {
            put("kind", "artifact")
            put("id", artifact.id)
            put("fileName", artifact.fileName)
            put("format", artifact.format.name)
            put("filePath", artifact.filePath)
            put("sizeBytes", artifact.sizeBytes)
            put("sha256", artifact.sha256)
            put("entryCount", artifact.entryCount)
            put("summary", artifact.summary)
            if (citations.isNotEmpty()) {
                put("citations", encodeCitationsArray(citations))
            }
        }.toString()
    }

    private fun decodeArtifactJson(raw: String): ChatArtifactMeta? {
        return runCatching {
            val obj = JSONObject(raw)
            if (obj.optString("kind") != "artifact") return null
            val fmt = ArtifactFormat.entries.firstOrNull { it.name == obj.optString("format") }
                ?: ArtifactFormat.ZIP
            ChatArtifactMeta(
                id = obj.optString("id"),
                fileName = obj.optString("fileName"),
                format = fmt,
                filePath = obj.optString("filePath"),
                sizeBytes = obj.optLong("sizeBytes"),
                sha256 = obj.optString("sha256"),
                entryCount = obj.optInt("entryCount"),
                summary = obj.optString("summary")
            )
        }.getOrNull()
    }

    private fun detectRequestedArtifactFormat(prompt: String): ArtifactFormat? {
        val lower = prompt.lowercase()
        val format = when {
            Regex("\\bapks?\\b").containsMatchIn(lower) -> ArtifactFormat.APK
            Regex("\\baabs?\\b").containsMatchIn(lower) -> ArtifactFormat.AAB
            Regex("\\bzips?\\b").containsMatchIn(lower) -> ArtifactFormat.ZIP
            else -> return null
        }
        val pureInfoPrefixes = listOf(
            "qué es", "que es", "para qué sirve", "para que sirve",
            "diferencia entre", "cómo funciona", "como funciona", "explica"
        )
        val actionVerbs = listOf(
            "crea", "crear", "genera", "generar", "haz", "hagas", "hacer", "hazme",
            "empaqueta", "exporta", "compila", "arma", "construye", "dame", "pásame", "pasame",
            "quiero", "necesito", "convierte", "inserta", "descarga", "saca", "prepara",
            "build", "make", "create", "package", "export"
        )
        val hasAction = actionVerbs.any { lower.contains(it) }
        val isPureQuestion = pureInfoPrefixes.any { lower.contains(it) } && !hasAction
        if (isPureQuestion) return null
        return if (hasAction || !lower.contains("?")) format else null
    }

    private fun extractPrimaryCodeBlock(markdown: String): Pair<String, String>? {
        val regex = Regex("```([a-zA-Z0-9_+-]*)\\s*\\r?\\n([\\s\\S]*?)```")
        val matches = regex.findAll(markdown).toList()
        if (matches.isEmpty()) {
            val htmlMatch = Regex("(?is)(<!doctype\\s+html[\\s\\S]*?</html>|<html[\\s\\S]*?</html>)")
                .find(markdown)
            if (htmlMatch != null) {
                return "html" to htmlMatch.value.trim()
            }
            return null
        }
        val preferred = matches.firstOrNull {
            it.groupValues[1].trim().equals("html", ignoreCase = true) ||
                it.groupValues[1].trim().equals("html5", ignoreCase = true)
        } ?: matches.maxByOrNull { it.groupValues[2].length }
        preferred ?: return null
        val code = preferred.groupValues[2].trim()
        if (code.isBlank()) return null
        val rawLang = preferred.groupValues[1].trim().lowercase()
        val lang = when {
            rawLang == "html5" -> "html"
            rawLang.isBlank() && (code.startsWith("<!doctype", ignoreCase = true) || code.startsWith("<html", ignoreCase = true)) -> "html"
            rawLang.isBlank() -> "txt"
            else -> rawLang
        }
        return lang to code
    }

    private fun extractSvgMarkup(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = Regex("(?is)<svg\\b[\\s\\S]*?</svg>").find(text) ?: return null
        return match.value.trim()
    }

    private fun detectSvgToPngRequest(
        prompt: String,
        attachments: List<ProcessedAttachment>
    ): Boolean {
        val lower = prompt.lowercase()
        val hasSvgAttachment = attachments.any { !it.svgSource.isNullOrBlank() }
        val mentionsSvg = lower.contains("svg") || extractSvgMarkup(prompt) != null
        val wantsRasterOutput = Regex(
            "\\b(png|jpg|jpeg|webp|imagen|image|foto|convierte|convertir|convert|transforma|pasa|pasar|exporta|raster|rasteriza|saca|haz|hazme|hagas|genera|dame|quiero)\\b"
        ).containsMatchIn(lower)
        if (hasSvgAttachment && (wantsRasterOutput || prompt.isBlank())) return true
        return mentionsSvg && (lower.contains("png") || wantsRasterOutput)
    }

    private suspend fun resolveSvgBitmapForConversion(
        prompt: String,
        attachments: List<ProcessedAttachment>,
        historyMessages: List<DecryptedMessage>
    ): Bitmap? {
        attachments.firstOrNull { !it.svgSource.isNullOrBlank() && it.bitmap != null }?.bitmap?.let {
            return it
        }
        val svgText = attachments.firstOrNull { !it.svgSource.isNullOrBlank() }?.svgSource
            ?: attachments.firstNotNullOfOrNull { extractSvgMarkup(it.textContent) }
            ?: extractSvgMarkup(prompt)
            ?: historyMessages.asReversed().firstNotNullOfOrNull { extractSvgMarkup(it.content) }
            ?: return null
        return SvgRasterConverter.rasterizeSvg(appContext, svgText)
    }

    private fun detectChatImageGenerationIntent(
        prompt: String,
        historyMessages: List<DecryptedMessage> = emptyList()
    ): Boolean {
        val lower = prompt.trim().lowercase()
        if (lower.isBlank()) return false

        val isCodeOrPackagePrompt = Regex(
            "\\b(app|aplicaci[oó]n|p[aá]gina\\s+web|sitio\\s+web|html|css|javascript|typescript|react|kotlin|android|python|c[oó]digo|programa|script|json|sql|base\\s+de\\s+datos|apk|aab|zip|svg)\\b"
        ).containsMatchIn(lower)
        if (isCodeOrPackagePrompt) return false

        val imageNouns = Regex(
            "\\b(imagen|im[aá]genes|foto|fotos|fotograf[ií]a|ilustraci[oó]n|dibujo|retrato|logo|logotipo|wallpaper|fondo\\s+de\\s+pantalla|p[oó]ster|poster|avatar|arte|boceto|caricatura|image|picture|photo|illustration|drawing|portrait)\\b"
        )
        val drawVerbs = Regex(
            "\\b(dibuja|dib[uú]jame|ilustra|pinta|p[ií]ntame|draw|paint|sketch)\\b"
        )
        val actionVerbs = Regex(
            "\\b(genera|gen[eé]rame|crea|cr[eé]ame|haz|hazme|hazlo|hagas|hacer|hace|dise[nñ]a|edita|mejora|transforma|renderiza|dame|quiero|necesito|mu[eé]strame|generate|create|make|render|imagine|edit)\\b"
        )

        val isPureMetaQuestion = Regex(
            "^(por\\s+qu[eé]|qu[eé]\\s+es|qu[eé]\\s+son|c[oó]mo\\s+funciona|para\\s+qu[eé]|explica|cu[aá]l\\s+es)\\b"
        ).containsMatchIn(lower) && !drawVerbs.containsMatchIn(lower) &&
            !Regex("\\b(hazme|hazlo|cr[eé]ame|gen[eé]rame|dib[uú]jame|dibuja)\\b").containsMatchIn(lower)
        if (isPureMetaQuestion) return false

        if (drawVerbs.containsMatchIn(lower) ||
            (imageNouns.containsMatchIn(lower) && actionVerbs.containsMatchIn(lower))
        ) {
            return true
        }

        // If the most recent message was a generated PNG, treat visual refinement follow-ups
        // (e.g. "que se vea la tele y el niño sentado en el sofá", "añade un perro", "estilo anime")
        // as an instruction to update/regenerate the image.
        val lastMsgWasPng = historyMessages.lastOrNull()?.artifact?.format == ArtifactFormat.PNG
        if (lastMsgWasPng) {
            val isGreetingOrAck = Regex(
                "^(hola|buenas|gracias|muchas\\s+gracias|ok|vale|perfecto|genial|adi[oó]s|chao|bien|sí|si|no)[!.,\\s]*$"
            ).matches(lower)
            if (!isGreetingOrAck) {
                val startsWithRefinement = Regex(
                    "^(que\\s+(se\\s+vea|salga|aparezca|est[eé]|tenga|haya|parezca)|a[nñ]ade|a[nñ][aá]dele|agrega|pon(le)?|quita(le)?|cambia(le)?|mueve|haz\\s+que|hazla|hazlo|mejor|ahora|con\\s+|sin\\s+|m[aá]s\\s+|menos\\s+|estilo\\s+|fondo\\s+|de\\s+noche|de\\s+d[ií]a|pero\\s+|y\\s+(que|con|sin|pon|a[nñ]ade))\\b"
                ).containsMatchIn(lower)
                val looksLikeShortVisualDescription = !lower.contains("?") && lower.length in 6..140 &&
                    !Regex("\\b(resumen|traduce|busca|calcula|explica|cu[aá]nto|qui[eé]n)\\b").containsMatchIn(lower)
                if (startsWithRefinement || looksLikeShortVisualDescription) {
                    return true
                }
            }
        }

        return false
    }

    private fun enrichImagePromptFromHistory(
        prompt: String,
        historyMessages: List<DecryptedMessage>
    ): String {
        val cleaned = prompt
            .replace(Regex("(?i)\\b(con\\s+chatgpt|por\\s+favor|y\\s+ya\\s+est[aá]|sin\\s+m[aá]s)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { prompt }

        val lastPngAssistant = historyMessages.lastOrNull {
            it.role == "ASSISTANT" && it.artifact?.format == ArtifactFormat.PNG
        }
        val previousImagePrompt = lastPngAssistant?.let { msg ->
            Regex("«([^»]+)»").find(msg.content)?.groupValues?.getOrNull(1)?.trim()
        }

        val isFollowUpRefinement = Regex(
            "(?i)^(que\\s+(se\\s+vea|salga|aparezca|est[eé]|tenga|haya|parezca)|a[nñ]ade|a[nñ][aá]dele|agrega|pon(le)?|quita(le)?|cambia(le)?|mueve|haz\\s+que|hazla|hazlo|mejor|ahora|con\\s+|sin\\s+|m[aá]s\\s+|menos\\s+|estilo\\s+|fondo\\s+|pero\\s+|y\\s+)"
        ).containsMatchIn(cleaned) || (cleaned.length < 48 && Regex(
            "(?i)\\b(hazlo|hazla|eso|esa\\s+imagen|la\\s+imagen|lo\\s+mismo|otra\\s+vez|reintenta|chatgpt)\\b"
        ).containsMatchIn(cleaned))

        if (lastPngAssistant != null && historyMessages.lastOrNull()?.id == lastPngAssistant.id && isFollowUpRefinement) {
            if (!previousImagePrompt.isNullOrBlank()) {
                return "${previousImagePrompt.take(180)}, $cleaned"
            }
        }

        val isGenericRetry = cleaned.length < 48 && Regex(
            "(?i)\\b(hazlo|hazla|eso|esa\\s+imagen|la\\s+imagen|lo\\s+mismo|otra\\s+vez|reintenta|chatgpt)\\b"
        ).containsMatchIn(cleaned)
        if (!isGenericRetry) return cleaned

        val priorUserSubject = historyMessages.asReversed()
            .firstOrNull { msg ->
                msg.role == "USER" &&
                    msg.content.length > 10 &&
                    !msg.content.equals(prompt, ignoreCase = true) &&
                    !Regex("(?i)\\b(por\\s+qu[eé]|hazlo\\s+con|svg)\\b").containsMatchIn(msg.content)
            }?.content
        return if (!priorUserSubject.isNullOrBlank()) {
            "$priorUserSubject ($cleaned)"
        } else {
            cleaned
        }
    }

    companion object {
        private const val TAG = "WorkspaceVM"

        fun provideFactory(
            appContext: Context,
            currentUserId: String,
            vaultKeyFlow: StateFlow<SecretKey?>,
            isCloudAuthenticated: Boolean = true
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val db = FirebaseFirestore.getInstance(
                    appContext.getString(R.string.firestore_database_id)
                )
                val room = AppDatabase.getInstance(appContext.applicationContext)
                WorkspaceViewModel(
                    appContext = appContext.applicationContext,
                    currentUserId = currentUserId,
                    isCloudAuthenticated = isCloudAuthenticated,
                    firestoreRepo = NexusFirestoreRepository(db),
                    offlineDao = room.offlineDao(),
                    localPrefs = LocalVaultPrefs(appContext.applicationContext),
                    aiRepo = NexusAiRepository(),
                    vaultKeyFlow = vaultKeyFlow
                )
            }
        }
    }
}
