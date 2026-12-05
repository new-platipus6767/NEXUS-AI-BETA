package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Commit
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.integrations.ArtifactFormat
import com.example.data.model.NexusProjectBundle
import com.example.data.model.ProjectFile
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNexusColors
import com.example.ui.viewmodel.CodeStudioUiState
import com.example.ui.viewmodel.DecryptedRevision

enum class IntegratedCodeTab(val label: String) {
    CHAT("Conversación"),
    EDITOR("Editor"),
    PREVIEW("Vista Previa"),
    SPLIT("Dividido"),
    VERSIONS("Versiones")
}

@Composable
fun IntegratedCodeWorkspace(
    state: CodeStudioUiState,
    activeTab: IntegratedCodeTab,
    onSelectTab: (IntegratedCodeTab) -> Unit,
    onCodeChange: (String) -> Unit,
    onUndo: () -> Unit,
    onSetProjectMeta: (name: String, language: String) -> Unit,
    onCreateNewProject: (name: String, language: String) -> Unit,
    onCommitVersion: (tag: String, message: String) -> Unit,
    onRestoreRevision: (DecryptedRevision) -> Unit,
    onExportToGitHub: (repo: String, path: String, commitMsg: String) -> Unit,
    onDeployToVercel: (projectName: String) -> Unit,
    onAddConsoleLog: (String) -> Unit,
    onClearConsole: () -> Unit,
    onClearBanners: () -> Unit,
    onBuildArtifactInChat: (ArtifactFormat) -> Unit = {},
    onSelectFile: (String) -> Unit = {},
    onCreateFile: (path: String) -> Unit = {},
    onDeleteFile: (path: String) -> Unit = {},
    onSelectVisualElement: (String?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val nexusColors = LocalNexusColors.current

    var showCommitDialog by remember { mutableStateOf(false) }
    var showGitHubDialog by remember { mutableStateOf(false) }
    var showVercelDialog by remember { mutableStateOf(false) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var visualInspectorEnabled by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Compact Project & DevOps Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${state.projectName} · v${state.currentVersion}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "${state.language.uppercase()} · ${state.files.size} archivo(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (activeTab == IntegratedCodeTab.PREVIEW || activeTab == IntegratedCodeTab.SPLIT) {
                    FilterChip(
                        selected = visualInspectorEnabled,
                        onClick = { visualInspectorEnabled = !visualInspectorEnabled },
                        shape = CircleShape,
                        leadingIcon = {
                            Icon(Icons.Outlined.TouchApp, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = { Text("Editar elemento", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("visual_inspector_toggle")
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                IconButton(
                    onClick = onUndo,
                    enabled = state.canUndo,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Deshacer cambio")
                }
                IconButton(
                    onClick = { showNewProjectDialog = true },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Nuevo proyecto de código")
                }
            }
        }

        // DevOps & Language Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { showCommitDialog = true },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("commit_version_button")
            ) {
                Icon(Icons.Outlined.Commit, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Guardar", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = { showGitHubDialog = true },
                enabled = !state.isDeploying,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("export_github_button")
            ) {
                Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("GitHub", style = MaterialTheme.typography.labelMedium)
            }
            Button(
                onClick = { showVercelDialog = true },
                enabled = !state.isDeploying,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("deploy_vercel_button")
            ) {
                if (state.isDeploying) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Outlined.RocketLaunch, contentDescription = null, modifier = Modifier.size(15.dp))
                }
                Spacer(modifier = Modifier.width(5.dp))
                Text("Vercel", style = MaterialTheme.typography.labelMedium)
            }
            ArtifactFormat.packageFormats.forEach { fmt ->
                OutlinedButton(
                    onClick = { onBuildArtifactInChat(fmt) },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("studio_build_${fmt.extension}_btn")
                ) {
                    Icon(
                        imageVector = when (fmt) {
                            ArtifactFormat.APK -> Icons.Outlined.Android
                            ArtifactFormat.AAB -> Icons.Outlined.Inventory2
                            ArtifactFormat.ZIP, ArtifactFormat.PNG -> Icons.Outlined.FolderZip
                        },
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(fmt.label, style = MaterialTheme.typography.labelMedium)
                }
            }
            listOf("html", "tsx", "kotlin", "python", "typescript", "sql").forEach { lang ->
                FilterChip(
                    selected = state.language.equals(lang, ignoreCase = true),
                    onClick = { onSetProjectMeta(state.projectName, lang) },
                    shape = CircleShape,
                    label = { Text(lang.uppercase(), style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        // Multi-file tabs bar (shown in Editor / Split)
        if (activeTab == IntegratedCodeTab.EDITOR || activeTab == IntegratedCodeTab.SPLIT) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.files.forEach { file ->
                    val selected = file.path == state.activeFilePath
                    Surface(
                        onClick = { onSelectFile(file.path) },
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = 10.dp,
                                end = if (state.files.size > 1) 4.dp else 10.dp,
                                top = 5.dp,
                                bottom = 5.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(13.dp))
                            Text(file.path, style = MaterialTheme.typography.labelSmall)
                            if (state.files.size > 1) {
                                IconButton(
                                    onClick = { onDeleteFile(file.path) },
                                    modifier = Modifier.size(18.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "Eliminar ${file.path}",
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { showNewFileDialog = true },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("add_project_file_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Archivo", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        if (!state.selectedVisualElement.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Elemento seleccionado: ${state.selectedVisualElement}",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { onSelectVisualElement(null) },
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = "Deseleccionar elemento", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        if (state.isGeneratingAi) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                    Text(
                        text = "Escribiendo arquitectura y código en tiempo real...",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        if (!state.statusMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = nexusColors.success.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, nexusColors.success)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearBanners) { Text("OK") }
                }
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = state.errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearBanners) { Text("Cerrar") }
                }
            }
        }

        if (state.vercelDeployUrl.isNotBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Live: ${state.vercelDeployUrl}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (state.vercelDeployUrl.startsWith("https://", ignoreCase = true)) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.vercelDeployUrl)))
                                }
                            }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Outlined.OpenInBrowser, contentDescription = "Abrir despliegue Vercel")
                    }
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val isWide = maxWidth >= 700.dp
            when (activeTab) {
                IntegratedCodeTab.CHAT -> Unit
                IntegratedCodeTab.EDITOR -> {
                    SyntaxHighlightedCodeEditor(
                        code = state.code,
                        onCodeChange = onCodeChange,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                IntegratedCodeTab.PREVIEW -> {
                    LiveWebViewPreviewPane(
                        files = state.files,
                        appTitle = state.projectName,
                        inspectorEnabled = visualInspectorEnabled,
                        onElementSelected = { desc ->
                            onSelectVisualElement(desc)
                            visualInspectorEnabled = false
                        },
                        consoleLogs = state.consoleLogs,
                        onConsoleMessage = onAddConsoleLog,
                        onClearConsole = onClearConsole,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                IntegratedCodeTab.SPLIT -> {
                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SyntaxHighlightedCodeEditor(
                                code = state.code,
                                onCodeChange = onCodeChange,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            )
                            LiveWebViewPreviewPane(
                                files = state.files,
                                appTitle = state.projectName,
                                inspectorEnabled = visualInspectorEnabled,
                                onElementSelected = { desc ->
                                    onSelectVisualElement(desc)
                                    visualInspectorEnabled = false
                                },
                                consoleLogs = state.consoleLogs,
                                onConsoleMessage = onAddConsoleLog,
                                onClearConsole = onClearConsole,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SyntaxHighlightedCodeEditor(
                                code = state.code,
                                onCodeChange = onCodeChange,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                            LiveWebViewPreviewPane(
                                files = state.files,
                                appTitle = state.projectName,
                                inspectorEnabled = visualInspectorEnabled,
                                onElementSelected = { desc ->
                                    onSelectVisualElement(desc)
                                    visualInspectorEnabled = false
                                },
                                consoleLogs = state.consoleLogs,
                                onConsoleMessage = onAddConsoleLog,
                                onClearConsole = onClearConsole,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
                IntegratedCodeTab.VERSIONS -> {
                    VersionControlHistoryPane(
                        revisions = state.revisions,
                        onRestoreRevision = { rev ->
                            onRestoreRevision(rev)
                            onSelectTab(IntegratedCodeTab.EDITOR)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    if (showCommitDialog) {
        CommitVersionDialog(
            suggestedVersion = "v${state.currentVersion + 1}.0.0",
            onDismiss = { showCommitDialog = false },
            onConfirm = { tag, msg ->
                onCommitVersion(tag, msg)
                showCommitDialog = false
            }
        )
    }

    if (showGitHubDialog) {
        GitHubExportDialog(
            initialRepo = state.githubRepo,
            initialPath = state.activeFilePath,
            fileCount = state.files.size,
            onDismiss = { showGitHubDialog = false },
            onConfirm = { repo, path, msg ->
                onExportToGitHub(repo, path, msg)
                showGitHubDialog = false
            }
        )
    }

    if (showVercelDialog) {
        VercelDeployDialog(
            initialProject = state.vercelProjectName,
            onDismiss = { showVercelDialog = false },
            onConfirm = { projName ->
                onDeployToVercel(projName)
                showVercelDialog = false
            }
        )
    }

    if (showNewProjectDialog) {
        NewProjectDialog(
            onDismiss = { showNewProjectDialog = false },
            onConfirm = { name, lang ->
                onCreateNewProject(name, lang)
                showNewProjectDialog = false
            }
        )
    }

    if (showNewFileDialog) {
        NewFileDialog(
            onDismiss = { showNewFileDialog = false },
            onConfirm = { path ->
                onCreateFile(path)
                showNewFileDialog = false
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun LiveWebViewPreviewPane(
    files: List<ProjectFile>,
    appTitle: String = "NE><US Studio",
    inspectorEnabled: Boolean = false,
    onElementSelected: (String) -> Unit = {},
    consoleLogs: List<String>,
    onConsoleMessage: (String) -> Unit,
    onClearConsole: () -> Unit,
    modifier: Modifier = Modifier
) {
    val htmlDocument = remember(files, appTitle, inspectorEnabled) {
        NexusProjectBundle.buildRunnableWebPreview(
            files = files,
            appTitle = appTitle,
            inspectorEnabled = inspectorEnabled
        )
    }

    var webViewGeneration by remember { mutableIntStateOf(0) }
    var renderCrashed by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { webViewRef?.onPause() }
                Lifecycle.Event.ON_RESUME -> runCatching { webViewRef?.onResume() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (inspectorEnabled) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Text(
                    text = "Modo Editor Visual: toca cualquier botón, tarjeta o texto en la vista previa para seleccionarlo.",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            if (renderCrashed) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "La vista previa se pausó para liberar memoria.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Button(onClick = {
                            renderCrashed = false
                            webViewGeneration++
                        }) {
                            Text("Recargar vista previa")
                        }
                    }
                }
            } else {
                key(webViewGeneration) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    // Avoid OS renderer termination crashes when switching tabs quickly
                                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                                }
                                val bridge = object {
                                    @JavascriptInterface
                                    fun onElementSelected(descriptor: String) {
                                        mainHandler.post {
                                            onElementSelected(descriptor)
                                        }
                                    }
                                }
                                addJavascriptInterface(bridge, "NexusInspector")
                                webViewClient = object : WebViewClient() {
                                    override fun onRenderProcessGone(
                                        view: WebView?,
                                        detail: RenderProcessGoneDetail?
                                    ): Boolean {
                                        onConsoleMessage("[SISTEMA] Vista previa reiniciable tras suspensión.")
                                        renderCrashed = true
                                        return true
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                        val msg = consoleMessage?.message()
                                        if (!msg.isNullOrBlank()) {
                                            onConsoleMessage("[${consoleMessage.messageLevel()}] $msg")
                                        }
                                        return true
                                    }
                                }
                                webViewRef = this
                            }
                        },
                        update = { webView ->
                            webViewRef = webView
                            if (webView.tag != htmlDocument) {
                                webView.tag = htmlDocument
                                webView.loadDataWithBaseURL(
                                    "https://nexus-preview.local/",
                                    htmlDocument,
                                    "text/html",
                                    "UTF-8",
                                    null
                                )
                            }
                        },
                        onRelease = { webView ->
                            if (webViewRef === webView) webViewRef = null
                            runCatching {
                                webView.stopLoading()
                                webView.removeJavascriptInterface("NexusInspector")
                                (webView.parent as? ViewGroup)?.removeView(webView)
                                webView.destroy()
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        if (consoleLogs.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = consoleLogs.last(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        maxLines = 2,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearConsole) { Text("Limpiar") }
                }
            }
        }
    }
}

@Composable
fun VersionControlHistoryPane(
    revisions: List<DecryptedRevision>,
    onRestoreRevision: (DecryptedRevision) -> Unit,
    modifier: Modifier = Modifier
) {
    if (revisions.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "Aún no hay instantáneas guardadas. Pulsa 'Guardar' para crear una versión.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(revisions, key = { it.id }) { rev ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${rev.versionTag} · #${rev.versionNumber}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(rev.commitMessage, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${rev.code.lines().size} líneas",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { onRestoreRevision(rev) }) {
                        Text("Restaurar")
                    }
                }
            }
        }
    }
}

@Composable
fun CommitVersionDialog(
    suggestedVersion: String,
    onDismiss: () -> Unit,
    onConfirm: (tag: String, msg: String) -> Unit
) {
    var tag by remember { mutableStateOf(suggestedVersion) }
    var message by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nueva Versión (Commit)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = tag, onValueChange = { tag = it }, label = { Text("Etiqueta (ej. v1.2.0)") })
                OutlinedTextField(value = message, onValueChange = { message = it }, label = { Text("Mensaje del commit") })
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(tag, message.ifBlank { "Actualización de código" }) }) {
                Text("Guardar")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
fun GitHubExportDialog(
    initialRepo: String,
    initialPath: String,
    fileCount: Int = 1,
    onDismiss: () -> Unit,
    onConfirm: (repo: String, path: String, msg: String) -> Unit
) {
    var repo by remember { mutableStateOf(initialRepo) }
    var path by remember { mutableStateOf(initialPath) }
    var msg by remember { mutableStateOf("Exportado desde NE><US AI") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exportar a GitHub") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (fileCount > 1) {
                        "Se subirán los $fileCount archivos del proyecto al repositorio configurado en Ajustes."
                    } else {
                        "Se creará o actualizará el archivo en el repositorio usando tu GitHub Token configurado en Ajustes."
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("Repositorio (usuario/repo)") })
                if (fileCount == 1) {
                    OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("Ruta del archivo") })
                }
                OutlinedTextField(value = msg, onValueChange = { msg = it }, label = { Text("Mensaje del commit") })
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(repo, path, msg) }, enabled = repo.isNotBlank()) {
                Text("Exportar")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
fun VercelDeployDialog(
    initialProject: String,
    onDismiss: () -> Unit,
    onConfirm: (projectName: String) -> Unit
) {
    var projectName by remember { mutableStateOf(initialProject) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Desplegar en Vercel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Publicará tu proyecto completo en producción vía Vercel API v13 y enviará notificación a Slack si está configurado.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(value = projectName, onValueChange = { projectName = it }, label = { Text("Nombre del proyecto Vercel") })
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(projectName) }, enabled = projectName.isNotBlank()) {
                Text("Desplegar")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
fun NewProjectDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, language: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var lang by remember { mutableStateOf("tsx") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo Proyecto de Código") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nombre del proyecto") })
                OutlinedTextField(value = lang, onValueChange = { lang = it }, label = { Text("Stack (tsx, html, kotlin, python, ts, sql)") })
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(name.ifBlank { "nexus-app" }, lang.ifBlank { "tsx" }) }) {
                Text("Crear")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
fun NewFileDialog(
    onDismiss: () -> Unit,
    onConfirm: (path: String) -> Unit
) {
    var path by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo Archivo") },
        text = {
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                label = { Text("Ruta (ej. src/components/Card.tsx o schema.sql)") },
                singleLine = true
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(path) }, enabled = path.isNotBlank()) {
                Text("Añadir")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
