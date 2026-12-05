package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.credentials.CredentialManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.ai.AiModelOption
import com.example.security.TotpManager
import com.example.ui.theme.AccentTheme
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNexusColors
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.SecurityUiState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecurityAndIntegrationsScreen(
    state: SecurityUiState,
    userEmail: String,
    isCloudAuthenticated: Boolean = true,
    isOnline: Boolean = true,
    forcedOffline: Boolean = false,
    onToggleForcedOffline: (Boolean) -> Unit = {},
    onSetupE2eePassphrase: (String) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onEnableTwoFactor: (secret: String, code: String) -> Unit,
    onDisableTwoFactor: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onHighContrastChange: (Boolean) -> Unit,
    onPushPreferencesChange: (enabled: Boolean, sec: Boolean, deploy: Boolean, sync: Boolean) -> Unit,
    onTestPushNotification: () -> Unit,
    onSaveGitHubConfig: (token: String?, defaultRepo: String) -> Unit,
    onSaveVercelConfig: (token: String?, defaultProject: String) -> Unit,
    onSaveSlackWebhook: (webhook: String) -> Unit,
    onTestSlackAlert: () -> Unit,
    onAcknowledgeAlert: (String) -> Unit,
    onClearMessages: () -> Unit,
    onSignOut: () -> Unit,
    onAccentThemeChange: (AccentTheme) -> Unit = {},
    onSelectedModelChange: (AiModelOption) -> Unit = {},
    onSaveExternalAiKey: (provider: String, key: String) -> Unit = { _, _ -> },
    onSaveSupabaseConfig: (url: String, anonKey: String?) -> Unit = { _, _ -> },
    onTestSupabase: (url: String, anonKey: String?) -> Unit = { _, _ -> },
    onTestStripe: (key: String?) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val nexusColors = LocalNexusColors.current

    var e2eePassphrase by remember { mutableStateOf("") }
    var pendingTotpSecret by remember { mutableStateOf(TotpManager.generateBase32Secret()) }
    var totpVerifyCode by remember { mutableStateOf("") }
    var liveTotpPreview by remember { mutableStateOf(TotpManager.generateCode(pendingTotpSecret)) }
    var secondsLeft by remember { mutableStateOf(TotpManager.secondsRemainingInWindow()) }

    var githubTokenInput by remember { mutableStateOf("") }
    var githubRepoInput by remember(state.localPrefs.githubDefaultRepo) {
        mutableStateOf(state.localPrefs.githubDefaultRepo)
    }
    var vercelTokenInput by remember { mutableStateOf("") }
    var vercelProjectInput by remember(state.localPrefs.vercelDefaultProject) {
        mutableStateOf(state.localPrefs.vercelDefaultProject)
    }
    var slackWebhookInput by remember { mutableStateOf("") }

    var perplexityKeyInput by remember { mutableStateOf("") }
    var openAiKeyInput by remember { mutableStateOf("") }
    var anthropicKeyInput by remember { mutableStateOf("") }
    var aiStudioKeyInput by remember { mutableStateOf("") }
    var customGeminiKeyInput by remember { mutableStateOf("") }
    var googleLinkError by remember { mutableStateOf<String?>(null) }
    var isLinkingGoogle by remember { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var supabaseUrlInput by remember(state.localPrefs.supabaseUrl) {
        mutableStateOf(state.localPrefs.supabaseUrl)
    }
    var supabaseKeyInput by remember { mutableStateOf("") }
    var stripeKeyInput by remember { mutableStateOf("") }

    var notificationPermissionGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationPermissionGranted = granted
    }

    LaunchedEffect(pendingTotpSecret) {
        while (true) {
            liveTotpPreview = TotpManager.generateCode(pendingTotpSecret)
            secondsLeft = TotpManager.secondsRemainingInWindow()
            delay(1000L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.statusMessage.isNullOrBlank()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = nexusColors.success.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, nexusColors.success),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(state.statusMessage, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = onClearMessages) { Text("OK") }
                        }
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                state.errorMessage,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onClearMessages) { Text("Cerrar") }
                        }
                    }
                }
            }

            // 0. General Settings, Account & Offline Mode
            item {
                SectionCard(
                    icon = Icons.Outlined.Settings,
                    title = "Ajustes Generales"
                ) {
                    Text(
                        text = if (isCloudAuthenticated) {
                            "Cuenta Google conectada: $userEmail · Tus claves API de Gemini/AI Studio e historial se guardan en tu cuenta."
                        } else {
                            "Modo Developer activo · Inicia sesión con Google para guardar tus API Keys de Gemini/AI Studio en tu cuenta."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!isCloudAuthenticated) {
                        if (!googleLinkError.isNullOrBlank()) {
                            Text(
                                text = googleLinkError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Button(
                            onClick = {
                                googleLinkError = null
                                isLinkingGoogle = true
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    onAuthSuccess = { isLinkingGoogle = false },
                                    onAuthError = { err ->
                                        isLinkingGoogle = false
                                        googleLinkError = err
                                    },
                                    scope = settingsScope,
                                    onAuthCancelled = { isLinkingGoogle = false }
                                )
                            },
                            enabled = !isLinkingGoogle,
                            modifier = Modifier.testTag("settings_connect_google_button")
                        ) {
                            Text(if (isLinkingGoogle) "Conectando con Google..." else "Conectar cuenta de Google")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.CloudOff, contentDescription = null)
                            Column {
                                Text("Modo Sin Conexión", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (isOnline) {
                                        "Trabaja en local usando solo tu bóveda Room."
                                    } else {
                                        "Sin conexión: usando bóveda local cifrada."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = forcedOffline,
                            onCheckedChange = onToggleForcedOffline,
                            modifier = Modifier.testTag("settings_offline_switch")
                        )
                    }
                }
            }

            // 1. Accessibility & Visual Contrast Section
            item {
                SectionCard(
                    icon = Icons.Outlined.AccessibilityNew,
                    title = "Accesibilidad, Contraste y Tamaño de Letra"
                ) {
                    Text(
                        "Tema de alto contraste (Modo Oscuro Negro/Blanco o Claro Blanco/Negro)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.localPrefs.themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = {
                                    Text(
                                        when (mode) {
                                            ThemeMode.SYSTEM -> "Sistema"
                                            ThemeMode.DARK -> "Oscuro"
                                            ThemeMode.LIGHT -> "Claro"
                                        }
                                    )
                                },
                                modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Paleta de Color (Rosa, Azul, Esmeralda, Violeta, Ámbar o Clásico)",
                        style = MaterialTheme.typography.titleSmall
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AccentTheme.entries.forEach { accent ->
                            FilterChip(
                                selected = state.localPrefs.accentTheme == accent,
                                onClick = { onAccentThemeChange(accent) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .background(Color(accent.swatchHex), CircleShape)
                                    )
                                },
                                label = { Text(accent.label) },
                                modifier = Modifier.testTag("accent_chip_${accent.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Contraste Máximo (AAA)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Refuerza bordes y textos secundarios para máxima legibilidad.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.localPrefs.highContrastMode,
                            onCheckedChange = onHighContrastChange
                        )
                    }

                    val pct = (state.localPrefs.fontScale * 100).roundToInt()
                    Text("Tamaño de letra: $pct%", style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = state.localPrefs.fontScale,
                        onValueChange = onFontScaleChange,
                        valueRange = 0.85f..1.75f,
                        steps = 5,
                        modifier = Modifier.testTag("font_scale_slider")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.85f to "Pequeño", 1.0f to "Normal", 1.25f to "Grande", 1.5f to "XL").forEach { (scale, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(state.localPrefs.fontScale - scale) < 0.05f,
                                onClick = { onFontScaleChange(scale) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            // 2. E2EE Vault & Biometric Lock
            item {
                SectionCard(
                    icon = Icons.Outlined.Key,
                    title = "Cifrado de Extremo a Extremo (AES-256-GCM)"
                ) {
                    val e2eeEnabled = state.profile?.e2eeEnabled == true
                    Text(
                        text = if (e2eeEnabled) {
                            "Activo · Huella criptográfica: ${state.vaultFingerprint.ifBlank { "Bloqueada" }}"
                        } else {
                            "Configura una frase clave personal para cifrar tus chats y código antes de subirlos a Firebase."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = e2eePassphrase,
                        onValueChange = { e2eePassphrase = it },
                        label = { Text(if (e2eeEnabled) "Nueva frase clave E2EE" else "Crear frase clave E2EE (mín. 6)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onSetupE2eePassphrase(e2eePassphrase)
                            e2eePassphrase = ""
                        },
                        enabled = e2eePassphrase.length >= 6 && !state.isBusy,
                        modifier = Modifier.testTag("save_e2ee_button")
                    ) {
                        Text(if (e2eeEnabled) "Rotar Clave E2EE" else "Activar Cifrado E2EE")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Fingerprint, contentDescription = null)
                            Column {
                                Text("Inicio de Sesión Biométrico", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Exige huella, rostro o PIN al abrir la app.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = state.profile?.biometricLockEnabled == true,
                            onCheckedChange = onToggleBiometric,
                            modifier = Modifier.testTag("biometric_lock_switch")
                        )
                    }
                }
            }

            // 3. Two-Factor Authentication (TOTP)
            item {
                SectionCard(
                    icon = Icons.Outlined.Shield,
                    title = "Autenticación de Dos Factores (2FA TOTP)"
                ) {
                    val is2fa = state.profile?.twoFactorEnabled == true
                    if (is2fa) {
                        Text(
                            "2FA TOTP activo en tu cuenta ($userEmail).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = nexusColors.success
                        )
                        OutlinedButton(onClick = onDisableTwoFactor) {
                            Text("Desactivar 2FA")
                        }
                    } else {
                        Text(
                            "Copia esta clave en Google Authenticator o Authy e introduce el código de 6 dígitos para activar 2FA:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = nexusColors.codeBackground,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Secreto Base32:", style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        pendingTotpSecret,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                                    )
                                    Text(
                                        "Código actual (${secondsLeft}s): $liveTotpPreview",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(pendingTotpSecret)) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copiar secreto 2FA")
                                }
                            }
                        }
                        OutlinedTextField(
                            value = totpVerifyCode,
                            onValueChange = { if (it.length <= 6) totpVerifyCode = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Código 2FA de verificación (6 dígitos)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onEnableTwoFactor(pendingTotpSecret, totpVerifyCode)
                                totpVerifyCode = ""
                            },
                            enabled = totpVerifyCode.length == 6 && !state.isBusy,
                            modifier = Modifier.testTag("enable_2fa_button")
                        ) {
                            Text("Verificar y Activar 2FA")
                        }
                    }
                }
            }

            // 4. DevOps Integrations: GitHub, Vercel, Slack
            item {
                SectionCard(
                    icon = Icons.Outlined.CloudUpload,
                    title = "Integraciones DevOps (GitHub, Vercel y Slack)"
                ) {
                    Text(
                        "Tus tokens se almacenan cifrados localmente mediante Android Keystore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = githubTokenInput,
                        onValueChange = { githubTokenInput = it },
                        label = {
                            Text(if (state.localPrefs.hasGitHubToken) "GitHub Token (Configurado · actualizar)" else "GitHub Personal Access Token")
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = githubRepoInput,
                        onValueChange = { githubRepoInput = it },
                        label = { Text("Repositorio GitHub por defecto (usuario/repo)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            onSaveGitHubConfig(githubTokenInput.ifBlank { null }, githubRepoInput)
                            githubTokenInput = ""
                        }
                    ) {
                        Text("Guardar GitHub")
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = vercelTokenInput,
                        onValueChange = { vercelTokenInput = it },
                        label = {
                            Text(if (state.localPrefs.hasVercelToken) "Vercel Token (Configurado · actualizar)" else "Vercel API Token")
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = vercelProjectInput,
                        onValueChange = { vercelProjectInput = it },
                        label = { Text("Proyecto Vercel por defecto") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            onSaveVercelConfig(vercelTokenInput.ifBlank { null }, vercelProjectInput)
                            vercelTokenInput = ""
                        }
                    ) {
                        Text("Guardar Vercel")
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = slackWebhookInput,
                        onValueChange = { slackWebhookInput = it },
                        label = {
                            Text(if (state.localPrefs.hasSlackWebhook) "Slack Webhook HTTPS (Configurado · actualizar)" else "Slack Incoming Webhook URL (https://hooks.slack.com/...)")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (slackWebhookInput.isNotBlank()) {
                                    onSaveSlackWebhook(slackWebhookInput)
                                    slackWebhookInput = ""
                                }
                            },
                            enabled = slackWebhookInput.isNotBlank()
                        ) {
                            Text("Guardar Slack")
                        }
                        Button(
                            onClick = onTestSlackAlert,
                            enabled = state.localPrefs.hasSlackWebhook && !state.isBusy
                        ) {
                            Text("Probar Slack")
                        }
                    }
                }
            }

            // 4B. Modelos IA y APIs Externas (Sonar, GPT, Claude, Supabase, Stripe)
            item {
                val activeModel = AiModelOption.fromId(state.localPrefs.selectedModelId)
                SectionCard(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Modelos IA y APIs Externas (Sonar, GPT, Claude, Supabase, Stripe)"
                ) {
                    Text(
                        text = "Selecciona el motor de IA activo y conecta APIs reales cifradas en Keystore. Cuando generes apps full-stack, la IA utilizará tus credenciales reales de Supabase o Stripe si están configuradas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AiModelOption.entries.forEach { model ->
                            FilterChip(
                                selected = activeModel == model,
                                onClick = { onSelectedModelChange(model) },
                                label = {
                                    val badgeSuffix = model.badge?.let { " [$it]" } ?: ""
                                    Text("${model.shortLabel}$badgeSuffix")
                                },
                                modifier = Modifier.testTag("settings_model_chip_${model.name.lowercase()}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = perplexityKeyInput,
                        onValueChange = { perplexityKeyInput = it },
                        label = {
                            Text(
                                if (state.localPrefs.hasPerplexityKey) {
                                    "Perplexity Sonar API Key (Configurada · actualizar)"
                                } else {
                                    "Perplexity Sonar API Key (pplx-...)"
                                }
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            if (perplexityKeyInput.isNotBlank()) {
                                onSaveExternalAiKey("perplexity", perplexityKeyInput.trim())
                                perplexityKeyInput = ""
                            }
                        },
                        enabled = perplexityKeyInput.isNotBlank()
                    ) {
                        Text("Guardar Perplexity Sonar")
                    }

                    OutlinedTextField(
                        value = openAiKeyInput,
                        onValueChange = { openAiKeyInput = it },
                        label = {
                            Text(
                                if (state.localPrefs.hasOpenAiKey) {
                                    "OpenAI API Key (Configurada · actualizar)"
                                } else {
                                    "OpenAI GPT-4.1 API Key (sk-...)"
                                }
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            if (openAiKeyInput.isNotBlank()) {
                                onSaveExternalAiKey("openai", openAiKeyInput.trim())
                                openAiKeyInput = ""
                            }
                        },
                        enabled = openAiKeyInput.isNotBlank()
                    ) {
                        Text("Guardar OpenAI GPT")
                    }

                    OutlinedTextField(
                        value = anthropicKeyInput,
                        onValueChange = { anthropicKeyInput = it },
                        label = {
                            Text(
                                if (state.localPrefs.hasAnthropicKey) {
                                    "Anthropic Claude API Key (Configurada · actualizar)"
                                } else {
                                    "Anthropic Claude Sonnet 4 Key (sk-ant-...)"
                                }
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            if (anthropicKeyInput.isNotBlank()) {
                                onSaveExternalAiKey("anthropic", anthropicKeyInput.trim())
                                anthropicKeyInput = ""
                            }
                        },
                        enabled = anthropicKeyInput.isNotBlank()
                    ) {
                        Text("Guardar Anthropic Claude")
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isCloudAuthenticated) {
                            "Claves Gemini y Google AI Studio (se guardan en tu cuenta: $userEmail)"
                        } else {
                            "Claves Gemini y Google AI Studio (conecta Google arriba para guardarlas en tu cuenta)"
                        },
                        style = MaterialTheme.typography.titleSmall
                    )

                    OutlinedTextField(
                        value = aiStudioKeyInput,
                        onValueChange = { aiStudioKeyInput = it },
                        label = {
                            Text(
                                if (state.localPrefs.hasAiStudioKey) {
                                    if (isCloudAuthenticated) {
                                        "Google AI Studio API Key (Guardada en cuenta · actualizar)"
                                    } else {
                                        "Google AI Studio API Key (Guardada · actualizar)"
                                    }
                                } else {
                                    "API Key de Google AI Studio (AIzaSy...)"
                                }
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_studio_api_key_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (aiStudioKeyInput.isNotBlank()) {
                                    onSaveExternalAiKey("ai_studio", aiStudioKeyInput.trim())
                                    aiStudioKeyInput = ""
                                }
                            },
                            enabled = aiStudioKeyInput.isNotBlank(),
                            modifier = Modifier.testTag("save_ai_studio_key_button")
                        ) {
                            Text(if (isCloudAuthenticated) "Guardar en Google" else "Guardar AI Studio")
                        }
                        if (state.localPrefs.hasAiStudioKey) {
                            TextButton(onClick = { onSaveExternalAiKey("ai_studio", "") }) {
                                Text("Borrar AI Studio")
                            }
                        }
                    }

                    OutlinedTextField(
                        value = customGeminiKeyInput,
                        onValueChange = { customGeminiKeyInput = it },
                        label = {
                            Text(
                                if (state.localPrefs.hasCustomGeminiKey) {
                                    if (isCloudAuthenticated) {
                                        "Gemini API Key (Guardada en cuenta · actualizar)"
                                    } else {
                                        "Gemini API Key (Guardada · actualizar)"
                                    }
                                } else {
                                    "API Key de Gemini / Google Cloud (AIzaSy...)"
                                }
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gemini_custom_api_key_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (customGeminiKeyInput.isNotBlank()) {
                                    onSaveExternalAiKey("gemini_custom", customGeminiKeyInput.trim())
                                    customGeminiKeyInput = ""
                                }
                            },
                            enabled = customGeminiKeyInput.isNotBlank(),
                            modifier = Modifier.testTag("save_gemini_custom_key_button")
                        ) {
                            Text(if (isCloudAuthenticated) "Guardar en Google" else "Guardar Gemini Key")
                        }
                        if (state.localPrefs.hasCustomGeminiKey) {
                            TextButton(onClick = { onSaveExternalAiKey("gemini_custom", "") }) {
                                Text("Borrar Gemini Key")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Base de datos y Auth nativa (Supabase)", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = supabaseUrlInput,
                        onValueChange = { supabaseUrlInput = it },
                        label = { Text("Supabase Project URL (https://xxx.supabase.co)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = supabaseKeyInput,
                        onValueChange = { supabaseKeyInput = it },
                        label = {
                            Text(
                                if (state.localPrefs.hasSupabaseKey) {
                                    "Supabase Anon Key (Configurada · actualizar)"
                                } else {
                                    "Supabase Anon / Publishable Key"
                                }
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onSaveSupabaseConfig(supabaseUrlInput.trim(), supabaseKeyInput.ifBlank { null })
                                supabaseKeyInput = ""
                            },
                            enabled = supabaseUrlInput.isNotBlank()
                        ) {
                            Text("Guardar Supabase")
                        }
                        Button(
                            onClick = {
                                onTestSupabase(supabaseUrlInput.trim(), supabaseKeyInput.ifBlank { null })
                                supabaseKeyInput = ""
                            },
                            enabled = (supabaseUrlInput.isNotBlank() || state.localPrefs.supabaseUrl.isNotBlank()) && !state.isBusy
                        ) {
                            Text("Probar conexión")
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Pagos en apps generadas (Stripe)", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = stripeKeyInput,
                        onValueChange = { stripeKeyInput = it },
                        label = {
                            Text(
                                if (state.localPrefs.hasStripeKey) {
                                    "Stripe API Key (Configurada · actualizar)"
                                } else {
                                    "Stripe Key (pk_live / pk_test / sk_...)"
                                }
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (stripeKeyInput.isNotBlank()) {
                                    onSaveExternalAiKey("stripe", stripeKeyInput.trim())
                                    stripeKeyInput = ""
                                }
                            },
                            enabled = stripeKeyInput.isNotBlank()
                        ) {
                            Text("Guardar Stripe")
                        }
                        Button(
                            onClick = {
                                onTestStripe(stripeKeyInput.ifBlank { null })
                                stripeKeyInput = ""
                            },
                            enabled = (stripeKeyInput.isNotBlank() || state.localPrefs.hasStripeKey) && !state.isBusy
                        ) {
                            Text("Verificar Stripe")
                        }
                    }
                }
            }

            // 5. Custom Push Notifications & Alerts Feed
            item {
                SectionCard(
                    icon = Icons.Outlined.NotificationsActive,
                    title = "Notificaciones Push Críticas"
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationPermissionGranted) {
                        Button(onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Conceder Permiso de Notificaciones")
                        }
                    }
                    val p = state.localPrefs
                    AlertToggleRow("Alertas Push Activas", p.pushAlertsEnabled) {
                        onPushPreferencesChange(it, p.alertOnSecurity, p.alertOnDeploy, p.alertOnSync)
                    }
                    AlertToggleRow("Eventos de Seguridad (2FA, E2EE, Biometría)", p.alertOnSecurity) {
                        onPushPreferencesChange(p.pushAlertsEnabled, it, p.alertOnDeploy, p.alertOnSync)
                    }
                    AlertToggleRow("Despliegues Vercel, GitHub y Slack", p.alertOnDeploy) {
                        onPushPreferencesChange(p.pushAlertsEnabled, p.alertOnSecurity, it, p.alertOnSync)
                    }
                    OutlinedButton(onClick = onTestPushNotification) {
                        Text("Probar Alerta Crítica del Sistema")
                    }
                }
            }

            if (state.alerts.isNotEmpty()) {
                item {
                    Text(
                        text = "Registro de Alertas Críticas (${state.alerts.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                items(state.alerts, key = { it.id }) { alert ->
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
                                    text = "${alert.category} · ${alert.severity}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(alert.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    alert.encryptedMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                if (!alert.externalUrl.isNullOrBlank()) {
                                    IconButton(
                                        onClick = {
                                            val url = alert.externalUrl
                                            if (url.startsWith("https://", ignoreCase = true)) {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Outlined.OpenInBrowser, contentDescription = "Abrir enlace de alerta")
                                    }
                                }
                                if (!alert.acknowledged) {
                                    TextButton(onClick = { onAcknowledgeAlert(alert.id) }) {
                                        Text("Marcar leída")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (isCloudAuthenticated) {
                            "Cerrar sesión ($userEmail)"
                        } else {
                            "Salir del Modo Developer"
                        }
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
            }
            content()
        }
    }
}

@Composable
private fun AlertToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
