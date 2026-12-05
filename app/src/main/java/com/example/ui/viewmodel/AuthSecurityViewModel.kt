package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import com.example.data.integrations.DevOpsIntegrationsRepository
import com.example.data.integrations.ExternalApisRepository
import com.example.data.integrations.SystemNotificationHelper
import com.example.data.local.LocalSecurityPrefsSnapshot
import com.example.data.local.LocalVaultPrefs
import com.example.data.model.AlertCategory
import com.example.data.model.AlertSeverity
import com.example.data.model.SystemAlert
import com.example.data.model.UserProfile
import com.example.data.remote.NexusFirestoreRepository
import com.example.security.CryptoManager
import com.example.security.TotpManager
import com.example.ui.theme.AccentTheme
import com.example.ui.theme.ThemeMode
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.util.UUID
import javax.crypto.SecretKey

data class SecurityUiState(
    val profile: UserProfile? = null,
    val localPrefs: LocalSecurityPrefsSnapshot = LocalSecurityPrefsSnapshot(),
    val alerts: List<SystemAlert> = emptyList(),
    val isProfileLoaded: Boolean = false,
    val vaultUnlocked: Boolean = false,
    val vaultFingerprint: String = "",
    val biometricPassed: Boolean = false,
    val twoFactorPassed: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isBusy: Boolean = false
) {
    val requiresBiometricGate: Boolean
        get() = (profile?.biometricLockEnabled == true) && !biometricPassed

    val requiresTwoFactorGate: Boolean
        get() = (profile?.twoFactorEnabled == true) && !twoFactorPassed

    val requiresVaultPassphraseGate: Boolean
        get() = (profile?.e2eeEnabled == true) && !vaultUnlocked
}

class AuthSecurityViewModel(
    private val appContext: Context,
    private val currentUserId: String,
    private val displayName: String,
    private val email: String?,
    private val isCloudAuthenticated: Boolean,
    private val firestoreRepo: NexusFirestoreRepository,
    private val localPrefs: LocalVaultPrefs,
    private val devOpsRepo: DevOpsIntegrationsRepository,
    private val externalApisRepo: ExternalApisRepository = ExternalApisRepository()
) : ViewModel() {

    private val _vaultKey = MutableStateFlow<SecretKey?>(null)
    val vaultKey: StateFlow<SecretKey?> = _vaultKey.asStateFlow()

    private val _biometricPassed = MutableStateFlow(false)
    private val _twoFactorPassed = MutableStateFlow(false)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _isBusy = MutableStateFlow(false)

    private val _localDevProfile = MutableStateFlow(
        UserProfile(
            userId = currentUserId,
            displayName = displayName,
            email = email ?: "Modo Developer"
        )
    )
    private val _localDevAlerts = MutableStateFlow<List<SystemAlert>>(emptyList())

    private val profileFlow = if (isCloudAuthenticated) {
        firestoreRepo.observeUserProfile()
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing profile", fsErr ?: error)
                _errorMessage.value = fsErr?.localizedMessage ?: error.localizedMessage
                emit(null)
            }
    } else {
        _localDevProfile
    }

    private val alertsFlow = if (isCloudAuthenticated) {
        firestoreRepo.observeAlerts()
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing alerts", fsErr ?: error)
                emit(emptyList())
            }
    } else {
        _localDevAlerts
    }

    val uiState: StateFlow<SecurityUiState> = combine(
        profileFlow,
        localPrefs.observeSnapshot(currentUserId),
        alertsFlow,
        _vaultKey,
        _biometricPassed,
        _twoFactorPassed,
        _statusMessage,
        _errorMessage,
        _isBusy
    ) { values ->
        val profile = values[0] as UserProfile?
        val local = values[1] as LocalSecurityPrefsSnapshot
        @Suppress("UNCHECKED_CAST")
        val alerts = values[2] as List<SystemAlert>
        val key = values[3] as SecretKey?
        val bioPassed = values[4] as Boolean
        val totpPassed = values[5] as Boolean
        val status = values[6] as String?
        val error = values[7] as String?
        val busy = values[8] as Boolean

        SecurityUiState(
            profile = profile,
            localPrefs = local,
            alerts = alerts.map { alert ->
                alert.copy(encryptedMessage = CryptoManager.decrypt(alert.encryptedMessage, key))
            },
            isProfileLoaded = profile != null,
            vaultUnlocked = key != null,
            vaultFingerprint = key?.let { CryptoManager.keyFingerprint(it) } ?: "",
            biometricPassed = bioPassed,
            twoFactorPassed = totpPassed,
            statusMessage = status,
            errorMessage = error,
            isBusy = busy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = SecurityUiState()
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            if (isCloudAuthenticated) {
                firestoreRepo.ensureUserProfile(displayName, email)
                firestoreRepo.observeUserProfile()
                    .catch { error ->
                        if (error is CancellationException) throw error
                        Log.w(TAG, "Cloud key hydration warning", error)
                    }
                    .collect { profile ->
                        if (profile != null) {
                            profile.geminiApiKey?.let { cloudGemKey ->
                                val clean = cloudGemKey.trim()
                                val localGem = localPrefs.getExternalAiKey(currentUserId, "gemini_custom")
                                if (clean != localGem) {
                                    localPrefs.saveExternalAiKey(currentUserId, "gemini_custom", clean)
                                }
                            }
                            profile.aiStudioApiKey?.let { cloudStudioKey ->
                                val clean = cloudStudioKey.trim()
                                val localStudio = localPrefs.getExternalAiKey(currentUserId, "ai_studio")
                                if (clean != localStudio) {
                                    localPrefs.saveExternalAiKey(currentUserId, "ai_studio", clean)
                                }
                            }
                        }
                    }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val wrapped = localPrefs.loadWrappedVaultKey(currentUserId)
            if (wrapped != null && _vaultKey.value == null) {
                _vaultKey.value = wrapped
            }
        }
    }

    fun clearMessages() {
        _statusMessage.value = null
        _errorMessage.value = null
    }

    fun onBiometricAuthenticated() {
        _biometricPassed.value = true
        viewModelScope.launch {
            if (_vaultKey.value == null) {
                val wrapped = localPrefs.loadWrappedVaultKey(currentUserId)
                if (wrapped != null) _vaultKey.value = wrapped
            }
            recordSystemAlert(
                category = AlertCategory.SECURITY,
                severity = AlertSeverity.INFO,
                title = "Acceso biométrico verificado",
                message = "Sesión desbloqueada mediante biometría del dispositivo."
            )
        }
    }

    fun verifyTwoFactorCode(code: String) {
        val profile = uiState.value.profile ?: return
        val encryptedSecret = profile.totpSecretCiphertext.orEmpty()
        val secret = decryptTotpSecret(encryptedSecret)
        if (secret.isBlank()) {
            _errorMessage.value = "No se pudo descifrar el secreto 2FA. Desbloquea primero tu bóveda E2EE."
            return
        }
        if (TotpManager.verifyCode(secret, code)) {
            _twoFactorPassed.value = true
            _errorMessage.value = null
            _statusMessage.value = "Autenticación de dos factores verificada."
        } else {
            _errorMessage.value = "Código 2FA inválido o expirado. Inténtalo de nuevo."
        }
    }

    fun setupE2eeVault(passphrase: String) {
        if (passphrase.length < 6) {
            _errorMessage.value = "Usa una frase clave de al menos 6 caracteres para AES-256."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val salt = CryptoManager.generateSaltBase64()
                val key = CryptoManager.deriveVaultKey(passphrase, salt)
                val verifier = CryptoManager.createVaultVerifier(key)

                localPrefs.saveWrappedVaultKey(currentUserId, key, salt)
                val res = updateProfileFields(
                    mapOf(
                        "e2eeEnabled" to true,
                        "e2eeSalt" to salt,
                        "e2eeVerifier" to verifier
                    )
                )
                if (res.isSuccess) {
                    _vaultKey.value = key
                    _statusMessage.value = if (isCloudAuthenticated) {
                        "Bóveda E2EE AES-256-GCM activada y sincronizada."
                    } else {
                        "Bóveda E2EE AES-256-GCM activada en modo local."
                    }
                    recordSystemAlert(
                        AlertCategory.SECURITY,
                        AlertSeverity.SUCCESS,
                        "Cifrado E2EE activado",
                        "Huella criptográfica: ${CryptoManager.keyFingerprint(key)}"
                    )
                } else {
                    _errorMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Error guardando configuración E2EE."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun unlockE2eeVaultWithPassphrase(passphrase: String) {
        val profile = uiState.value.profile ?: return
        val salt = profile.e2eeSalt.orEmpty()
        val verifier = profile.e2eeVerifier.orEmpty()
        if (salt.isBlank() || verifier.isBlank()) {
            setupE2eeVault(passphrase)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val candidate = CryptoManager.deriveVaultKey(passphrase, salt)
                if (CryptoManager.verifyVaultKey(verifier, candidate)) {
                    localPrefs.saveWrappedVaultKey(currentUserId, candidate, salt)
                    _vaultKey.value = candidate
                    _errorMessage.value = null
                    _statusMessage.value = "Bóveda E2EE desbloqueada."
                } else {
                    _errorMessage.value = "Frase clave incorrecta. No se pudo verificar la bóveda E2EE."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun enableTwoFactor(secret: String, verificationCode: String) {
        if (!TotpManager.verifyCode(secret, verificationCode)) {
            _errorMessage.value = "El código de 6 dígitos no coincide con la clave TOTP generada."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val key = _vaultKey.value
                val storedSecret = if (key != null) {
                    CryptoManager.encrypt(secret, key)
                } else {
                    "dev:${CryptoManager.encryptWithDeviceKeystore(secret)}"
                }
                val res = updateProfileFields(
                    mapOf(
                        "twoFactorEnabled" to true,
                        "totpSecretCiphertext" to storedSecret
                    )
                )
                if (res.isSuccess) {
                    _twoFactorPassed.value = true
                    _statusMessage.value = "Autenticación 2FA TOTP activada correctamente."
                    recordSystemAlert(
                        AlertCategory.SECURITY,
                        AlertSeverity.SUCCESS,
                        "2FA TOTP habilitado",
                        "Tu cuenta ahora exige código de 6 dígitos al iniciar."
                    )
                } else {
                    _errorMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Error activando 2FA."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun disableTwoFactor() {
        viewModelScope.launch {
            val res = updateProfileFields(mapOf("twoFactorEnabled" to false))
            if (res.isSuccess) {
                _statusMessage.value = "2FA desactivado."
            } else {
                _errorMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Error desactivando 2FA."
            }
        }
    }

    fun setBiometricLock(enabled: Boolean) {
        viewModelScope.launch {
            val res = updateProfileFields(mapOf("biometricLockEnabled" to enabled))
            if (res.isSuccess) {
                if (enabled) _biometricPassed.value = true
                _statusMessage.value = if (enabled) "Bloqueo biométrico activado." else "Bloqueo biométrico desactivado."
                recordSystemAlert(
                    AlertCategory.SECURITY,
                    AlertSeverity.INFO,
                    if (enabled) "Biometría activada" else "Biometría desactivada",
                    if (isCloudAuthenticated) {
                        "Preferencia de bloqueo biométrico actualizada en la nube."
                    } else {
                        "Preferencia de bloqueo biométrico actualizada localmente."
                    }
                )
            } else {
                _errorMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Error actualizando biometría."
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            localPrefs.setThemeMode(mode)
            updateProfileFields(mapOf("themeMode" to mode.name))
        }
    }

    fun setAccentTheme(accent: AccentTheme) {
        viewModelScope.launch {
            localPrefs.setAccentTheme(accent)
            _statusMessage.value = "Tema de color ${accent.label} aplicado."
        }
    }

    fun setSelectedModelId(modelId: String) {
        viewModelScope.launch {
            localPrefs.setSelectedModelId(modelId)
        }
    }

    fun setWebSearchEnabled(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setWebSearchEnabled(enabled)
        }
    }

    fun setDeepResearchEnabled(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setDeepResearchEnabled(enabled)
        }
    }

    fun setFontScale(scale: Float) {
        val clamped = scale.coerceIn(0.85f, 1.75f)
        viewModelScope.launch {
            localPrefs.setFontScale(clamped)
            updateProfileFields(mapOf("fontScale" to clamped.toDouble()))
        }
    }

    fun setHighContrastMode(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setHighContrast(enabled)
            updateProfileFields(mapOf("highContrastMode" to enabled))
        }
    }

    fun setForcedOffline(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setForcedOffline(enabled)
            _statusMessage.value = if (enabled) {
                "Modo sin conexión activado manualmente."
            } else {
                "Modo en línea restaurado con sincronización Firebase."
            }
        }
    }

    fun setPushAlertPreferences(enabled: Boolean, security: Boolean, deploy: Boolean, sync: Boolean) {
        viewModelScope.launch {
            localPrefs.setPushAlertSettings(enabled, security, deploy, sync)
            updateProfileFields(mapOf("pushAlertsEnabled" to enabled))
        }
    }

    fun saveGitHubConfig(token: String?, defaultRepo: String) {
        viewModelScope.launch {
            localPrefs.saveGitHubConfig(currentUserId, token, defaultRepo)
            _statusMessage.value = "Configuración de GitHub cifrada con Keystore."
        }
    }

    fun saveVercelConfig(token: String?, projectName: String) {
        viewModelScope.launch {
            localPrefs.saveVercelConfig(currentUserId, token, projectName)
            _statusMessage.value = "Configuración de Vercel cifrada con Keystore."
        }
    }

    fun saveSlackWebhook(webhookUrl: String) {
        viewModelScope.launch {
            localPrefs.saveSlackWebhook(currentUserId, webhookUrl)
            _statusMessage.value = "Webhook de Slack guardado de forma segura."
        }
    }

    fun saveExternalAiKey(provider: String, apiKey: String) {
        viewModelScope.launch {
            val clean = apiKey.trim().take(300)
            localPrefs.saveExternalAiKey(currentUserId, provider, clean)
            val cloudField = when (provider.lowercase()) {
                "gemini_custom" -> "geminiApiKey"
                "ai_studio" -> "aiStudioApiKey"
                else -> null
            }
            val label = when (provider.lowercase()) {
                "gemini_custom" -> "Gemini"
                "ai_studio" -> "Google AI Studio"
                else -> provider.replaceFirstChar { it.uppercase() }
            }
            if (cloudField != null && isCloudAuthenticated) {
                val res = firestoreRepo.updateUserProfileFields(mapOf(cloudField to clean))
                if (res.isSuccess) {
                    _statusMessage.value = if (clean.isBlank()) {
                        "Clave de $label eliminada de tu cuenta de Google y del dispositivo."
                    } else {
                        "Clave API de $label guardada en tu cuenta de Google (${email.orEmpty()}) y cifrada en el dispositivo."
                    }
                } else {
                    _statusMessage.value = if (clean.isBlank()) {
                        "Clave de $label eliminada localmente (pendiente de red para sincronizar)."
                    } else {
                        "Clave API de $label guardada localmente; error al sincronizar con Google."
                    }
                }
            } else {
                _statusMessage.value = if (clean.isBlank()) {
                    "Clave de $label eliminada."
                } else {
                    "Clave API de $label cifrada con Keystore."
                }
            }
        }
    }

    fun saveSupabaseConfig(url: String, anonKey: String?) {
        viewModelScope.launch {
            localPrefs.saveSupabaseConfig(currentUserId, url, anonKey)
            _statusMessage.value = "Configuración de Supabase guardada."
        }
    }

    fun testSupabaseConnection(urlInput: String, anonKeyInput: String?) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val resolvedUrl = urlInput.ifBlank { uiState.value.localPrefs.supabaseUrl }
                val resolvedKey = anonKeyInput?.takeIf { it.isNotBlank() }
                    ?: localPrefs.getSupabaseAnonKey(currentUserId)
                localPrefs.saveSupabaseConfig(currentUserId, resolvedUrl, resolvedKey)
                val res = externalApisRepo.testSupabaseConnection(resolvedUrl, resolvedKey)
                res.onSuccess { msg ->
                    _statusMessage.value = msg
                }.onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Error conectando con Supabase."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun testStripeKey(keyInput: String?) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val resolvedKey = keyInput?.takeIf { it.isNotBlank() }
                    ?: localPrefs.getExternalAiKey(currentUserId, "stripe")
                if (!keyInput.isNullOrBlank()) {
                    localPrefs.saveExternalAiKey(currentUserId, "stripe", keyInput)
                }
                val res = externalApisRepo.testStripeKey(resolvedKey)
                res.onSuccess { msg ->
                    _statusMessage.value = msg
                }.onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Error verificando clave de Stripe."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun sendTestSlackAlert() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val url = localPrefs.getSlackWebhook(currentUserId)
                val result = devOpsRepo.sendSlackNotification(
                    webhookUrl = url,
                    title = "NE><US AI — Alerta de Prueba",
                    message = "Integración de Slack operativa para notificaciones de código, GitHub y Vercel."
                )
                if (result.isSuccess) {
                    _statusMessage.value = "Notificación enviada a Slack correctamente."
                    recordSystemAlert(
                        AlertCategory.SLACK,
                        AlertSeverity.SUCCESS,
                        "Slack conectado",
                        "Mensaje de prueba entregado al canal configurado."
                    )
                } else {
                    _errorMessage.value = result.exceptionOrNull()?.localizedMessage ?: "Fallo al enviar a Slack."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun sendTestPushNotification() {
        viewModelScope.launch {
            recordSystemAlert(
                AlertCategory.SYSTEM,
                AlertSeverity.CRITICAL,
                "Prueba de Alerta Crítica NE><US AI",
                "Sistema de notificaciones push personalizadas activo y verificado."
            )
        }
    }

    fun acknowledgeAlert(alertId: String) {
        viewModelScope.launch {
            if (isCloudAuthenticated) {
                firestoreRepo.acknowledgeAlert(alertId)
            } else {
                _localDevAlerts.update { list ->
                    list.map { if (it.id == alertId) it.copy(acknowledged = true) else it }
                }
            }
        }
    }

    suspend fun recordSystemAlert(
        category: AlertCategory,
        severity: AlertSeverity,
        title: String,
        message: String,
        externalUrl: String? = null
    ) {
        val prefs = uiState.value.localPrefs
        val shouldNotify = prefs.pushAlertsEnabled && when (category) {
            AlertCategory.SECURITY -> prefs.alertOnSecurity
            AlertCategory.GITHUB, AlertCategory.VERCEL, AlertCategory.SLACK -> prefs.alertOnDeploy
            AlertCategory.SYNC -> prefs.alertOnSync
            AlertCategory.SYSTEM -> true
        }
        if (shouldNotify) {
            SystemNotificationHelper.sendCriticalAlert(appContext, title, message)
        }

        val key = _vaultKey.value
        val storedMsg = if (key != null) CryptoManager.encrypt(message, key) else message
        val alertId = UUID.randomUUID().toString()
        if (isCloudAuthenticated) {
            firestoreRepo.addAlert(
                alertId = alertId,
                category = category.name,
                severity = severity.name,
                title = title,
                encryptedMessage = storedMsg,
                externalUrl = externalUrl
            )
        } else {
            _localDevAlerts.update { list ->
                listOf(
                    SystemAlert(
                        id = alertId,
                        category = category.name,
                        severity = severity.name,
                        title = title,
                        encryptedMessage = storedMsg,
                        externalUrl = externalUrl,
                        acknowledged = false
                    )
                ) + list
            }
        }
    }

    private suspend fun updateProfileFields(fields: Map<String, Any>): Result<Unit> {
        if (isCloudAuthenticated) {
            return firestoreRepo.updateUserProfileFields(fields)
        }
        _localDevProfile.update { current ->
            current.copy(
                e2eeEnabled = (fields["e2eeEnabled"] as? Boolean) ?: current.e2eeEnabled,
                e2eeSalt = (fields["e2eeSalt"] as? String) ?: current.e2eeSalt,
                e2eeVerifier = (fields["e2eeVerifier"] as? String) ?: current.e2eeVerifier,
                biometricLockEnabled = (fields["biometricLockEnabled"] as? Boolean) ?: current.biometricLockEnabled,
                twoFactorEnabled = (fields["twoFactorEnabled"] as? Boolean) ?: current.twoFactorEnabled,
                totpSecretCiphertext = (fields["totpSecretCiphertext"] as? String) ?: current.totpSecretCiphertext,
                themeMode = (fields["themeMode"] as? String) ?: current.themeMode,
                fontScale = (fields["fontScale"] as? Double) ?: current.fontScale,
                highContrastMode = (fields["highContrastMode"] as? Boolean) ?: current.highContrastMode,
                pushAlertsEnabled = (fields["pushAlertsEnabled"] as? Boolean) ?: current.pushAlertsEnabled
            )
        }
        return Result.success(Unit)
    }

    private fun decryptTotpSecret(raw: String): String {
        if (raw.isBlank()) return ""
        return if (raw.startsWith("dev:")) {
            CryptoManager.decryptWithDeviceKeystore(raw.removePrefix("dev:"))
        } else {
            val decrypted = CryptoManager.decrypt(raw, _vaultKey.value)
            if (decrypted.startsWith("[")) "" else decrypted
        }
    }

    companion object {
        private const val TAG = "AuthSecurityVM"

        fun provideFactory(
            appContext: Context,
            currentUserId: String,
            displayName: String,
            email: String?,
            isCloudAuthenticated: Boolean = true
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val db = FirebaseFirestore.getInstance(
                    appContext.getString(com.example.R.string.firestore_database_id)
                )
                AuthSecurityViewModel(
                    appContext = appContext.applicationContext,
                    currentUserId = currentUserId,
                    displayName = displayName,
                    email = email,
                    isCloudAuthenticated = isCloudAuthenticated,
                    firestoreRepo = NexusFirestoreRepository(db),
                    localPrefs = LocalVaultPrefs(appContext.applicationContext),
                    devOpsRepo = DevOpsIntegrationsRepository()
                )
            }
        }
    }
}
