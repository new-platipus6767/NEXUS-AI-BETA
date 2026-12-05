package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.security.CryptoManager
import com.example.ui.theme.AccentTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.crypto.SecretKey

private val Context.nexusDataStore by preferencesDataStore(name = "nexus_ai_vault_prefs")

data class LocalSecurityPrefsSnapshot(
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val accentTheme: AccentTheme = AccentTheme.BLUE,
    val fontScale: Float = 1.0f,
    val highContrastMode: Boolean = true,
    val forcedOfflineMode: Boolean = false,
    val pushAlertsEnabled: Boolean = true,
    val alertOnSecurity: Boolean = true,
    val alertOnDeploy: Boolean = true,
    val alertOnSync: Boolean = true,
    val selectedModelId: String = "gemini-3.8-flash",
    val webSearchEnabled: Boolean = false,
    val deepResearchEnabled: Boolean = false,
    val hasWrappedVaultKey: Boolean = false,
    val hasGitHubToken: Boolean = false,
    val githubDefaultRepo: String = "",
    val hasVercelToken: Boolean = false,
    val vercelDefaultProject: String = "",
    val hasSlackWebhook: Boolean = false,
    val hasPerplexityKey: Boolean = false,
    val hasOpenAiKey: Boolean = false,
    val hasAnthropicKey: Boolean = false,
    val hasCustomGeminiKey: Boolean = false,
    val hasAiStudioKey: Boolean = false,
    val supabaseUrl: String = "",
    val hasSupabaseKey: Boolean = false,
    val hasStripeKey: Boolean = false
)

class LocalVaultPrefs(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_THEME = stringPreferencesKey("accent_theme")
        val FONT_SCALE = floatPreferencesKey("font_scale")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val FORCED_OFFLINE = booleanPreferencesKey("forced_offline")
        val PUSH_ALERTS = booleanPreferencesKey("push_alerts")
        val ALERT_SECURITY = booleanPreferencesKey("alert_security")
        val ALERT_DEPLOY = booleanPreferencesKey("alert_deploy")
        val ALERT_SYNC = booleanPreferencesKey("alert_sync")
        val SELECTED_MODEL = stringPreferencesKey("selected_ai_model")
        val WEB_SEARCH_ENABLED = booleanPreferencesKey("web_search_enabled")
        val DEEP_RESEARCH_ENABLED = booleanPreferencesKey("deep_research_enabled")

        fun wrappedVaultKey(uid: String) = stringPreferencesKey("wrapped_vault_key_$uid")
        fun vaultSalt(uid: String) = stringPreferencesKey("vault_salt_$uid")
        fun githubToken(uid: String) = stringPreferencesKey("github_token_enc_$uid")
        fun githubRepo(uid: String) = stringPreferencesKey("github_repo_$uid")
        fun vercelToken(uid: String) = stringPreferencesKey("vercel_token_enc_$uid")
        fun vercelProject(uid: String) = stringPreferencesKey("vercel_project_$uid")
        fun slackWebhook(uid: String) = stringPreferencesKey("slack_webhook_enc_$uid")
        fun perplexityKey(uid: String) = stringPreferencesKey("perplexity_key_enc_$uid")
        fun openAiKey(uid: String) = stringPreferencesKey("openai_key_enc_$uid")
        fun anthropicKey(uid: String) = stringPreferencesKey("anthropic_key_enc_$uid")
        fun customGeminiKey(uid: String) = stringPreferencesKey("custom_gemini_key_enc_$uid")
        fun aiStudioKey(uid: String) = stringPreferencesKey("ai_studio_key_enc_$uid")
        fun supabaseUrl(uid: String) = stringPreferencesKey("supabase_url_$uid")
        fun supabaseKey(uid: String) = stringPreferencesKey("supabase_key_enc_$uid")
        fun stripeKey(uid: String) = stringPreferencesKey("stripe_key_enc_$uid")
    }

    fun observeSnapshot(uid: String): Flow<LocalSecurityPrefsSnapshot> =
        context.nexusDataStore.data.map { prefs ->
            val modeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.LIGHT.name
            val mode = ThemeMode.entries.firstOrNull { it.name == modeStr } ?: ThemeMode.LIGHT
            val accentStr = prefs[Keys.ACCENT_THEME] ?: AccentTheme.BLUE.name
            val accent = AccentTheme.entries.firstOrNull { it.name == accentStr } ?: AccentTheme.BLUE
            LocalSecurityPrefsSnapshot(
                themeMode = mode,
                accentTheme = accent,
                fontScale = (prefs[Keys.FONT_SCALE] ?: 1.0f).coerceIn(0.85f, 1.75f),
                highContrastMode = prefs[Keys.HIGH_CONTRAST] ?: true,
                forcedOfflineMode = prefs[Keys.FORCED_OFFLINE] ?: false,
                pushAlertsEnabled = prefs[Keys.PUSH_ALERTS] ?: true,
                alertOnSecurity = prefs[Keys.ALERT_SECURITY] ?: true,
                alertOnDeploy = prefs[Keys.ALERT_DEPLOY] ?: true,
                alertOnSync = prefs[Keys.ALERT_SYNC] ?: true,
                selectedModelId = prefs[Keys.SELECTED_MODEL] ?: "gemini-3.8-flash",
                webSearchEnabled = prefs[Keys.WEB_SEARCH_ENABLED] ?: false,
                deepResearchEnabled = prefs[Keys.DEEP_RESEARCH_ENABLED] ?: false,
                hasWrappedVaultKey = !prefs[Keys.wrappedVaultKey(uid)].isNullOrBlank(),
                hasGitHubToken = !prefs[Keys.githubToken(uid)].isNullOrBlank(),
                githubDefaultRepo = prefs[Keys.githubRepo(uid)] ?: "",
                hasVercelToken = !prefs[Keys.vercelToken(uid)].isNullOrBlank(),
                vercelDefaultProject = prefs[Keys.vercelProject(uid)] ?: "",
                hasSlackWebhook = !prefs[Keys.slackWebhook(uid)].isNullOrBlank(),
                hasPerplexityKey = !prefs[Keys.perplexityKey(uid)].isNullOrBlank(),
                hasOpenAiKey = !prefs[Keys.openAiKey(uid)].isNullOrBlank(),
                hasAnthropicKey = !prefs[Keys.anthropicKey(uid)].isNullOrBlank(),
                hasCustomGeminiKey = !prefs[Keys.customGeminiKey(uid)].isNullOrBlank(),
                hasAiStudioKey = !prefs[Keys.aiStudioKey(uid)].isNullOrBlank(),
                supabaseUrl = prefs[Keys.supabaseUrl(uid)] ?: "",
                hasSupabaseKey = !prefs[Keys.supabaseKey(uid)].isNullOrBlank(),
                hasStripeKey = !prefs[Keys.stripeKey(uid)].isNullOrBlank()
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.nexusDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAccentTheme(accent: AccentTheme) {
        context.nexusDataStore.edit { it[Keys.ACCENT_THEME] = accent.name }
    }

    suspend fun setFontScale(scale: Float) {
        context.nexusDataStore.edit { it[Keys.FONT_SCALE] = scale.coerceIn(0.85f, 1.75f) }
    }

    suspend fun setHighContrast(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.HIGH_CONTRAST] = enabled }
    }

    suspend fun setForcedOffline(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.FORCED_OFFLINE] = enabled }
    }

    suspend fun setSelectedModelId(modelId: String) {
        context.nexusDataStore.edit { it[Keys.SELECTED_MODEL] = modelId }
    }

    suspend fun setWebSearchEnabled(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.WEB_SEARCH_ENABLED] = enabled }
    }

    suspend fun setDeepResearchEnabled(enabled: Boolean) {
        context.nexusDataStore.edit {
            it[Keys.DEEP_RESEARCH_ENABLED] = enabled
            if (enabled) it[Keys.WEB_SEARCH_ENABLED] = true
        }
    }

    suspend fun setPushAlertSettings(
        enabled: Boolean,
        security: Boolean,
        deploy: Boolean,
        sync: Boolean
    ) {
        context.nexusDataStore.edit {
            it[Keys.PUSH_ALERTS] = enabled
            it[Keys.ALERT_SECURITY] = security
            it[Keys.ALERT_DEPLOY] = deploy
            it[Keys.ALERT_SYNC] = sync
        }
    }

    suspend fun saveWrappedVaultKey(uid: String, key: SecretKey, salt: String) {
        val wrapped = CryptoManager.wrapKeyBytesForDevice(key.encoded)
        context.nexusDataStore.edit {
            it[Keys.wrappedVaultKey(uid)] = wrapped
            it[Keys.vaultSalt(uid)] = salt
        }
    }

    suspend fun loadWrappedVaultKey(uid: String): SecretKey? {
        val prefs = context.nexusDataStore.data.first()
        val wrapped = prefs[Keys.wrappedVaultKey(uid)] ?: return null
        return CryptoManager.unwrapKeyBytesForDevice(wrapped)
    }

    suspend fun saveGitHubConfig(uid: String, token: String?, defaultRepo: String) {
        context.nexusDataStore.edit {
            if (!token.isNullOrBlank()) {
                it[Keys.githubToken(uid)] = CryptoManager.encryptWithDeviceKeystore(token.trim())
            }
            it[Keys.githubRepo(uid)] = defaultRepo.trim()
        }
    }

    suspend fun getGitHubToken(uid: String): String {
        val enc = context.nexusDataStore.data.first()[Keys.githubToken(uid)] ?: return ""
        return CryptoManager.decryptWithDeviceKeystore(enc)
    }

    suspend fun saveVercelConfig(uid: String, token: String?, projectName: String) {
        context.nexusDataStore.edit {
            if (!token.isNullOrBlank()) {
                it[Keys.vercelToken(uid)] = CryptoManager.encryptWithDeviceKeystore(token.trim())
            }
            it[Keys.vercelProject(uid)] = projectName.trim()
        }
    }

    suspend fun getVercelToken(uid: String): String {
        val enc = context.nexusDataStore.data.first()[Keys.vercelToken(uid)] ?: return ""
        return CryptoManager.decryptWithDeviceKeystore(enc)
    }

    suspend fun saveSlackWebhook(uid: String, webhookUrl: String?) {
        context.nexusDataStore.edit {
            if (webhookUrl != null) {
                if (webhookUrl.isBlank()) {
                    it.remove(Keys.slackWebhook(uid))
                } else {
                    it[Keys.slackWebhook(uid)] = CryptoManager.encryptWithDeviceKeystore(webhookUrl.trim())
                }
            }
        }
    }

    suspend fun getSlackWebhook(uid: String): String {
        val enc = context.nexusDataStore.data.first()[Keys.slackWebhook(uid)] ?: return ""
        return CryptoManager.decryptWithDeviceKeystore(enc)
    }

    suspend fun saveExternalAiKey(uid: String, provider: String, apiKey: String) {
        val clean = apiKey.trim()
        context.nexusDataStore.edit {
            val key = when (provider.lowercase()) {
                "perplexity" -> Keys.perplexityKey(uid)
                "openai" -> Keys.openAiKey(uid)
                "anthropic" -> Keys.anthropicKey(uid)
                "gemini_custom" -> Keys.customGeminiKey(uid)
                "ai_studio" -> Keys.aiStudioKey(uid)
                "stripe" -> Keys.stripeKey(uid)
                else -> return@edit
            }
            if (clean.isBlank()) {
                it.remove(key)
            } else {
                it[key] = CryptoManager.encryptWithDeviceKeystore(clean)
            }
        }
    }

    suspend fun getExternalAiKey(uid: String, provider: String): String {
        val prefs = context.nexusDataStore.data.first()
        val enc = when (provider.lowercase()) {
            "perplexity" -> prefs[Keys.perplexityKey(uid)]
            "openai" -> prefs[Keys.openAiKey(uid)]
            "anthropic" -> prefs[Keys.anthropicKey(uid)]
            "gemini_custom" -> prefs[Keys.customGeminiKey(uid)]
            "ai_studio" -> prefs[Keys.aiStudioKey(uid)]
            "stripe" -> prefs[Keys.stripeKey(uid)]
            else -> null
        } ?: return ""
        return CryptoManager.decryptWithDeviceKeystore(enc)
    }

    suspend fun saveSupabaseConfig(uid: String, url: String, anonKey: String?) {
        context.nexusDataStore.edit {
            it[Keys.supabaseUrl(uid)] = url.trim().trimEnd('/')
            if (!anonKey.isNullOrBlank()) {
                it[Keys.supabaseKey(uid)] = CryptoManager.encryptWithDeviceKeystore(anonKey.trim())
            }
        }
    }

    suspend fun getSupabaseAnonKey(uid: String): String {
        val enc = context.nexusDataStore.data.first()[Keys.supabaseKey(uid)] ?: return ""
        return CryptoManager.decryptWithDeviceKeystore(enc)
    }

    suspend fun clearDevOpsTokens(uid: String) {
        context.nexusDataStore.edit {
            it.remove(Keys.githubToken(uid))
            it.remove(Keys.vercelToken(uid))
            it.remove(Keys.slackWebhook(uid))
            it.remove(Keys.perplexityKey(uid))
            it.remove(Keys.openAiKey(uid))
            it.remove(Keys.anthropicKey(uid))
            it.remove(Keys.customGeminiKey(uid))
            it.remove(Keys.aiStudioKey(uid))
            it.remove(Keys.supabaseKey(uid))
            it.remove(Keys.stripeKey(uid))
        }
    }
}
