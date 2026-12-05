package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.ai.AiModelOption
import com.example.data.ai.ExternalAiCredentials
import com.example.data.ai.NexusAiRepository
import com.example.data.ai.ProcessedAttachment
import com.example.data.integrations.DevOpsIntegrationsRepository
import com.example.data.local.AppDatabase
import com.example.data.local.CachedProjectEntity
import com.example.data.local.CachedRevisionEntity
import com.example.data.local.LocalVaultPrefs
import com.example.data.local.OfflineDao
import com.example.data.model.AlertCategory
import com.example.data.model.AlertSeverity
import com.example.data.model.NexusProjectBundle
import com.example.data.model.ProjectFile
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
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.crypto.SecretKey

data class DecryptedProject(
    val id: String,
    val name: String,
    val language: String,
    val code: String,
    val currentVersion: Long,
    val githubRepo: String?,
    val vercelProjectName: String?,
    val vercelDeployUrl: String?,
    val e2eeProtected: Boolean,
    val updatedAtMillis: Long
)

data class DecryptedRevision(
    val id: String,
    val projectId: String,
    val versionNumber: Long,
    val versionTag: String,
    val commitMessage: String,
    val code: String,
    val createdAtMillis: Long
)

data class CodeStudioUiState(
    val projects: List<DecryptedProject> = emptyList(),
    val activeProjectId: String = "nexus_starter_project",
    val projectName: String = "nexus-dashboard",
    val language: String = "html",
    val files: List<ProjectFile> = listOf(ProjectFile("index.html", "html", DEFAULT_STARTER_HTML)),
    val activeFilePath: String = "index.html",
    val code: String = DEFAULT_STARTER_HTML,
    val selectedVisualElement: String? = null,
    val currentVersion: Long = 1L,
    val revisions: List<DecryptedRevision> = emptyList(),
    val canUndo: Boolean = false,
    val consoleLogs: List<String> = emptyList(),
    val githubRepo: String = "",
    val vercelProjectName: String = "nexus-ai-preview",
    val vercelDeployUrl: String = "",
    val isGeneratingAi: Boolean = false,
    val isDeploying: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

private const val DEFAULT_STARTER_HTML = """<!DOCTYPE html>
<html lang="es">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>NE><US AI Live Preview</title>
  <style>
    * { box-sizing: border-box; margin: 0; padding: 0; }
    body {
      background: #000000;
      color: #ffffff;
      font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
      padding: 24px;
      line-height: 1.5;
    }
    .card {
      border: 1px solid #2b2b2b;
      background: #0a0a0a;
      border-radius: 14px;
      padding: 20px;
      margin-bottom: 16px;
    }
    h1 { font-size: 22px; letter-spacing: -0.5px; margin-bottom: 8px; }
    p { color: #b8b8b8; font-size: 14px; }
    .metric { font-size: 28px; font-weight: 700; margin-top: 12px; }
    button {
      margin-top: 14px;
      background: #ffffff;
      color: #000000;
      border: none;
      padding: 10px 18px;
      border-radius: 999px;
      font-weight: 600;
      cursor: pointer;
    }
  </style>
</head>
<body>
  <div class="card">
    <h1>NE><US AI · Live Studio</h1>
    <p>Crea apps en React TSX, HTML/CSS/JS, Kotlin, Python o SQL, edita elementos tocando la vista previa y exporta a APK/AAB/ZIP o GitHub.</p>
    <div class="metric" id="counter">Latencia: 14 ms</div>
    <button onclick="simulateRefresh()">Actualizar telemetría</button>
  </div>
  <script>
    function simulateRefresh() {
      const ms = Math.floor(8 + Math.random() * 16);
      document.getElementById('counter').textContent = 'Latencia: ' + ms + ' ms';
      console.log('Telemetría actualizada: ' + ms + 'ms');
    }
  </script>
</body>
</html>"""

@OptIn(ExperimentalCoroutinesApi::class)
class CodeStudioViewModel(
    private val currentUserId: String,
    private val isCloudAuthenticated: Boolean,
    private val firestoreRepo: NexusFirestoreRepository,
    private val offlineDao: OfflineDao,
    private val localPrefs: LocalVaultPrefs,
    private val aiRepo: NexusAiRepository,
    private val devOpsRepo: DevOpsIntegrationsRepository,
    private val vaultKeyFlow: StateFlow<SecretKey?>,
    private val alertRecorder: suspend (AlertCategory, AlertSeverity, String, String, String?) -> Unit
) : ViewModel() {

    private val _activeProjectId = MutableStateFlow("nexus_starter_$currentUserId")
    private val _projectName = MutableStateFlow("nexus-dashboard")
    private val _language = MutableStateFlow("html")
    private val _files = MutableStateFlow(listOf(ProjectFile("index.html", "html", DEFAULT_STARTER_HTML)))
    private val _activeFilePath = MutableStateFlow("index.html")
    private val _selectedVisualElement = MutableStateFlow<String?>(null)
    private val _currentVersion = MutableStateFlow(1L)
    private val _undoStack = MutableStateFlow<List<List<ProjectFile>>>(emptyList())
    private val _consoleLogs = MutableStateFlow<List<String>>(emptyList())
    private val _githubRepo = MutableStateFlow("")
    private val _vercelProjectName = MutableStateFlow("nexus-ai-preview")
    private val _vercelDeployUrl = MutableStateFlow("")
    private val _isGeneratingAi = MutableStateFlow(false)
    private val _isDeploying = MutableStateFlow(false)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)

    private val cloudProjectsFlow = if (isCloudAuthenticated) {
        firestoreRepo.observeCodeProjects()
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                Log.w(TAG, "Projects fallback to Room cache", fsErr ?: error)
                emit(emptyList())
            }
    } else {
        flowOf(emptyList())
    }

    private val combinedProjectsFlow = combine(
        cloudProjectsFlow,
        offlineDao.observeProjects(currentUserId),
        vaultKeyFlow
    ) { cloudList, cachedList, key ->
        if (cloudList.isNotEmpty()) {
            val decrypted = cloudList.map { p ->
                DecryptedProject(
                    id = p.id,
                    name = p.name,
                    language = p.language,
                    code = CryptoManager.decrypt(p.encryptedCode, key),
                    currentVersion = p.currentVersion,
                    githubRepo = p.githubRepo,
                    vercelProjectName = p.vercelProjectName,
                    vercelDeployUrl = p.vercelDeployUrl,
                    e2eeProtected = p.e2eeProtected,
                    updatedAtMillis = p.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                )
            }
            if (key != null || decrypted.none { it.e2eeProtected }) {
                offlineDao.upsertProjects(
                    decrypted.map {
                        CachedProjectEntity(
                            id = it.id,
                            userId = currentUserId,
                            name = it.name,
                            language = it.language,
                            code = it.code,
                            currentVersion = it.currentVersion.toInt(),
                            githubRepo = it.githubRepo,
                            vercelProjectName = it.vercelProjectName,
                            vercelDeployUrl = it.vercelDeployUrl,
                            updatedAtMillis = it.updatedAtMillis,
                            syncedToCloud = true
                        )
                    }
                )
            }
            decrypted
        } else {
            cachedList.map { c ->
                DecryptedProject(
                    id = c.id,
                    name = c.name,
                    language = c.language,
                    code = c.code,
                    currentVersion = c.currentVersion.toLong(),
                    githubRepo = c.githubRepo,
                    vercelProjectName = c.vercelProjectName,
                    vercelDeployUrl = c.vercelDeployUrl,
                    e2eeProtected = false,
                    updatedAtMillis = c.updatedAtMillis
                )
            }
        }
    }

    private val activeRevisionsFlow = _activeProjectId.flatMapLatest { projId ->
        val cloudRevs = if (isCloudAuthenticated) {
            firestoreRepo.observeRevisions(projId)
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        } else {
            flowOf(emptyList())
        }
        combine(cloudRevs, offlineDao.observeRevisions(projId), vaultKeyFlow) { cloudList, cachedList, key ->
            if (cloudList.isNotEmpty()) {
                val decrypted = cloudList.map { r ->
                    DecryptedRevision(
                        id = r.id,
                        projectId = r.projectId,
                        versionNumber = r.versionNumber,
                        versionTag = r.versionTag,
                        commitMessage = r.commitMessage,
                        code = CryptoManager.decrypt(r.encryptedCode, key),
                        createdAtMillis = r.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                    )
                }
                if (key != null || decrypted.none { cloudList.any { c -> c.e2eeProtected } }) {
                    offlineDao.upsertRevisions(
                        decrypted.map {
                            CachedRevisionEntity(
                                id = it.id,
                                projectId = projId,
                                userId = currentUserId,
                                versionNumber = it.versionNumber.toInt(),
                                versionTag = it.versionTag,
                                commitMessage = it.commitMessage,
                                code = it.code,
                                createdAtMillis = it.createdAtMillis
                            )
                        }
                    )
                }
                decrypted
            } else {
                cachedList.map { c ->
                    DecryptedRevision(
                        id = c.id,
                        projectId = c.projectId,
                        versionNumber = c.versionNumber.toLong(),
                        versionTag = c.versionTag,
                        commitMessage = c.commitMessage,
                        code = c.code,
                        createdAtMillis = c.createdAtMillis
                    )
                }
            }
        }
    }

    val uiState: StateFlow<CodeStudioUiState> = combine(
        combinedProjectsFlow,
        _activeProjectId,
        _projectName,
        _language,
        _files,
        _activeFilePath,
        _selectedVisualElement,
        _currentVersion,
        activeRevisionsFlow,
        _undoStack,
        _consoleLogs,
        _githubRepo,
        _vercelProjectName,
        _vercelDeployUrl,
        _isGeneratingAi,
        _isDeploying,
        _statusMessage,
        _errorMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val files = values[4] as List<ProjectFile>
        val activePath = values[5] as String
        val activeFile = files.firstOrNull { it.path == activePath } ?: files.firstOrNull()
        @Suppress("UNCHECKED_CAST")
        CodeStudioUiState(
            projects = values[0] as List<DecryptedProject>,
            activeProjectId = values[1] as String,
            projectName = values[2] as String,
            language = activeFile?.language ?: (values[3] as String),
            files = files,
            activeFilePath = activeFile?.path ?: activePath,
            code = activeFile?.content ?: "",
            selectedVisualElement = values[6] as String?,
            currentVersion = values[7] as Long,
            revisions = values[8] as List<DecryptedRevision>,
            canUndo = (values[9] as List<List<ProjectFile>>).isNotEmpty(),
            consoleLogs = values[10] as List<String>,
            githubRepo = values[11] as String,
            vercelProjectName = values[12] as String,
            vercelDeployUrl = values[13] as String,
            isGeneratingAi = values[14] as Boolean,
            isDeploying = values[15] as Boolean,
            statusMessage = values[16] as String?,
            errorMessage = values[17] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = CodeStudioUiState()
    )

    init {
        viewModelScope.launch {
            localPrefs.observeSnapshot(currentUserId).collect { snap ->
                if (_githubRepo.value.isBlank() && snap.githubDefaultRepo.isNotBlank()) {
                    _githubRepo.value = snap.githubDefaultRepo
                }
                if (_vercelProjectName.value == "nexus-ai-preview" && snap.vercelDefaultProject.isNotBlank()) {
                    _vercelProjectName.value = snap.vercelDefaultProject
                }
            }
        }
    }

    fun clearBanners() {
        _statusMessage.value = null
        _errorMessage.value = null
    }

    fun selectFile(path: String) {
        val target = _files.value.firstOrNull { it.path == path } ?: return
        _activeFilePath.value = target.path
        _language.value = target.language
    }

    fun createFile(pathInput: String, languageInput: String = "") {
        val cleanPath = pathInput.trim().trimStart('/')
        if (cleanPath.isBlank()) return
        val lang = languageInput.ifBlank { NexusProjectBundle.inferLanguageFromPath(cleanPath) }
        val existing = _files.value.firstOrNull { it.path == cleanPath }
        if (existing != null) {
            _activeFilePath.value = existing.path
            _language.value = existing.language
            return
        }
        val prev = _files.value
        _undoStack.value = (_undoStack.value + listOf(prev)).takeLast(25)
        val starter = when (lang) {
            "css" -> "/* Estilos de $cleanPath */\n"
            "tsx", "jsx" -> "export function Component() {\n  return <div>Nuevo componente</div>;\n}\n"
            "sql" -> "-- Esquema SQL\n"
            else -> ""
        }
        _files.value = prev + ProjectFile(cleanPath, lang, starter)
        _activeFilePath.value = cleanPath
        _language.value = lang
    }

    fun deleteFile(path: String) {
        val current = _files.value
        if (current.size <= 1) return
        _undoStack.value = (_undoStack.value + listOf(current)).takeLast(25)
        val next = current.filterNot { it.path == path }
        _files.value = next
        if (_activeFilePath.value == path && next.isNotEmpty()) {
            _activeFilePath.value = next.first().path
            _language.value = next.first().language
        }
    }

    fun setSelectedVisualElement(descriptor: String?) {
        _selectedVisualElement.value = descriptor
    }

    fun updateCode(newCode: String) {
        val prev = _files.value
        val activePath = _activeFilePath.value
        val currentActive = prev.firstOrNull { it.path == activePath }
        if (currentActive?.content == newCode) return
        _undoStack.value = (_undoStack.value + listOf(prev)).takeLast(25)
        _files.value = if (currentActive != null) {
            prev.map { if (it.path == activePath) it.copy(content = newCode) else it }
        } else {
            listOf(ProjectFile(activePath, _language.value, newCode))
        }
    }

    fun undoCode() {
        val stack = _undoStack.value
        if (stack.isEmpty()) return
        val restored = stack.last()
        _files.value = restored
        _undoStack.value = stack.dropLast(1)
        if (restored.none { it.path == _activeFilePath.value } && restored.isNotEmpty()) {
            _activeFilePath.value = restored.first().path
            _language.value = restored.first().language
        }
    }

    fun setProjectMeta(name: String, language: String) {
        _projectName.value = name
        _language.value = language
    }

    fun setGitHubRepoInput(repo: String) {
        _githubRepo.value = repo
    }

    fun setVercelProjectInput(project: String) {
        _vercelProjectName.value = project
    }

    fun addConsoleLog(line: String) {
        _consoleLogs.value = (_consoleLogs.value + line).takeLast(30)
    }

    fun clearConsoleLogs() {
        _consoleLogs.value = emptyList()
    }

    fun loadProject(project: DecryptedProject) {
        _activeProjectId.value = project.id
        _projectName.value = project.name
        val decodedFiles = NexusProjectBundle.decode(project.code, project.language)
        _files.value = decodedFiles
        val entry = decodedFiles.firstOrNull()
        _activeFilePath.value = entry?.path ?: NexusProjectBundle.defaultFilePathForLanguage(project.language)
        _language.value = entry?.language ?: project.language
        _currentVersion.value = project.currentVersion
        _githubRepo.value = project.githubRepo.orEmpty()
        _vercelProjectName.value = project.vercelProjectName ?: project.name
        _vercelDeployUrl.value = project.vercelDeployUrl.orEmpty()
        _selectedVisualElement.value = null
        _undoStack.value = emptyList()
    }

    fun createNewProject(name: String, language: String, starterCode: String = "") {
        val id = "proj_${UUID.randomUUID().toString().take(12)}"
        val cleanLang = language.lowercase().ifBlank { "html" }
        val filePath = NexusProjectBundle.defaultFilePathForLanguage(cleanLang)
        val initialFiles = when {
            starterCode.isNotBlank() -> listOf(ProjectFile(filePath, cleanLang, starterCode))
            cleanLang in setOf("tsx", "react", "jsx") -> listOf(
                ProjectFile(
                    path = "src/App.tsx",
                    language = "tsx",
                    content = """
                        function App() {
                          const [count, setCount] = useState(0);
                          return (
                            <main className="app-shell">
                              <h1>${name.ifBlank { "NE><US React App" }}</h1>
                              <p>App React multiarchivo lista para iterar con IA.</p>
                              <button onClick={() => setCount(c => c + 1)}>
                                Interacciones: {count}
                              </button>
                            </main>
                          );
                        }
                    """.trimIndent()
                ),
                ProjectFile(
                    path = "src/styles.css",
                    language = "css",
                    content = """
                        .app-shell { padding: 24px; max-width: 680px; margin: 0 auto; }
                        button { background: #ffffff; color: #000; border: 0; padding: 10px 18px; border-radius: 999px; font-weight: 700; margin-top: 12px; cursor: pointer; }
                    """.trimIndent()
                )
            )
            else -> listOf(ProjectFile("index.html", "html", DEFAULT_STARTER_HTML))
        }
        _activeProjectId.value = id
        _projectName.value = name.ifBlank { "nuevo-proyecto" }
        _files.value = initialFiles
        _activeFilePath.value = initialFiles.first().path
        _language.value = initialFiles.first().language
        _currentVersion.value = 1L
        _vercelDeployUrl.value = ""
        _selectedVisualElement.value = null
        _undoStack.value = emptyList()
        commitSnapshot(versionTag = "v1.0.0", commitMessage = "Proyecto inicial creado")
    }

    fun importCodeFromChat(
        codeBlock: String,
        suggestedLanguage: String,
        files: List<ProjectFile> = emptyList(),
        silent: Boolean = false
    ) {
        val prev = _files.value
        _undoStack.value = (_undoStack.value + listOf(prev)).takeLast(25)
        if (files.isNotEmpty()) {
            _files.value = files
            val primary = files.firstOrNull {
                it.language in setOf("html", "tsx", "jsx")
            } ?: files.first()
            _activeFilePath.value = primary.path
            _language.value = primary.language
        } else {
            val cleanLang = suggestedLanguage.ifBlank {
                if (codeBlock.contains("<html", ignoreCase = true)) "html" else "kotlin"
            }
            val path = NexusProjectBundle.defaultFilePathForLanguage(cleanLang)
            _files.value = listOf(ProjectFile(path, cleanLang, codeBlock))
            _activeFilePath.value = path
            _language.value = cleanLang
        }
        if (!silent) {
            _statusMessage.value = "Proyecto cargado en el editor y vista previa (${_files.value.size} archivo(s))."
        }
    }

    fun generateCodeWithAi(instruction: String, attachments: List<ProcessedAttachment> = emptyList()) {
        if (instruction.isBlank()) return
        viewModelScope.launch {
            _isGeneratingAi.value = true
            _errorMessage.value = null
            val previousFiles = _files.value
            val activePath = _activeFilePath.value
            val selectedElement = _selectedVisualElement.value
            var pushedUndo = false

            val prefsSnap = localPrefs.observeSnapshot(currentUserId).first()
            val selectedModel = AiModelOption.fromId(prefsSnap.selectedModelId)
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

            try {
                aiRepo.streamGenerateOrEditCode(
                    instruction = instruction,
                    files = previousFiles,
                    activeFilePath = activePath,
                    primaryLanguage = _language.value,
                    attachments = attachments,
                    selectedVisualElement = selectedElement,
                    selectedModel = selectedModel,
                    credentials = credentials
                ).collect { update ->
                    if (!pushedUndo && previousFiles != update.files) {
                        _undoStack.value = (_undoStack.value + listOf(previousFiles)).takeLast(25)
                        pushedUndo = true
                    }
                    _files.value = update.files
                    if (update.files.none { it.path == _activeFilePath.value } && update.files.isNotEmpty()) {
                        val preferred = update.files.firstOrNull {
                            it.language in setOf("html", "tsx", "jsx")
                        } ?: update.files.first()
                        _activeFilePath.value = preferred.path
                        _language.value = preferred.language
                    }
                }
                _selectedVisualElement.value = null
                val nextVer = _currentVersion.value + 1L
                _statusMessage.value = "Código actualizado (${_files.value.size} archivo(s) · v$nextVer.0.0)."
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        commitSnapshotInternal(
                            versionTag = "v$nextVer.0.0",
                            commitMessage = "IA: ${instruction.take(80)}"
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorMessage.value = aiRepo.formatFriendlyError(e)
            } finally {
                _isGeneratingAi.value = false
            }
        }
    }

    fun commitSnapshot(versionTag: String, commitMessage: String) {
        viewModelScope.launch {
            commitSnapshotInternal(versionTag, commitMessage)
            _statusMessage.value = if (isCloudAuthenticated) {
                "Versión guardada y sincronizada en la nube."
            } else {
                "Versión guardada localmente (Modo Developer)."
            }
        }
    }

    fun restoreRevision(revision: DecryptedRevision) {
        val prev = _files.value
        _undoStack.value = (_undoStack.value + listOf(prev)).takeLast(25)
        val decoded = NexusProjectBundle.decode(revision.code, _language.value)
        _files.value = decoded
        if (decoded.isNotEmpty()) {
            _activeFilePath.value = decoded.first().path
            _language.value = decoded.first().language
        }
        _statusMessage.value = "Restaurada instantánea ${revision.versionTag}: ${revision.commitMessage}"
    }

    private suspend fun commitSnapshotInternal(versionTag: String, commitMessage: String) = withContext(Dispatchers.IO) {
        val projectId = _activeProjectId.value
        val existingProject = uiState.value.projects.any { it.id == projectId }
        val nextVer = if (existingProject) _currentVersion.value + 1L else 1L
        _currentVersion.value = nextVer

        val key = vaultKeyFlow.value
        val isE2ee = key != null
        val serializedBundle = NexusProjectBundle.encode(_files.value, _activeFilePath.value)
        val encCode = if (key != null) CryptoManager.encrypt(serializedBundle, key) else serializedBundle

        val safeName = _projectName.value.ifBlank { "nexus-project" }.take(120)
        val safeLang = _language.value.ifBlank { "html" }.take(40)

        val revId = UUID.randomUUID().toString()
        val tag = versionTag.ifBlank { "v$nextVer.0.0" }.take(40)
        val msg = commitMessage.ifBlank { "Instantánea automática" }.take(300)

        if (isCloudAuthenticated) {
            runCatching {
                firestoreRepo.upsertCodeProject(
                    projectId = projectId,
                    name = safeName,
                    language = safeLang,
                    encryptedCode = encCode,
                    e2eeProtected = isE2ee,
                    currentVersion = nextVer,
                    githubRepo = _githubRepo.value.ifBlank { null },
                    vercelProjectName = _vercelProjectName.value.ifBlank { null },
                    vercelDeployUrl = _vercelDeployUrl.value.ifBlank { null },
                    isNew = !existingProject
                )

                firestoreRepo.createRevision(
                    projectId = projectId,
                    revisionId = revId,
                    versionNumber = nextVer,
                    versionTag = tag,
                    commitMessage = msg,
                    encryptedCode = encCode,
                    e2eeProtected = isE2ee
                )
            }
        }

        offlineDao.upsertProject(
            CachedProjectEntity(
                id = projectId,
                userId = currentUserId,
                name = safeName,
                language = safeLang,
                code = serializedBundle,
                currentVersion = nextVer.toInt(),
                githubRepo = _githubRepo.value.ifBlank { null },
                vercelProjectName = _vercelProjectName.value.ifBlank { null },
                vercelDeployUrl = _vercelDeployUrl.value.ifBlank { null },
                updatedAtMillis = System.currentTimeMillis(),
                syncedToCloud = isCloudAuthenticated
            )
        )
        offlineDao.upsertRevision(
            CachedRevisionEntity(
                id = revId,
                projectId = projectId,
                userId = currentUserId,
                versionNumber = nextVer.toInt(),
                versionTag = tag,
                commitMessage = msg,
                code = serializedBundle,
                createdAtMillis = System.currentTimeMillis()
            )
        )
    }

    fun exportToGitHub(repoInput: String, filePath: String, commitMessage: String) {
        viewModelScope.launch {
            _isDeploying.value = true
            _errorMessage.value = null
            try {
                val token = localPrefs.getGitHubToken(currentUserId)
                val targetRepo = repoInput.ifBlank { _githubRepo.value }
                val currentFiles = _files.value
                val res = if (currentFiles.size > 1) {
                    devOpsRepo.exportMultiFileToGitHub(
                        token = token,
                        repoInput = targetRepo,
                        files = currentFiles.associate { it.path to it.content },
                        commitMessage = commitMessage
                    )
                } else {
                    devOpsRepo.exportToGitHub(
                        token = token,
                        repoInput = targetRepo,
                        filePath = filePath.ifBlank { _activeFilePath.value },
                        codeContent = currentFiles.firstOrNull()?.content.orEmpty(),
                        commitMessage = commitMessage
                    )
                }
                res.onSuccess { gh ->
                    _githubRepo.value = gh.repoFullName
                    commitSnapshotInternal("gh-${gh.commitSha}", "Exportado a GitHub (${currentFiles.size} archivo(s))")
                    _statusMessage.value = "Exportado a GitHub (${gh.repoFullName}) · Commit ${gh.commitSha}"
                    alertRecorder(
                        AlertCategory.GITHUB,
                        AlertSeverity.SUCCESS,
                        "Exportación GitHub exitosa",
                        "Repositorio ${gh.repoFullName} actualizado (${currentFiles.size} archivo(s), commit ${gh.commitSha}).",
                        gh.fileHtmlUrl
                    )
                    notifySlackIfConfigured(
                        title = "GitHub Export · ${gh.repoFullName}",
                        message = "Actualizados ${currentFiles.size} archivo(s) con commit `${gh.commitSha}` desde NE><US AI.",
                        linkUrl = gh.fileHtmlUrl
                    )
                }.onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Error exportando a GitHub."
                }
            } finally {
                _isDeploying.value = false
            }
        }
    }

    fun deployToVercel(projectNameInput: String) {
        viewModelScope.launch {
            _isDeploying.value = true
            _errorMessage.value = null
            try {
                val token = localPrefs.getVercelToken(currentUserId)
                val targetProject = projectNameInput.ifBlank { _vercelProjectName.value }
                val currentFiles = _files.value
                val deployMap = LinkedHashMap<String, String>().apply {
                    currentFiles.forEach { put(it.path, it.content) }
                    if (!containsKey("index.html")) {
                        put(
                            "index.html",
                            NexusProjectBundle.buildRunnableWebPreview(currentFiles, targetProject)
                        )
                    }
                }
                val previewHtml = NexusProjectBundle.buildRunnableWebPreview(currentFiles, targetProject)
                val res = if (deployMap.size > 1) {
                    devOpsRepo.deployMultiFileToVercel(
                        token = token,
                        projectName = targetProject,
                        files = deployMap,
                        fallbackPreviewHtml = previewHtml
                    )
                } else {
                    val only = deployMap.entries.first()
                    devOpsRepo.deployToVercel(
                        token = token,
                        projectName = targetProject,
                        fileName = only.key,
                        codeContent = only.value
                    )
                }
                res.onSuccess { deploy ->
                    _vercelProjectName.value = targetProject
                    _vercelDeployUrl.value = deploy.deploymentUrl
                    commitSnapshotInternal("vercel-live", "Despliegue Vercel: ${deploy.deploymentUrl}")
                    _statusMessage.value = "Desplegado en Vercel (${deploy.state}): ${deploy.deploymentUrl}"
                    alertRecorder(
                        AlertCategory.VERCEL,
                        AlertSeverity.SUCCESS,
                        "Despliegue Vercel completado",
                        "Proyecto $targetProject disponible en ${deploy.deploymentUrl}",
                        deploy.deploymentUrl
                    )
                    notifySlackIfConfigured(
                        title = "Vercel Deploy Exitoso · $targetProject",
                        message = "Estado: ${deploy.state} · Desplegado desde NE><US AI.",
                        linkUrl = deploy.deploymentUrl
                    )
                }.onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Error desplegando en Vercel."
                    alertRecorder(
                        AlertCategory.VERCEL,
                        AlertSeverity.CRITICAL,
                        "Fallo de despliegue Vercel",
                        err.localizedMessage ?: "Error desconocido",
                        null
                    )
                }
            } finally {
                _isDeploying.value = false
            }
        }
    }

    private suspend fun notifySlackIfConfigured(title: String, message: String, linkUrl: String?) {
        val webhook = localPrefs.getSlackWebhook(currentUserId)
        if (webhook.isBlank()) return
        val slackRes = devOpsRepo.sendSlackNotification(webhook, title, message, linkUrl)
        if (slackRes.isSuccess) {
            alertRecorder(
                AlertCategory.SLACK,
                AlertSeverity.INFO,
                "Notificación enviada a Slack",
                title,
                linkUrl
            )
        }
    }

    companion object {
        private const val TAG = "CodeStudioVM"

        fun provideFactory(
            appContext: Context,
            currentUserId: String,
            vaultKeyFlow: StateFlow<SecretKey?>,
            alertRecorder: suspend (AlertCategory, AlertSeverity, String, String, String?) -> Unit,
            isCloudAuthenticated: Boolean = true
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val db = FirebaseFirestore.getInstance(
                    appContext.getString(R.string.firestore_database_id)
                )
                val room = AppDatabase.getInstance(appContext.applicationContext)
                CodeStudioViewModel(
                    currentUserId = currentUserId,
                    isCloudAuthenticated = isCloudAuthenticated,
                    firestoreRepo = NexusFirestoreRepository(db),
                    offlineDao = room.offlineDao(),
                    localPrefs = LocalVaultPrefs(appContext.applicationContext),
                    aiRepo = NexusAiRepository(),
                    devOpsRepo = DevOpsIntegrationsRepository(),
                    vaultKeyFlow = vaultKeyFlow,
                    alertRecorder = alertRecorder
                )
            }
        }
    }
}
