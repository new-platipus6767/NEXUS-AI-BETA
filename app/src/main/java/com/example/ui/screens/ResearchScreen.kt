package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipDescription
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.ai.AiModelOption
import com.example.data.ai.ImageAspectOption
import com.example.data.ai.VoiceAndSpeechManager
import com.example.data.ai.VoiceIntentCommand
import com.example.data.integrations.ArtifactFormat
import com.example.data.integrations.ChatArtifactMeta
import com.example.data.integrations.PackageArtifactBuilder
import com.example.data.model.WorkspaceMode
import com.example.ui.components.ChatArtifactCard
import com.example.ui.components.CitationsSourcesSection
import com.example.ui.components.IntegratedCodeTab
import com.example.ui.components.IntegratedCodeWorkspace
import com.example.ui.components.NexusFormattedMessageBody
import com.example.ui.components.NexusToolsBottomSheet
import com.example.ui.components.StructuredAnalysisCard
import com.example.ui.viewmodel.CodeStudioUiState
import com.example.ui.viewmodel.DecryptedMessage
import com.example.ui.viewmodel.DecryptedRevision
import com.example.ui.viewmodel.ImageStudioUiState
import com.example.ui.viewmodel.StreamUiState
import com.example.ui.viewmodel.WorkspaceUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ResearchScreen(
    state: WorkspaceUiState,
    studioState: CodeStudioUiState,
    voiceManager: VoiceAndSpeechManager,
    isListening: Boolean,
    partialTranscript: String,
    voiceError: String?,
    isSpeaking: Boolean,
    e2eeActive: Boolean,
    openEditorNonce: Int = 0,
    onSelectMode: (WorkspaceMode) -> Unit,
    onSelectAspect: (ImageAspectOption) -> Unit,
    onAddAttachments: (List<Uri>) -> Unit,
    onAddDroppedAttachments: (List<Uri>, () -> Unit) -> Unit = { uris, done ->
        onAddAttachments(uris)
        done()
    },
    onAddBitmapAttachment: (Bitmap) -> Unit = {},
    onGetThreadMarkdown: () -> String = { "" },
    onRemoveAttachment: (String) -> Unit,
    onSubmitPrompt: (String) -> Unit,
    onRetryWithFlash: () -> Unit,
    onStartNewThread: () -> Unit,
    onEditImage: (Bitmap?) -> Unit,
    onImportCodeFromChat: (code: String, language: String) -> Unit,
    onCodeChange: (String) -> Unit,
    onUndoCode: () -> Unit,
    onSetProjectMeta: (name: String, language: String) -> Unit,
    onCreateNewProject: (name: String, language: String) -> Unit,
    onGenerateCodeWithAi: (String) -> Unit,
    onCommitVersion: (tag: String, message: String) -> Unit,
    onRestoreRevision: (DecryptedRevision) -> Unit,
    onExportToGitHub: (repo: String, path: String, commitMsg: String) -> Unit,
    onDeployToVercel: (projectName: String) -> Unit,
    onAddConsoleLog: (String) -> Unit,
    onClearConsole: () -> Unit,
    onClearStudioBanners: () -> Unit,
    onBuildArtifactInChat: (format: ArtifactFormat, codeOverride: String?, langOverride: String?) -> Unit,
    onAttachArtifact: (ChatArtifactMeta) -> Unit,
    onVoiceCommand: (VoiceIntentCommand) -> Unit,
    onSelectModel: (AiModelOption) -> Unit = {},
    onToggleWebSearch: (Boolean) -> Unit = {},
    onToggleDeepResearch: (Boolean) -> Unit = {},
    onSelectSpace: (String?) -> Unit = {},
    onCreateSpace: (name: String, instructions: String) -> Unit = { _, _ -> },
    onSelectFile: (String) -> Unit = {},
    onCreateFile: (String) -> Unit = {},
    onDeleteFile: (String) -> Unit = {},
    onSelectVisualElement: (String?) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var promptText by rememberSaveable { mutableStateOf("") }
    var activeCodeTab by rememberSaveable { mutableStateOf(IntegratedCodeTab.CHAT) }
    var inlineStudioOpen by rememberSaveable { mutableStateOf(false) }
    var pendingSaveArtifact by remember { mutableStateOf<ChatArtifactMeta?>(null) }
    var pendingSaveBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var artifactStatusMsg by remember { mutableStateOf<String?>(null) }
    var showCreateSpaceDialog by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var isDragOver by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val showCodeSubBar = state.mode == WorkspaceMode.CODE || inlineStudioOpen

    if (showCodeSubBar && activeCodeTab != IntegratedCodeTab.CHAT) {
        BackHandler {
            activeCodeTab = IntegratedCodeTab.CHAT
            if (state.mode != WorkspaceMode.CODE) {
                inlineStudioOpen = false
            }
        }
    }

    LaunchedEffect(openEditorNonce) {
        if (openEditorNonce > 0) {
            inlineStudioOpen = true
            activeCodeTab = IntegratedCodeTab.EDITOR
        }
    }

    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAddAttachments(uris)
    }

    val saveArtifactLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destUri ->
        val target = pendingSaveArtifact
        pendingSaveArtifact = null
        if (destUri != null && target != null) {
            scope.launch {
                val ok = PackageArtifactBuilder.copyArtifactToUri(context, target.filePath, destUri)
                artifactStatusMsg = if (ok) {
                    "Guardado: ${target.fileName}"
                } else {
                    "No se pudo guardar ${target.fileName}."
                }
            }
        }
    }

    val saveGeneratedImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { destUri ->
        val bmp = pendingSaveBitmap
        pendingSaveBitmap = null
        if (destUri != null && bmp != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(destUri)?.use { out ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                        } ?: false
                    }.getOrDefault(false)
                }
                artifactStatusMsg = if (ok) "Imagen guardada correctamente." else "No se pudo guardar la imagen."
            }
        }
    }

    val exportMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { destUri ->
        if (destUri != null) {
            scope.launch {
                val md = onGetThreadMarkdown()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(destUri)?.use { out ->
                            out.write(md.toByteArray(Charsets.UTF_8))
                        }
                        true
                    }.getOrDefault(false)
                }
                artifactStatusMsg = if (ok) "Conversación exportada en Markdown." else "No se pudo exportar el chat."
            }
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        if (uris.isNotEmpty()) onAddAttachments(uris)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null) {
            onAddBitmapAttachment(bmp)
            artifactStatusMsg = "Foto capturada y lista para analizar o editar."
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceManager.startListening { cmd ->
                if (cmd is VoiceIntentCommand.RunPrompt) {
                    promptText = cmd.text
                }
                onVoiceCommand(cmd)
            }
        }
    }

    val dropTarget = remember(context) {
        object : DragAndDropTarget {
            override fun onStarted(event: DragAndDropEvent) {
                isDragOver = true
            }

            override fun onEntered(event: DragAndDropEvent) {
                isDragOver = true
            }

            override fun onExited(event: DragAndDropEvent) {
                isDragOver = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                isDragOver = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                isDragOver = false
                val androidEvent = event.toAndroidDragEvent()
                val clipData = androidEvent.clipData ?: return false

                val uris = mutableListOf<Uri>()
                val texts = mutableListOf<String>()
                for (i in 0 until clipData.itemCount) {
                    val item = clipData.getItemAt(i)
                    val uri = item.uri
                    if (uri != null) {
                        uris.add(uri)
                    } else {
                        val txt = item.coerceToText(context)?.toString()?.trim()
                        if (!txt.isNullOrBlank()) texts.add(txt)
                    }
                }

                if (uris.isNotEmpty()) {
                    val dropPerms = runCatching {
                        context.findActivityOrNull()?.requestDragAndDropPermissions(androidEvent)
                    }.getOrNull()
                    onAddDroppedAttachments(uris) {
                        runCatching { dropPerms?.release() }
                    }
                    artifactStatusMsg = if (uris.size == 1) {
                        "Elemento soltado y listo para usar."
                    } else {
                        "${uris.size} archivos soltados y listos para usar."
                    }
                }
                if (texts.isNotEmpty()) {
                    val combined = texts.joinToString("\n")
                    promptText = if (promptText.isBlank()) combined else "$promptText\n$combined"
                }
                return uris.isNotEmpty() || texts.isNotEmpty()
            }
        }
    }

    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val isImeVisible by remember(density, imeInsets) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    LaunchedEffect(state.streamState is StreamUiState.Streaming, isImeVisible) {
        val total = listState.layoutInfo.totalItemsCount
        if (total > 0 && (isImeVisible || state.streamState !is StreamUiState.Idle)) {
            listState.scrollToItem(total - 1)
        }
    }

    fun pasteFromSystemClipboard(includeTextFallback: Boolean): Boolean {
        val sysClipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return false
        val clip = sysClipboard.primaryClip ?: return false
        val uris = mutableListOf<Uri>()
        val texts = mutableListOf<String>()
        for (i in 0 until clip.itemCount) {
            val item = clip.getItemAt(i)
            val uri = item.uri
            if (uri != null) {
                uris.add(uri)
            } else if (includeTextFallback) {
                val txt = item.coerceToText(context)?.toString()
                if (!txt.isNullOrBlank()) texts.add(txt)
            }
        }
        if (uris.isNotEmpty()) {
            onAddAttachments(uris)
            artifactStatusMsg = if (uris.size == 1) {
                "Imagen o archivo pegado desde el portapapeles."
            } else {
                "${uris.size} archivos pegados desde el portapapeles."
            }
            return true
        }
        if (includeTextFallback && texts.isNotEmpty()) {
            val pasted = texts.joinToString("\n")
            promptText = if (promptText.isBlank()) pasted else "$promptText$pasted"
            return true
        }
        return false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown &&
                    (((keyEvent.isCtrlPressed || keyEvent.isMetaPressed) && keyEvent.key == Key.V) ||
                        keyEvent.key == Key.Paste)
                ) {
                    pasteFromSystemClipboard(includeTextFallback = false)
                } else {
                    false
                }
            }
            .dragAndDropTarget(
                shouldStartDragAndDrop = { event ->
                    val desc = event.toAndroidDragEvent().clipDescription
                    desc != null && (
                        desc.hasMimeType("image/*") ||
                            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) ||
                            desc.hasMimeType("application/*") ||
                            desc.hasMimeType("text/*") ||
                            desc.mimeTypeCount > 0
                        )
                },
                target = dropTarget
            )
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize()
            ) {
            // Cozy Top Mode Bar (Clean pills + New Chat button, no model dropdown clutter)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WorkspaceMode.entries.forEach { mode ->
                        val selected = state.mode == mode
                        FilterChip(
                            selected = selected,
                            onClick = {
                                onSelectMode(mode)
                                if (mode != WorkspaceMode.CODE) {
                                    inlineStudioOpen = false
                                    activeCodeTab = IntegratedCodeTab.CHAT
                                }
                            },
                            shape = CircleShape,
                            border = null,
                            label = { Text(mode.label, style = MaterialTheme.typography.labelLarge) },
                            leadingIcon = {
                                Icon(
                                    imageVector = when (mode) {
                                        WorkspaceMode.RESEARCH -> Icons.AutoMirrored.Outlined.Chat
                                        WorkspaceMode.DATA -> Icons.Outlined.Analytics
                                        WorkspaceMode.IMAGE -> Icons.Outlined.Image
                                        WorkspaceMode.CODE -> Icons.Outlined.Code
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("mode_chip_${mode.name.lowercase()}")
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (e2eeActive) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Icon(
                                Icons.Outlined.Lock,
                                contentDescription = "Chat cifrado E2EE",
                                modifier = Modifier
                                    .padding(7.dp)
                                    .size(14.dp)
                            )
                        }
                    }
                    if (state.activeThreadId != null && state.mode != WorkspaceMode.IMAGE) {
                        Surface(
                            onClick = onStartNewThread,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Nuevo chat",
                                    modifier = Modifier.size(15.dp)
                                )
                                Text("Nuevo", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            // Compact AI Capabilities Bar: Model Selector · Web Search · Deep Research · Space
            if (state.mode != WorkspaceMode.IMAGE) {
                var showModelMenu by remember { mutableStateOf(false) }
                var showSpaceMenu by remember { mutableStateOf(false) }
                val activeSpace = state.spaces.firstOrNull { it.id == state.activeSpaceId }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        FilterChip(
                            selected = false,
                            onClick = { showModelMenu = true },
                            shape = CircleShape,
                            leadingIcon = {
                                Icon(Icons.Outlined.Memory, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            trailingIcon = {
                                Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    text = state.selectedModel.shortLabel,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            modifier = Modifier.testTag("model_selector_chip")
                        )
                        DropdownMenu(
                            expanded = showModelMenu,
                            onDismissRequest = { showModelMenu = false }
                        ) {
                            AiModelOption.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = option.label,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (state.selectedModel == option) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        }
                                    },
                                    onClick = {
                                        showModelMenu = false
                                        onSelectModel(option)
                                    }
                                )
                            }
                        }
                    }

                    FilterChip(
                        selected = state.webSearchEnabled,
                        onClick = { onToggleWebSearch(!state.webSearchEnabled) },
                        shape = CircleShape,
                        leadingIcon = {
                            Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = { Text("Búsqueda + Citas", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("web_search_toggle_chip")
                    )

                    FilterChip(
                        selected = state.deepResearchEnabled,
                        onClick = { onToggleDeepResearch(!state.deepResearchEnabled) },
                        shape = CircleShape,
                        leadingIcon = {
                            Icon(Icons.Outlined.TravelExplore, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = { Text("Deep Research", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("deep_research_toggle_chip")
                    )

                    FilterChip(
                        selected = showToolsSheet,
                        onClick = { showToolsSheet = true },
                        shape = CircleShape,
                        leadingIcon = {
                            Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = { Text("Herramientas", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("tools_sheet_chip")
                    )

                    Box {
                        FilterChip(
                            selected = activeSpace != null,
                            onClick = { showSpaceMenu = true },
                            shape = CircleShape,
                            leadingIcon = {
                                Icon(Icons.Outlined.Bookmarks, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            label = {
                                Text(
                                    text = activeSpace?.name ?: "Espacio",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("space_selector_chip")
                        )
                        DropdownMenu(
                            expanded = showSpaceMenu,
                            onDismissRequest = { showSpaceMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Sin espacio (General)") },
                                onClick = {
                                    showSpaceMenu = false
                                    onSelectSpace(null)
                                }
                            )
                            state.spaces.forEach { sp ->
                                DropdownMenuItem(
                                    text = { Text(sp.name) },
                                    onClick = {
                                        showSpaceMenu = false
                                        onSelectSpace(sp.id)
                                    }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("+ Crear nuevo espacio") },
                                onClick = {
                                    showSpaceMenu = false
                                    showCreateSpaceDialog = true
                                }
                            )
                        }
                    }
                }
            }

            // Integrated Code Sub-Bar inside Chat
            AnimatedVisibility(visible = showCodeSubBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IntegratedCodeTab.entries.forEach { tab ->
                        val isTabSelected = activeCodeTab == tab
                        FilterChip(
                            selected = isTabSelected,
                            onClick = { activeCodeTab = tab },
                            shape = CircleShape,
                            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("integrated_code_tab_${tab.name.lowercase()}")
                        )
                    }
                    if (state.mode != WorkspaceMode.CODE && inlineStudioOpen) {
                        TextButton(
                            onClick = {
                                activeCodeTab = IntegratedCodeTab.CHAT
                                inlineStudioOpen = false
                            }
                        ) {
                            Text("Cerrar editor", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Main Cozy Chat Feed or Integrated Code Canvas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (state.mode == WorkspaceMode.IMAGE) {
                    ImageStudioContent(
                        state = state,
                        onSelectAspect = onSelectAspect,
                        onEditImage = onEditImage,
                        onSaveBitmap = { bmp ->
                            pendingSaveBitmap = bmp
                            saveGeneratedImageLauncher.launch("nexus_img_${System.currentTimeMillis()}.png")
                        },
                        onShareBitmap = { bmp, prompt ->
                            runCatching {
                                val bytes = ByteArrayOutputStream()
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, bytes)
                                val path = MediaStore.Images.Media.insertImage(
                                    context.contentResolver,
                                    bmp,
                                    "NEXUS_${System.currentTimeMillis()}",
                                    prompt
                                )
                                if (path != null) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, Uri.parse(path))
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Compartir imagen NE><US AI"))
                                }
                            }
                        }
                    )
                } else if (showCodeSubBar && activeCodeTab != IntegratedCodeTab.CHAT) {
                    IntegratedCodeWorkspace(
                        state = studioState,
                        activeTab = activeCodeTab,
                        onSelectTab = { activeCodeTab = it },
                        onCodeChange = onCodeChange,
                        onUndo = onUndoCode,
                        onSetProjectMeta = onSetProjectMeta,
                        onCreateNewProject = onCreateNewProject,
                        onCommitVersion = onCommitVersion,
                        onRestoreRevision = onRestoreRevision,
                        onExportToGitHub = onExportToGitHub,
                        onDeployToVercel = onDeployToVercel,
                        onAddConsoleLog = onAddConsoleLog,
                        onClearConsole = onClearConsole,
                        onClearBanners = onClearStudioBanners,
                        onBuildArtifactInChat = { fmt ->
                            onBuildArtifactInChat(fmt, null, null)
                            activeCodeTab = IntegratedCodeTab.CHAT
                        },
                        onSelectFile = onSelectFile,
                        onCreateFile = onCreateFile,
                        onDeleteFile = onDeleteFile,
                        onSelectVisualElement = onSelectVisualElement
                    )
                } else if (state.messages.isEmpty() && state.streamState is StreamUiState.Idle) {
                    CozyEmptyChatState(
                        mode = state.mode,
                        isOnline = state.isOnline,
                        onOpenCodeWorkspace = if (state.mode == WorkspaceMode.CODE) {
                            { activeCodeTab = IntegratedCodeTab.EDITOR }
                        } else null,
                        onOpenTools = { showToolsSheet = true },
                        onStarterClick = { starter ->
                            promptText = starter
                            onSubmitPrompt(starter)
                            promptText = ""
                        }
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(state.messages, key = { it.id }) { msg ->
                            CozyChatBubble(
                                message = msg,
                                isSpeaking = isSpeaking,
                                onToggleSpeak = {
                                    if (isSpeaking) voiceManager.stopSpeaking() else voiceManager.speak(msg.content)
                                },
                                onCopy = { clipboard.setText(AnnotatedString(msg.content)) },
                                onOpenCodeInStudio = { code, lang ->
                                    onImportCodeFromChat(code, lang)
                                    inlineStudioOpen = true
                                    activeCodeTab = IntegratedCodeTab.EDITOR
                                },
                                onPreviewCodeInChat = { code, lang ->
                                    onImportCodeFromChat(code, lang)
                                    inlineStudioOpen = true
                                    activeCodeTab = IntegratedCodeTab.PREVIEW
                                },
                                onPackageCodeInChat = { code, lang, fmt ->
                                    onBuildArtifactInChat(fmt, code, lang)
                                },
                                onSaveArtifact = { artifact ->
                                    pendingSaveArtifact = artifact
                                    saveArtifactLauncher.launch(artifact.fileName)
                                },
                                onShareArtifact = { artifact ->
                                    val shareUri = PackageArtifactBuilder.getShareUri(context, artifact.filePath)
                                    if (shareUri != null) {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = artifact.format.mimeType
                                            putExtra(Intent.EXTRA_STREAM, shareUri)
                                            clipData = android.content.ClipData.newRawUri(artifact.fileName, shareUri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching {
                                            context.startActivity(
                                                Intent.createChooser(shareIntent, "Compartir ${artifact.fileName}")
                                            )
                                        }.onFailure {
                                            artifactStatusMsg = "No hay una app disponible para compartir ${artifact.fileName}."
                                        }
                                    } else {
                                        artifactStatusMsg = "El archivo ${artifact.fileName} ya no existe en caché local."
                                    }
                                },
                                onAttachArtifact = { artifact ->
                                    onAttachArtifact(artifact)
                                    artifactStatusMsg = "${artifact.fileName} adjuntado para análisis con IA."
                                }
                            )
                        }

                        when (val stream = state.streamState) {
                            is StreamUiState.Loading -> {
                                item(key = "streaming_loading") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .semantics { liveRegion = LiveRegionMode.Polite },
                                        horizontalArrangement = Arrangement.Start,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        NexusAvatarBadge()
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(
                                                topStart = 8.dp,
                                                topEnd = 22.dp,
                                                bottomStart = 22.dp,
                                                bottomEnd = 22.dp
                                            ),
                                            color = MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                TypingDotsIndicator()
                                                Text(
                                                    text = when {
                                                        state.streamStatusNote.isNotBlank() -> state.streamStatusNote
                                                        state.mode == WorkspaceMode.DATA -> "Analizando tus datos..."
                                                        else -> "Escribiendo..."
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            is StreamUiState.Streaming -> {
                                item(key = "streaming_active") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .semantics { liveRegion = LiveRegionMode.Polite },
                                        horizontalArrangement = Arrangement.Start,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        NexusAvatarBadge()
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(
                                                topStart = 8.dp,
                                                topEnd = 22.dp,
                                                bottomStart = 22.dp,
                                                bottomEnd = 22.dp
                                            ),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier.widthIn(max = 560.dp)
                                        ) {
                                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                                NexusFormattedMessageBody(
                                                    content = stream.text,
                                                    onOpenCodeInStudio = { code, lang ->
                                                        onImportCodeFromChat(code, lang)
                                                        inlineStudioOpen = true
                                                        activeCodeTab = IntegratedCodeTab.EDITOR
                                                    },
                                                    enableCodeHighlight = false,
                                                    onPreviewCodeInChat = { code, lang ->
                                                        onImportCodeFromChat(code, lang)
                                                        inlineStudioOpen = true
                                                        activeCodeTab = IntegratedCodeTab.PREVIEW
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            is StreamUiState.Error -> {
                                item(key = "streaming_error") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Start,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        NexusAvatarBadge()
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            modifier = Modifier.widthIn(max = 560.dp),
                                            shape = RoundedCornerShape(
                                                topStart = 8.dp,
                                                topEnd = 22.dp,
                                                bottomStart = 22.dp,
                                                bottomEnd = 22.dp
                                            ),
                                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(14.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = stream.message,
                                                    color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                OutlinedButton(
                                                    onClick = onRetryWithFlash,
                                                    shape = CircleShape
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Refresh,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Reintentar")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            is StreamUiState.Idle -> Unit
                        }
                    }
                }
            }

            // Voice Listening Status Pill
            AnimatedVisibility(visible = isListening || !voiceError.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = when {
                                isListening -> partialTranscript.ifBlank { "Te escucho..." }
                                else -> voiceError.orEmpty()
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        if (isListening) {
                            TextButton(onClick = { voiceManager.stopListening() }) {
                                Text("Parar")
                            }
                        }
                    }
                }
            }

            // Unlimited Attachments Strip
            AnimatedVisibility(visible = state.attachments.isNotEmpty() || state.editingBitmap != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.editingBitmap != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("Editando imagen", style = MaterialTheme.typography.labelSmall)
                                IconButton(
                                    onClick = { onEditImage(null) },
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Quitar imagen base", modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                    state.attachments.forEach { file ->
                        val previewBmp = file.bitmap
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (previewBmp != null) {
                                    Image(
                                        bitmap = previewBmp.asImageBitmap(),
                                        contentDescription = file.displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                onEditImage(previewBmp)
                                                onSelectMode(WorkspaceMode.IMAGE)
                                            }
                                    )
                                } else {
                                    Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                                Text(
                                    text = file.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 130.dp)
                                )
                                IconButton(
                                    onClick = { onRemoveAttachment(file.id) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "Quitar ${file.displayName}",
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (state.attachments.isNotEmpty()) {
                        val hasImageAtt = state.attachments.any { it.isImage }
                        val quickChips = buildList {
                            if (hasImageAtt) {
                                add("Describir imagen" to "Describe detalladamente qué aparece en las imágenes adjuntas.")
                                add("Extraer texto (OCR)" to "Extrae todo el texto, código o datos visibles en las imágenes adjuntas.")
                                add("Editar en Estudio" to "__EDIT_IMAGE__")
                            }
                            add("Resumir" to "Resume detalladamente los archivos adjuntos.")
                            add("Extraer datos" to "Extrae todos los datos clave, tablas y métricas de los adjuntos.")
                            add("Comparar" to "Compara y contrasta la información entre los archivos o imágenes adjuntas.")
                            add("Auditar código" to "Revisa el código o documento adjunto buscando mejoras y errores.")
                        }
                        quickChips.forEach { (chipLabel, chipPrompt) ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    if (chipPrompt == "__EDIT_IMAGE__") {
                                        val bmp = state.attachments.firstOrNull { it.bitmap != null }?.bitmap
                                        if (bmp != null) {
                                            onEditImage(bmp)
                                            onSelectMode(WorkspaceMode.IMAGE)
                                        }
                                    } else {
                                        onSubmitPrompt(chipPrompt)
                                    }
                                },
                                shape = CircleShape,
                                label = { Text(chipLabel, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = !artifactStatusMsg.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = artifactStatusMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { artifactStatusMsg = null }) {
                            Text("OK")
                        }
                    }
                }
            }

            // Cozy Floating Liquid Glass Pill Chat Composer
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                border = BorderStroke(
                    width = 1.2.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                ),
                shadowElevation = 6.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                    val isEditingVisualElement = state.mode != WorkspaceMode.IMAGE &&
                        showCodeSubBar &&
                        activeCodeTab != IntegratedCodeTab.CHAT &&
                        !studioState.selectedVisualElement.isNullOrBlank()
                    if (isEditingVisualElement) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Editando visualmente: ${studioState.selectedVisualElement}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onSelectVisualElement(null) },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Quitar selección", modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    TextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        placeholder = {
                            Text(
                                when {
                                    state.mode == WorkspaceMode.IMAGE -> "Cuéntame qué imagen quieres crear..."
                                    isEditingVisualElement -> "¿Qué cambiamos de este elemento?"
                                    showCodeSubBar && activeCodeTab != IntegratedCodeTab.CHAT ->
                                        "Pide cambios en el proyecto o nuevo archivo..."
                                    state.mode == WorkspaceMode.DATA -> "Pega datos o adjunta PDF/CSV/imagen..."
                                    state.mode == WorkspaceMode.CODE -> "¿Qué app React, web, API o APK armamos?"
                                    else -> "Escribe algo por aquí..."
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        maxLines = 4,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { keyEvent ->
                                if (keyEvent.type == KeyEventType.KeyDown &&
                                    (((keyEvent.isCtrlPressed || keyEvent.isMetaPressed) && keyEvent.key == Key.V) ||
                                        keyEvent.key == Key.Paste)
                                ) {
                                    pasteFromSystemClipboard(includeTextFallback = false)
                                } else {
                                    false
                                }
                            }
                            .testTag("prompt_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { docPickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("attach_any_files_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AttachFile,
                                    contentDescription = "Adjuntar todo tipo de archivos sin límite"
                                )
                            }
                            IconButton(
                                onClick = {
                                    mediaPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Image,
                                    contentDescription = "Adjuntar imágenes desde galería"
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (!pasteFromSystemClipboard(includeTextFallback = true)) {
                                        artifactStatusMsg = "No hay ninguna imagen ni texto en el portapapeles."
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("paste_clipboard_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = "Pegar imagen o texto del portapapeles"
                                )
                            }
                            IconButton(
                                onClick = { cameraLauncher.launch(null) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("camera_capture_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PhotoCamera,
                                    contentDescription = "Hacer foto con cámara"
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (isListening) {
                                        voiceManager.stopListening()
                                    } else {
                                        val granted = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            voiceManager.startListening { cmd ->
                                                if (cmd is VoiceIntentCommand.RunPrompt) {
                                                    promptText = cmd.text
                                                }
                                                onVoiceCommand(cmd)
                                            }
                                        } else {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("voice_command_button")
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Outlined.Stop else Icons.Outlined.Mic,
                                    contentDescription = "Comando de voz",
                                    tint = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            var showBuildMenu by remember { mutableStateOf(false) }
                            Box {
                                IconButton(
                                    onClick = { showBuildMenu = true },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("create_package_menu_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FolderZip,
                                        contentDescription = "Crear APK, AAB o ZIP e insertar en el chat"
                                    )
                                }
                                DropdownMenu(
                                    expanded = showBuildMenu,
                                    onDismissRequest = { showBuildMenu = false }
                                ) {
                                    ArtifactFormat.packageFormats.forEach { fmt ->
                                        DropdownMenuItem(
                                            text = { Text("Crear ${fmt.label} e insertar en chat") },
                                            onClick = {
                                                showBuildMenu = false
                                                onBuildArtifactInChat(fmt, null, null)
                                                activeCodeTab = IntegratedCodeTab.CHAT
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        val isEditingInlineCode = state.mode != WorkspaceMode.IMAGE &&
                            showCodeSubBar &&
                            activeCodeTab != IntegratedCodeTab.CHAT
                        Button(
                            onClick = {
                                val text = promptText.trim()
                                if (text.isNotEmpty() || state.attachments.isNotEmpty()) {
                                    if (isEditingInlineCode && text.isNotEmpty()) {
                                        onGenerateCodeWithAi(text)
                                    } else {
                                        onSubmitPrompt(text)
                                    }
                                    promptText = ""
                                }
                            },
                            enabled = (promptText.isNotBlank() || (!isEditingInlineCode && state.attachments.isNotEmpty())) &&
                                !(isEditingInlineCode && studioState.isGeneratingAi),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("send_prompt_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Send,
                                contentDescription = "Enviar a NE><US AI",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    }
                }
            }
        }

        // Drag & Drop Overlay when dragging images/files over the app
        AnimatedVisibility(
            visible = isDragOver,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.widthIn(max = 420.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudUpload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "Suelta tus imágenes o archivos aquí",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Soporta fotos, capturas, documentos, código y texto arrastrado desde otras apps.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    if (showToolsSheet) {
        NexusToolsBottomSheet(
            currentDraft = promptText,
            hasAttachments = state.attachments.isNotEmpty(),
            hasImageAttachment = state.attachments.any { it.isImage } || state.editingBitmap != null,
            hasMessages = state.messages.isNotEmpty(),
            onDismiss = { showToolsSheet = false },
            onRunToolPrompt = { prompt, targetMode ->
                if (targetMode != null && state.mode != targetMode) {
                    onSelectMode(targetMode)
                }
                onSubmitPrompt(prompt)
                promptText = ""
            },
            onFillPromptDraft = { draft ->
                promptText = draft
            },
            onOpenImageStudio = {
                onSelectMode(WorkspaceMode.IMAGE)
            },
            onPickImageForOcr = {
                mediaPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onExportThreadMarkdown = {
                exportMarkdownLauncher.launch("nexus_chat_${System.currentTimeMillis()}.md")
            },
            onShareThread = {
                val md = onGetThreadMarkdown()
                if (md.isNotBlank()) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, md)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Compartir conversación"))
                    }
                }
            }
        )
    }

    if (showCreateSpaceDialog) {
        var spName by remember { mutableStateOf("") }
        var spInstr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateSpaceDialog = false },
            title = { Text("Nuevo Espacio de Trabajo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Agrupa hilos y define instrucciones fijas para este proyecto o tema.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = spName,
                        onValueChange = { spName = it },
                        label = { Text("Nombre del espacio") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = spInstr,
                        onValueChange = { spInstr = it },
                        label = { Text("Instrucciones personalizadas (opcional)") },
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateSpace(spName, spInstr)
                        showCreateSpaceDialog = false
                    },
                    enabled = spName.isNotBlank()
                ) {
                    Text("Crear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateSpaceDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun NexusAvatarBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.size(30.dp),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = "><",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Black,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontSize = 11.sp
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun TypingDotsIndicator() {
    val transition = rememberInfiniteTransition(label = "typing")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(0, 150, 300).forEach { delayMs ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 550, delayMillis = delayMs),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot_$delayMs"
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .alpha(alpha)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface)
            )
        }
    }
}

@Composable
private fun CozyEmptyChatState(
    mode: WorkspaceMode,
    isOnline: Boolean,
    onOpenCodeWorkspace: (() -> Unit)? = null,
    onOpenTools: () -> Unit = {},
    onStarterClick: (String) -> Unit
) {
    val greeting = when (mode) {
        WorkspaceMode.RESEARCH -> "¡Hola! Qué bueno verte por aquí"
        WorkspaceMode.DATA -> "Vamos a explorar tus datos"
        WorkspaceMode.CODE -> "¿Qué programamos juntos hoy?"
        WorkspaceMode.IMAGE -> "¿Qué creamos juntos hoy?"
    }
    val subtitle = if (isOnline) {
        "Escribe, suelta imágenes o archivos aquí, haz una foto o háblame por voz."
    } else {
        "Estás sin conexión: responderé al instante desde tu bóveda local."
    }
    val starters = when (mode) {
        WorkspaceMode.DATA -> listOf(
            "Analiza estos ingresos: Q1 120k, Q2 145k, Q3 138k, Q4 192k y dime qué proyectas",
            "Revisa estas latencias API (12, 14, 15, 89, 13 ms) y detecta anomalías"
        )
        WorkspaceMode.CODE -> listOf(
            "Crea una app React full-stack de tareas con Supabase SQL y estilos CSS",
            "Genera un panel de métricas en React TSX listo para editar elementos visuales",
            "Escríbeme un backend Python FastAPI con endpoint Stripe Checkout + test",
            "Crea una app HTML5 interactiva y empaquétala en APK en este chat"
        )
        WorkspaceMode.RESEARCH, WorkspaceMode.IMAGE -> listOf(
            "Investiga y compara las últimas novedades de Android 16 y Kotlin Multiplatform",
            "Dame una arquitectura paso a paso para app con autenticación y pagos Stripe",
            "Ayúdame a redactar una especificación técnica clara para mi proyecto"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = greeting,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 400.dp)
        )
        Spacer(modifier = Modifier.height(24.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.widthIn(max = 500.dp)
        ) {
            starters.forEach { starter ->
                Surface(
                    onClick = { onStarterClick(starter) },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Chat,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = starter,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            if (onOpenCodeWorkspace != null) {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenCodeWorkspace,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Abrir Editor y Vista Previa ahora")
                }
            }
            OutlinedButton(
                onClick = onOpenTools,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Explorar herramientas (Traducir, OCR, Diagramas, APK...)")
            }
        }
    }
}

@Composable
private fun CozyChatBubble(
    message: DecryptedMessage,
    isSpeaking: Boolean,
    onToggleSpeak: () -> Unit,
    onCopy: () -> Unit,
    onOpenCodeInStudio: (String, String) -> Unit,
    onPreviewCodeInChat: (String, String) -> Unit,
    onPackageCodeInChat: (String, String, ArtifactFormat) -> Unit,
    onSaveArtifact: (ChatArtifactMeta) -> Unit,
    onShareArtifact: (ChatArtifactMeta) -> Unit,
    onAttachArtifact: (ChatArtifactMeta) -> Unit
) {
    val isUser = message.role == "USER"
    val timeText = remember(message.createdAtMillis) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.createdAtMillis))
    }

    if (isUser) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 310.dp),
                shape = RoundedCornerShape(
                    topStart = 22.dp,
                    topEnd = 22.dp,
                    bottomStart = 22.dp,
                    bottomEnd = 6.dp
                ),
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)) {
                    if (message.attachmentNames.isNotEmpty()) {
                        Text(
                            text = "Adjuntos: ${message.attachmentNames.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = timeText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 6.dp)
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            NexusAvatarBadge(modifier = Modifier.padding(top = 4.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Surface(
                    modifier = Modifier.widthIn(max = 560.dp),
                    shape = RoundedCornerShape(
                        topStart = 8.dp,
                        topEnd = 22.dp,
                        bottomStart = 22.dp,
                        bottomEnd = 22.dp
                    ),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        if (message.analysis != null) {
                            StructuredAnalysisCard(analysis = message.analysis)
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        NexusFormattedMessageBody(
                            content = message.content,
                            onOpenCodeInStudio = onOpenCodeInStudio,
                            onPreviewCodeInChat = onPreviewCodeInChat,
                            onPackageCodeInChat = onPackageCodeInChat
                        )
                        if (message.citations.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            CitationsSourcesSection(citations = message.citations)
                        }
                        if (message.artifact != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            ChatArtifactCard(
                                artifact = message.artifact,
                                onSaveCopy = { onSaveArtifact(message.artifact) },
                                onShare = { onShareArtifact(message.artifact) },
                                onAttachToPrompt = { onAttachArtifact(message.artifact) }
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onToggleSpeak,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = if (isSpeaking) "Detener lectura" else "Leer respuesta en voz alta",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copiar respuesta",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = buildString {
                            append(timeText)
                            if (!message.modelUsed.isNullOrBlank()) {
                                append(" · ")
                                append(message.modelUsed)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageStudioContent(
    state: WorkspaceUiState,
    onSelectAspect: (ImageAspectOption) -> Unit,
    onEditImage: (Bitmap?) -> Unit,
    onSaveBitmap: (Bitmap) -> Unit,
    onShareBitmap: (Bitmap, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Estudio de Imagen", style = MaterialTheme.typography.titleMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    ImageAspectOption.entries.forEach { aspect ->
                        FilterChip(
                            selected = state.imageAspect == aspect,
                            onClick = { onSelectAspect(aspect) },
                            shape = CircleShape,
                            border = null,
                            label = { Text("Ratio ${aspect.label}") }
                        )
                    }
                }
            }
        }

        when (val imgState = state.imageState) {
            is ImageStudioUiState.Idle -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "Cuéntame qué imagen quieres crear o adjunta una foto abajo para editarla.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            is ImageStudioUiState.Loading -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Creando imagen en alta resolución...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            is ImageStudioUiState.Success -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Image(
                            bitmap = imgState.bitmap.asImageBitmap(),
                            contentDescription = "Imagen generada: ${imgState.prompt}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium),
                            contentScale = ContentScale.FillWidth
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(imgState.prompt, style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(onClick = { onEditImage(imgState.bitmap) }, shape = CircleShape) {
                                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Editar")
                            }
                            OutlinedButton(onClick = { onSaveBitmap(imgState.bitmap) }, shape = CircleShape) {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Guardar")
                            }
                            Button(onClick = { onShareBitmap(imgState.bitmap, imgState.prompt) }, shape = CircleShape) {
                                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Compartir")
                            }
                        }
                    }
                }
            }
            is ImageStudioUiState.Error -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                ) {
                    Text(
                        text = imgState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        if (state.imageHistory.isNotEmpty()) {
            Text(
                text = "Galería reciente",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                state.imageHistory.forEach { item ->
                    Surface(
                        onClick = { onEditImage(item.bitmap) },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.width(140.dp)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Image(
                                bitmap = item.bitmap.asImageBitmap(),
                                contentDescription = item.prompt,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(110.dp)
                                    .clip(MaterialTheme.shapes.small),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = item.prompt,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
