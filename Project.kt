package com.htmltoapk.builder.model

import org.json.JSONObject

enum class SourceType {
    HTML, ZIP, URL
}

data class Project(
    val id: String,
    var appName: String,
    var packageName: String,
    var sourceType: SourceType = SourceType.HTML,
    var url: String = "",
    var fullscreen: Boolean = false,
    var orientation: String = "auto",
    var hasCustomIcon: Boolean = false,
    var lastApkPath: String = "",
    var updatedAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("appName", appName)
        put("packageName", packageName)
        put("sourceType", sourceType.name)
        put("url", url)
        put("fullscreen", fullscreen)
        put("orientation", orientation)
        put("hasCustomIcon", hasCustomIcon)
        put("lastApkPath", lastApkPath)
        put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(obj: JSONObject): Project {
            val typeStr = obj.optString("sourceType", "HTML")
            val type = runCatching { SourceType.valueOf(typeStr) }.getOrDefault(SourceType.HTML)
            return Project(
                id = obj.getString("id"),
                appName = obj.optString("appName", "My App"),
                packageName = obj.optString("packageName", "com.example.myapp"),
                sourceType = type,
                url = obj.optString("url", ""),
                fullscreen = obj.optBoolean("fullscreen", false),
                orientation = obj.optString("orientation", "auto"),
                hasCustomIcon = obj.optBoolean("hasCustomIcon", false),
                lastApkPath = obj.optString("lastApkPath", ""),
                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
            )
        }
    }
}
