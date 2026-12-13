package com.htmltoapk.builder.model

import android.content.Context
import org.json.JSONArray
import java.io.File

class ProjectStore(private val context: Context) {

    private val prefs = context.getSharedPreferences("html2apk_projects", Context.MODE_PRIVATE)

    fun getAll(): MutableList<Project> {
        val raw = prefs.getString("projects_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val list = mutableListOf<Project>()
        for (i in 0 until arr.length()) {
            list.add(Project.fromJson(arr.getJSONObject(i)))
        }
        return list.sortedByDescending { it.updatedAt }.toMutableList()
    }

    fun getById(id: String): Project? = getAll().find { it.id == id }

    fun save(project: Project) {
        project.updatedAt = System.currentTimeMillis()
        val list = getAll()
        val idx = list.indexOfFirst { it.id == project.id }
        if (idx >= 0) list[idx] = project else list.add(0, project)
        persist(list)
    }

    fun delete(id: String) {
        val list = getAll().filterNot { it.id == id }
        persist(list)
        getProjectDir(id).deleteRecursively()
    }

    private fun persist(list: List<Project>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("projects_json", arr.toString()).apply()
    }

    fun getProjectDir(id: String): File = File(context.filesDir, "projects/$id").apply { mkdirs() }
    fun getWwwDir(id: String): File = File(getProjectDir(id), "www").apply { mkdirs() }
    fun getIconFile(id: String): File = File(getProjectDir(id), "icon.png")
    fun getOutputApkFile(appName: String): File {
        val safeName = appName.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "app" }
        val apksDir = File(context.filesDir, "apks").apply { mkdirs() }
        return File(apksDir, "${safeName}.apk")
    }
}
