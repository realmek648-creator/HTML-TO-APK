package com.htmltoapk.builder.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.htmltoapk.builder.R
import com.htmltoapk.builder.apk.ApkBuilder
import com.htmltoapk.builder.model.Project
import com.htmltoapk.builder.model.ProjectStore
import com.htmltoapk.builder.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

class EditorActivity : AppCompatActivity() {

    private lateinit var store: ProjectStore
    private lateinit var project: Project

    private lateinit var iconPreview: ImageView
    private lateinit var appNameInput: TextInputEditText
    private lateinit var packageNameInput: TextInputEditText
    private lateinit var sourceTypeGroup: RadioGroup
    private lateinit var filePickerRow: LinearLayout
    private lateinit var sourceStatusText: TextView
    private lateinit var urlInputLayout: TextInputLayout
    private lateinit var urlInput: TextInputEditText
    private lateinit var fullscreenSwitch: MaterialSwitch
    private lateinit var orientationSpinner: Spinner

    private val orientations = listOf("auto", "portrait", "landscape")

    private val pickIconLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) saveCustomIcon(uri)
    }

    private val pickSourceLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importSourceFile(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_editor)

        store = ProjectStore(this)
        val existingId = intent.getStringExtra("project_id")
        project = if (existingId != null) {
            store.getById(existingId) ?: createNewProject()
        } else {
            createNewProject()
        }

        val toolbar = findViewById<MaterialToolbar>(R.id.editorToolbar)
        toolbar.setNavigationOnClickListener { finish() }

        iconPreview = findViewById(R.id.iconPreview)
        appNameInput = findViewById(R.id.appNameInput)
        packageNameInput = findViewById(R.id.packageNameInput)
        sourceTypeGroup = findViewById(R.id.sourceTypeGroup)
        filePickerRow = findViewById(R.id.filePickerRow)
        sourceStatusText = findViewById(R.id.sourceStatusText)
        urlInputLayout = findViewById(R.id.urlInputLayout)
        urlInput = findViewById(R.id.urlInput)
        fullscreenSwitch = findViewById(R.id.fullscreenSwitch)
        orientationSpinner = findViewById(R.id.orientationSpinner)

        orientationSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Auto Rotate", "Portrait", "Landscape")
        )

        populateFields()

        findViewById<MaterialButton>(R.id.pickIconBtn).setOnClickListener {
            pickIconLauncher.launch("image/*")
        }

        findViewById<MaterialButton>(R.id.pickSourceFileBtn).setOnClickListener {
            pickSourceLauncher.launch("*/*")
        }

        sourceTypeGroup.setOnCheckedChangeListener { _, checkedId ->
            project.sourceType = when (checkedId) {
                R.id.radioZip -> SourceType.ZIP
                R.id.radioUrl -> SourceType.URL
                else -> SourceType.HTML
            }
            updateSourceUiVisibility()
        }

        findViewById<MaterialButton>(R.id.previewBtn).setOnClickListener {
            if (!saveFieldsToProject()) return@setOnClickListener
            startActivity(Intent(this, PreviewActivity::class.java).apply {
                putExtra("project_id", project.id)
            })
        }

        findViewById<MaterialButton>(R.id.buildApkBtn).setOnClickListener {
            if (!saveFieldsToProject()) return@setOnClickListener
            buildNow()
        }
    }

    private fun createNewProject(): Project {
        val id = UUID.randomUUID().toString()
        return Project(
            id = id,
            appName = "My Web App",
            packageName = "com.example.mywebapp"
        )
    }

    private fun populateFields() {
        appNameInput.setText(project.appName)
        packageNameInput.setText(project.packageName)
        urlInput.setText(project.url)
        fullscreenSwitch.isChecked = project.fullscreen
        orientationSpinner.setSelection(orientations.indexOf(project.orientation).coerceAtLeast(0))

        when (project.sourceType) {
            SourceType.HTML -> findViewById<RadioButton>(R.id.radioHtml).isChecked = true
            SourceType.ZIP -> findViewById<RadioButton>(R.id.radioZip).isChecked = true
            SourceType.URL -> findViewById<RadioButton>(R.id.radioUrl).isChecked = true
        }

        val iconFile = store.getIconFile(project.id)
        if (project.hasCustomIcon && iconFile.exists()) {
            iconPreview.setImageBitmap(BitmapFactory.decodeFile(iconFile.absolutePath))
        }

        updateSourceUiVisibility()
        updateSourceStatusLabel()
    }

    private fun updateSourceUiVisibility() {
        val isUrl = project.sourceType == SourceType.URL
        filePickerRow.visibility = if (isUrl) View.GONE else View.VISIBLE
        urlInputLayout.visibility = if (isUrl) View.VISIBLE else View.GONE
    }

    private fun updateSourceStatusLabel() {
        val wwwDir = store.getWwwDir(project.id)
        val hasIndex = File(wwwDir, "index.html").exists()
        val count = wwwDir.walkTopDown().filter { it.isFile }.count()
        sourceStatusText.text = if (hasIndex) {
            "Ready ($count file${if (count == 1) "" else "s"} loaded)"
        } else {
            "No index.html loaded yet"
        }
    }

    private fun saveCustomIcon(uri: Uri) {
        try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            var sampleSize = 1
            while (boundsOpts.outWidth / sampleSize > 512 || boundsOpts.outHeight / sampleSize > 512) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            contentResolver.openInputStream(uri)?.use { input ->
                val bmp = BitmapFactory.decodeStream(input, null, decodeOpts) ?: return
                val scaled = Bitmap.createScaledBitmap(bmp, 192, 192, true)
                if (bmp != scaled) bmp.recycle()
                val outFile = store.getIconFile(project.id)
                FileOutputStream(outFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                project.hasCustomIcon = true
                iconPreview.setImageBitmap(scaled)
                store.save(project)
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Could not load icon image", Toast.LENGTH_SHORT).show()
        }
    }

    private fun importSourceFile(uri: Uri) {
        val wwwDir = store.getWwwDir(project.id)
        wwwDir.deleteRecursively()
        wwwDir.mkdirs()

        try {
            if (project.sourceType == SourceType.ZIP) {
                contentResolver.openInputStream(uri)?.use { input ->
                    ZipInputStream(input).use { zis ->
                        val canonicalRoot = wwwDir.canonicalPath
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                val outFile = File(wwwDir, entry.name)
                                if (outFile.canonicalPath.startsWith(canonicalRoot)) {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                                }
                            }
                            entry = zis.nextEntry
                        }
                    }
                }
                // Auto-flatten if ZIP had a single wrapper folder containing index.html
                if (!File(wwwDir, "index.html").exists()) {
                    val topDirs = wwwDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
                    if (topDirs.size == 1 && File(topDirs[0], "index.html").exists()) {
                        topDirs[0].listFiles()?.forEach { child ->
                            child.renameTo(File(wwwDir, child.name))
                        }
                        topDirs[0].deleteRecursively()
                    }
                }
            } else {
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(File(wwwDir, "index.html")).use { fos ->
                        input.copyTo(fos)
                    }
                }
            }
            updateSourceStatusLabel()
            store.save(project)
            Toast.makeText(this, "Source imported!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to import file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveFieldsToProject(): Boolean {
        val name = appNameInput.text?.toString()?.trim().orEmpty()
        val pkg = packageNameInput.text?.toString()?.trim().orEmpty()

        if (name.isBlank()) {
            appNameInput.error = "App name is required"
            return false
        }
        val pkgRegex = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
        if (!pkgRegex.matches(pkg)) {
            packageNameInput.error = "Use valid format like com.example.myapp"
            return false
        }

        if (project.sourceType == SourceType.URL) {
            val u = urlInput.text?.toString()?.trim().orEmpty()
            if (!u.startsWith("http://") && !u.startsWith("https://")) {
                urlInput.error = "Enter a valid http:// or https:// URL"
                return false
            }
            project.url = u
        } else if (!File(store.getWwwDir(project.id), "index.html").exists()) {
            Toast.makeText(this, "Please select an HTML file or ZIP containing index.html", Toast.LENGTH_SHORT).show()
            return false
        }

        project.appName = name
        project.packageName = pkg
        project.fullscreen = fullscreenSwitch.isChecked
        project.orientation = orientations[orientationSpinner.selectedItemPosition]
        store.save(project)
        return true
    }

    private fun buildNow() {
        val progressDialog: AlertDialog = MaterialAlertDialogBuilder(this)
            .setTitle("Building APK...")
            .setMessage("Packaging ${project.appName} and signing...")
            .setCancelable(false)
            .show()

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ApkBuilder.build(this@EditorActivity, store, project) }
            }
            progressDialog.dismiss()
            result.onSuccess { apkFile ->
                startActivity(Intent(this@EditorActivity, BuildResultActivity::class.java).apply {
                    putExtra("project_id", project.id)
                    putExtra("apk_path", apkFile.absolutePath)
                })
                finish()
            }.onFailure { err ->
                MaterialAlertDialogBuilder(this@EditorActivity)
                    .setTitle("Build Failed")
                    .setMessage(err.message ?: "Unknown error while building APK.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }
}
