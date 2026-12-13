package com.htmltoapk.builder.apk

import android.content.Context
import com.android.apksig.ApkSigner
import com.htmltoapk.builder.model.Project
import com.htmltoapk.builder.model.ProjectStore
import com.htmltoapk.builder.model.SourceType
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object ApkBuilder {

    fun build(context: Context, store: ProjectStore, project: Project): File {
        val cacheDir = context.cacheDir
        val unsignedApk = File(cacheDir, "unsigned_${project.id}.apk")
        val signedApk = store.getOutputApkFile(project.appName)

        if (unsignedApk.exists()) unsignedApk.delete()
        if (signedApk.exists()) signedApk.delete()

        val iconFile = store.getIconFile(project.id)
        val customIconBytes = if (project.hasCustomIcon && iconFile.exists()) iconFile.readBytes() else null

        val wwwDir = store.getWwwDir(project.id)
        val configJson = JSONObject().apply {
            put("url", if (project.sourceType == SourceType.URL) project.url.trim() else "")
            put("fullscreen", project.fullscreen)
            put("orientation", project.orientation)
        }.toString().toByteArray()

        var resourcesArscBytes: ByteArray? = null
        val otherEntries = LinkedHashMap<String, ByteArray>()

        ZipInputStream(context.assets.open("template.apk")).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                val isOldSig = name.startsWith("META-INF/")
                val isOldWww = name.startsWith("assets/www/")

                if (!isOldSig && !isOldWww && !entry.isDirectory) {
                    val bytes = zis.readBytes()
                    when {
                        name == "resources.arsc" -> resourcesArscBytes = bytes
                        name == "AndroidManifest.xml" -> otherEntries[name] = AxmlPatcher.patch(
                            bytes,
                            mapOf(
                                "com.htmltoapk.templateapp" to project.packageName.trim(),
                                "TemplateApp" to project.appName.trim()
                            )
                        )
                        name.endsWith("ic_launcher.png") && customIconBytes != null -> {
                            otherEntries[name] = customIconBytes
                        }
                        else -> otherEntries[name] = bytes
                    }
                }
                entry = zis.nextEntry
            }
        }

        ZipOutputStream(FileOutputStream(unsignedApk)).use { zos ->
            // Write resources.arsc FIRST as STORED so offset = 30 + 14 = 44 (4-byte aligned for Android 11+)
            resourcesArscBytes?.let { writeStoredEntry(zos, "resources.arsc", it) }

            for ((name, data) in otherEntries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }

            // Write config.json
            zos.putNextEntry(ZipEntry("assets/www/config.json"))
            zos.write(configJson)
            zos.closeEntry()

            // Write project www files (for HTML or ZIP mode)
            if (project.sourceType != SourceType.URL && wwwDir.exists()) {
                wwwDir.walkTopDown().filter { it.isFile }.forEach { file ->
                    val rel = file.relativeTo(wwwDir).path.replace("\\", "/")
                    if (rel != "config.json") {
                        zos.putNextEntry(ZipEntry("assets/www/$rel"))
                        zos.write(file.readBytes())
                        zos.closeEntry()
                    }
                }
            }
        }

        signApk(context, unsignedApk, signedApk)
        unsignedApk.delete()

        project.lastApkPath = signedApk.absolutePath
        store.save(project)
        return signedApk
    }

    private fun writeStoredEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        val crc = CRC32().apply { update(data) }.value
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            this.crc = crc
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    private fun signApk(context: Context, inputApk: File, outputApk: File) {
        val ks = KeyStore.getInstance("PKCS12")
        context.assets.open("builder.p12").use { ks.load(it, "android".toCharArray()) }
        val alias = "html2apk"
        val key = ks.getKey(alias, "android".toCharArray()) as PrivateKey
        val cert = ks.getCertificate(alias) as X509Certificate

        val signerConfig = ApkSigner.SignerConfig.Builder(
            "HTML2APK",
            key,
            listOf(cert)
        ).build()

        ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setMinSdkVersion(24)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()
            .sign()
    }
}
