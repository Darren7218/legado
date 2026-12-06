package io.legado.app.help.storage

import android.content.Context
import android.content.SharedPreferences
import org.w3c.dom.Element
import org.xml.sax.SAXParseException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.LinkedHashMap
import java.util.UUID
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

internal fun writePreferenceSnapshot(
    @Suppress("UNUSED_PARAMETER") context: Context,
    path: String,
    fileName: String,
    populate: SharedPreferences.Editor.() -> Unit,
) {
    val directory = File(path).apply {
        check(mkdirs() || isDirectory) { "无法创建配置备份目录" }
    }
    val collector = MapPreferenceEditor().apply(populate)
    writePreferenceMapToXml(File(directory, "${fileName}.xml"), collector.values)
}

internal fun readPreferenceSnapshot(
    @Suppress("UNUSED_PARAMETER") context: Context,
    path: String,
    fileName: String,
): Map<String, *>? {
    val source = File(File(path), "${fileName}.xml").takeIf { it.isFile } ?: return null
    return readPreferenceMapFromXml(source)
}

internal fun writePreferenceMapToXml(file: File, values: Map<String, Any?>) {
    val parent = file.parentFile ?: File(".")
    check(parent.isDirectory || parent.mkdirs()) {
        "Cannot create preference snapshot directory: ${parent.absolutePath}"
    }
    val xml = buildPreferenceXml(values)
    val tempFile = File(parent, "${file.name}.tmp.${UUID.randomUUID()}")
    var succeeded = false
    try {
        FileOutputStream(tempFile).use { output ->
            output.write(xml.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        if (tempFile.renameTo(file)) {
            succeeded = true
            return
        }
        if (file.exists()) {
            val backupFile = File(parent, "${file.name}.bak.${UUID.randomUUID()}")
            if (!file.renameTo(backupFile)) {
                throw IOException("Failed to rotate existing preference snapshot: ${file.name}")
            }
            if (tempFile.renameTo(file)) {
                backupFile.delete()
                succeeded = true
                return
            }
            backupFile.renameTo(file)
            throw IOException("Failed to replace preference snapshot: ${file.name}")
        }
        throw IOException("Failed to write preference snapshot: ${file.name}")
    } finally {
        if (!succeeded) {
            tempFile.delete()
        }
    }
}

internal fun readPreferenceMapFromXml(file: File): Map<String, Any?>? {
    if (!file.isFile) return null
    val rawXml = file.readText(Charsets.UTF_8)
    if (UNSAFE_XML_DECL_REGEX.containsMatchIn(rawXml)) {
        throw SAXParseException(
            "DOCTYPE is disallowed when the feature \"http://apache.org/xml/features/disallow-doctype-decl\" is set to true.",
            null,
        )
    }
    val factory = DocumentBuilderFactory.newInstance().apply {
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { isXIncludeAware = false }
        runCatching { isExpandEntityReferences = false }
    }
    val document = factory.newDocumentBuilder().parse(rawXml.byteInputStream(Charsets.UTF_8))
    val root = document.documentElement ?: return null
    if (root.tagName != "map") return null
    val result = LinkedHashMap<String, Any?>()
    val children = root.childNodes
    for (i in 0 until children.length) {
        val node = children.item(i)
        if (node !is Element) continue
        val name = node.getAttribute("name")
        if (name.isEmpty()) continue
        when (node.tagName) {
            "string" -> result[name] = node.textContent
            "int" -> node.getAttribute("value").toIntOrNull()?.let { result[name] = it }
            "long" -> node.getAttribute("value").toLongOrNull()?.let { result[name] = it }
            "float" -> node.getAttribute("value").toFloatOrNull()?.let { result[name] = it }
            "boolean" -> result[name] = node.getAttribute("value").toBooleanStrictOrNull() ?: false
            "null" -> result[name] = null
            "set" -> {
                val items = linkedSetOf<String>()
                val setChildren = node.childNodes
                for (j in 0 until setChildren.length) {
                    val itemNode = setChildren.item(j)
                    if (itemNode is Element && itemNode.tagName == "string") {
                        items.add(itemNode.textContent)
                    }
                }
                result[name] = items
            }
        }
    }
    return result
}

private fun buildPreferenceXml(values: Map<String, Any?>): String = buildString {
    append("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n")
    append("<map>\n")
    values.forEach { (key, value) ->
        val escapedKey = escapeXmlAttr(key)
        when (value) {
            null -> append("    <null name=\"").append(escapedKey).append("\" />\n")
            is String -> append("    <string name=\"").append(escapedKey).append("\">")
                .append(escapeXmlText(value)).append("</string>\n")
            is Int -> append("    <int name=\"").append(escapedKey).append("\" value=\"")
                .append(value).append("\" />\n")
            is Long -> append("    <long name=\"").append(escapedKey).append("\" value=\"")
                .append(value).append("\" />\n")
            is Float -> append("    <float name=\"").append(escapedKey).append("\" value=\"")
                .append(value).append("\" />\n")
            is Boolean -> append("    <boolean name=\"").append(escapedKey).append("\" value=\"")
                .append(value).append("\" />\n")
            is Set<*> -> {
                append("    <set name=\"").append(escapedKey).append("\">\n")
                value.filterIsInstance<String>().forEach { item ->
                    append("        <string>").append(escapeXmlText(item)).append("</string>\n")
                }
                append("    </set>\n")
            }
        }
    }
    append("</map>\n")
}

private fun escapeXmlAttr(value: String): String =
    escapeXmlText(value).replace("\"", "&quot;").replace("'", "&apos;")

private val UNSAFE_XML_DECL_REGEX = Regex("<!(?:DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE)

private fun isValidXml10CodePoint(cp: Int): Boolean {
    return cp == 0x09 || cp == 0x0A || cp == 0x0D ||
        (cp in 0x20..0xD7FF) ||
        (cp in 0xE000..0xFFFD) ||
        (cp in 0x10000..0x10FFFF)
}

private fun escapeXmlText(value: String): String = buildString(value.length) {
    var i = 0
    while (i < value.length) {
        val cp = value.codePointAt(i)
        when {
            cp == '&'.code -> append("&amp;")
            cp == '<'.code -> append("&lt;")
            cp == '>'.code -> append("&gt;")
            isValidXml10CodePoint(cp) -> appendCodePoint(cp)
        }
        i += Character.charCount(cp)
    }
}

private class MapPreferenceEditor : SharedPreferences.Editor {
    val values = LinkedHashMap<String, Any?>()

    override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
        if (value == null) values.remove(key) else values[key] = value
    }

    override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor = apply {
        if (values == null) this.values.remove(key) else this.values[key] = LinkedHashSet(values)
    }

    override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply {
        values[key] = value
    }

    override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply {
        values[key] = value
    }

    override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply {
        values[key] = value
    }

    override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply {
        values[key] = value
    }

    override fun remove(key: String): SharedPreferences.Editor = apply {
        values.remove(key)
    }

    override fun clear(): SharedPreferences.Editor = apply {
        values.clear()
    }

    override fun commit(): Boolean = true

    override fun apply() {}
}
