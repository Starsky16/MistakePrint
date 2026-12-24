package com.starksky16.mistake_print.domain

// 输入预处理层（计划 §5.1a）。
//
// 定位：夹在「用户粘贴的原文」与 `tokenize()` 之间的一道**纯函数**。AI 生成的解答
// 通常是「裸 LaTeX + Markdown 噪声」——`\frac{1}{2}` 没有 `$`、`- ` 列表标记、
// emoji、`**加粗**`，而 `tokenize()` 只认四种定界符。这一层负责把前者翻译成后者
// 认识的形态，**`tokenize()` 本身一行不改**，两层可各自独立测试。
//
// 不做 IO、不依赖 Flutter，可脱离渲染单独测试。

/** 输出模式：只打印题干，还是连解答一起打。 */
enum class OutputMode {
    /** 只保留题干段（首个「解：」「第一步」这类分界之前的内容）。 */
    stemOnly,

    /** 原文全文（默认：粘贴 AI 输出即用）。 */
    fullText;

    val label: String
        get() = when (this) {
            stemOnly -> "只打印题干"
            fullText -> "题干 + 解答"
        }

    companion object {
        /** 从存档里还原；认不出来一律回落 [fullText]（宁可多打，不可漏打）。 */
        fun fromName(raw: Any?): OutputMode {
            for (mode in entries) {
                if (mode.name == raw) return mode
            }
            return fullText
        }
    }
}

/** 一次预处理的产物。 */
data class PreprocessResult(
    /** 可以直接喂给 `tokenize()` 的文本。 */
    val text: String,
    val report: PreprocessReport,
)

/** 预处理过程中的可见改动。
 *
 * 「噪声不静默吞掉」是计划 §5.1a 的硬要求：删掉的 emoji、裁掉的行、嗅探出的公式
 * 都要能报出来，让用户有机会发现「识别错了」。
 */
class PreprocessReport(
    /** 工序 0 里被占位符保护起来的、本来就有定界符的公式数。 */
    val protectedSpans: Int = 0,
    /** 工序 1 里删掉的 emoji 字符数。 */
    val emojiRemoved: Int = 0,
    /** 工序 2 / 工序 3 里被包上定界符的公式数。 */
    val formulasSniffed: Int = 0,
    /** 题干模式下被裁掉的非空行数。 */
    val paragraphsDropped: Int = 0,
    /** 需要提醒用户的问题（例如找不到解答分界）。 */
    val warnings: List<String> = emptyList(),
) {
    private val parts: List<String>
        get() = buildList {
            if (formulasSniffed > 0) add("识别到 $formulasSniffed 处公式")
            if (protectedSpans > 0) add("原有 $protectedSpans 处公式保持原样")
            if (emojiRemoved > 0) add("已移除 $emojiRemoved 个表情符号")
            if (paragraphsDropped > 0) add("已按「只打印题干」裁掉 $paragraphsDropped 行解答")
        }

    val isEmpty: Boolean
        get() = protectedSpans == 0 &&
            emojiRemoved == 0 &&
            formulasSniffed == 0 &&
            paragraphsDropped == 0 &&
            warnings.isEmpty()

    /** 输入页那一行小结。 */
    val summaryLine: String
        get() = if (isEmpty) "未识别到公式，将按纯文本排版" else parts.joinToString(" · ")

    /** 预览页的提示行（含 warning）。 */
    val notices: List<String>
        get() = parts + warnings
}

/** 把用户粘贴的原文清洗成 `tokenize()` 认识的样子。
 *
 * 四道工序见计划 §5.1a：① 保护已有定界符 → ② 行级清洗 → ③ 行级分类 →
 * ④ 行内切分。两种模式的裁剪点在 ② 与 ③ 之间。
 */
fun preprocess(raw: String, mode: OutputMode): PreprocessResult {
    val counters = Counters()

    // 换行归一必须排在保护之前，否则跨行的 `$$…$$` 会把 `\r` 一起带进占位符原文。
    val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")

    // 工序 0：已有定界符整段抽出，避免「已知 $x$ 满足 \frac{1}{2}」被二次包裹。
    val protector = Protector(normalized)
    val guarded = protector.guard()

    // 工序 1：行级清洗。
    var lines: List<String> = guarded.split("\n").map { line -> cleanLine(line, counters) }
    lines = trimBlankEdges(collapseBlankLines(lines))

    // 两种模式的裁剪点。
    val warnings = mutableListOf<String>()
    if (mode == OutputMode.stemOnly) {
        val cut = findSolutionStart(lines)
        if (cut > 0) {
            counters.paragraphsDropped = lines.drop(cut).count { line -> line.trim().isNotEmpty() }
            lines = trimBlankEdges(lines.subList(0, cut))
        } else {
            warnings.add("没找到「解：」这类解答分界，已按全文处理")
        }
    }

    // 工序 2 / 工序 3：逐行分类与行内切分。
    val out = StringBuilder()
    for (i in lines.indices) {
        if (i > 0) out.append('\n')
        out.append(processLine(lines[i], counters))
    }

    return PreprocessResult(
        protector.restore(out.toString()),
        PreprocessReport(
            protectedSpans = protector.count,
            emojiRemoved = counters.emojiRemoved,
            formulasSniffed = counters.formulasSniffed,
            paragraphsDropped = counters.paragraphsDropped,
            warnings = warnings,
        ),
    )
}

// ---------------------------------------------------------------------------
// 工序 0：已有定界符保护
// ---------------------------------------------------------------------------

/** 占位符的起止标记：`\u0001<序号>\u0002`。
 *
 * 用控制字符而不是 `@@0@@` 之类：粘贴进来的正文里不可能出现它们，撞不上。
 */
private const val guardOpen = "\u0001"
private const val guardClose = "\u0002"

/** 定界符字面量：Dart 里 `$` 要转义，集中放两处省得满屏 `r'$'`。 */
private const val dollar = "$"

/** 嗅探出的行内公式用 `\(…\)` 而不是 `$…$`。
 *
 * 原因：`tokenize()` 的价格启发式会把「前一字符是空白、后一字符是数字」的 `$`
 * 当成钱，于是 `$0 < \frac{1}{2} < 1$` 整段退化成纯文本。`\(…\)` 没有这层歧义。
 */
private const val inlineOpen = "\\("
private const val inlineClose = "\\)"

/** 块级公式照旧用 `$$…$$`：`$$` 长定界符优先，不经过价格启发式。 */
private const val blockDelimiter = "$$"

/** 价格候选结果：`(闭合下标, 要不要改写成 \(…\))`。 */
private data class DollarPair(val end: Int, val rewriteInline: Boolean)

/** 把**已经成对**的公式定界符整段换成占位符，处理完再原样还原。
 *
 * 未配对的定界符不算保护对象——那是 `tokenize()` lenient 分支的活。
 */
private class Protector(private val input: String) {
    private val spans = mutableListOf<String>()

    /** 与 [spans] 一一对应：该片段还原时要不要把 `$…$` 改写成 `\(…\)`。 */
    private val rewriteInline = mutableListOf<Boolean>()

    val count: Int
        get() = spans.size

    /** 定界符对：`(开始, 结束)`，长的排在前面。
     *
     * 单个 `$` 不在这里：它要过价格启发式，走 [dollarSpan] 那条专门的路。
     */
    private val delimiters: List<Pair<String, String>> = listOf(
        "$$" to "$$",
        "\\[" to "\\]",
        "\\(" to "\\)",
    )

    fun guard(): String {
        val out = StringBuilder()
        var i = 0
        while (i < input.length) {
            // `$…$` 单独处理：价格启发式会判错（见 [dollarSpan]）。
            if (input[i] == '$' && !input.startsWith("$$", i)) {
                val pair = dollarSpan(i)
                if (pair != null) {
                    out.append(
                        push(
                            input.substring(i, pair.end + 1),
                            rewriteInline = pair.rewriteInline,
                        ),
                    )
                    i = pair.end + 1
                    continue
                }
                // 判不出是一对公式（真价格、或没闭合）：原样吐出，
                // 交给 tokenize() 的价格启发式与 lenient 分支。
                out.append('$')
                i++
                continue
            }
            val pair = delimiterAt(i)
            if (pair != null) {
                val open = pair.first
                val close = pair.second
                val end = findClose(i + open.length, close)
                if (end >= 0) {
                    out.append(push(input.substring(i, end + close.length)))
                    i = end + close.length
                    continue
                }
                // 没配对：原样吐出，交给 tokenize() 的 lenient 分支。
                out.append(open)
                i += open.length
                continue
            }
            if (input[i] == '\\' && i + 1 < input.length) {
                // 转义对（`\$` `\\` `\{` `\}`）整体跳过，不参与定界符判定。
                out.append(input.substring(i, i + 2))
                i += 2
                continue
            }
            out.append(input[i])
            i++
        }
        return out.toString()
    }

    /** 存一段占位原文，返回该片段对应的占位符。
     *
     * [rewriteInline] 为 true 时，还原阶段把它改写成 `\(…\)`。
     */
    private fun push(span: String, rewriteInline: Boolean = false): String {
        spans.add(span)
        this.rewriteInline.add(rewriteInline)
        return "${guardOpen}${spans.size - 1}${guardClose}"
    }

    /** 判断 [i] 处是不是某个定界符的起点；长定界符优先（`$$` 先于 `$`）。 */
    private fun delimiterAt(i: Int): Pair<String, String>? {
        for (pair in delimiters) {
            if (input.startsWith(pair.first, i)) return pair
        }
        return null
    }

    /** 拿 [start] 处的 `$` 向前找配对的 `$`。
     *
     * 返回 `(闭合下标, 要不要改写成 \(…\))`；判不出是公式就返回 null，把它留给
     * `tokenize()` 的价格启发式或 lenient 分支。
     *
     * 分两条路（计划 §5.1a）：
     *   - **不像价格**（`$x$`、`$a \neq 0$`）：走老路子——找到第一个非价格的 `$`
     *     就收，内容原样保留 `$…$`，交给 `tokenize()` 正常处理。
     *   - **像价格**（`$150^\circ$`、`$0 \in A$`）：`tokenize()` 会把开头的 `$` 当钱，
     *     于是这里的 `$` 只能自己判。若区间内容经 [looksLikeMath] 判为数学，就保护
     *     起来并在还原时改写成 `\(…\)`——`\(…\)` 不过价格启发式。
     *     内容真像人话（`$5，另一个 $8`）就返回 null，维持「货币字面量」老行为。
     */
    private fun dollarSpan(start: Int): DollarPair? {
        val moneyish = isLiteralDollar(start)
        var i = start + 1
        while (i < input.length) {
            if (input[i] == '\\' && i + 1 < input.length) {
                i += 2
                continue
            }
            if (!input.startsWith("$", i)) {
                i++
                continue
            }
            // 单个 `$` 不被 `$$` 的开头骗走。
            if (input.startsWith("$$", i)) {
                i += 2
                continue
            }
            if (!moneyish) {
                // `$5` 这种价格不是闭合定界符，跳过。
                if (isLiteralDollar(i)) {
                    i += 2
                    continue
                }
                return DollarPair(i, false)
            }
            return if (looksLikeMath(input.substring(start + 1, i))) {
                DollarPair(i, true)
            } else {
                null
            }
        }
        return null
    }

    /** 区间内容像不像数学：不含人话（中日韩文字与全角标点），也不跨行。
     *
     * 判据刻意放宽到「没有汉字」这一条。`$8$` 这类单数字片段本身没有数学特征，
     * 但它的 `$` 落在像价格的位置上：不保护的话，这个落单的 `$` 会去跟后文某个
     * `$` 错配，把整段 token 结构带崩；`tokenize()` 也会把它当货币字面量，让热量
     * 纸上凭空印出两个 `$`。代价是英文里的 `$5 and $8` 可能被当公式——中文语料里
     * 可忽略，而 `$5，另一个 $8` 这类含全角标点的真价格依旧不会被误判。
     */
    private fun looksLikeMath(s: String): Boolean =
        !s.contains('\n') && !containsProse(s)

    /** 找配对的结束定界符；返回其起始下标，找不到返回 -1。 */
    private fun findClose(start: Int, close: String): Int {
        var i = start
        while (i < input.length) {
            // 结束定界符优先于转义判定：`\]` 自己就以反斜杠开头，先跳转义会把它整个漏掉。
            if (input.startsWith(close, i)) return i
            if (input[i] == '\\' && i + 1 < input.length) {
                i += 2
                continue
            }
            i++
        }
        return -1
    }

    /** 价格启发式，判定条件与 `tokenize()` 的 `isLiteralDollar` 逐字一致。 */
    private fun isLiteralDollar(i: Int): Boolean {
        if (i + 1 >= input.length) return false
        val next = input[i + 1].code
        if (next < 0x30 || next > 0x39) return false
        if (i == 0) return true
        val prev = input[i - 1].code
        return prev == 0x20 ||
            prev == 0x09 ||
            prev == 0x0A ||
            prev == 0x0D ||
            prev == 0x0C ||
            isProseChar(prev)
    }

    /** 还原占位符。占位符里的序号一定落在 [spans] 范围内。 */
    fun restore(text: String): String {
        if (spans.isEmpty()) return text
        val pattern = Regex("${guardOpen}([0-9]+)${guardClose}")
        return text.replace(pattern) { match ->
            val index = match.groupValues[1].toInt()
            val span = spans[index]
            if (!rewriteInline[index]) {
                span
            } else {
                // 被误判为价格的公式：脱掉 `$…$` 换成 `\(…\)`，绕开 tokenize 的价格启发式。
                "$inlineOpen${span.substring(1, span.length - 1)}$inlineClose"
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 工序 1：行级清洗
// ---------------------------------------------------------------------------

/** 行首列表标记：`- `/`* `/`+ ` 一律换成 `· `。
 *
 * 换成 `· ` 而不是缩进：热敏纸上省宽度，且 `·` 在版式层被当成正文分隔符，
 * 不会被工序 3 误包进公式。
 */
private val listMarker = Regex("""^([\s\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]*)[-*+][\s\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]+""")

private fun cleanLine(line: String, counters: Counters): String {
    var s = line.replaceFirst(listMarker) { match -> "${match.groupValues[1]}· " }
    // Markdown 粗体标记：热敏纸只有黑白，加粗既渲染不出也只会占宽度。
    s = s.replace("**", "").replace("__", "")
    s = stripEmoji(s, counters)
    // 全角空格归一为半角，免得行内公式两侧被撑开。
    return s.replace("\u3000", " ")
}

/** 删除 emoji 区码点并计数。 */
private fun stripEmoji(s: String, counters: Counters): String {
    val out = StringBuilder()
    var i = 0
    while (i < s.length) {
        val rune = s.codePointAt(i)
        if (isEmoji(rune)) {
            counters.emojiRemoved++
        } else {
            out.appendCodePoint(rune)
        }
        i += Character.charCount(rune)
    }
    return out.toString()
}

private fun isEmoji(rune: Int): Boolean =
    (rune >= 0x1F000 && rune <= 0x1FAFF) || // 各类 emoji / 补充符号
        (rune >= 0x2600 && rune <= 0x27BF) || // 杂项符号与装饰符号（✅ ✨ ➡ …）
        (rune >= 0x2B00 && rune <= 0x2BFF) || // 杂项符号与箭头
        rune == 0xFE0F || // 变体选择符
        rune == 0x200D || // 零宽连接符
        rune == 0x20E3 // 键帽组合符

/** 连续空行折叠为一个。
 *
 * 版式层把每个 `\n` 当段落边界并插半行段距，空行多了会把图撑得很高。
 */
private fun collapseBlankLines(lines: List<String>): List<String> {
    val out = mutableListOf<String>()
    var previousBlank = false
    for (line in lines) {
        val blank = line.trim().isEmpty()
        if (blank && previousBlank) continue
        out.add(if (blank) "" else line)
        previousBlank = blank
    }
    return out
}

private fun trimBlankEdges(lines: List<String>): List<String> {
    var start = 0
    var end = lines.size
    while (start < end && lines[start].trim().isEmpty()) {
        start++
    }
    while (end > start && lines[end - 1].trim().isEmpty()) {
        end--
    }
    return lines.subList(start, end)
}

// ---------------------------------------------------------------------------
// 两种模式的裁剪点
// ---------------------------------------------------------------------------

/** 解答分界的行首标记。命中即认为「题干到上一行为止」。 */
private val solutionMarkers: List<String> = listOf(
    "解：",
    "解:",
    "解答",
    "解析",
    "解法",
    "证明：",
    "证明:",
    "第一步",
    "步骤一",
    "分析：",
)

/** 找解答段的起始行；返回 -1 表示没找到（退化为全文）。
 *
 * 刻意从第 1 行开始找：若第一行就是「解：」，说明压根没有题干，此时退化更安全。
 */
private fun findSolutionStart(lines: List<String>): Int {
    for (i in 1 until lines.size) {
        val trimmed = lines[i].trim()
        for (marker in solutionMarkers) {
            if (trimmed.startsWith(marker)) return i
        }
    }
    return -1
}

// ---------------------------------------------------------------------------
// 工序 2 / 工序 3
// ---------------------------------------------------------------------------

private fun processLine(line: String, counters: Counters): String {
    if (line.trim().isEmpty()) return line

    // 含占位符的行已经被工序 0 判定过，不再整行包 `$$`——否则跨行的块级公式会被
    // 包成 `$$…$$…$$`。
    if (!line.contains(guardOpen)) {
        val trimmed = line.trim()
        if (!hasDelimiter(trimmed) && isFormulaLine(trimmed)) {
            counters.formulasSniffed++
            return blockDelimiter + trimmed + blockDelimiter
        }
    }
    return wrapInlineRuns(line, counters)
}

/** 片段里是否已经带了公式定界符（含未配对、未被工序 0 保护的那些）。 */
private fun hasDelimiter(s: String): Boolean =
    s.contains(dollar) ||
        s.contains("\\(") ||
        s.contains("\\)") ||
        s.contains("\\[") ||
        s.contains("\\]")

/** 整行是不是一条块级公式。
 *
 * 判定前先挖空 `\text{…}` 这类命令的花括号内容：`y = \log u, \quad \text{其中}
 * \quad u = \sin(…)` 含汉字但全在 `\text{}` 里，必须仍判为公式。
 */
private fun isFormulaLine(trimmed: String): Boolean {
    if (containsProse(stripTextCommands(trimmed))) return false
    return hasCommand(trimmed) ||
        trimmed.contains('^') ||
        trimmed.contains('_') ||
        hasStrongOperator(trimmed)
}

/** 只对混合行做行内切分：以正文分隔符为切点切出候选片段，逐个过升级门槛。 */
private fun wrapInlineRuns(line: String, counters: Counters): String {
    val out = StringBuilder()
    var i = 0
    while (i < line.length) {
        if (isProseChar(line.codePointAt(i))) {
            out.append(line[i])
            i++
            continue
        }
        var j = i
        while (j < line.length && !isProseChar(line.codePointAt(j))) {
            j++
        }
        out.append(maybeWrap(line.substring(i, j), counters))
        i = j
    }
    return out.toString()
}

private fun maybeWrap(run: String, counters: Counters): String {
    val core = run.trim()
    if (core.isEmpty()) return run
    // 已经有定界符（占位符）或残留定界符的片段一律不碰，免得包出嵌套定界符。
    if (core.contains(guardOpen) || hasDelimiter(core)) return run
    if (!shouldWrapInline(core)) return run

    counters.formulasSniffed++
    val lead = run.length - run.trimStart().length
    val tail = run.length - run.trimEnd().length
    return run.substring(0, lead) +
        inlineOpen +
        core +
        inlineClose +
        run.substring(run.length - tail)
}

/** 工序 3 的升级门槛（计划 §5.1a，防假阳性）。
 *
 * 没有这道门槛，`大于 0，` 里的孤立 `0`、`两边乘以 2：` 里的孤立 `2` 都会变成
 * 单字符公式 token，测量轮次与版式开销白白翻倍。
 *
 * 光靠弱运算符还不够：`Step-by-step` 也有两个 `-`。要求同时带数字或强运算符，
 * 才能把 `4k + 5/3` 收进来而把连字符单词挡在外面。
 */
private fun shouldWrapInline(core: String): Boolean {
    if (hasCommand(core)) return true
    if (core.contains('^') || core.contains('_')) return true
    if (core.length < 3) return false
    if (countOperators(core) < 2) return false
    return hasStrongOperator(core) || hasDigit(core)
}

/** 正文分隔符：中日韩文字与全角标点，外加 `·` 列表标记与通用标点（`— “ ” …`）。 */
private fun isProseChar(code: Int): Boolean =
    code == 0x00B7 ||
        (code >= 0x2000 && code <= 0x206F) ||
        (code >= 0x2E80 && code <= 0x9FFF) ||
        (code >= 0xF900 && code <= 0xFAFF) ||
        (code >= 0xFF00 && code <= 0xFFEF)

private fun containsProse(s: String): Boolean {
    for (i in s.indices) {
        if (isProseChar(s[i].code)) return true
    }
    return false
}

/** 含反斜杠命令（`\frac` `\sin` `\log` …）。 */
private fun hasCommand(s: String): Boolean {
    var i = 0
    while (i + 1 < s.length) {
        if (s[i] != '\\') {
            i++
            continue
        }
        val next = s[i + 1].code
        if ((next >= 0x41 && next <= 0x5A) || (next >= 0x61 && next <= 0x7A)) {
            return true
        }
        i++
    }
    return false
}

/** 强运算符：单独出现就足以说明「这是数学」。整行判定用它们。 */
private const val strongOperators: String = "=<>±×÷≤≥≠≈∈∉∪∩⊂⊆→⇒⇔"

/** 弱运算符：单独两个不足以定性，得配上数字或强运算符（`4kπ + 5π/3`）。 */
private const val weakOperators: String = "+-*/"

private fun hasStrongOperator(s: String): Boolean {
    for (i in s.indices) {
        if (strongOperators.contains(s[i])) return true
    }
    return false
}

private fun hasDigit(s: String): Boolean {
    for (i in s.indices) {
        val code = s[i].code
        if (code >= 0x30 && code <= 0x39) return true
    }
    return false
}

private fun countOperators(s: String): Int {
    var count = 0
    for (i in s.indices) {
        val ch = s[i]
        if (strongOperators.contains(ch) || weakOperators.contains(ch)) count++
    }
    return count
}

/** 挖空 `\text{…}` / `\mathrm{…}` / `\mbox{…}` 这类命令的配对花括号内容。 */
private fun stripTextCommands(s: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < s.length) {
        val length = textCommandLengthAt(s, i)
        if (length > 0) {
            i += length
            if (i < s.length && s[i] == '{') {
                var depth = 0
                while (i < s.length) {
                    val ch = s[i]
                    if (ch == '\\' && i + 1 < s.length) {
                        i += 2
                        continue
                    }
                    if (ch == '{') {
                        depth++
                    } else if (ch == '}') {
                        depth--
                        i++
                        if (depth == 0) break
                        continue
                    }
                    i++
                }
            }
            continue
        }
        out.append(s[i])
        i++
    }
    return out.toString()
}

/** 正文类命令：它们的花括号里装的是「人话」而不是数学。 */
private val textCommands: List<String> = listOf(
    "\\text",
    "\\textrm",
    "\\textnormal",
    "\\mathrm",
    "\\mbox",
    "\\operatorname",
)

private fun textCommandLengthAt(s: String, i: Int): Int {
    for (command in textCommands) {
        if (s.startsWith("$command{", i)) return command.length
    }
    return 0
}

/** 预处理过程中的计数器。 */
private class Counters {
    var emojiRemoved: Int = 0
    var formulasSniffed: Int = 0
    var paragraphsDropped: Int = 0
}
