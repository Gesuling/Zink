package com.gesuling.zink.generator

import org.json.JSONArray
import java.util.ArrayList
import java.util.HashSet
import java.util.Locale

data class IconRecord(
    val id: String,
    val name: String,
    val packageName: String,
    val activityName: String,
    val imageUrl: String,
    val category: String,
    val version: String = "1.0"
)

object IconPackGeneratorCore {

    const val SCALE_FACTOR = "0.74"

    /**
     * Sanitizes a package/activity name into an Android-compliant resource name.
     * Must match [a-z0-9_]+ and start with a lowercase letter.
     */
    fun sanitizeResourceName(packageName: String, activityName: String = ""): String {
        val cleanPkg = packageName.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_")
        val prefix = "zink_ic_"
        if (cleanPkg.isEmpty()) return "${prefix}unknown"

        val baseName = if (cleanPkg.startsWith(prefix)) cleanPkg else "$prefix$cleanPkg"

        if (activityName.isNotBlank()) {
            val simpleAct = activityName.trim().substringAfterLast('.').lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_")
            if (simpleAct.isNotEmpty() && simpleAct != "mainactivity" && !baseName.endsWith(simpleAct)) {
                return "${baseName}_$simpleAct"
            }
        }
        return baseName
    }

    /**
     * Validates image binary data for PNG/JPEG headers and non-zero size.
     */
    fun validateImageData(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.isEmpty()) return false
        if (bytes.size < 8) return false

        // PNG Header: 0x89 0x50 0x4E 0x47
        val isPng = bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()

        // JPEG Header: 0xFF 0xD8 0xFF
        val isJpeg = bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()

        return isPng || isJpeg
    }

    /**
     * Deduplicates icon records deterministically by ComponentInfo{package/activity}.
     * Ignores records with blank package name or blank activity name.
     */
    fun filterAndDeduplicate(records: List<IconRecord>): List<IconRecord> {
        val valid = records.filter { it.packageName.isNotBlank() && it.activityName.isNotBlank() }
        val seen = HashSet<String>()
        val result = ArrayList<IconRecord>()

        for (record in valid) {
            val componentKey = "${record.packageName.trim()}/${record.activityName.trim()}".lowercase(Locale.US)
            if (seen.add(componentKey)) {
                result.add(record)
            }
        }
        return result
    }

    /**
     * Parses the raw JSON array response returned by Firestore runQuery REST API.
     */
    fun parseFirestoreQueryResponse(jsonText: String): List<IconRecord> {
        val array = JSONArray(jsonText)
        val list = ArrayList<IconRecord>()
        val len = array.length()
        for (i in 0 until len) {
            val item = array.optJSONObject(i) ?: continue
            val doc = item.optJSONObject("document") ?: continue
            val docName = doc.optString("name")
            val id = docName.substringAfterLast('/')
            val fields = doc.optJSONObject("fields") ?: continue

            val name = fields.optJSONObject("name")?.optString("stringValue")?.trim().orEmpty()
            val pkg = fields.optJSONObject("packageName")?.optString("stringValue")?.trim().orEmpty()
            val act = fields.optJSONObject("activityName")?.optString("stringValue")?.trim().orEmpty()
            val imageUrl = fields.optJSONObject("imageUrl")?.optString("stringValue")?.trim().orEmpty()
            val category = fields.optJSONObject("category")?.optString("stringValue")?.trim().orEmpty()
            val version = fields.optJSONObject("version")?.optString("stringValue") ?: "1.0"

            if (name.isNotBlank() && imageUrl.isNotBlank()) {
                list.add(IconRecord(id, name, pkg, act, imageUrl, category, version))
            }
        }
        return list
    }

    /**
     * Generates appfilter.xml containing scale factor and launcher component item mappings.
     */
    fun generateAppFilterXml(records: List<Pair<IconRecord, String>>, scaleFactor: String = SCALE_FACTOR): String {
        val sb = java.lang.StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        sb.append("<resources>\n")
        sb.append("    <!-- Masking rules for unthemed apps -->\n")
        sb.append("    <scale factor=\"").append(escapeXml(scaleFactor)).append("\" />\n\n")
        sb.append("    <!-- App Mappings -->\n")

        for (pair in records) {
            val record = pair.first
            val drawableName = pair.second
            val componentStr = "ComponentInfo{${escapeXml(record.packageName.trim())}/${escapeXml(record.activityName.trim())}}"
            sb.append("    <item component=\"")
                .append(componentStr)
                .append("\" drawable=\"")
                .append(escapeXml(drawableName))
                .append("\" />\n")
        }

        sb.append("</resources>\n")
        return sb.toString()
    }

    /**
     * Generates drawable.xml listing all generated icon drawables.
     */
    fun generateDrawableXml(drawableNames: List<String>): String {
        val sb = java.lang.StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        sb.append("<resources>\n")
        sb.append("    <version>1</version>\n")
        sb.append("    <category title=\"All Icons\" />\n")

        for (name in drawableNames.distinct().sorted()) {
            sb.append("    <item drawable=\"").append(escapeXml(name)).append("\" />\n")
        }

        sb.append("</resources>\n")
        return sb.toString()
    }

    /**
     * Generates theme_resources.xml for launcher theme discovery.
     */
    fun generateThemeResourcesXml(drawableNames: List<String>): String {
        val sb = java.lang.StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        sb.append("<resources>\n")
        sb.append("    <version>1</version>\n")
        sb.append("    <category title=\"In-App Remote Catalogue\" />\n")

        for (name in drawableNames.distinct().sorted()) {
            sb.append("    <item drawable=\"").append(escapeXml(name)).append("\" />\n")
        }

        sb.append("</resources>\n")
        return sb.toString()
    }

    fun escapeXml(text: String): String {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
