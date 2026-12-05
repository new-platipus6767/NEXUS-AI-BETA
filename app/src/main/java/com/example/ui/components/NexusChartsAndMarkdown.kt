package com.example.ui.components

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.integrations.ArtifactFormat
import com.example.data.integrations.ChatArtifactMeta
import com.example.data.model.ChartDataPoint
import com.example.data.model.CitationSource
import com.example.data.model.StructuredDataAnalysis
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNexusColors
import kotlin.math.max

@Composable
fun ChatArtifactCard(
    artifact: ChatArtifactMeta,
    onSaveCopy: () -> Unit,
    onShare: () -> Unit,
    onAttachToPrompt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sizeLabel = remember(artifact.sizeBytes) {
        if (artifact.sizeBytes < 1024L) {
            "${artifact.sizeBytes} B"
        } else {
            val kb = artifact.sizeBytes / 1024.0
            if (kb < 1024.0) String.format("%.1f KB", kb) else String.format("%.2f MB", kb / 1024.0)
        }
    }
    val previewBitmap = remember(artifact.format, artifact.filePath) {
        if (artifact.format == ArtifactFormat.PNG) {
            runCatching { BitmapFactory.decodeFile(artifact.filePath) }.getOrNull()
        } else {
            null
        }
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = artifact.fileName,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .clip(MaterialTheme.shapes.medium)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = when (artifact.format) {
                                ArtifactFormat.APK -> Icons.Outlined.Android
                                ArtifactFormat.AAB -> Icons.Outlined.Inventory2
                                ArtifactFormat.ZIP -> Icons.Outlined.FolderZip
                                ArtifactFormat.PNG -> Icons.Outlined.Image
                            },
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(artifact.format.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = artifact.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (artifact.format == ArtifactFormat.PNG) {
                            "$sizeLabel · Imagen PNG"
                        } else {
                            "$sizeLabel · ${artifact.entryCount} archivos · SHA256 ${artifact.sha256.take(10)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = artifact.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onSaveCopy,
                    modifier = Modifier.testTag("artifact_save_btn_${artifact.format.extension}")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Guardar ${artifact.format.label}", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.testTag("artifact_share_btn_${artifact.format.extension}")
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Compartir", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onAttachToPrompt,
                    modifier = Modifier.testTag("artifact_attach_btn_${artifact.format.extension}")
                ) {
                    Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (artifact.format == ArtifactFormat.PNG) "Editar / Usar" else "Analizar",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
fun CitationsSourcesSection(
    citations: List<CitationSource>,
    modifier: Modifier = Modifier
) {
    if (citations.isEmpty()) return
    val context = LocalContext.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Public,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "Fuentes citadas (${citations.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            citations.forEach { source ->
                Surface(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.url)))
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.testTag("citation_chip_${source.index}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "[${source.index}]",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = source.title,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Outlined.OpenInNew,
                            contentDescription = "Abrir fuente ${source.title}",
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StructuredAnalysisCard(
    analysis: StructuredDataAnalysis,
    modifier: Modifier = Modifier
) {
    val nexusColors = LocalNexusColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (analysis.metrics.isNotEmpty()) {
            Text(
                text = "Indicadores en tiempo real",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                analysis.metrics.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { metric ->
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics(mergeDescendants = true) {},
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = metric.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = metric.value,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = metric.trend,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (metric.trend.trim().startsWith("-")) {
                                            nexusColors.error
                                        } else {
                                            nexusColors.success
                                        }
                                    )
                                }
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        if (analysis.chartPoints.isNotEmpty()) {
            NexusDataChart(
                title = analysis.chartTitle,
                points = analysis.chartPoints
            )
        }
    }
}

@Composable
fun NexusDataChart(
    title: String,
    points: List<ChartDataPoint>,
    modifier: Modifier = Modifier
) {
    val nexusColors = LocalNexusColors.current
    val maxVal = remember(points) { max(1.0, points.maxOfOrNull { kotlin.math.abs(it.value) } ?: 1.0) }
    val accessibilitySummary = remember(title, points) {
        "$title: " + points.joinToString(", ") { "${it.label} ${it.value}" }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = accessibilitySummary },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
            ) {
                val gridLines = 4
                for (i in 0..gridLines) {
                    val y = size.height * (i.toFloat() / gridLines)
                    drawLine(
                        color = nexusColors.chartGrid,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                if (points.isEmpty()) return@Canvas
                val slotWidth = size.width / points.size.toFloat()
                val barWidth = (slotWidth * 0.45f).coerceAtLeast(8.dp.toPx())
                val linePath = Path()

                points.forEachIndexed { idx, pt ->
                    val ratio = (pt.value / maxVal).toFloat().coerceIn(0.03f, 1f)
                    val barHeight = size.height * 0.86f * ratio
                    val cx = slotWidth * idx + slotWidth / 2f
                    val topY = size.height - barHeight

                    drawRoundRect(
                        color = nexusColors.chartSecondary.copy(alpha = 0.28f),
                        topLeft = Offset(cx - barWidth / 2f, topY),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )

                    if (idx == 0) linePath.moveTo(cx, topY) else linePath.lineTo(cx, topY)
                }

                drawPath(
                    path = linePath,
                    color = nexusColors.chartPrimary,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )

                points.forEachIndexed { idx, pt ->
                    val ratio = (pt.value / maxVal).toFloat().coerceIn(0.03f, 1f)
                    val barHeight = size.height * 0.86f * ratio
                    val cx = slotWidth * idx + slotWidth / 2f
                    val topY = size.height - barHeight
                    drawCircle(
                        color = nexusColors.chartPrimary,
                        radius = 4.dp.toPx(),
                        center = Offset(cx, topY)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                points.take(6).forEach { pt ->
                    Text(
                        text = pt.label.take(7),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private sealed interface MessageSegment {
    data class TextBlock(val text: String) : MessageSegment
    data class CodeBlock(val language: String, val code: String) : MessageSegment
}

@Composable
fun NexusFormattedMessageBody(
    content: String,
    onOpenCodeInStudio: (code: String, language: String) -> Unit,
    modifier: Modifier = Modifier,
    enableCodeHighlight: Boolean = true,
    onPreviewCodeInChat: ((code: String, language: String) -> Unit)? = null,
    onPackageCodeInChat: ((code: String, language: String, format: ArtifactFormat) -> Unit)? = null
) {
    val segments = remember(content) { parseMarkdownSegments(content) }
    val clipboard = LocalClipboardManager.current
    val nexusColors = LocalNexusColors.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        segments.forEach { segment ->
            when (segment) {
                is MessageSegment.TextBlock -> {
                    val lines = segment.text.lines()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        lines.forEach { rawLine ->
                            val line = rawLine.trimEnd()
                            when {
                                line.startsWith("### ") -> {
                                    Text(
                                        text = line.removePrefix("### ").trim(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .padding(top = 6.dp)
                                            .semantics { heading() }
                                    )
                                }
                                line.startsWith("## ") -> {
                                    Text(
                                        text = line.removePrefix("## ").trim(),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .padding(top = 8.dp)
                                            .semantics { heading() }
                                    )
                                }
                                line.startsWith("# ") -> {
                                    Text(
                                        text = line.removePrefix("# ").trim(),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .padding(top = 8.dp)
                                            .semantics { heading() }
                                    )
                                }
                                line.isNotBlank() -> {
                                    Text(
                                        text = formatInlineBold(line),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
                is MessageSegment.CodeBlock -> {
                    val colonParts = segment.language.split(":", limit = 2)
                    val cleanLang = colonParts[0].trim().ifBlank { "código" }
                    val filePathBadge = colonParts.getOrNull(1)?.trim().orEmpty()
                    val headerText = if (filePathBadge.isNotBlank()) {
                        "$filePathBadge · ${cleanLang.uppercase()}"
                    } else {
                        cleanLang.uppercase()
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = nexusColors.codeBackground,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = headerText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (onPreviewCodeInChat != null) {
                                        TextButton(
                                            onClick = {
                                                onPreviewCodeInChat(segment.code, cleanLang)
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("preview_code_in_chat_btn")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("Preview", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            onOpenCodeInStudio(segment.code, cleanLang)
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("open_code_in_studio_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Code,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Editor", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (onPackageCodeInChat != null) {
                                        var showPackMenu by remember { mutableStateOf(false) }
                                        Box {
                                            IconButton(
                                                onClick = { showPackMenu = true },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("package_code_block_btn")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.FolderZip,
                                                    contentDescription = "Crear APK, AAB o ZIP de este código",
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showPackMenu,
                                                onDismissRequest = { showPackMenu = false }
                                            ) {
                                                ArtifactFormat.packageFormats.forEach { fmt ->
                                                    DropdownMenuItem(
                                                        text = { Text("Crear ${fmt.label} e insertar") },
                                                        onClick = {
                                                            showPackMenu = false
                                                            onPackageCodeInChat(segment.code, cleanLang, fmt)
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    IconButton(
                                        onClick = { clipboard.setText(AnnotatedString(segment.code)) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "Copiar bloque de código",
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            ) {
                                if (enableCodeHighlight) {
                                    Text(
                                        text = highlightCodeAnnotated(segment.code, nexusColors),
                                        style = TextStyle(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp
                                        )
                                    )
                                } else {
                                    Text(
                                        text = segment.code,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = TextStyle(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SyntaxHighlightedCodeEditor(
    code: String,
    onCodeChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val nexusColors = LocalNexusColors.current
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()
    val lineCount = remember(code) { code.lines().size.coerceAtLeast(1) }

    val visualTransformation = remember(nexusColors) {
        VisualTransformation { text ->
            TransformedText(
                highlightCodeAnnotated(text.text, nexusColors),
                OffsetMapping.Identity
            )
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(nexusColors.codeBackground, RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            .verticalScroll(verticalScroll)
            .padding(vertical = 12.dp)
    ) {
        // Line numbers gutter
        Column(
            modifier = Modifier
                .padding(start = 10.dp, end = 8.dp)
                .semantics { contentDescription = "Números de línea del editor" },
            horizontalAlignment = Alignment.End
        ) {
            for (i in 1..lineCount) {
                Text(
                    text = i.toString(),
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                )
            }
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .height((lineCount * 20).dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )

        BasicTextField(
            value = code,
            onValueChange = onCodeChange,
            visualTransformation = visualTransformation,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            textStyle = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurface
            ),
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(horizontalScroll)
                .padding(horizontal = 12.dp)
                .testTag("realtime_code_editor_field")
        )
    }
}

private fun parseMarkdownSegments(input: String): List<MessageSegment> {
    val result = mutableListOf<MessageSegment>()
    val lines = input.lines()
    val textBuf = StringBuilder()
    val codeBuf = StringBuilder()
    var inCode = false
    var currentLang = ""

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                if (textBuf.isNotBlank()) {
                    result.add(MessageSegment.TextBlock(textBuf.toString().trimEnd()))
                    textBuf.clear()
                }
                currentLang = trimmed.removePrefix("```").trim()
                inCode = true
            } else {
                result.add(MessageSegment.CodeBlock(currentLang, codeBuf.toString().trimEnd()))
                codeBuf.clear()
                currentLang = ""
                inCode = false
            }
        } else if (inCode) {
            codeBuf.appendLine(line)
        } else {
            textBuf.appendLine(line)
        }
    }

    if (inCode && codeBuf.isNotBlank()) {
        result.add(MessageSegment.CodeBlock(currentLang, codeBuf.toString().trimEnd()))
    } else if (textBuf.isNotBlank()) {
        result.add(MessageSegment.TextBlock(textBuf.toString().trimEnd()))
    }
    return result
}

private fun formatInlineBold(line: String): AnnotatedString {
    val parts = line.split("**")
    return buildAnnotatedString {
        parts.forEachIndexed { index, part ->
            if (index % 2 == 1) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(part)
                pop()
            } else {
                append(part)
            }
        }
    }
}

private val CODE_KEYWORDS = Regex(
    "\\b(fun|val|var|class|interface|object|return|if|else|for|while|when|import|package|const|let|function|async|await|export|default|from|def|true|false|null|public|private|suspend|data|override)\\b"
)
private val CODE_STRINGS = Regex("(\"[^\"\\n]*\"|'[^'\\n]*'|`[^`\\n]*`)")
private val CODE_COMMENTS = Regex("(//[^\\n]*|#[^\\n]*|/\\*[\\s\\S]*?\\*/|<!--[^>]*-->)")
private val CODE_NUMBERS = Regex("\\b\\d+(\\.\\d+)?\\b")

fun highlightCodeAnnotated(
    code: String,
    nexusColors: com.example.ui.theme.NexusSemanticColors
): AnnotatedString {
    return buildAnnotatedString {
        append(code)
        CODE_KEYWORDS.findAll(code).forEach { match ->
            addStyle(
                SpanStyle(color = nexusColors.codeKeyword, fontWeight = FontWeight.Bold),
                match.range.first,
                match.range.last + 1
            )
        }
        CODE_NUMBERS.findAll(code).forEach { match ->
            addStyle(
                SpanStyle(color = nexusColors.codeNumber, fontWeight = FontWeight.Medium),
                match.range.first,
                match.range.last + 1
            )
        }
        CODE_STRINGS.findAll(code).forEach { match ->
            addStyle(
                SpanStyle(color = nexusColors.codeString),
                match.range.first,
                match.range.last + 1
            )
        }
        CODE_COMMENTS.findAll(code).forEach { match ->
            addStyle(
                SpanStyle(color = nexusColors.codeComment),
                match.range.first,
                match.range.last + 1
            )
        }
    }
}
