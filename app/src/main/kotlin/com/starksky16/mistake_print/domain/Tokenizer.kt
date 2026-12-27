package com.starksky16.mistake_print.domain

/** 未闭合公式的严格模式异常（对应 Dart 的 FormatException）。 */
class FormatException(message: String) : IllegalArgumentException(message)

/** 可转义字符：`\$` `\\` `\{` `\}` 输出字面量，不改变状态（计划 §5.1）。 */
private val escapable: Set<Char> = setOf('$', '\\', '{', '}')

/** 题图引用：`[[figN]]`，优先于一切定界符判断。 */
private val figurePattern = Regex("^\\[\\[(fig[0-9A-Za-z_-]+)\\]\\]")

/** 把题干文本切成 `text` / `inlineMath` / `blockMath` 三类单元。
 *
 * 纯函数：不做 IO、不依赖 Flutter，可脱离渲染单独测试。
 *
 * [strict] 为 false（默认）时按 lenient 处理未闭合公式：整段退化为纯文本并带上
 * [Token.warning]；为 true 时直接抛 [FormatException]。
 */
object Tokenizer {
    fun tokenize(input: String, strict: Boolean = false): List<Token> {
        val tokens = mutableListOf<Token>()
        val plain = StringBuilder()

        /** 把暂存的文本通道冲刷成一个 token。 */
        fun flush(warning: String? = null) {
            if (plain.isEmpty()) return
            tokens.add(Token(TokenKind.text, plain.toString(), warning))
            plain.setLength(0)
        }

        /** 未闭合的公式：lenient 下把定界符与剩余内容整体当纯文本。 */
        fun unclosed(start: Int, delimiter: String) {
            if (strict) {
                throw FormatException("未闭合的公式定界符 $delimiter（起始于 $start）")
            }
            plain.append(input.substring(start))
            flush(warning = "未闭合的公式定界符 $delimiter，已按纯文本输出")
        }

        var i = 0
        while (i < input.length) {
            val ch = input[i]

            // 0) 题图引用优先：`[[fig1]]` 整体吃掉，里面的 `[` `]` 不再参与别的判断。
            if (ch == '[' && input.startsWith("[[", i)) {
                val match = figurePattern.find(input.substring(i))
                if (match != null) {
                    flush()
                    tokens.add(Token(TokenKind.figure, match.groupValues[1]))
                    i += match.range.last + 1
                    continue
                }
            }

            // 1) 转义：优先于一切定界符判断。
            if (ch == '\\' &&
                i + 1 < input.length &&
                escapable.contains(input[i + 1])
            ) {
                plain.append(input[i + 1])
                i += 2
                continue
            }

            // 2) 定界符：长定界符优先（`$$` 先于 `$`）。
            if (input.startsWith("$$", i)) {
                val end = findClose(input, i + 2, "$$")
                if (end < 0) {
                    unclosed(i, "$$")
                    i = input.length
                    continue
                }
                flush()
                tokens.add(Token(TokenKind.blockMath, input.substring(i + 2, end)))
                i = end + 2
                continue
            }
            if (input.startsWith("\\[", i)) {
                val end = findClose(input, i + 2, "\\]")
                if (end < 0) {
                    unclosed(i, "\\[…\\]")
                    i = input.length
                    continue
                }
                flush()
                tokens.add(Token(TokenKind.blockMath, input.substring(i + 2, end)))
                i = end + 2
                continue
            }
            if (input.startsWith("\\(", i)) {
                val end = findClose(input, i + 2, "\\)")
                if (end < 0) {
                    unclosed(i, "\\(…\\)")
                    i = input.length
                    continue
                }
                flush()
                tokens.add(Token(TokenKind.inlineMath, input.substring(i + 2, end)))
                i = end + 2
                continue
            }
            if (ch == '$') {
                // 价格启发式：`$` 后紧跟数字、且前一字符是空白或中日韩文字时视为字面量。
                if (isLiteralDollar(input, i)) {
                    // 价格候选救援：像 `$2\sqrt{2}$`、`$1\neq 2$` 这种**数字开头**的真公式
                    // 开头也长得像价格。若能配到闭合 `$` 且其间内容带着明确的数学特征，
                    // 按公式配对，不当初价格；判据见 [looksLikeMathSpan]。
                    val rescued = findClose(input, i + 1, "$")
                    if (rescued >= 0 &&
                        looksLikeMathSpan(input.substring(i + 1, rescued))
                    ) {
                        flush()
                        tokens.add(Token(TokenKind.inlineMath, input.substring(i + 1, rescued)))
                        i = rescued + 1
                        continue
                    }
                    plain.append(ch)
                    i++
                    continue
                }
                val end = findClose(input, i + 1, "$")
                if (end < 0) {
                    unclosed(i, "$")
                    i = input.length
                    continue
                }
                flush()
                tokens.add(Token(TokenKind.inlineMath, input.substring(i + 1, end)))
                i = end + 1
                continue
            }

            // 3) 其余字符原样进入文本通道（含 `\n`，段落切分交给版式层）。
            plain.append(ch)
            i++
        }

        flush()
        return tokens
    }

    /** 在 [start] 起寻找 [close] 定界符；`{…}` 内部不匹配，以保护 `\text{…}` 里的 `$`。
     *
     * 返回定界符起始下标；未找到返回 -1。公式不嵌套：公式内出现的同种定界符即结束。
     */
    private fun findClose(input: String, start: Int, close: String): Int {
        var depth = 0
        var i = start
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' &&
                i + 1 < input.length &&
                (input[i + 1] == '{' || input[i + 1] == '}')
            ) {
                // 转义括号不计入深度，也不触发结束。
                i += 2
                continue
            }
            if (ch == '{') {
                depth++
                i++
                continue
            }
            if (ch == '}') {
                if (depth > 0) depth--
                i++
                continue
            }
            if (depth == 0 && input.startsWith(close, i)) {
                return i
            }
            i++
        }
        return -1
    }

    /** 价格启发式：避免「价格 $5，另一个 $8」被当成公式。
     *
     * 触发条件收紧为「`$` 后紧跟数字 且 前一字符是空白或中日韩文字」，
     * 这样 `设 $x$ 为正数` 这类常见写法仍能正常进入公式通道。
     * 命中后还有一道 [looksLikeMathSpan] 救援：内容明确是数学时仍按公式配对。
     */
    private fun isLiteralDollar(input: String, i: Int): Boolean {
        if (i + 1 >= input.length) return false
        val next = input[i + 1].code
        if (next < 0x30 || next > 0x39) return false
        if (i == 0) return true
        val prev = input[i - 1]
        return isWhitespace(prev) || isCjk(prev)
    }

    private fun isWhitespace(ch: Char): Boolean {
        val c = ch.code
        return c == 0x20 || c == 0x09 || c == 0x0A || c == 0x0D || c == 0x0C
    }

    /** 强运算符：与 `InputPreprocess.kt` 的 strongOperators 保持一致，
     * 单独出现就足以说明「这是数学」。
     */
    private const val strongOperators: String = "=<>±×÷≤≥≠≈∈∉∪∩⊂⊆→⇒⇔"

    /** 价格候选救援的判据：区间内容是否**明确**是数学。
     *
     * 判据刻意从严：只认反斜杠命令、`^`/`_` 与强运算符；含中日韩/全角字符或
     * 换行一律不算数学。这样「价格为 $5，另一个 $8」「$5 元」依旧按字面量，
     * 只有 `$2\sqrt{2}$` 这类被价格启发式误伤的真公式会被救回。
     */
    private fun looksLikeMathSpan(s: String): Boolean {
        if (s.isEmpty() || s.contains('\n')) return false
        for (code in s) {
            val c = code.code
            if ((c >= 0x2E80 && c <= 0x9FFF) ||
                (c >= 0xF900 && c <= 0xFAFF) ||
                (c >= 0xFF00 && c <= 0xFFEF)
            ) {
                return false
            }
        }
        return hasCommand(s) ||
            s.contains('^') ||
            s.contains('_') ||
            hasStrongOperator(s)
    }

    /** 含反斜杠命令（`\frac` `\sin` `\pi` …），与 `InputPreprocess.kt` 同名逻辑一致。 */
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

    private fun hasStrongOperator(s: String): Boolean {
        for (i in s.indices) {
            if (strongOperators.contains(s[i])) return true
        }
        return false
    }

    /** 中日韩文字与全角符号（含 CJK 标点、全角形式）。 */
    private fun isCjk(ch: Char): Boolean {
        val c = ch.code
        return (c >= 0x2E80 && c <= 0x9FFF) ||
            (c >= 0xF900 && c <= 0xFAFF) ||
            (c >= 0xFF00 && c <= 0xFFEF)
    }
}

/** 顶层入口，与渲染层现有调用方式保持一致。 */
fun tokenize(input: String, strict: Boolean = false): List<Token> =
    Tokenizer.tokenize(input, strict)
