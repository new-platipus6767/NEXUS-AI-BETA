package com.example.data.integrations

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

import android.graphics.Bitmap

enum class ArtifactFormat(
    val extension: String,
    val label: String,
    val mimeType: String
) {
    APK("apk", "APK", "application/vnd.android.package-archive"),
    AAB("aab", "AAB", "application/octet-stream"),
    ZIP("zip", "ZIP", "application/zip"),
    PNG("png", "PNG", "image/png");

    companion object {
        val packageFormats: List<ArtifactFormat> = listOf(APK, AAB, ZIP)
    }
}

data class ChatArtifactMeta(
    val id: String,
    val fileName: String,
    val format: ArtifactFormat,
    val filePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val entryCount: Int,
    val summary: String
)

object PackageArtifactBuilder {

    suspend fun buildAndSaveArtifact(
        context: Context,
        projectName: String,
        language: String,
        version: Long,
        code: String,
        format: ArtifactFormat,
        extraFiles: Map<String, String> = emptyMap()
    ): ChatArtifactMeta = withContext(Dispatchers.IO) {
        val slug = sanitizePackageSlug(projectName)
        val packageId = "com.nexusai.$slug"
        val cleanLang = language.lowercase().ifBlank { "html" }
        val fileName = "${slug}_v${version}.${format.extension}"

        val dir = File(context.filesDir, "artifacts").apply { mkdirs() }
        val outFile = File(dir, fileName)
        val keystoreDir = File(context.filesDir, "nexus_keystore")

        val result = buildArtifactBytes(
            projectName = projectName,
            slug = slug,
            packageId = packageId,
            cleanLang = cleanLang,
            version = version,
            code = code,
            format = format,
            keystoreDir = keystoreDir,
            extraFiles = extraFiles
        )

        outFile.writeBytes(result.bytes)

        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(result.bytes)
            .joinToString("") { "%02x".format(it) }

        val summary = when (format) {
            ArtifactFormat.ZIP -> "Proyecto completo comprimido ($cleanLang · ${result.entryCount} archivos)."
            ArtifactFormat.APK -> "APK Android firmado (AXML + classes.dex + firma v1/v2) listo para instalar."
            ArtifactFormat.AAB -> "Android App Bundle .aab firmado (BundleConfig.pb + base/dex/classes.dex + recursos)."
            ArtifactFormat.PNG -> "Imagen PNG lista para previsualizar, guardar y compartir."
        }

        ChatArtifactMeta(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            format = format,
            filePath = outFile.absolutePath,
            sizeBytes = outFile.length(),
            sha256 = sha256,
            entryCount = result.entryCount,
            summary = summary
        )
    }

    suspend fun savePngArtifact(
        context: Context,
        namePrefix: String,
        bitmap: Bitmap,
        summaryText: String
    ): ChatArtifactMeta = withContext(Dispatchers.IO) {
        val slug = sanitizePackageSlug(namePrefix).take(32).ifBlank { "nexus_img" }
        val fileName = "${slug}_${System.currentTimeMillis()}.png"
        val dir = File(context.filesDir, "artifacts").apply { mkdirs() }
        val outFile = File(dir, fileName)
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        val pngBytes = baos.toByteArray()
        outFile.writeBytes(pngBytes)
        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(pngBytes)
            .joinToString("") { "%02x".format(it) }

        ChatArtifactMeta(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            format = ArtifactFormat.PNG,
            filePath = outFile.absolutePath,
            sizeBytes = outFile.length(),
            sha256 = sha256,
            entryCount = 1,
            summary = summaryText
        )
    }

    internal data class BuiltArtifactData(
        val bytes: ByteArray,
        val entryCount: Int
    )

    internal fun buildArtifactBytes(
        projectName: String,
        slug: String,
        packageId: String,
        cleanLang: String,
        version: Long,
        code: String,
        format: ArtifactFormat,
        keystoreDir: File?,
        extraFiles: Map<String, String> = emptyMap()
    ): BuiltArtifactData {
        return when (format) {
            ArtifactFormat.ZIP -> {
                val baseEntries = buildZipProjectEntries(projectName, slug, packageId, cleanLang, version, code).toMutableList()
                val existingPaths = baseEntries.map { it.first }.toMutableSet()
                extraFiles.forEach { (relPath, body) ->
                    val normalized = relPath.trimStart('/')
                    if (normalized.isNotBlank() && normalized !in existingPaths) {
                        baseEntries.add(normalized to body.toByteArray(Charsets.UTF_8))
                        existingPaths.add(normalized)
                    }
                }
                val zipOut = ByteArrayOutputStream()
                ZipOutputStream(BufferedOutputStream(zipOut)).use { zos ->
                    baseEntries.forEach { (path, contentBytes) ->
                        zos.putNextEntry(ZipEntry(path))
                        zos.write(contentBytes)
                        zos.closeEntry()
                    }
                }
                BuiltArtifactData(zipOut.toByteArray(), baseEntries.size)
            }
            ArtifactFormat.APK -> {
                val identity = ApkSignerV2.loadOrCreateIdentity(keystoreDir)
                val entries = buildApkEntries(projectName, packageId, cleanLang, version, code).toMutableList()
                val existingPaths = entries.map { it.path }.toMutableSet()
                extraFiles.forEach { (relPath, body) ->
                    val assetPath = "assets/src/${relPath.trimStart('/')}"
                    if (assetPath !in existingPaths) {
                        entries.add(ApkSignerV2.ZipInputEntry(assetPath, body.toByteArray(Charsets.UTF_8)))
                        existingPaths.add(assetPath)
                    }
                }
                val signedApk = ApkSignerV2.buildSignedApkBytes(entries, identity)
                // +3 META-INF entries (MANIFEST.MF, CERT.SF, CERT.RSA)
                BuiltArtifactData(signedApk, entries.size + 3)
            }
            ArtifactFormat.AAB -> {
                val identity = ApkSignerV2.loadOrCreateIdentity(keystoreDir)
                val entries = buildAabEntries(projectName, packageId, cleanLang, version, code).toMutableList()
                val existingPaths = entries.map { it.path }.toMutableSet()
                extraFiles.forEach { (relPath, body) ->
                    val assetPath = "base/assets/src/${relPath.trimStart('/')}"
                    if (assetPath !in existingPaths) {
                        entries.add(ApkSignerV2.ZipInputEntry(assetPath, body.toByteArray(Charsets.UTF_8)))
                        existingPaths.add(assetPath)
                    }
                }
                val signedAab = ApkSignerV2.buildV1SignedZip(entries, identity)
                BuiltArtifactData(signedAab, entries.size + 3)
            }
            ArtifactFormat.PNG -> {
                BuiltArtifactData(code.toByteArray(Charsets.UTF_8), 1)
            }
        }
    }

    fun getShareUri(context: Context, filePath: String): Uri? {
        val file = File(filePath)
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    suspend fun copyArtifactToUri(context: Context, filePath: String, destUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(filePath)
                if (!src.exists()) return@withContext false
                context.contentResolver.openOutputStream(destUri)?.use { out ->
                    src.inputStream().use { input -> input.copyTo(out) }
                } ?: return@withContext false
                true
            }.getOrDefault(false)
        }

    private fun sanitizePackageSlug(projectName: String): String {
        val cleaned = projectName.lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .ifBlank { "nexus_app" }
            .take(30)
        // Android package segments must start with a letter
        return if (cleaned.first().isDigit()) "app_$cleaned".take(32) else cleaned
    }

    private fun buildApkEntries(
        projectName: String,
        packageId: String,
        lang: String,
        version: Long,
        code: String
    ): List<ApkSignerV2.ZipInputEntry> {
        val safeVersion = version.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        val appLabel = projectName.trim().ifBlank { "NE><US App" }.take(30)

        val binaryManifest = AxmlEncoder.encodeManifest(
            packageName = packageId,
            appLabel = appLabel,
            versionCode = safeVersion,
            versionName = "$safeVersion.0.0"
        )
        val resourceTable = AxmlEncoder.encodeEmptyResourceTable(packageId)
        val classesDex = DexEncoder.buildWebViewHostDex("file:///android_asset/www/index.html")
        val htmlBody = ensureRunnableHtml(appLabel, lang, code)

        // Keep resources.arsc first and STORED so its local header (30 + 14 = 44 bytes) aligns payload to 4 bytes
        val entries = mutableListOf(
            ApkSignerV2.ZipInputEntry("resources.arsc", resourceTable, storeUncompressed = true),
            ApkSignerV2.ZipInputEntry("AndroidManifest.xml", binaryManifest),
            ApkSignerV2.ZipInputEntry("classes.dex", classesDex),
            ApkSignerV2.ZipInputEntry("assets/www/index.html", htmlBody.toByteArray(Charsets.UTF_8)),
            ApkSignerV2.ZipInputEntry(
                "assets/nexus-build.json",
                nexusMetaJson(appLabel, packageId, lang, version, "apk").toByteArray(Charsets.UTF_8)
            )
        )
        if (lang != "html" && lang != "html5") {
            entries.add(
                ApkSignerV2.ZipInputEntry("assets/src/main.$lang", code.toByteArray(Charsets.UTF_8))
            )
        }
        return entries
    }

    private fun buildAabEntries(
        projectName: String,
        packageId: String,
        lang: String,
        version: Long,
        code: String
    ): List<ApkSignerV2.ZipInputEntry> {
        val safeVersion = version.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        val appLabel = projectName.trim().ifBlank { "NE><US App" }.take(30)

        val binaryManifest = AxmlEncoder.encodeManifest(
            packageName = packageId,
            appLabel = appLabel,
            versionCode = safeVersion,
            versionName = "$safeVersion.0.0"
        )
        val classesDex = DexEncoder.buildWebViewHostDex("file:///android_asset/www/index.html")
        val htmlBody = ensureRunnableHtml(appLabel, lang, code)

        // Minimal valid BundleConfig.pb: field 1 (bundletool) -> field 2 (version="1.17.2")
        val versionBytes = "1.17.2".toByteArray(Charsets.UTF_8)
        val bundletoolMsg = byteArrayOf(0x12, versionBytes.size.toByte()) + versionBytes
        val bundleConfigPb = byteArrayOf(0x0A, bundletoolMsg.size.toByte()) + bundletoolMsg

        val entries = mutableListOf(
            ApkSignerV2.ZipInputEntry("BundleConfig.pb", bundleConfigPb),
            ApkSignerV2.ZipInputEntry("base/manifest/AndroidManifest.xml", binaryManifest),
            ApkSignerV2.ZipInputEntry("base/dex/classes.dex", classesDex),
            ApkSignerV2.ZipInputEntry("base/assets/www/index.html", htmlBody.toByteArray(Charsets.UTF_8)),
            ApkSignerV2.ZipInputEntry(
                "BUNDLE-METADATA/com.nexusai/bundle-metadata.json",
                nexusMetaJson(appLabel, packageId, lang, version, "aab").toByteArray(Charsets.UTF_8)
            )
        )
        if (lang != "html" && lang != "html5") {
            entries.add(
                ApkSignerV2.ZipInputEntry("base/assets/src/main.$lang", code.toByteArray(Charsets.UTF_8))
            )
        }
        return entries
    }

    private fun ensureRunnableHtml(appLabel: String, lang: String, code: String): String {
        if (lang.equals("html", ignoreCase = true) ||
            lang.equals("html5", ignoreCase = true) ||
            code.contains("<html", ignoreCase = true) ||
            code.contains("<!doctype", ignoreCase = true)
        ) {
            return code
        }
        val escaped = code
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        return """
            <!DOCTYPE html>
            <html lang="es">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$appLabel</title>
              <style>
                body { margin: 0; font-family: system-ui, sans-serif; background: #0a0a0a; color: #f5f5f5; padding: 20px; }
                .card { background: #161616; border: 1px solid #2b2b2b; border-radius: 16px; padding: 16px; }
                h1 { font-size: 18px; margin: 0 0 8px 0; }
                pre { white-space: pre-wrap; word-break: break-word; font-family: monospace; font-size: 13px; color: #d4d4d4; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>$appLabel ($lang)</h1>
                <pre>$escaped</pre>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun buildZipProjectEntries(
        projectName: String,
        slug: String,
        packageId: String,
        lang: String,
        version: Long,
        code: String
    ): List<Pair<String, ByteArray>> {
        val sourcePath = when (lang) {
            "html" -> "src/index.html"
            "kotlin", "kt" -> "app/src/main/java/${packageId.replace('.', '/')}/MainActivity.kt"
            "python", "py" -> "src/main.py"
            "typescript", "ts" -> "src/index.ts"
            else -> "src/code.$lang"
        }
        val readme = """
            # $projectName (v$version)
            
            Generado con NE><US AI Studio.
            
            - Lenguaje: $lang
            - Package ID: $packageId
            - Archivo principal: $sourcePath
        """.trimIndent()

        val manifestXml = androidManifestTemplate(projectName, packageId, version)
        val gradleFile = androidGradleTemplate(packageId, version)
        val settingsFile = "rootProject.name = \"$slug\"\ninclude(\":app\")\n"
        val packageJson = """
            {
              "name": "$slug",
              "version": "$version.0.0",
              "private": true,
              "main": "$sourcePath"
            }
        """.trimIndent()

        return listOf(
            sourcePath to code.toByteArray(Charsets.UTF_8),
            "README.md" to readme.toByteArray(Charsets.UTF_8),
            "nexus-manifest.json" to nexusMetaJson(projectName, packageId, lang, version, "zip").toByteArray(Charsets.UTF_8),
            "app/src/main/AndroidManifest.xml" to manifestXml.toByteArray(Charsets.UTF_8),
            "app/build.gradle.kts" to gradleFile.toByteArray(Charsets.UTF_8),
            "settings.gradle.kts" to settingsFile.toByteArray(Charsets.UTF_8),
            "package.json" to packageJson.toByteArray(Charsets.UTF_8)
        )
    }

    private fun androidManifestTemplate(appName: String, packageId: String, version: Long): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="$packageId"
            android:versionCode="$version"
            android:versionName="$version.0.0">
            <uses-permission android:name="android.permission.INTERNET" />
            <application
                android:label="$appName"
                android:allowBackup="false">
                <activity
                    android:name=".MainActivity"
                    android:exported="true">
                    <intent-filter>
                        <action android:name="android.intent.action.MAIN" />
                        <category android:name="android.intent.category.LAUNCHER" />
                    </intent-filter>
                </activity>
            </application>
        </manifest>
    """.trimIndent()

    private fun androidGradleTemplate(packageId: String, version: Long): String = """
        plugins {
            id("com.android.application")
            id("org.jetbrains.kotlin.android")
        }
        android {
            namespace = "$packageId"
            compileSdk = 35
            defaultConfig {
                applicationId = "$packageId"
                minSdk = 24
                targetSdk = 35
                versionCode = $version
                versionName = "$version.0.0"
            }
        }
    """.trimIndent()

    private fun nexusMetaJson(
        projectName: String,
        packageId: String,
        lang: String,
        version: Long,
        format: String
    ): String = """
        {
          "generator": "NE><US AI",
          "format": "$format",
          "projectName": "$projectName",
          "packageId": "$packageId",
          "language": "$lang",
          "version": $version
        }
    """.trimIndent()
}
