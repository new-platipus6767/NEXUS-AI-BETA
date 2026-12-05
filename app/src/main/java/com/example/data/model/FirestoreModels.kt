package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class WorkspaceMode(val label: String) {
    RESEARCH("Chat"),
    DATA("Datos"),
    IMAGE("Imágenes"),
    CODE("Código")
}

enum class AlertCategory(val label: String) {
    SECURITY("Seguridad"),
    GITHUB("GitHub"),
    VERCEL("Vercel"),
    SLACK("Slack"),
    SYNC("Sincronización"),
    SYSTEM("Sistema")
}

enum class AlertSeverity {
    INFO, SUCCESS, WARNING, CRITICAL
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val twoFactorEnabled: Boolean = false,
    val totpSecretCiphertext: String? = null,
    val biometricLockEnabled: Boolean = false,
    val e2eeEnabled: Boolean = false,
    val e2eeSalt: String? = null,
    val e2eeVerifier: String? = null,
    val themeMode: String = "DARK",
    val fontScale: Double = 1.0,
    val pushAlertsEnabled: Boolean = true,
    val highContrastMode: Boolean = true,
    val geminiApiKey: String? = null,
    val aiStudioApiKey: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AiThread(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val mode: String = WorkspaceMode.RESEARCH.name,
    val modelName: String = "gemini-3.8-flash",
    val encryptedPreview: String? = null,
    val e2eeProtected: Boolean = false,
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ThreadMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val threadId: String = "",
    val role: String = "USER",
    val encryptedContent: String = "",
    val encryptedMetricsJson: String? = null,
    val attachmentNames: List<String>? = null,
    val modelUsed: String? = null,
    val e2eeProtected: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CodeProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val language: String = "html",
    val encryptedCode: String = "",
    val e2eeProtected: Boolean = false,
    val currentVersion: Long = 1L,
    val githubRepo: String? = null,
    val vercelProjectName: String? = null,
    val vercelDeployUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CodeRevision(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val versionNumber: Long = 1L,
    val versionTag: String = "v1.0.0",
    val commitMessage: String = "",
    val encryptedCode: String = "",
    val e2eeProtected: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SystemAlert(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = AlertCategory.SYSTEM.name,
    val severity: String = AlertSeverity.INFO.name,
    val title: String = "",
    val encryptedMessage: String = "",
    val externalUrl: String? = null,
    val acknowledged: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class ChartDataPoint(
    val label: String,
    val value: Double
)

data class DataMetricItem(
    val name: String,
    val value: String,
    val trend: String
)

data class StructuredDataAnalysis(
    val summary: String,
    val metrics: List<DataMetricItem>,
    val chartTitle: String,
    val chartPoints: List<ChartDataPoint>,
    val recommendations: List<String>
)
