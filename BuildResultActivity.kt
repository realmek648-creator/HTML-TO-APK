package com.htmltoapk.builder.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.htmltoapk.builder.R
import com.htmltoapk.builder.model.ProjectStore
import java.io.File
import java.util.Locale

class BuildResultActivity : AppCompatActivity() {

    private lateinit var apkFile: File

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_build_result)

        val store = ProjectStore(this)
        val projectId = intent.getStringExtra("project_id").orEmpty()
        val apkPath = intent.getStringExtra("apk_path").orEmpty()
        apkFile = File(apkPath)

        val project = store.getById(projectId)
        val iconView = findViewById<ImageView>(R.id.resultIcon)
        val titleView = findViewById<TextView>(R.id.resultTitle)
        val detailsView = findViewById<TextView>(R.id.resultDetails)

        if (project != null) {
            titleView.text = "${project.appName} Built!"
            val iconFile = store.getIconFile(project.id)
            if (project.hasCustomIcon && iconFile.exists()) {
                iconView.setImageBitmap(BitmapFactory.decodeFile(iconFile.absolutePath))
            }
        }

        val sizeMb = if (apkFile.exists()) {
            String.format(Locale.US, "%.2f MB", apkFile.length() / (1024.0 * 1024.0))
        } else "0 MB"
        detailsView.text = "${apkFile.name} • $sizeMb\nSigned with v1/v2/v3 APK Signature"

        findViewById<MaterialButton>(R.id.installApkBtn).setOnClickListener {
            installApk()
        }

        findViewById<MaterialButton>(R.id.shareApkBtn).setOnClickListener {
            shareApk()
        }

        findViewById<MaterialButton>(R.id.backHomeBtn).setOnClickListener {
            finish()
        }
    }

    private fun getApkUri(): Uri {
        return FileProvider.getUriForFile(this, "${packageName}.fileprovider", apkFile)
    }

    private fun installApk() {
        if (!apkFile.exists()) {
            Toast.makeText(this, "APK file not found", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Allow 'Install unknown apps' for HTML to APK Builder", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(getApkUri(), "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun shareApk() {
        if (!apkFile.exists()) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, getApkUri())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share APK"))
    }
}
