package com.starksky16.mistake_print.figures

import kotlin.math.*

/** 单参数数学函数白名单；与 Dart 版 `expression.dart` 保持一致。 */
private val unaryFunctions: Set<String> = setOf(
    "sin", "cos", "tan", "cot", "sec", "csc",
    "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh",
    "sqrt", "cbrt", "abs", "exp", "log", "ln", "lg",
    "floor", "ceil", "sign",
)

/** 允许出现的多参数函数名。 */
private val variadicFunctions: Set<String> = setOf("min", "max")

/** 允许出现的常量名。 */
private val constantNames: Set<String> = setOf("pi", "PI", "e")

/** 表达式里唯一的自由变量。 */
const val kVariable: String = "x"

/** 全部被认可的函数名（校验与提示用）。 */
val kFunctionNames: Set<String> = unaryFunctions + variadicFunctions + "pow"

/** 合法字符白名单（保守：只认四则运算、乘方、括号、逗号与小数点）。 */
private val allowedChars = Regex("^[0-9A-Za-z.+\\-*/^(),\\s]*$")

/** 归一化一条表达式：校验字符与函数名，并补上被省略的乘号。
 *
 * 补乘号是为了照顾手写习惯（`2x`、`x(x+1)`、`2sin(x)`）：解析器只认显式乘法。
 * 规则只看相邻两个记号，`sin(` 这类「函数名紧跟左括号」的组合不补，否则会把
 * `sin(x)` 变成 `sin*(x)`。
 */
fun normalizeExpression(raw: String): String {
    val source = raw.trim()
    if (source.isEmpty()) throw IllegalArgumentException("函数表达式不能为空")
    if (!allowedChars.matches(source)) {
        throw IllegalArgumentException("函数表达式里有不认识的字符：$source")
    }
    val pieces = lex(source)
    val out = StringBuilder()
    for (i in pieces.indices) {
        if (i > 0 && needsMultiply(pieces[i - 1], pieces[i])) out.append('*')
        out.append(source, pieces[i].start, pieces[i].end)
    }
    val result = out.toString()
    if (result.isEmpty()) throw IllegalArgumentException("函数表达式不能为空：$source")
    return result
}

private enum class PieceKind { number, identifier, operator }

private class Piece(val kind: PieceKind, val text: String, val start: Int, val end: Int) {
    /** 能否作为「左侧因子」——数字、变量/常量、或右括号。 */
    val isValueLike: Boolean
        get() = when (kind) {
            PieceKind.number -> true
            PieceKind.identifier -> constantNames.contains(text) || text == kVariable
            PieceKind.operator -> text == ")"
        }
}

private fun needsMultiply(left: Piece, right: Piece): Boolean {
    if (!left.isValueLike) return false
    return if (right.kind == PieceKind.operator) right.text == "(" else true
}

private fun isDigit(ch: Char): Boolean = ch in '0'..'9'
private fun isSpace(ch: Char): Boolean = ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r' || ch == '\u000C'
private fun isLetter(ch: Char): Boolean = ch in 'A'..'Z' || ch in 'a'..'z'

private fun lex(source: String): List<Piece> {
    val pieces = mutableListOf<Piece>()
    var i = 0
    while (i < source.length) {
        val ch = source[i]
        if (isSpace(ch)) {
            i++
            continue
        }
        val start = i
        if (isDigit(ch)) {
            while (i < source.length && (isDigit(source[i]) || source[i] == '.')) i++
            pieces.add(Piece(PieceKind.number, source.substring(start, i), start, i))
            continue
        }
        if (isLetter(ch)) {
            while (i < source.length && isLetter(source[i])) i++
            val name = source.substring(start, i)
            if (name.length > 1 && !kFunctionNames.contains(name) && !constantNames.contains(name)) {
                throw IllegalArgumentException("不认识的函数或变量：$name")
            }
            if (name.length == 1 && name != kVariable && !constantNames.contains(name)) {
                throw IllegalArgumentException("只能用 $kVariable 作变量，不支持 \"$name\"（$source）")
            }
            pieces.add(Piece(PieceKind.identifier, name, start, i))
            continue
        }
        if (ch in "+-*/^(),") {
            i++
            pieces.add(Piece(PieceKind.operator, ch.toString(), start, i))
            continue
        }
        throw IllegalArgumentException("函数表达式里有不认识的字符：$ch")
    }
    return pieces
}

/** 一个已编译的求值节点：给定 x 返回 y；无定义处返回 null。 */
private typealias Node = (Double) -> Double?

/** 一条编译好的 `y=f(x)`。
 *
 * 求值失败（定义域外、除零、发散）统一返回 null，由绘图层把曲线断开——这样
 * `sqrt(x)` 在 x<0、`1/x` 在 x=0 都不会画出跨区间的假线。
 */
class CompiledExpression internal constructor(
    val source: String,
    private val node: Node,
) {
    companion object {
        /** 编译一条表达式；[raw] 可以先归一化也可以直接给归一化后的结果。 */
        fun parse(raw: String): CompiledExpression =
            Parser(normalizeExpression(raw)).parseFull()
    }

    /** 求值；无定义或结果非有限数时返回 null。 */
    fun eval(x: Double): Double? {
        val value = node(x)
        return if (value == null || value.isNaN() || value.isInfinite()) null else value
    }
}

/** 递归下降解析器：优先级从低到高为 `+ -`、`* /`、一元负号、`^`（右结合）、原子。 */
private class Parser(private val src: String) {
    private var i = 0

    fun parseFull(): CompiledExpression {
        val node = parseExpr()
        skipSpace()
        if (i < src.length) {
            throw IllegalArgumentException("表达式无法解析：位置 ${i + 1} 处多了 \"${src.substring(i)}\"")
        }
        return CompiledExpression(src, node)
    }

    private val eof: Boolean get() = i >= src.length

    private fun skipSpace() {
        while (!eof && isSpace(src[i])) i++
    }

    private fun parseExpr(): Node {
        var left = parseTerm()
        while (true) {
            skipSpace()
            if (eof) return left
            val c = src[i]
            if (c != '+' && c != '-') return left
            i++
            val l = left
            val r = parseTerm()
            left = if (c == '+') {
                { x ->
                    val a = l(x)
                    val b = r(x)
                    if (a == null || b == null) null else a + b
                }
            } else {
                { x ->
                    val a = l(x)
                    val b = r(x)
                    if (a == null || b == null) null else a - b
                }
            }
        }
    }

    private fun parseTerm(): Node {
        var left = parseUnary()
        while (true) {
            skipSpace()
            if (eof) return left
            val c = src[i]
            if (c != '*' && c != '/') return left
            i++
            val l = left
            val r = parseUnary()
            left = if (c == '*') {
                { x ->
                    val a = l(x)
                    val b = r(x)
                    if (a == null || b == null) null else a * b
                }
            } else {
                { x ->
                    val a = l(x)
                    val b = r(x)
                    if (a == null || b == null || b == 0.0) null else a / b
                }
            }
        }
    }

    private fun parseUnary(): Node {
        skipSpace()
        if (!eof) {
            val c = src[i]
            if (c == '-') {
                i++
                val inner = parseUnary()
                return { x -> val v = inner(x); if (v == null) null else -v }
            }
            if (c == '+') {
                i++
                return parseUnary()
            }
        }
        return parsePower()
    }

    /** `^` 右结合：`2^3^2` = 2^(3^2)；指数位置允许一元负号（`2^-1`）。 */
    private fun parsePower(): Node {
        val base = parseAtom()
        skipSpace()
        if (eof || src[i] != '^') return base
        i++
        val exponent = parseUnary()
        return { x ->
            val a = base(x)
            val b = exponent(x)
            // 负底数的非整数次幂在实数范围内无定义，结果 NaN 交给上层过滤。
            if (a == null || b == null) null else a.pow(b)
        }
    }

    private fun parseAtom(): Node {
        skipSpace()
        if (eof) throw IllegalArgumentException("表达式不完整：$src")
        val c = src[i]

        if (c == '(') {
            i++
            val inner = parseExpr()
            skipSpace()
            if (eof || src[i] != ')') throw IllegalArgumentException("括号没有闭合：$src")
            i++
            return inner
        }
        if (isDigit(c) || c == '.') return parseNumber()

        if (isLetter(c)) {
            val start = i
            while (!eof && isLetter(src[i])) i++
            val name = src.substring(start, i)
            skipSpace()
            val call = !eof && src[i] == '('
            if (call) {
                i++
                val args = mutableListOf<Node>(parseExpr())
                skipSpace()
                while (!eof && src[i] == ',') {
                    i++
                    args.add(parseExpr())
                    skipSpace()
                }
                if (eof || src[i] != ')') throw IllegalArgumentException("$name( 的参数没有闭合：$src")
                i++
                return applyFunction(name, args)
            }
            return atomValue(name)
        }
        throw IllegalArgumentException("表达式无法解析：位置 ${i + 1} 处是 \"$c\"（$src）")
    }

    private fun parseNumber(): Node {
        val start = i
        var seenDot = false
        while (!eof) {
            val c = src[i]
            if (isDigit(c)) {
                i++
                continue
            }
            if (c == '.' && !seenDot) {
                seenDot = true
                i++
                continue
            }
            break
        }
        val text = src.substring(start, i)
        val value = text.toDoubleOrNull()
            ?: throw IllegalArgumentException("不是合法数字：$text")
        return { value }
    }

    private fun atomValue(name: String): Node {
        if (name == kVariable) return { x -> x }
        if (name == "pi" || name == "PI") return { PI }
        if (name == "e") return { E }
        // 只有函数名却没跟括号：`sin` 单独出现没有意义。
        if (kFunctionNames.contains(name)) {
            throw IllegalArgumentException("函数 $name 后面缺少括号：$src")
        }
        throw IllegalArgumentException("不认识的函数或变量：$name")
    }

    private fun applyFunction(name: String, args: List<Node>): Node {
        if (name == "pow") {
            if (args.size != 2) throw IllegalArgumentException("pow 需要 2 个参数：$src")
            val a = args[0]
            val b = args[1]
            return { x ->
                val base = a(x)
                val exp = b(x)
                if (base == null || exp == null) null else base.pow(exp)
            }
        }
        if (variadicFunctions.contains(name)) {
            if (args.isEmpty()) throw IllegalArgumentException("$name 至少需要 1 个参数：$src")
            return { x ->
                var best = if (name == "min") Double.POSITIVE_INFINITY else Double.NEGATIVE_INFINITY
                var failed = false
                for (arg in args) {
                    val v = arg(x)
                    if (v == null) {
                        failed = true
                        break
                    }
                    best = if (name == "min") min(v, best) else max(v, best)
                }
                if (failed) null else best
            }
        }
        if (!unaryFunctions.contains(name)) throw IllegalArgumentException("不认识的函数：$name")
        if (args.size != 1) throw IllegalArgumentException("$name 只需要 1 个参数：$src")
        val arg = args[0]
        val impl = unaryImpl(name)
        return { x -> val v = arg(x); if (v == null) null else impl(v) }
    }
}

/** 一元函数的实现；定义域外返回 null。未识别的函数名直接抛错。 */
private fun unaryImpl(name: String): (Double) -> Double? = when (name) {
    "sin" -> { v -> sin(v) }
    "cos" -> { v -> cos(v) }
    "tan" -> { v -> tan(v) }
    "cot" -> { v -> val t = tan(v); if (t == 0.0) null else 1.0 / t }
    "sec" -> { v -> val c = cos(v); if (c == 0.0) null else 1.0 / c }
    "csc" -> { v -> val s = sin(v); if (s == 0.0) null else 1.0 / s }
    "arcsin" -> { v -> if (v < -1 || v > 1) null else asin(v) }
    "arccos" -> { v -> if (v < -1 || v > 1) null else acos(v) }
    "arctan" -> { v -> atan(v) }
    "sinh" -> { v -> (exp(v) - exp(-v)) / 2 }
    "cosh" -> { v -> (exp(v) + exp(-v)) / 2 }
    "tanh" -> { v -> val a = exp(v); val b = exp(-v); (a - b) / (a + b) }
    "sqrt" -> { v -> if (v < 0) null else sqrt(v) }
    "cbrt" -> { v -> if (v < 0) -(-v).pow(1.0 / 3.0) else v.pow(1.0 / 3.0) }
    "abs" -> { v -> abs(v) }
    "exp" -> { v -> exp(v) }
    "ln" -> { v -> if (v <= 0) null else ln(v) }
    // 中学教材约定：lg / log 都是常用对数（底 10），自然对数写 ln。
    "lg", "log" -> { v -> if (v <= 0) null else log10(v) }
    "floor" -> { v -> floor(v) }
    "ceil" -> { v -> ceil(v) }
    "sign" -> { v -> if (v == 0.0) 0.0 else if (v > 0) 1.0 else -1.0 }
    else -> throw IllegalArgumentException("不认识的函数：$name")
}
