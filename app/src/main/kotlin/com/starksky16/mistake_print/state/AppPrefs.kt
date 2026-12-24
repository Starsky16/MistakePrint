package com.starksky16.mistake_print.state

import com.starksky16.mistake_print.domain.OutputMode
import java.io.File
import java.io.IOException

/** 界面偏好：与打印参数无关的那点小事。
 *
 * 单独立一份而不混进 `PaperProfile`：档案是「打印机的物理事实」；
 * 偏好是「上次选的输出模式」，两者生命周期完全不同。 */
data class AppPrefs(
    /** 上次选的输出模式（默认全文：粘贴 AI 输出即用）。 */
    val outputMode: OutputMode = OutputMode.fullText,
) {
    fun copyWith(outputMode: OutputMode? = null): AppPrefs =
        AppPrefs(outputMode = outputMode ?: this.outputMode)

    fun toJson(): Map<String, Any?> = mapOf("outputMode" to outputMode.name)

    companion object {
        /** 容错解码：字段缺了或类型不对都取默认值。 */
        fun fromJson(raw: Any?): AppPrefs {
            if (raw !is Map<*, *>) return AppPrefs()
            return AppPrefs(outputMode = OutputMode.fromName(raw["outputMode"]))
        }
    }
}

/** 偏好的持久化：应用私有目录下的 `prefs.json`。
 *
 * [rootProvider] 对应 Dart 的 `rootProvider`（`getApplicationSupportDirectory`），
 * 由调用方注入存档根目录；测试可直接传临时目录。 */
class AppPrefsStore(
    private val rootProvider: () -> File,
) {
    companion object {
        const val kFileName = "prefs.json"
    }

    /** 存档文件路径。Dart 版为 `File('${root.path}${Platform.pathSeparator}$kFileName')`。 */
    fun file(): File = File(rootProvider(), kFileName)

    /** 读偏好；**预期内的失败都回落默认值**。
     *
     * 这里破例吞掉两类预期异常：偏好只决定输出模式，读不到就用默认值继续，
     * 不值得为它中断启动。其余异常照常上抛，免得把真 bug 也一起盖住。 */
    fun load(): AppPrefs = try {
        val target = file()
        if (!target.exists()) AppPrefs()
        else AppPrefs.fromJson(parseJsonObject(target.readText()))
    } catch (error: IOException) {
        println("[偏好] 读取失败，改用默认值：$error")
        AppPrefs()
    } catch (error: JsonFormatException) {
        println("[偏好] 存档内容损坏，改用默认值：$error")
        AppPrefs()
    }

    /** 写偏好。失败同样只记日志：偏好写不进去不影响出图。 */
    fun save(prefs: AppPrefs) {
        try {
            val target = file()
            target.parentFile?.mkdirs()
            target.writeText(writeJsonObject(prefs.toJson()))
        } catch (error: IOException) {
            println("[偏好] 写入失败：$error")
        }
    }
}

/** 极简 JSON 解析异常，对应 Dart 的 `FormatException`。 */
class JsonFormatException(message: String) : Exception(message)

/** 解析 JSON 对象，仅支持偏好存档需要的字符串键值；语法错误抛 [JsonFormatException]。 */
private fun parseJsonObject(text: String): Map<String, Any?> {
    val parser = JsonParser(text)
    val value = parser.parseValue()
    parser.skipWhitespace()
    if (parser.pos != text.length) throw JsonFormatException("尾部存在多余内容")
    if (value !is Map<*, *>) return emptyMap()
    @Suppress("UNCHECKED_CAST")
    return value as Map<String, Any?>
}

/** 序列化 JSON 对象，仅输出偏好存档所需的字符串键值。 */
private fun writeJsonObject(map: Map<String, Any?>): String = buildString {
    append('{')
    var first = true
    for ((key, value) in map) {
        if (!first) append(',')
        first = false
        append(quoteJson(key))
        append(':')
        append(quoteJson(value?.toString() ?: ""))
    }
    append('}')
}

private fun quoteJson(value: String): String = buildString {
    append('"')
    for (ch in value) {
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch < ' ') {
                append("\\u%04x".format(ch.code))
            } else {
                append(ch)
            }
        }
    }
    append('"')
}

/** 只认 JSON 对象 / 字符串 / 数字 / true / false / null 的最小递归下降解析器。 */
private class JsonParser(private val text: String) {
    var pos = 0
        private set

    fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\n\r") pos++
    }

    fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= text.length) throw JsonFormatException("意外的结尾")
        return when (text[pos]) {
            '{' -> parseObject()
            '"' -> parseString()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            else -> parseNumber()
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        val map = mutableMapOf<String, Any?>()
        skipWhitespace()
        if (pos < text.length && text[pos] == '}') {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            if (pos >= text.length || text[pos] != '"') throw JsonFormatException("对象键必须是字符串")
            val key = parseString()
            skipWhitespace()
            if (pos >= text.length || text[pos] != ':') throw JsonFormatException("缺少冒号")
            pos++
            map[key] = parseValue()
            skipWhitespace()
            if (pos >= text.length) throw JsonFormatException("对象未闭合")
            when (text[pos]) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw JsonFormatException("对象分隔符非法")
            }
        }
    }

    private fun parseString(): String {
        pos++ // '"'
        val sb = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when {
                ch == '"' -> return sb.toString()
                ch == '\\' -> {
                    if (pos >= text.length) throw JsonFormatException("转义未闭合")
                    when (val esc = text[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) throw JsonFormatException("Unicode 转义不完整")
                            val hex = text.substring(pos, pos + 4)
                            val code = hex.toIntOrNull(16) ?: throw JsonFormatException("Unicode 转义非法")
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> throw JsonFormatException("非法转义 \\$esc")
                    }
                }
                ch < ' ' -> throw JsonFormatException("字符串内含未转义控制字符")
                else -> sb.append(ch)
            }
        }
        throw JsonFormatException("字符串未闭合")
    }

    private fun parseLiteral(literal: String, value: Any?): Any? {
        if (!text.startsWith(literal, pos)) throw JsonFormatException("非法字面量")
        pos += literal.length
        return value
    }

    private fun parseNumber(): Any? {
        val start = pos
        if (pos < text.length && text[pos] == '-') pos++
        while (pos < text.length && text[pos] in '0'..'9') pos++
        if (pos < text.length && text[pos] == '.') {
            pos++
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
            pos++
            if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        if (pos == start) throw JsonFormatException("非法 JSON 值")
        return text.substring(start, pos)
    }
}
